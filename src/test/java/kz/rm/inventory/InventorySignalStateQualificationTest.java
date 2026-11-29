package kz.rm.inventory;

import kz.rm.iam.*;
import kz.rm.autoorder.AutoOrderService;
import kz.rm.sales.AuthenticatedSalesCommands;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static kz.rm.inventory.InventorySignalEvaluator.*;

@SpringBootTest(properties="rm.inventory.i01-qualification.enabled=true")
class InventorySignalStateQualificationTest {
    @Autowired InventorySignalService signals;
    @Autowired AuthenticatedInventoryCommands inventory;
    @Autowired AuthenticatedSalesCommands sales;
    @Autowired AutoOrderService checkout;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired WarehouseStaffScopeService scopes;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PlatformTransactionManager transactions;
    private record F(UUID tenant,UUID location,UUID item,UUID owner,UUID user) {}
    private static BigDecimal q(String s){return new BigDecimal(s);}
    private void pg() throws Exception {
        try(var c=dataSource.getConnection()){
            Assumptions.assumeTrue(c.getMetaData().getDatabaseProductName().toLowerCase().contains("postgresql"));
        }
    }
    private VerifiedActor actor(UUID user){
        String subject=jdbc.queryForObject("SELECT external_subject FROM public.iam_user_account WHERE id=?",String.class,user);
        JwtDecoder decoder=token->Jwt.withTokenValue(token).header("alg","RS256").subject(subject)
            .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(360)).build();
        return new OidcActorResolver(decoder,users).resolve("synthetic-only");
    }
    private F fixture(){
        var org=organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),"I01 test","I01","KZ"));
        UUID tenant=workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(),org.getId())).getId();
        UUID owner=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),"i01-owner-"+UUID.randomUUID(),"I01 owner")).getId();
        UUID user=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),"i01-staff-"+UUID.randomUUID(),"I01 employee")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),owner,OrganizationMembershipEntity.Role.OWNER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),user,OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",tenant);
        UUID location=UUID.randomUUID(),item=UUID.randomUUID();
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        jdbc.update("""
            INSERT INTO public.org_location(id,workspace_id,location_type,name,kato_code,status,created_at,updated_at,row_version)
            VALUES (?,?,'WAREHOUSE','I01 warehouse',?,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)
            """,location,tenant,kato);
        jdbc.update("""
            INSERT INTO crm.cat_item(tenant_id,id,sku,kind,source_locale,state,created_at)
            VALUES (?,?,?,'PRODUCT','ru','PUBLISHED',CURRENT_TIMESTAMP)
            """,tenant,item,"i01-"+UUID.randomUUID());
        var a=actor(owner);
        var role=roles.createRole(a,tenant,"I01_STAFF","I01 staff");
        for(var permission:new DomainPermission[]{DomainPermission.INVENTORY_SETTINGS_MANAGE,DomainPermission.INVENTORY_STOCK_READ,
                DomainPermission.INVENTORY_RECEIVE,DomainPermission.INVENTORY_ADJUST,
                DomainPermission.SALES_ORDER_CONFIRM,DomainPermission.INVENTORY_RESERVE,
                DomainPermission.SALES_ORDER_CANCEL,DomainPermission.INVENTORY_RELEASE})roles.grant(a,tenant,role.id(),permission);
        roles.assign(a,tenant,user,role.id());
        roles.enable(a,tenant);
        scopes.assign(a,tenant,location,user);
        return new F(tenant,location,item,owner,user);
    }
    private void basis(F f){signals.declareNewSkuBasis(actor(f.owner()),f.tenant(),f.item(),"EA");}
    private void receive(F f,String quantity){
        inventory.receive(actor(f.user()),f.tenant(),f.location(),f.item(),"i01-"+UUID.randomUUID(),q(quantity));
    }
    private void correct(F f,String quantity){
        inventory.correct(actor(f.user()),f.tenant(),f.location(),f.item(),"i01-"+UUID.randomUUID(),q(quantity));
    }
    private long configure(F f,long version,boolean enabled){
        return signals.configure(actor(f.user()),f.tenant(),f.location(),f.item(),version,enabled,q("30"),q("100"),q("110"));
    }
    private InventorySignalService.Snapshot evaluate(F f){
        return signals.evaluate(actor(f.user()),f.tenant(),f.location(),f.item());
    }
    private int transitions(F f){
        return jdbc.queryForObject("SELECT count(*) FROM crm.inv_i01_signal_transition WHERE tenant_id=?",Integer.class,f.tenant());
    }

    @Test void ownerBasisPolicyAndRealMovementsPg() throws Exception {
        pg();var f=fixture();
        assertThrows(SecurityException.class,()->signals.declareNewSkuBasis(actor(f.user()),f.tenant(),f.item(),"EA"));
        basis(f);basis(f);
        assertThrows(IllegalStateException.class,()->signals.declareNewSkuBasis(actor(f.owner()),f.tenant(),f.item(),"KG"));
        receive(f,"150");assertEquals(1,configure(f,0,true));assertEquals(1,configure(f,1,true));
        assertEquals(Severity.NORMAL,evaluate(f).severity());assertEquals(0,transitions(f));
        correct(f,"-125");var low=evaluate(f);assertEquals(Severity.CRITICAL,low.severity());assertNotNull(low.newTransition());
        assertNull(evaluate(f).newTransition());assertEquals(1,transitions(f));
        receive(f,"85");assertEquals(Severity.NORMAL,evaluate(f).severity());assertEquals(2,transitions(f));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("DELETE FROM crm.inv_i01_signal_transition WHERE tenant_id=?",f.tenant()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("UPDATE crm.inv_quantity_basis SET unit_code='KG' WHERE tenant_id=?",f.tenant()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("UPDATE crm.inv_i01_policy_revision SET warning_qty=99 WHERE tenant_id=?",f.tenant()));
    }
    @Test void existingQuantityAndForeignWarehouseDeniedPg() throws Exception {
        pg();var f=fixture();receive(f,"10");
        assertThrows(IllegalStateException.class,()->signals.declareNewSkuBasis(actor(f.owner()),f.tenant(),f.item(),"EA"));
        assertEquals(Quality.UNKNOWN,evaluate(f).quality());
        assertThrows(IllegalStateException.class,()->configure(f,0,true));
        var other=fixture();basis(other);receive(other,"10");configure(other,0,true);
        assertThrows(SecurityException.class,()->signals.evaluate(actor(f.user()),other.tenant(),other.location(),other.item()));
        scopes.revoke(actor(other.owner()),other.tenant(),other.location(),other.user());
        assertThrows(SecurityException.class,()->evaluate(other));
        assertEquals(0,transitions(other));
    }
    @Test void reservationWithoutMovementTriggersAndRecoversPg() throws Exception {
        pg();var f=fixture();basis(f);receive(f,"150");configure(f,0,true);
        assertEquals(Severity.NORMAL,evaluate(f).severity());
        UUID offer=UUID.randomUUID();String slug="i01-"+UUID.randomUUID();
        jdbc.update("""
            INSERT INTO crm.store_front(tenant_id,id,slug,state,created_at)
            VALUES (?,?,?,'PUBLISHED',CURRENT_TIMESTAMP)
            """,f.tenant(),UUID.randomUUID(),slug);
        jdbc.update("""
            INSERT INTO crm.store_offer(tenant_id,id,title,unit_price,currency,state,catalog_item_id)
            VALUES (?,?,'I01 item',100,'KZT','PUBLISHED',?)
            """,f.tenant(),offer,f.item());
        UUID order=checkout.checkout(slug,"i01-"+UUID.randomUUID()+"@example.kz",
            "i01-"+UUID.randomUUID(),List.of(new AutoOrderService.Line(offer,125))).order().orderId();
        int before=jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=?",Integer.class,f.tenant());
        sales.confirm(actor(f.user()),f.tenant(),order,f.location());
        var low=evaluate(f);
        assertEquals(Severity.CRITICAL,low.severity());assertEquals(0,q("25").compareTo(low.available()));
        assertNotNull(low.newTransition());assertNull(evaluate(f).newTransition());
        assertEquals(before,jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=?",Integer.class,f.tenant()));
        sales.cancel(actor(f.user()),f.tenant(),order);
        var recovered=evaluate(f);
        assertEquals(Severity.NORMAL,recovered.severity());assertEquals(0,q("150").compareTo(recovered.available()));
        assertEquals(before,jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=?",Integer.class,f.tenant()));
        assertEquals(2,transitions(f));
    }

    @Test void directSqlCannotForgeTransitionOrBindPopulatedSkuPg() throws Exception {
        pg();var f=fixture();basis(f);receive(f,"10");configure(f,0,true);
        var low=evaluate(f);
        assertEquals(1,transitions(f));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("""
            INSERT INTO crm.inv_i01_signal_transition(tenant_id,location_id,item_id,revision,id,policy_revision,
                source_version,previous_severity,current_severity,on_hand,reserved,available_qty,evaluated_by)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,f.tenant(),f.location(),f.item(),2,UUID.randomUUID(),1,low.sourceVersion()+1,
                "CRITICAL","NORMAL",q("150"),q("0"),q("150"),f.user()));
        // Even truthful source quantities cannot create an unrecorded state transition.
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("""
            INSERT INTO crm.inv_i01_signal_transition(tenant_id,location_id,item_id,revision,id,policy_revision,
                source_version,previous_severity,current_severity,on_hand,reserved,available_qty,evaluated_by)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,f.tenant(),f.location(),f.item(),2,UUID.randomUUID(),1,low.sourceVersion(),
                "CRITICAL","WARNING",q("10"),q("0"),q("10"),f.user()));
        assertEquals(1,transitions(f));
        var populated=fixture();receive(populated,"10");
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("""
            INSERT INTO crm.inv_quantity_basis(tenant_id,item_id,revision,unit_code,approved_by)
            VALUES (?,?,1,'EA',?)
            """,populated.tenant(),populated.item(),populated.owner()));
    }

    @Test void concurrentEvaluationRollbackAndDisablePg() throws Exception {
        pg();var f=fixture();basis(f);receive(f,"10");configure(f,0,true);
        assertThrows(IllegalStateException.class,()->new TransactionTemplate(transactions).executeWithoutResult(status->{
            assertNotNull(evaluate(f).newTransition());throw new IllegalStateException("test rollback");
        }));
        assertEquals(0,transitions(f));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM crm.inv_i01_signal_state WHERE tenant_id=?",Integer.class,f.tenant()));
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            Callable<InventorySignalService.Snapshot> call=()->{start.await();return evaluate(f);};
            var a=pool.submit(call);var b=pool.submit(call);start.countDown();
            var x=a.get(20,TimeUnit.SECONDS);var y=b.get(20,TimeUnit.SECONDS);
            assertEquals(Severity.CRITICAL,x.severity());assertEquals(Severity.CRITICAL,y.severity());
            assertTrue((x.newTransition()==null) != (y.newTransition()==null));
        }
        assertEquals(1,transitions(f));assertEquals(2,configure(f,1,false));
        receive(f,"200");var disabled=evaluate(f);
        assertEquals(Quality.NOT_CONFIGURED,disabled.quality());assertEquals(Severity.CRITICAL,disabled.severity());
        assertEquals(1,transitions(f));assertEquals(3,configure(f,2,true));
        assertEquals(Severity.NORMAL,evaluate(f).severity());assertEquals(2,transitions(f));
        assertThrows(IllegalStateException.class,()->configure(f,1,true));
    }
}
