package kz.rm.sales;

import kz.rm.autoorder.AutoOrderService;
import kz.rm.iam.*;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterAll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real MVC bearer admission with ephemeral RSA/JWKS, not external IdP/TLS proof.
 * SQL fixtures mirror the existing Sales service qualification; all audited commands use HTTP.
 */
@SpringBootTest(properties={
    "rm.url.scheme=https",
    "rm.url.hostname=sales-rm.example.test",
    "rm.url.port=443",
    "rm.url.context-path=",
    "rm.security.oidc.enabled=true",
    "rm.security.oidc.jwk-set-uri=https://issuer.invalid.test/jwks",
    "rm.security.oidc.issuer=https://issuer.rm.example.test/realms/rm",
    "rm.security.oidc.audience=rm-api",
    "rm.security.native.qualification-enabled=false",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
@Import(SalesSignedOidcHttpQualificationTest.SignedDecoderConfig.class)
class SalesSignedOidcHttpQualificationTest {
    private static final SignedJwtTestAuthority AUTHORITY=startAuthority();
    private static SignedJwtTestAuthority startAuthority(){
        try {return SignedJwtTestAuthority.start();}
        catch(Exception e){throw new ExceptionInInitializerError(e);}
    }
    @AfterAll static void stopAuthority(){AUTHORITY.close();}
    @TestConfiguration(proxyBeanMethods=false)
    static class SignedDecoderConfig {
        @Bean @Primary JwtDecoder signedSalesTestDecoder(){return AUTHORITY.decoder();}
    }
    @Autowired WebApplicationContext web;
    @Autowired kz.rm.url.ApiOperationUrlResolver urls;
    @Autowired @Qualifier("springSecurityFilterChain") Filter securityFilter;
    @Autowired AutoOrderService checkout;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired JdbcTemplate jdbc;

    private VerifiedActor verified(UUID userId) {
        String subject=jdbc.queryForObject(
            "SELECT external_subject FROM iam_user_account WHERE id=?",
            String.class,userId);
        try {
            return new OidcActorResolver(AUTHORITY.decoder(),users).resolve(AUTHORITY.access(subject));
        } catch(Exception e) { throw new IllegalStateException("Signed fixture admission failed",e); }
    }

    private record Context(UUID tenant,UUID owner,UUID backupOwner,UUID staff,
                           UUID location,UUID item,UUID offer,String slug) {}
    private UUID user(String label) {
        return users.saveAndFlush(new UserAccountEntity(
            UUID.randomUUID(),label+"-"+UUID.randomUUID(),label)).getId();
    }
    private Context context(int initialStock) {
        var org=organizations.saveAndFlush(new OrganizationEntity(
            UUID.randomUUID(),"Sales Inventory RBAC LLP","RBAC Shop","KZ"));
        var workspace=workspaces.saveAndFlush(
            WorkspaceEntity.organization(UUID.randomUUID(),org.getId()));
        UUID owner=user("owner"),backup=user("owner-backup"),staff=user("staff");
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
            org.getId(),owner,OrganizationMembershipEntity.Role.OWNER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
            org.getId(),backup,OrganizationMembershipEntity.Role.OWNER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
            org.getId(),staff,OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE iam_workspace SET status='ACTIVE' WHERE id=?",workspace.getId());
        String kato=jdbc.queryForObject("""
            SELECT code FROM ref_kato_territory
            WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
            """,String.class);
        UUID location=UUID.randomUUID(),item=UUID.randomUUID(),offer=UUID.randomUUID();
        String slug="rbac-shop-"+UUID.randomUUID();
        jdbc.update("""
            INSERT INTO org_location
            (id,workspace_id,location_type,name,kato_code,status,created_at,updated_at,row_version)
            VALUES (?,?,'WAREHOUSE','RBAC warehouse',?,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)
            """,location,workspace.getId(),kato);
        jdbc.update("""
            INSERT INTO crm.cat_item(tenant_id,id,sku,kind,source_locale,state,created_at)
            VALUES (?,?,?,'PRODUCT','ru','PUBLISHED',CURRENT_TIMESTAMP)
            """,workspace.getId(),item,"sku-"+UUID.randomUUID());
        jdbc.update("""
            INSERT INTO crm.inv_stock_balance(tenant_id,location_id,item_id,on_hand,reserved)
            VALUES (?,?,?, ?,0)
            """,workspace.getId(),location,item,initialStock);
        jdbc.update("""
            INSERT INTO crm.store_front(tenant_id,id,slug,state,created_at)
            VALUES (?,?,?,'PUBLISHED',CURRENT_TIMESTAMP)
            """,workspace.getId(),UUID.randomUUID(),slug);
        jdbc.update("""
            INSERT INTO crm.store_offer
            (tenant_id,id,title,unit_price,currency,state,catalog_item_id)
            VALUES (?,?,'RBAC Item',100,'KZT','PUBLISHED',?)
            """,workspace.getId(),offer,item);
        return new Context(workspace.getId(),owner,backup,staff,location,item,offer,slug);
    }
    private UUID order(Context c,int qty) {
        return checkout.checkout(c.slug(),"buyer-"+UUID.randomUUID()+"@example.kz",
            "checkout-"+UUID.randomUUID(),List.of(new AutoOrderService.Line(c.offer(),qty)))
            .order().orderId();
    }
    private void allow(Context c,DomainPermission... permissions) {
        var role=roles.createRole(verified(c.owner()),c.tenant(),
            "OPS_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
            "Warehouse and order operator");
        for(var permission:permissions)roles.grant(verified(c.owner()),c.tenant(),role.id(),permission);
        roles.assign(verified(c.owner()),c.tenant(),c.staff(),role.id());
        roles.assign(verified(c.owner()),c.tenant(),c.backupOwner(),role.id());
        roles.enable(verified(c.owner()),c.tenant());
    }
    private BigDecimal scalar(Context c,String field) {
        if(!field.equals("on_hand") && !field.equals("reserved"))
            throw new IllegalArgumentException("Unknown stock column");
        return jdbc.queryForObject("SELECT "+field+
             " FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
             BigDecimal.class,c.tenant(),c.location(),c.item());
    }
    private String persistedOrderStatus(Context c,UUID order) {
        return jdbc.queryForObject("""
            SELECT status FROM crm.sales_order WHERE tenant_id=? AND id=?
            """,String.class,c.tenant(),order);
    }


    private String subject(UUID id){
        return jdbc.queryForObject("SELECT external_subject FROM public.iam_user_account WHERE id=?",String.class,id);
    }
    private List<Object> evidence(Context c,UUID id){
        return List.of(JourneySqlEvidence.orderAndStock(jdbc,c.tenant(),id,c.location(),c.item()),
            jdbc.queryForList("SELECT id,state,quantity,location_id,item_id FROM crm.inv_stock_reservation WHERE tenant_id=? AND order_id=? ORDER BY id",c.tenant(),id),
            jdbc.queryForList("SELECT id,delta_quantity,balance_before,balance_after,reservation_id FROM crm.inv_stock_movement WHERE tenant_id=? ORDER BY id",c.tenant()));
    }
    @Test void signedSellerConfirmFulfillAndReplayPreserveSqlInvariants() throws Exception {
        MockMvc mvc=MockMvcBuilders.webAppContextSetup(web).addFilters(securityFilter).build();
        Context c=context(10),foreign=context(10);
        UUID id=order(c,3),foreignId=order(foreign,1);
        allow(c,DomainPermission.SALES_ORDER_CONFIRM,DomainPermission.INVENTORY_RESERVE,
            DomainPermission.SALES_ORDER_FULFILL); // intentionally withhold INVENTORY_FULFILL
        String bearer="Bearer "+AUTHORITY.access(subject(c.staff()));
        String bad="Bearer "+AUTHORITY.issue(subject(c.staff()),"Bearer",SignedJwtTestAuthority.ISSUER,
            SignedJwtTestAuthority.AUDIENCE,Instant.now().plusSeconds(600).getEpochSecond(),
            SignedJwtTestAuthority.SigningKey.UNTRUSTED,null,null,null);
        String root="/api/v1/commercial/seller/tenants/{tenantId}/orders/{orderId}";
        var params=java.util.Map.of("tenantId",c.tenant(),"orderId",id);
        var confirm=urls.resolve(org.springframework.web.bind.annotation.RequestMethod.POST,root+"/confirm",params);
        var fulfill=urls.resolve(org.springframework.web.bind.annotation.RequestMethod.POST,root+"/fulfill",params);
        var foreignConfirm=urls.resolve(org.springframework.web.bind.annotation.RequestMethod.POST,root+"/confirm",
            java.util.Map.of("tenantId",foreign.tenant(),"orderId",foreignId));
        String body="{\"warehouseId\":\""+c.location()+"\"}";
        var before=evidence(c,id);
        var foreignBefore=evidence(foreign,foreignId);
        mvc.perform(post(confirm).contentType("application/json").content(body))
            .andExpect(status().isUnauthorized());
        mvc.perform(post(confirm).header("Authorization",bad).contentType("application/json").content(body))
            .andExpect(status().isUnauthorized());
        mvc.perform(post(confirm).header("Authorization",bearer).contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post(foreignConfirm)
            .header("Authorization",bearer).contentType("application/json")
            .content("{\"warehouseId\":\""+foreign.location()+"\"}")).andExpect(status().isForbidden());
        assertThat(evidence(c,id)).isEqualTo(before);
        assertThat(evidence(foreign,foreignId)).isEqualTo(foreignBefore);
        mvc.perform(post(confirm).header("Authorization",bearer).contentType("application/json").content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"))
            .andExpect(jsonPath("$.affectedLines").value(1));
        assertThat(scalar(c,"reserved")).isEqualByComparingTo("3");
        var confirmed=evidence(c,id);
        mvc.perform(post(confirm).header("Authorization",bearer).contentType("application/json").content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.affectedLines").value(0));
        mvc.perform(post(fulfill).header("Authorization",bearer)).andExpect(status().isForbidden());
        assertThat(evidence(c,id)).isEqualTo(confirmed);
        var role=roles.createRole(verified(c.owner()),c.tenant(),"SHIP_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),"Shipping");
        roles.grant(verified(c.owner()),c.tenant(),role.id(),DomainPermission.INVENTORY_FULFILL);
        roles.assign(verified(c.owner()),c.tenant(),c.staff(),role.id());
        mvc.perform(post(fulfill).header("Authorization",bearer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.affectedLines").value(1));
        assertThat(persistedOrderStatus(c,id)).isEqualTo("COMPLETED");
        assertThat(scalar(c,"on_hand")).isEqualByComparingTo("7");
        assertThat(scalar(c,"reserved")).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=? AND order_id=? AND state='FULFILLED'",Integer.class,c.tenant(),id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND movement_kind='FULFILLMENT'",Integer.class,c.tenant())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_order_status_event WHERE tenant_id=? AND order_id=?",Integer.class,c.tenant(),id)).isEqualTo(3);
        var completed=evidence(c,id);
        mvc.perform(post(fulfill).header("Authorization",bearer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.affectedLines").value(0));
        mvc.perform(post(confirm).header("Authorization",bearer).contentType("application/json").content(body))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_CONFIRM_STATE_INVALID"));
        roles.revoke(verified(c.owner()),c.tenant(),role.id(),DomainPermission.INVENTORY_FULFILL);
        mvc.perform(post(fulfill).header("Authorization",bearer)).andExpect(status().isForbidden());
        assertThat(evidence(c,id)).isEqualTo(completed);
        assertThat(evidence(foreign,foreignId)).isEqualTo(foreignBefore);
    }
}
