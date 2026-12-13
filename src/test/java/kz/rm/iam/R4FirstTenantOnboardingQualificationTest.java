package kz.rm.iam;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@TestPropertySource(properties={
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
class R4FirstTenantOnboardingQualificationTest {
    @Autowired SelfServiceTenantOnboardingService onboarding;
    @Autowired TenantMemberEnrollmentService enrollment;
    @Autowired GlobalAccountStatusService accountStatus;
    @Autowired GlobalAccountDeletionService deletion;
    @Autowired EmailIdentityService emails;
    @Autowired EmailIdentityCrypto crypto;
    @Autowired UserAccountRepository users;
    @Autowired MyAccessService access;
    @Autowired TenantAuthorization permission;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;

    private UUID account() {
        return users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "r4-oidc-"+UUID.randomUUID(), "R4 signed principal")).getId();
    }
    private VerifiedActor actor(UUID id) {
        return new VerifiedActor(id,Instant.now().plusSeconds(600));
    }
    private void verifyEmail(UUID id) {
        String address="r4-"+UUID.randomUUID()+"@example.kz";
        emails.requestInitialVerification(actor(id),address);
        var proof=jdbc.query("""
                SELECT c.id,c.token_envelope
                FROM public.iam_email_verification_challenge c
                JOIN public.iam_email_identity e ON e.id=c.email_identity_id
                WHERE e.user_id=? AND c.purpose='REGISTRATION'
                ORDER BY c.created_at DESC
                """,rs->{
                    if(!rs.next())throw new IllegalStateException("Missing email challenge");
                    return new Object[]{rs.getObject(1,UUID.class),rs.getBytes(2)};
                },id);
        assertThat(emails.verifyRegistration((UUID)proof[0],
                crypto.decrypt((byte[])proof[1]))).isTrue();
    }
    private int tenantRows(UUID tenant) {
        return jdbc.queryForObject("SELECT count(*) FROM public.iam_workspace WHERE id=?",
                Integer.class,tenant);
    }
    private int events(UUID tenant) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=?
                """,Integer.class,tenant);
    }

    @Test void unsafeOrganizationNamesCannotCreateTenantOrAuditEvidence() {
        UUID user=account(),tenant=UUID.randomUUID();
        verifyEmail(user);
        for(String invalid:java.util.List.of("Legal\u202EName","Legal\nName")){
            assertThatThrownBy(()->onboarding.createFirstTenant(actor(user),tenant,invalid,"Safe","KZ"))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(()->onboarding.createFirstTenant(actor(user),tenant,"Safe",invalid,"KZ"))
                .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(tenantRows(tenant)).isZero();
        assertThat(events(tenant)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_org_membership WHERE user_id=?",Integer.class,user)).isZero();
        assertThat(onboarding.createFirstTenant(actor(user),tenant,"Valid LLP","Valid","KZ").tenantId()).isEqualTo(tenant);
    }

    @Test void verifiedEmailFirstTenantIsAtomicAndExactRetryIsIdempotent() {
        UUID user=account(), tenant=UUID.randomUUID();
        verifyEmail(user);
        var original=onboarding.createFirstTenant(actor(user),tenant,
                "Example LLP","Example","KZ");
        var replay=onboarding.createFirstTenant(actor(user),tenant,
                "Example LLP","Example","KZ");
        assertThat(replay).isEqualTo(original);
        assertThat(tenantRows(tenant)).isEqualTo(1);
        assertThat(events(tenant)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT enforced FROM public.iam_tenant_rbac_config WHERE tenant_id=?
                """,Boolean.class,tenant)).isTrue();
        assertThat(onboarding.selectTenant(actor(user),tenant).tenantId()).isEqualTo(tenant);
        assertThat(access.myTenants(actor(user))).extracting(MyAccessService.Tenant::tenantId)
                .containsExactly(tenant);
        permission.require(user,tenant,DomainPermission.TENANT_RBAC_MANAGE);
        assertThatThrownBy(()->permission.require(user,tenant,DomainPermission.CRM_READ))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->onboarding.createFirstTenant(actor(user),tenant,
                "Different LLP","Example","KZ")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->onboarding.createFirstTenant(actor(user),UUID.randomUUID(),
                "Another LLP","Another","KZ")).isInstanceOf(SecurityException.class);
        assertThat(events(tenant)).isEqualTo(1);
    }

    @Test void unverifiedEmailSuspensionAndForeignTenantRejectWithoutWrites() {
        UUID a=account(), b=account(), aTenant=UUID.randomUUID();
        UUID rejected=UUID.randomUUID();
        assertThatThrownBy(()->onboarding.createFirstTenant(actor(a),rejected,
                "Denied LLP","Denied","KZ")).isInstanceOf(SecurityException.class);
        assertThat(tenantRows(rejected)).isZero();
        verifyEmail(a);
        onboarding.createFirstTenant(actor(a),aTenant,"Tenant A LLP","Tenant A","KZ");
        verifyEmail(b);
        assertThatThrownBy(()->onboarding.selectTenant(actor(b),aTenant))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->onboarding.createFirstTenant(actor(b),aTenant,
                "Tenant A LLP","Tenant A","KZ")).isInstanceOf(SecurityException.class);
        jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",b);
        assertThatThrownBy(()->onboarding.createFirstTenant(actor(b),rejected,
                "Denied LLP","Denied","KZ")).isInstanceOf(SecurityException.class);
        jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",a);
        assertThatThrownBy(()->onboarding.selectTenant(actor(a),aTenant))
                .isInstanceOf(SecurityException.class);
        assertThat(tenantRows(aTenant)).isEqualTo(1);
        assertThat(tenantRows(rejected)).isZero();
        assertThat(events(aTenant)).isEqualTo(1);
    }

    @Test void inactivePriorMembershipCannotBeBypassedAsASecondFirstTenant() {
        UUID user=account(),original=UUID.randomUUID(),attempt=UUID.randomUUID();
        verifyEmail(user);
        onboarding.createFirstTenant(actor(user),original,"Old LLP","Old","KZ");
        UUID organization=jdbc.queryForObject("""
                SELECT organization_id FROM public.iam_workspace WHERE id=?
                """,UUID.class,original);
        jdbc.update("""
                UPDATE public.iam_org_membership
                SET status='SUSPENDED' WHERE organization_id=? AND user_id=?
                """,organization,user);
        assertThat(access.myTenants(actor(user))).isEmpty();
        assertThatThrownBy(()->onboarding.createFirstTenant(actor(user),attempt,
                "New LLP","New","KZ")).isInstanceOf(SecurityException.class);
        assertThat(tenantRows(attempt)).isZero();
        assertThat(events(attempt)).isZero();
        assertThat(tenantRows(original)).isEqualTo(1);
    }

    @Test void concurrentFirstTenantRequestsProduceOneOwnerAndNoOrphanRows() throws Exception {
        UUID user=account();
        verifyEmail(user);
        UUID first=UUID.randomUUID(), second=UUID.randomUUID();
        String legal="R4-concurrent-"+UUID.randomUUID();
        CountDownLatch start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{
                start.await(10,TimeUnit.SECONDS);
                return onboarding.createFirstTenant(actor(user),first,legal,"R4","KZ");
            });
            var b=pool.submit(()->{
                start.await(10,TimeUnit.SECONDS);
                return onboarding.createFirstTenant(actor(user),second,legal,"R4","KZ");
            });
            start.countDown();
            int success=0, denied=0;
            for(var future:java.util.List.of(a,b)) {
                try {future.get(20,TimeUnit.SECONDS);success++;}
                catch(java.util.concurrent.ExecutionException error) {
                    assertThat(error.getCause()).isInstanceOf(SecurityException.class);
                    denied++;
                }
            }
            assertThat(success).isEqualTo(1);
            assertThat(denied).isEqualTo(1);
        }
        assertThat(tenantRows(first)+tenantRows(second)).isEqualTo(1);
        assertThat(events(first)+events(second)).isEqualTo(1);
        UUID winner=tenantRows(first)==1?first:second;
        UUID loser=winner.equals(first)?second:first;
        UUID organization=jdbc.queryForObject(
                "SELECT organization_id FROM public.iam_workspace WHERE id=?",UUID.class,winner);
        assertProvisioned(user,winner,organization,legal);
        // Independent losing-key oracle: no orphan config, grant, event or capture.
        assertThat(footprint(user,loser,legal))
                .isEqualTo(new Footprint(1,0,1,0,0,0));
        assertThat(count("SELECT count(*) FROM public.iam_tenant_user_role WHERE user_id=? OR tenant_id=?",user,loser))
                .isZero();
        assertThat(access.myTenants(actor(user))).extracting(MyAccessService.Tenant::tenantId)
                .containsExactly(winner);
    }

    // Independent, fixture-scoped SQL oracle: no service query or global row count.
    private record Footprint(int organizations, int workspaces, int memberships,
                             int configs, int events, int nativeCapture) {}

    private int count(String sql,Object... args) {
        return jdbc.queryForObject(sql,Integer.class,args);
    }

    private boolean postgres() {
        return Boolean.TRUE.equals(jdbc.execute(
                (org.springframework.jdbc.core.ConnectionCallback<Boolean>) connection ->
                        "PostgreSQL".equals(connection.getMetaData().getDatabaseProductName())));
    }

    private Footprint footprint(UUID user,UUID tenant,String legalName) {
        return new Footprint(
                count("SELECT count(*) FROM public.org_organization WHERE legal_name=?",legalName),
                tenantRows(tenant),
                count("SELECT count(*) FROM public.iam_org_membership WHERE user_id=?",user),
                count("SELECT count(*) FROM public.iam_tenant_rbac_config WHERE tenant_id=?",tenant),
                events(tenant),
                postgres() ? count("SELECT count(*) FROM crm.int_native_booked_capture WHERE tenant_id=?",tenant) : 0);
    }

    private void assertProvisioned(UUID user,UUID tenant,UUID org,String legalName) {
        assertThat(footprint(user,tenant,legalName))
                .isEqualTo(new Footprint(1,1,1,1,1,postgres()?1:0));
        assertThat(count("""
                SELECT count(*) FROM public.org_organization o
                JOIN public.iam_workspace w ON w.organization_id=o.id
                JOIN public.iam_org_membership m ON m.organization_id=o.id
                JOIN public.iam_tenant_rbac_config c ON c.tenant_id=w.id
                JOIN public.iam_tenant_rbac_event e ON e.tenant_id=w.id
                WHERE o.id=? AND o.legal_name=? AND o.status='ACTIVE'
                  AND w.id=? AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
                  AND m.user_id=? AND m.role='OWNER' AND m.status='ACTIVE'
                  AND c.enforced=TRUE AND e.action_code='TENANT_PROVISIONED'
                  AND e.actor_user_id=? AND e.target_user_id=?
                """,org,legalName,tenant,user,user,user)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM public.iam_tenant_user_role WHERE tenant_id=?",tenant))
                .isZero();
        if(postgres()) {
            assertThat(count("""
                    SELECT count(*) FROM crm.int_native_booked_capture
                    WHERE tenant_id=? AND started_at IS NULL AND activated_by IS NULL AND policy_version=1
                    """,tenant)).isEqualTo(1);
        }
    }

    @Test void independentFootprintRejectsForeignAndUnverifiedRequestsAndPreservesReplay() {
        UUID a=account(), b=account(), tenant=UUID.randomUUID(), rejected=UUID.randomUUID();
        String legal="R4-footprint-"+UUID.randomUUID(), denied="R4-denied-"+UUID.randomUUID();
        Footprint empty=new Footprint(0,0,0,0,0,0);
        assertThatThrownBy(()->onboarding.createFirstTenant(actor(a),rejected,denied,denied,"KZ"))
                .isInstanceOf(SecurityException.class);
        assertThat(footprint(a,rejected,denied)).isEqualTo(empty);
        verifyEmail(a);
        verifyEmail(b);
        var result=onboarding.createFirstTenant(actor(a),tenant,legal,legal,"KZ");
        assertProvisioned(a,tenant,result.organizationId(),legal);
        assertThat(onboarding.createFirstTenant(actor(a),tenant,legal,legal,"KZ")).isEqualTo(result);
        assertThatThrownBy(()->onboarding.createFirstTenant(actor(b),tenant,legal,legal,"KZ"))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->onboarding.selectTenant(actor(b),tenant)).isInstanceOf(SecurityException.class);
        assertThat(footprint(b,rejected,denied)).isEqualTo(empty);
        jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",b);
        assertThatThrownBy(()->onboarding.createFirstTenant(actor(b),rejected,denied,denied,"KZ"))
                .isInstanceOf(SecurityException.class);
        assertThat(footprint(b,rejected,denied)).isEqualTo(empty);
        assertProvisioned(a,tenant,result.organizationId(),legal);
    }

    @Test void ambientTransactionRollbackRemovesAllProvisioningRowsAndAllowsExactRetry() {
        UUID user=account(), tenant=UUID.randomUUID();
        String legal="R4-rollback-"+UUID.randomUUID();
        verifyEmail(user);
        Footprint empty=new Footprint(0,0,0,0,0,0);
        assertThat(footprint(user,tenant,legal)).isEqualTo(empty);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            var created=onboarding.createFirstTenant(actor(user),tenant,legal,legal,"KZ");
            assertProvisioned(user,tenant,created.organizationId(),legal);
            status.setRollbackOnly();
        });
        assertThat(footprint(user,tenant,legal)).isEqualTo(empty);
        var retried=onboarding.createFirstTenant(actor(user),tenant,legal,legal,"KZ");
        assertProvisioned(user,tenant,retried.organizationId(),legal);
        assertThat(onboarding.createFirstTenant(actor(user),tenant,legal,legal,"KZ")).isEqualTo(retried);
        assertProvisioned(user,tenant,retried.organizationId(),legal);
    }

    @Test void twoVerifiedPrincipalsCompetingForSameTenantKeyLeaveOnlyOneOrganization() throws Exception {
        UUID a=account(), b=account(), tenant=UUID.randomUUID();
        String legal="R4-key-race-"+UUID.randomUUID();
        verifyEmail(a);
        verifyEmail(b);
        CountDownLatch start=new CountDownLatch(1);
        SelfServiceTenantOnboardingService.OnboardedTenant winner=null;
        int denied=0;
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->{
                if(!start.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Start timeout");
                return onboarding.createFirstTenant(actor(a),tenant,legal,legal,"KZ");
            });
            var second=pool.submit(()->{
                if(!start.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Start timeout");
                return onboarding.createFirstTenant(actor(b),tenant,legal,legal,"KZ");
            });
            start.countDown();
            for(var future:java.util.List.of(first,second)) {
                try {
                    var result=future.get(20,TimeUnit.SECONDS);
                    assertThat(winner).isNull();
                    winner=result;
                } catch(java.util.concurrent.ExecutionException error) {
                    assertThat(error.getCause()).isInstanceOfAny(SecurityException.class,
                            org.springframework.dao.DataIntegrityViolationException.class);
                    denied++;
                }
            }
        }
        assertThat(denied).isEqualTo(1);
        assertThat(winner).isNotNull();
        UUID loser=winner.ownerUserId().equals(a)?b:a;
        assertProvisioned(winner.ownerUserId(),tenant,winner.organizationId(),legal);
        assertThat(count("SELECT count(*) FROM public.iam_org_membership WHERE user_id=?",loser)).isZero();
        assertThat(count("SELECT count(*) FROM public.org_organization WHERE legal_name=?",legal)).isEqualTo(1);
    }

    @Test void signedOnboardingDenialsAndReplayPreserveIndependentFootprint() throws Exception {
        UUID owner=account(), outsider=account(), tenant=UUID.randomUUID(), rejected=UUID.randomUUID();
        String legal="R4-signed-"+UUID.randomUUID(), denied="R4-signed-denied-"+UUID.randomUUID();
        Footprint empty=new Footprint(0,0,0,0,0,0);
        try(var issuer=new JourneySignedActorFixture()) {
            var ownerActor=issuer.resolve(jdbc,users,owner);
            assertThatThrownBy(()->onboarding.createFirstTenant(ownerActor,rejected,denied,denied,"KZ"))
                    .isInstanceOf(SecurityException.class);
            assertThat(footprint(owner,rejected,denied)).isEqualTo(empty);
            for(var invalid:JourneySignedActorFixture.InvalidToken.values()) {
                assertThatThrownBy(()->issuer.resolveInvalid(jdbc,users,owner,invalid))
                        .isInstanceOf(SecurityException.class);
                assertThat(footprint(owner,rejected,denied)).isEqualTo(empty);
            }
            VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,ownerActor,
                    "r4-signed-"+UUID.randomUUID()+"@example.kz");
            var outsiderActor=issuer.resolve(jdbc,users,outsider);
            VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,outsiderActor,
                    "r4-signed-"+UUID.randomUUID()+"@example.kz");
            var created=onboarding.createFirstTenant(ownerActor,tenant,legal,legal,"KZ");
            assertProvisioned(owner,tenant,created.organizationId(),legal);
            assertThat(onboarding.createFirstTenant(issuer.resolve(jdbc,users,owner),tenant,legal,legal,"KZ"))
                    .isEqualTo(created);
            assertThatThrownBy(()->onboarding.createFirstTenant(outsiderActor,tenant,legal,legal,"KZ"))
                    .isInstanceOf(SecurityException.class);
            assertThatThrownBy(()->onboarding.selectTenant(outsiderActor,tenant)).isInstanceOf(SecurityException.class);
            assertThat(footprint(outsider,rejected,denied)).isEqualTo(empty);
            jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",outsider);
            assertThatThrownBy(()->issuer.resolve(jdbc,users,outsider)).isInstanceOf(SecurityException.class);
            assertThatThrownBy(()->onboarding.createFirstTenant(outsiderActor,rejected,denied,denied,"KZ"))
                    .isInstanceOf(SecurityException.class);
            assertThat(footprint(outsider,rejected,denied)).isEqualTo(empty);
            assertProvisioned(owner,tenant,created.organizationId(),legal);
        }
    }

    @Test void postgresProvisioningConstraintsAndCaptureTriggerAreInstalledAndValidated() {
        org.junit.jupiter.api.Assumptions.assumeTrue(postgres(),"POSTGRESQL_REQUIRED");
        // Verify the actual catalog, not only source DDL or a successful query.
        assertThat(count("""
                SELECT count(*) FROM pg_constraint c
                JOIN pg_class t ON t.oid=c.conrelid
                JOIN pg_namespace n ON n.oid=t.relnamespace
                WHERE n.nspname='public' AND c.convalidated
                  AND ((t.relname='iam_workspace' AND c.conname IN
                       ('fk_workspace_org','fk_workspace_person','ck_workspace_owner','ck_workspace_status'))
                    OR (t.relname='iam_org_membership' AND c.conname IN
                       ('uk_iam_org_member','fk_membership_org','fk_membership_user','ck_member_role','ck_member_status'))
                    OR (t.relname='iam_tenant_rbac_config' AND c.conname='fk_rbac_config_tenant')
                    OR (t.relname='iam_tenant_rbac_event' AND c.conname IN
                       ('fk_rbac_event_tenant','fk_rbac_event_actor')))
                """)).isEqualTo(12);
        assertThat(count("""
                SELECT count(*) FROM pg_constraint c
                WHERE c.conrelid='public.iam_workspace'::regclass
                  AND c.contype='u' AND c.convalidated
                  AND pg_get_constraintdef(c.oid)='UNIQUE (organization_id)'
                """)).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM pg_constraint c
                WHERE c.conrelid='crm.int_native_booked_capture'::regclass
                  AND c.contype='p' AND c.convalidated
                  AND pg_get_constraintdef(c.oid)='PRIMARY KEY (tenant_id)'
                """)).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM pg_constraint c
                WHERE c.conrelid='crm.int_native_booked_capture'::regclass
                  AND c.contype='f' AND c.convalidated
                  AND c.confrelid='public.iam_workspace'::regclass
                """)).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM pg_trigger t
                WHERE NOT t.tgisinternal AND t.tgenabled IN ('O','A')
                  AND ((t.tgrelid='public.iam_workspace'::regclass
                       AND t.tgname='trg_int_native_capture_init')
                    OR (t.tgrelid='public.iam_tenant_rbac_event'::regclass
                       AND t.tgname='trg_iam_rbac_event_immutable'))
                """)).isEqualTo(2);
    }

    @Test void exactFirstTenantReplaySurvivesLaterInvitationAndAcceptedMembership() throws Exception {
        UUID owner=account(),other=account(),tenant=UUID.randomUUID(),otherTenant=UUID.randomUUID();
        String legal="Replay-"+UUID.randomUUID(),otherLegal="Other-"+UUID.randomUUID();
        try(var issuer=new JourneySignedActorFixture()) {
            var a=issuer.resolve(jdbc,users,owner);
            var b=issuer.resolve(jdbc,users,other);
            VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,a,"replay-"+UUID.randomUUID()+"@example.kz");
            VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,b,"replay-"+UUID.randomUUID()+"@example.kz");
            var initial=onboarding.createFirstTenant(a,tenant,legal,legal,"KZ");
            onboarding.createFirstTenant(b,otherTenant,otherLegal,otherLegal,"KZ");
            enrollment.invite(b,otherTenant,owner);
            assertThat(onboarding.createFirstTenant(a,tenant,legal,legal,"KZ")).isEqualTo(initial);
            enrollment.accept(a,otherTenant);
            assertThat(onboarding.createFirstTenant(issuer.resolve(jdbc,users,owner),tenant,legal,legal,"KZ"))
                    .isEqualTo(initial);
            assertThat(footprint(owner,tenant,legal)).isEqualTo(new Footprint(1,1,2,1,1,postgres()?1:0));
            UUID denied=UUID.randomUUID();
            String rejected="Denied-"+UUID.randomUUID();
            assertThatThrownBy(()->onboarding.createFirstTenant(a,denied,rejected,rejected,"KZ"))
                    .isInstanceOf(SecurityException.class);
            assertThat(footprint(owner,denied,rejected)).isEqualTo(new Footprint(0,0,2,0,0,0));
            assertThatThrownBy(()->onboarding.createFirstTenant(a,tenant,legal+"changed",legal,"KZ"))
                    .isInstanceOf(SecurityException.class);
            assertThat(events(tenant)).isEqualTo(1);
            assertThat(count("SELECT count(*) FROM public.iam_tenant_user_role WHERE user_id=?",owner)).isZero();
        }
    }

    @Test void postgresInvitationVersusFirstTenantBothCommitOrders() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(postgres(),"POSTGRESQL_REQUIRED");
        try(var issuer=new JourneySignedActorFixture()) {
            for(boolean inviteFirst:java.util.List.of(true,false)){
                UUID owner=account(),staff=account(),existing=UUID.randomUUID(),candidate=UUID.randomUUID();
                String legal="Candidate-"+UUID.randomUUID(), existingLegal="Existing-"+UUID.randomUUID();
                var a=issuer.resolve(jdbc,users,owner);
                var b=issuer.resolve(jdbc,users,staff);
                VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,a,"owner-"+UUID.randomUUID()+"@example.kz");
                VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,b,"staff-"+UUID.randomUUID()+"@example.kz");
                onboarding.createFirstTenant(a,existing,existingLegal,existingLegal,"KZ");
                Runnable invite=()->assertThat(enrollment.invite(a,existing,staff).status()).isEqualTo("INVITED");
                Runnable provision=()->onboarding.createFirstTenant(b,candidate,legal,legal,"KZ");
                assertPgCommitOrder(inviteFirst?invite:provision,inviteFirst?provision:invite,
                        inviteFirst?SecurityException.class:null,inviteFirst?"First tenant already exists":null);
                assertThat(footprint(staff,candidate,legal)).isEqualTo(inviteFirst?
                        new Footprint(0,0,1,0,0,0):new Footprint(1,1,2,1,1,1));
                assertThat(count("""
                        SELECT count(*) FROM public.iam_org_membership m
                        JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                        WHERE w.id=? AND m.user_id=? AND m.role='MEMBER' AND m.status='INVITED'
                        """,existing,staff)).isEqualTo(1);
                assertThat(count("""
                        SELECT count(*) FROM public.iam_tenant_rbac_event
                        WHERE tenant_id=? AND target_user_id=? AND action_code='MEMBER_INVITED'
                        """,existing,staff)).isEqualTo(1);
                if(!inviteFirst)assertThat(onboarding.createFirstTenant(b,candidate,legal,legal,"KZ").tenantId())
                        .isEqualTo(candidate);
                assertThat(count("SELECT count(*) FROM public.iam_tenant_user_role WHERE user_id=?",staff)).isZero();
            }
        }
    }

    @Test void postgresInvitationVersusGlobalSuspendAndDeleteBothCommitOrders() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(postgres(),"POSTGRESQL_REQUIRED");
        try(var issuer=new JourneySignedActorFixture()) {
            for(boolean delete:java.util.List.of(false,true)){
                for(boolean revokeFirst:java.util.List.of(false,true)){
                    UUID admin=account(),owner=account(),staff=account(),tenant=UUID.randomUUID();
                    jdbc.update("""
                            INSERT INTO public.iam_global_role_assignment(id,user_id,role,granted_at)
                            VALUES (?,?,'PLATFORM_ADMIN',?)
                            """,UUID.randomUUID(),admin,Timestamp.from(Instant.now()));
                    var adminActor=issuer.resolve(jdbc,users,admin);
                    var ownerActor=issuer.resolve(jdbc,users,owner);
                    var staffActor=issuer.resolve(jdbc,users,staff);
                    String legal="Invite revoke-"+UUID.randomUUID(),key=UUID.randomUUID().toString();
                    VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,ownerActor,"owner-"+UUID.randomUUID()+"@example.kz");
                    onboarding.createFirstTenant(ownerActor,tenant,legal,legal,"KZ");
                    Runnable invite=()->assertThat(enrollment.invite(ownerActor,tenant,staff).status()).isEqualTo("INVITED");
                    Runnable revoke=()->{
                        if(delete)deletion.deleteAccount(adminActor,staff,key);
                        else accountStatus.suspendAccount(adminActor,staff);
                    };
                    assertPgCommitOrder(revokeFirst?revoke:invite,revokeFirst?invite:revoke,
                            revokeFirst?SecurityException.class:null,revokeFirst?"Employee account must be active":null);
                    assertThat(jdbc.queryForObject("SELECT status FROM public.iam_user_account WHERE id=?",String.class,staff))
                            .isEqualTo(delete?"DELETED":"SUSPENDED");
                    int invited=revokeFirst?0:1;
                    assertThat(count("""
                            SELECT count(*) FROM public.iam_org_membership m
                            JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                            WHERE w.id=? AND m.user_id=? AND m.status='INVITED'
                            """,tenant,staff)).isEqualTo(invited);
                    assertThat(count("""
                            SELECT count(*) FROM public.iam_tenant_rbac_event
                            WHERE tenant_id=? AND target_user_id=? AND action_code='MEMBER_INVITED'
                            """,tenant,staff)).isEqualTo(invited);
                    assertThatThrownBy(()->enrollment.accept(staffActor,tenant)).isInstanceOf(SecurityException.class);
                    assertThatThrownBy(invite::run).isInstanceOf(SecurityException.class);
                    assertThat(count("SELECT count(*) FROM public.iam_tenant_user_role WHERE user_id=?",staff)).isZero();
                    if(delete){
                        assertThat(count("""
                                SELECT count(*) FROM public.iam_account_deletion_event
                                WHERE actor_user_id=? AND target_user_id=? AND request_key=?
                                """,admin,staff,key)).isEqualTo(1);
                        assertThat(count("""
                                SELECT count(*) FROM public.iam_deletion_oidc_revocation_outbox
                                WHERE target_user_id=? AND state='PENDING'
                                """,staff)).isEqualTo(1);
                    }else{
                        assertThat(count("""
                                SELECT count(*) FROM public.iam_account_status_event
                                WHERE actor_user_id=? AND target_user_id=? AND to_status='SUSPENDED'
                                """,admin,staff)).isEqualTo(1);
                    }
                    assertThat(footprint(owner,tenant,legal)).isEqualTo(new Footprint(1,1,1,1,1+invited,1));
                }
            }
        }
    }

    @Test void postgresWorkspaceKeyCollisionRollsBackOrganizationInsertAndAllowsRetry() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(postgres(),"POSTGRESQL_REQUIRED");
        UUID a=account(),b=account(),tenant=UUID.randomUUID();
        String legalA="Winner-"+UUID.randomUUID(),legalB="Loser-"+UUID.randomUUID();
        try(var issuer=new JourneySignedActorFixture()){
            var first=issuer.resolve(jdbc,users,a);
            var second=issuer.resolve(jdbc,users,b);
            VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,first,"winner-"+UUID.randomUUID()+"@example.kz");
            VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,second,"loser-"+UUID.randomUUID()+"@example.kz");
            // First inserts an uncommitted workspace. Second cannot see it in
            // its initial SELECT, inserts its own org, then waits on the PK.
            assertPgCommitOrder(()->onboarding.createFirstTenant(first,tenant,legalA,legalA,"KZ"),
                    ()->onboarding.createFirstTenant(second,tenant,legalB,legalB,"KZ"),
                    org.springframework.dao.DataIntegrityViolationException.class,null);
            assertThat(count("SELECT count(*) FROM public.org_organization WHERE legal_name=?",legalB)).isZero();
            assertThat(count("SELECT count(*) FROM public.iam_org_membership WHERE user_id=?",b)).isZero();
            assertProvisioned(a,tenant,jdbc.queryForObject(
                    "SELECT organization_id FROM public.iam_workspace WHERE id=?",UUID.class,tenant),legalA);
            UUID retry=UUID.randomUUID();
            var created=onboarding.createFirstTenant(second,retry,legalB,legalB,"KZ");
            assertProvisioned(b,retry,created.organizationId(),legalB);
        }
    }

    @Test void activeEmployeeCanOpenOwnAdditionalEnterpriseWithoutInheritingGrants() {
        UUID employer=account(),employee=account(),foreign=account();
        verifyEmail(employer);verifyEmail(employee);verifyEmail(foreign);
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),denied=UUID.randomUUID();
        onboarding.createFirstTenant(actor(employer),a,"Employer LLP","Employer","KZ");
        enrollment.invite(actor(employer),a,employee);
        assertThatThrownBy(()->onboarding.createAdditionalTenant(actor(employee),denied,"New LLP","New","KZ"))
            .isInstanceOf(SecurityException.class);
        assertThat(tenantRows(denied)).isZero();
        enrollment.accept(actor(employee),a);
        assertThatThrownBy(()->onboarding.createFirstTenant(actor(employee),denied,"New LLP","New","KZ"))
            .isInstanceOf(SecurityException.class);
        var created=onboarding.createAdditionalTenant(actor(employee),b,"New LLP","New","KZ");
        assertThat(onboarding.createAdditionalTenant(actor(employee),b,"New LLP","New","KZ")).isEqualTo(created);
        assertThat(tenantRows(b)).isEqualTo(1);
        assertThat(events(b)).isEqualTo(1);
        assertThat(access.myTenants(actor(employee))).extracting(MyAccessService.Tenant::tenantId)
            .containsExactlyInAnyOrder(a,b);
        assertThat(access.myEffectiveAccess(actor(employee),a).membershipRole()).isEqualTo("MEMBER");
        assertThat(access.myEffectiveAccess(actor(employee),a).permissions()).isEmpty();
        assertThat(access.myEffectiveAccess(actor(employee),b).permissions())
            .containsExactly(DomainPermission.TENANT_RBAC_MANAGE);
        assertThatThrownBy(()->onboarding.createAdditionalTenant(actor(foreign),b,"New LLP","New","KZ"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->onboarding.createAdditionalTenant(actor(employee),b,"Different LLP","New","KZ"))
            .isInstanceOf(SecurityException.class);
        assertThat(tenantRows(denied)).isZero();
        assertThat(events(b)).isEqualTo(1);
    }

    @Test void additionalEnterpriseRequiresVerifiedEmailAndActiveMembershipAndRollsBack() {
        UUID owner=account(),staff=account(),fresh=account();
        verifyEmail(owner);verifyEmail(fresh);
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        onboarding.createFirstTenant(actor(owner),a,"Original LLP","Original","KZ");
        enrollment.invite(actor(owner),a,staff);
        enrollment.accept(actor(staff),a);
        assertThatThrownBy(()->onboarding.createAdditionalTenant(actor(staff),b,"Extra LLP","Extra","KZ"))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->onboarding.createAdditionalTenant(actor(fresh),b,"Extra LLP","Extra","KZ"))
            .isInstanceOf(SecurityException.class);
        assertThat(tenantRows(b)).isZero();
        verifyEmail(staff);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status->{
            onboarding.createAdditionalTenant(actor(staff),b,"Extra LLP","Extra","KZ");
            status.setRollbackOnly();
        });
        assertThat(tenantRows(b)).isZero();assertThat(events(b)).isZero();
        onboarding.createAdditionalTenant(actor(staff),b,"Extra LLP","Extra","KZ");
        assertThat(tenantRows(b)).isEqualTo(1);assertThat(events(b)).isEqualTo(1);
    }

    private void assertPgCommitOrder(Runnable first,Runnable second,
                                      Class<? extends RuntimeException> denial,String message) throws Exception {
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        var applied=new java.util.concurrent.CompletableFuture<Integer>();
        var started=new java.util.concurrent.CompletableFuture<Integer>();
        var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->tx.executeWithoutResult(status->{
                int pid=jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class);
                first.run();
                applied.complete(pid);
                try {
                    if(!release.await(30,TimeUnit.SECONDS))throw new AssertionError("release timeout");
                }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new AssertionError(ex);}
            }));
            try {
                int blocker=applied.get(10,TimeUnit.SECONDS);
                var b=pool.submit(()->{
                    try{
                        tx.executeWithoutResult(status->{
                            started.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                            second.run();
                        });
                        if(denial!=null)throw new AssertionError("Expected denial");
                    }catch(RuntimeException ex){
                        if(denial==null||!denial.isInstance(ex))throw ex;
                        if(message!=null)assertThat(ex).hasMessage(message);
                    }
                });
                int waiter=started.get(10,TimeUnit.SECONDS);
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
                boolean blocked=false;
                do{
                    blocked=Boolean.TRUE.equals(jdbc.queryForObject(
                            "SELECT ? = ANY(pg_blocking_pids(?))",Boolean.class,blocker,waiter));
                    if(blocked||b.isDone())break;
                    Thread.sleep(25);
                }while(System.nanoTime()<deadline);
                assertThat(blocked).as("first transaction actually blocks second").isTrue();
                release.countDown();
                a.get(20,TimeUnit.SECONDS);
                b.get(20,TimeUnit.SECONDS);
            }finally{release.countDown();}
        }
    }
}
