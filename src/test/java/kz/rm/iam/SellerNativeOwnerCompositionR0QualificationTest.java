package kz.rm.iam;

import kz.rm.catalog.CatalogGroupService;
import kz.rm.catalog.CatalogItem;
import kz.rm.catalog.CatalogItemService;
import kz.rm.inventory.AuthenticatedInventoryCommands;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={
        "rm.mvp.service-mode.enabled=true",
        "rm.currency.commerce-admission.enabled=true",
        "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "RM_IAM_NATIVE_SESSION_KEY_BASE64=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI="
})
class SellerNativeOwnerCompositionR0QualificationTest {
    @Autowired EmailIdentityService emails;
    @Autowired EmailIdentityCrypto crypto;
    @Autowired NativeSessionService sessions;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired WarehouseStaffScopeService scopes;
    @Autowired TenantEmployeeSeparationService separation;
    @Autowired TenantMemberEnrollmentService enrollment;
    @Autowired CatalogItemService catalog;
    @Autowired CatalogGroupService groups;
    @Autowired AuthenticatedInventoryCommands inventory;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;

    private record Account(UUID id,String token) {
        @Override public String toString(){return "Account[REDACTED]";}
    }
    private record Proof(UUID id,String token) {
        @Override public String toString(){return "Proof[REDACTED]";}
    }
    private record Fixture(UUID tenant,UUID warehouse,UUID role,UUID group,Account owner,Account staff) {}
    private record MemberFence(UUID id,String state,long version) {}
    private record Outcome(UUID item,UUID movement) {}
    private void pgOnly() throws Exception {
        try(var c=dataSource.getConnection()){
            Assumptions.assumeTrue(c.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
    }
    private Account register(){
        String email="r0-native-"+UUID.randomUUID()+"@example.kz",password="R0 native fixture password 123";
        emails.registerNativeEmail(email);
        Proof proof=jdbc.query("""
            SELECT c.id,c.token_envelope FROM public.iam_email_verification_challenge c
            JOIN public.iam_email_identity e ON e.id=c.email_identity_id
            WHERE e.active_lookup_hmac=? AND c.purpose='NATIVE_REGISTRATION'
            """,rs->{if(!rs.next())throw new AssertionError("Missing fixture proof");
                return new Proof(rs.getObject(1,UUID.class),crypto.decrypt(rs.getBytes(2)));},crypto.lookup(email));
        emails.confirmNativeRegistration(proof.id(),proof.token(),password);
        String token=sessions.login(email,password).token();
        UUID id=sessions.withActor(token,VerifiedActor::userId);
        return new Account(id,token);
    }
    private Fixture setup(){
        Account owner=register(),staff=register();
        var org=organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),"R0 native LLP","R0 native","KZ"));
        UUID tenant=workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(),org.getId())).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),owner.id(),OrganizationMembershipEntity.Role.OWNER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),staff.id(),OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",tenant);
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        UUID warehouse=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO public.org_location
              (id,workspace_id,location_type,name,kato_code,status,created_at,updated_at,row_version)
            VALUES (?,?,'WAREHOUSE','R0 native warehouse',?,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)
            """,warehouse,tenant,kato);
        UUID role=sessions.withActorAndAccounts(owner.token(),Set.of(staff.id()),actor->{
            var r=roles.createRole(actor,tenant,"R0_NATIVE","R0 native seller");
            for(var permission:List.of(DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_PRICE_MANAGE,
                    DomainPermission.INVENTORY_RECEIVE))roles.grant(actor,tenant,r.id(),permission);
            roles.assign(actor,tenant,staff.id(),r.id()); roles.enable(actor,tenant);
            scopes.assign(actor,tenant,warehouse,staff.id());
            return r.id();
        });
        UUID group=sessions.withActor(staff.token(),actor->groups.appendNode(actor,tenant,CatalogItem.Kind.PRODUCT,
                "R0-NATIVE","Native group",null,0).id());
        return new Fixture(tenant,warehouse,role,group,owner,staff);
    }
    private Outcome compose(Fixture f,VerifiedActor actor,String sku,String key){
        assertThat(actor.isNativeSession()).isTrue();
        var item=catalog.createDraft(actor,f.tenant(),sku,CatalogItem.Kind.PRODUCT,"ru","Native draft",null);
        groups.assign(actor,f.tenant(),item.id(),f.group(),0);
        catalog.addPriceRevision(actor,f.tenant(),item.id(),new BigDecimal("123.4500"),"KZT",
                Instant.parse("2026-11-01T00:00:00Z"),0);
        var movement=inventory.receive(actor,f.tenant(),f.warehouse(),item.id(),key,new BigDecimal("2.5000"));
        return new Outcome(item.id(),movement.id());
    }
    private List<Integer> footprint(UUID tenant){
        return List.of("cat_item","cat_item_i18n","cat_group_assignment","cat_price","cat_item_event",
                "inv_stock_balance","inv_stock_movement","int_canonical_fact").stream()
                .map(table->jdbc.queryForObject("SELECT count(*) FROM crm."+table+" WHERE tenant_id=?",Integer.class,tenant)).toList();
    }
    private MemberFence membership(Fixture f){
        return jdbc.query("""
            SELECT m.id,m.status,m.row_version FROM public.iam_org_membership m
            JOIN public.iam_workspace w ON w.organization_id=m.organization_id
            WHERE w.id=? AND m.user_id=?
            """,rs->{if(!rs.next())throw new AssertionError("Missing membership");
                return new MemberFence(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3));},f.tenant(),f.staff().id());
    }
    @Test void sellerR0PgNativeSessionOwnsCompositionRollbackAndRetry() throws Exception {
        pgOnly(); Fixture f=setup(); var before=footprint(f.tenant());
        String sku="R0-NATIVE-ATOMIC",key="r0-"+UUID.randomUUID();
        var escaped=new AtomicReference<VerifiedActor>();
        assertThatThrownBy(()->sessions.withActor(f.staff().token(),actor->{
            escaped.set(actor); compose(f,actor,sku,key);
            throw new IllegalStateException("R0_NATIVE_FORCED_ROLLBACK");
        })).isInstanceOf(IllegalStateException.class).hasMessage("R0_NATIVE_FORCED_ROLLBACK");
        assertThat(footprint(f.tenant())).isEqualTo(before);
        assertThatThrownBy(()->escaped.get().userId()).isInstanceOf(SecurityException.class);
        Outcome actual=sessions.withActor(f.staff().token(),actor->compose(f,actor,sku,key));
        assertThat(actual).isNotNull();
        assertThat(footprint(f.tenant())).isEqualTo(List.of(1,1,1,1,2,1,1,1));
        assertThat(jdbc.queryForObject("SELECT state FROM crm.cat_item WHERE tenant_id=? AND id=?",String.class,
                f.tenant(),actual.item())).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                BigDecimal.class,f.tenant(),f.warehouse(),actual.item())).isEqualByComparingTo("2.5000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_canonical_fact WHERE tenant_id=? AND source_id=? AND source_kind='STOCK_MOVEMENT'",
                Integer.class,f.tenant(),actual.movement())).isEqualTo(1);
    }
    @Test void sellerR0PgNativeOffboardRehireChangesMembershipFenceAndRequiresFreshGrants() throws Exception {
        pgOnly(); Fixture f=setup(); var initial=membership(f);
        assertThat(initial.state()).isEqualTo("ACTIVE");
        sessions.withActorAndAccounts(f.owner().token(),Set.of(f.staff().id()),actor->
                separation.offboard(actor,f.tenant(),f.staff().id(),initial.version()));
        var left=membership(f); assertThat(left.state()).isEqualTo("LEFT");
        assertThat(left.id()).isEqualTo(initial.id()); assertThat(left.version()).isGreaterThan(initial.version());
        var before=footprint(f.tenant());
        assertThatThrownBy(()->sessions.withActor(f.staff().token(),actor->compose(f,actor,"R0-NATIVE-DENIED","r0-"+UUID.randomUUID())))
                .isInstanceOf(SecurityException.class);
        assertThat(footprint(f.tenant())).isEqualTo(before);
        var invite=sessions.withActorAndAccounts(f.owner().token(),Set.of(f.staff().id()),actor->
                enrollment.rehire(actor,f.tenant(),f.staff().id(),left.version(),UUID.randomUUID()));
        var invited=membership(f); assertThat(invited.state()).isEqualTo("INVITED");
        assertThat(invited.version()).isGreaterThan(left.version());
        sessions.withActor(f.staff().token(),actor->enrollment.acceptVersioned(actor,f.tenant(),
                invite.invitationId(),invite.generation(),invite.rowVersion()));
        var rehired=membership(f); assertThat(rehired.state()).isEqualTo("ACTIVE");
        assertThat(rehired.id()).isEqualTo(initial.id());
        assertThat(rehired.version()).isGreaterThan(invited.version());
        // Activation does not restore previous permissions or warehouse scope.
        assertThatThrownBy(()->sessions.withActor(f.staff().token(),actor->compose(f,actor,"R0-NATIVE-DENIED","r0-"+UUID.randomUUID())))
                .isInstanceOf(SecurityException.class);
        assertThat(footprint(f.tenant())).isEqualTo(before);
        sessions.withActorAndAccounts(f.owner().token(),Set.of(f.staff().id()),actor->{
            roles.assign(actor,f.tenant(),f.staff().id(),f.role());
            scopes.assign(actor,f.tenant(),f.warehouse(),f.staff().id());
            return null;
        });
        Outcome actual=sessions.withActor(f.staff().token(),actor->compose(f,actor,"R0-NATIVE-REHIRED","r0-"+UUID.randomUUID()));
        assertThat(actual).isNotNull();
        assertThat(footprint(f.tenant())).isEqualTo(List.of(1,1,1,1,2,1,1,1));
        // Characterization of the existing IAM incarnation signal only.
        // The future persisted preview fence still needs actual implementation and tests.
    }
}
