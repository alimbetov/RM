package kz.rm.iam;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
class IamUserOnboardingProcessQualificationTest {
    @Autowired PlatformTenantBootstrapService provisioning;
    @Autowired TenantMemberEnrollmentService enrollment;
    @Autowired VerifiedTenantRoleCommands roleCommands;
    @Autowired MyAccessService myAccess;
    @Autowired TenantAuthorization authorization;
    @Autowired GlobalAccountStatusService accounts;
    @Autowired TenantAccessStatusService access;
    @Autowired kz.rm.storefront.StorefrontManagementService storefront;
    @Autowired TenantOwnershipTransferService transfers;
    @Autowired WarehouseStaffScopeService warehouseScopes;
    @Autowired UserAccountRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;

    private UUID user(String name) {
        return users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),"onboarding-"+UUID.randomUUID(),name)).getId();
    }

    private VerifiedActor actor(UUID userId) {
        // Process test goes through the identity resolver, not a forged caller UUID.
        // Signature checking is simulated by JwtDecoder here; real issuer/JWKS is a separate gate.
        String subject=jdbc.queryForObject("""
                SELECT external_subject FROM public.iam_user_account WHERE id=?
                """,String.class,userId);
        org.springframework.security.oauth2.jwt.JwtDecoder verifiedDecoder=token ->
                org.springframework.security.oauth2.jwt.Jwt.withTokenValue(token)
                    .header("alg","RS256")
                    .subject(subject)
                    .issuedAt(Instant.now().minusSeconds(10))
                    .expiresAt(Instant.now().plusSeconds(300))
                    .build();
        return new OidcActorResolver(verifiedDecoder,users).resolve("synthetic-process-only");
    }

    private UUID admin() {
        UUID id=user("Platform administrator");
        jdbc.update("""
                INSERT INTO public.iam_global_role_assignment
                  (id,user_id,role,granted_at)
                VALUES (?,?,?,?)
                """,UUID.randomUUID(),id,"PLATFORM_ADMIN",Timestamp.from(Instant.now()));
        return id;
    }

    @Test void platformProvisioningAndRoleNamesUseSharedSafeTextRules() {
        UUID admin=admin(),owner=user("Owner"),tenant=UUID.randomUUID();
        for(String invalid:java.util.List.of("Unsafe\u202EName","Unsafe\nName")){
            assertThatThrownBy(()->provisioning.provision(actor(admin),tenant,owner,invalid,"Safe","KZ"))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(()->provisioning.provision(actor(admin),tenant,owner,"Safe",invalid,"KZ"))
                .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_workspace WHERE id=?",Integer.class,tenant)).isZero();
        provisioning.provision(actor(admin),tenant,owner,"Safe LLP","Safe","KZ");
        for(String invalid:java.util.List.of("Unsafe\u202EName","Unsafe\nName"))
            assertThatThrownBy(()->roleCommands.createRole(actor(owner),tenant,"SAFE_ROLE",invalid))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_role WHERE tenant_id=?",Integer.class,tenant)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=? AND action_code='ROLE_CREATED'",Integer.class,tenant)).isZero();
        assertThat(roleCommands.createRole(actor(owner),tenant,"SAFE_ROLE","Safe role").code()).isEqualTo("SAFE_ROLE");
    }

    @Test void completePlatformAdminToOwnerToEmployeeRoleAndReadmission() {
        UUID admin=admin(),owner=user("Owner"),staff=user("Staff");
        UUID tenant=UUID.randomUUID();
        var provisioned=provisioning.provision(actor(admin),tenant,owner,
                "CRM Operator LLP","CRM Operator","KZ");
        assertThat(provisioned.tenantId()).isEqualTo(tenant);
        assertThat(provisioning.provision(actor(admin),tenant,owner,
                "CRM Operator LLP","CRM Operator","KZ").organizationId())
                .isEqualTo(provisioned.organizationId());

        // Tenant RBAC is enabled at bootstrap: no accidental legacy read grants.
        assertThat(jdbc.queryForObject("""
                SELECT enforced FROM public.iam_tenant_rbac_config WHERE tenant_id=?
                """,Boolean.class,tenant)).isTrue();
        assertThatThrownBy(()->authorization.require(owner,tenant,DomainPermission.CRM_READ))
                .isInstanceOf(SecurityException.class);
        authorization.require(owner,tenant,DomainPermission.TENANT_RBAC_MANAGE);

        var role=roleCommands.createRole(actor(owner),tenant,"SALES_OPERATOR","Sales employee");
        roleCommands.grant(actor(owner),tenant,role.id(),DomainPermission.SALES_ORDER_READ);
        var invitation=enrollment.invite(actor(owner),tenant,staff);
        assertThat(invitation.status()).isEqualTo("INVITED");
        assertThat(enrollment.invite(actor(owner),tenant,staff).status()).isEqualTo("INVITED");
        assertThatThrownBy(()->roleCommands.assign(actor(owner),tenant,staff,role.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->authorization.require(staff,tenant,DomainPermission.SALES_ORDER_READ))
                .isInstanceOf(SecurityException.class);

        assertThat(enrollment.accept(actor(staff),tenant).status()).isEqualTo("ACTIVE");
        assertThatThrownBy(()->enrollment.invite(actor(owner),tenant,staff))
            .isInstanceOfSatisfying(IamLifecycleException.class,e->assertThat(e.code())
                .isEqualTo(IamLifecycleException.Code.IAM_INVITATION_STATUS));
        assertThat(enrollment.accept(actor(staff),tenant).status()).isEqualTo("ACTIVE");
        assertThatThrownBy(()->authorization.require(staff,tenant,DomainPermission.SALES_ORDER_READ))
                .isInstanceOf(SecurityException.class);
        roleCommands.assign(actor(owner),tenant,staff,role.id());
        authorization.require(staff,tenant,DomainPermission.SALES_ORDER_READ);
        assertThatThrownBy(()->authorization.require(staff,tenant,DomainPermission.CRM_PII_READ))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->enrollment.invite(actor(staff),tenant,owner))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->roleCommands.grant(actor(staff),tenant,role.id(),DomainPermission.CRM_PII_READ))
                .isInstanceOf(SecurityException.class);

        assertThat(enrollment.list(actor(owner),tenant))
                .extracting(TenantMemberEnrollmentService.Member::userId)
                .contains(owner,staff);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='TENANT_PROVISIONED'
                """,Integer.class,tenant)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='MEMBER_INVITED'
                """,Integer.class,tenant)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='MEMBER_JOINED'
                """,Integer.class,tenant)).isEqualTo(1);

        access.suspendMember(actor(owner),tenant,staff);
        assertThatThrownBy(()->authorization.require(staff,tenant,DomainPermission.SALES_ORDER_READ))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->enrollment.accept(actor(staff),tenant))
                .isInstanceOf(SecurityException.class);
    }

    @Test void tenantAndRoleManagementAreNotGlobalAdminBusinessPrivileges() {
        UUID admin=admin(),owner=user("Owner"),outsider=user("Outsider"),staff=user("Worker");
        UUID tenant=UUID.randomUUID(),otherTenant=UUID.randomUUID();
        provisioning.provision(actor(admin),tenant,owner,"One LLP","One","KZ");
        provisioning.provision(actor(admin),otherTenant,outsider,"Two LLP","Two","KZ");
        assertThatThrownBy(()->authorization.require(admin,tenant,DomainPermission.CRM_READ))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->enrollment.invite(actor(outsider),tenant,staff))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->enrollment.accept(actor(staff),otherTenant))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->enrollment.list(actor(outsider),tenant))
                .isInstanceOf(SecurityException.class);

        var role=roleCommands.createRole(actor(owner),tenant,"WAREHOUSE_STAFF","Warehouse");
        roleCommands.grant(actor(owner),tenant,role.id(),DomainPermission.INVENTORY_STOCK_READ);
        enrollment.invite(actor(owner),tenant,staff);
        enrollment.accept(actor(staff),tenant);
        roleCommands.assign(actor(owner),tenant,staff,role.id());
        authorization.require(staff,tenant,DomainPermission.INVENTORY_STOCK_READ);
        assertThatThrownBy(()->authorization.require(staff,otherTenant,
                DomainPermission.INVENTORY_STOCK_READ)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->roleCommands.grant(actor(outsider),tenant,role.id(),
                DomainPermission.INVENTORY_RECEIVE)).isInstanceOf(SecurityException.class);
    }

    @Test void platformProvisioningIsFailClosedAndRetryHasPayloadProtection() {
        UUID admin=admin(),owner=user("Owner"),outsider=user("Non admin");
        UUID tenant=UUID.randomUUID();
        assertThatThrownBy(()->provisioning.provision(actor(outsider),tenant,owner,
                "Agency LLP","Agency","KZ")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->provisioning.provision(actor(admin),tenant,owner,
                "Agency LLP","Agency","kz")).isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_workspace WHERE id=?
                """,Integer.class,tenant)).isZero();
        provisioning.provision(actor(admin),tenant,owner,"Agency LLP","Agency","KZ");
        assertThatThrownBy(()->provisioning.provision(actor(admin),tenant,owner,
                "Changed LLP","Agency","KZ")).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_workspace WHERE id=?
                """,Integer.class,tenant)).isEqualTo(1);
        accounts.suspendAccount(actor(admin),outsider);
        assertThatThrownBy(()->provisioning.provision(actor(admin),UUID.randomUUID(),outsider,
                "Another LLP","Another","KZ")).isInstanceOf(SecurityException.class);
    }

    @Test void concurrentInvitationAcceptanceCreatesOneJoinEvent() throws Exception {
        UUID admin=admin(),owner=user("Owner"),staff=user("Staff");
        UUID tenant=UUID.randomUUID();
        provisioning.provision(actor(admin),tenant,owner,"Concurrent LLP","Concurrent","KZ");
        enrollment.invite(actor(owner),tenant,staff);
        var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->{
                release.await(5,TimeUnit.SECONDS);
                return enrollment.accept(actor(staff),tenant).status();
            });
            var second=pool.submit(()->{
                release.await(5,TimeUnit.SECONDS);
                return enrollment.accept(actor(staff),tenant).status();
            });
            release.countDown();
            assertThat(first.get(20,TimeUnit.SECONDS)).isEqualTo("ACTIVE");
            assertThat(second.get(20,TimeUnit.SECONDS)).isEqualTo("ACTIVE");
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND action_code='MEMBER_JOINED'
                """,Integer.class,tenant)).isEqualTo(1);
    }

    @Test void verifiedStatusWithoutOidcLinkCannotBecomeOwnerOrEmployee() {
        UUID admin=admin(),owner=user("Trusted owner");
        UUID emailOnly=UUID.randomUUID();
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("""
                INSERT INTO public.iam_user_account
                  (id,display_name,status,created_at,updated_at,row_version)
                VALUES (?,?,'ACTIVE',?,?,0)
                """,emailOnly,"Email-only identity",now,now);

        assertThatThrownBy(()->provisioning.provision(actor(admin),UUID.randomUUID(),
                emailOnly,"Unlinked LLP","Unlinked","KZ"))
                .isInstanceOf(SecurityException.class);
        UUID tenant=UUID.randomUUID();
        provisioning.provision(actor(admin),tenant,owner,
                "Trusted LLP","Trusted","KZ");
        assertThatThrownBy(()->enrollment.invite(actor(owner),tenant,emailOnly))
                .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_org_membership m
                JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                WHERE w.id=? AND m.user_id=?
                """,Integer.class,tenant,emailOnly)).isZero();
    }


    @Test void oneLoginListsOnlyOwnTenantsAndDifferentFunctionalRoles() {
        UUID admin=admin(),ownerA=user("Owner A"),ownerB=user("Owner B"),employee=user("Employee");
        UUID tenantA=UUID.randomUUID(),tenantB=UUID.randomUUID();
        provisioning.provision(actor(admin),tenantA,ownerA,"Org A LLP","Org A","KZ");
        provisioning.provision(actor(admin),tenantB,ownerB,"Org B LLP","Org B","KZ");
        assertThat(myAccess.myGlobalRoles(actor(admin))).containsExactly("PLATFORM_ADMIN");
        assertThat(myAccess.myTenants(actor(admin))).isEmpty();
        assertThat(myAccess.myGlobalRoles(actor(ownerA))).isEmpty();
        assertThat(myAccess.myTenants(actor(ownerA)))
                .extracting(MyAccessService.Tenant::tenantId).containsExactly(tenantA);

        enrollment.invite(actor(ownerA),tenantA,employee);
        enrollment.invite(actor(ownerB),tenantB,employee);
        assertThat(myAccess.myTenants(actor(employee))).isEmpty();
        assertThatThrownBy(()->myAccess.myFunctionalRoles(actor(employee),tenantA))
                .isInstanceOf(SecurityException.class);
        enrollment.accept(actor(employee),tenantA);
        enrollment.accept(actor(employee),tenantB);
        assertThat(myAccess.myTenants(actor(employee)))
                .extracting(MyAccessService.Tenant::tenantId)
                .containsExactlyInAnyOrder(tenantA,tenantB);
        assertThat(myAccess.myFunctionalRoles(actor(employee),tenantA)).isEmpty();
        assertThat(myAccess.myFunctionalRoles(actor(employee),tenantB)).isEmpty();

        var salesRole=roleCommands.createRole(actor(ownerA),tenantA,
                "SALES_READER","Sales reading");
        roleCommands.grant(actor(ownerA),tenantA,salesRole.id(),DomainPermission.SALES_ORDER_READ);
        roleCommands.assign(actor(ownerA),tenantA,employee,salesRole.id());
        assertThat(myAccess.myFunctionalRoles(actor(employee),tenantA))
                .containsExactly("SALES_READER");
        assertThat(myAccess.myFunctionalRoles(actor(employee),tenantB)).isEmpty();
        authorization.require(employee,tenantA,DomainPermission.SALES_ORDER_READ);
        assertThatThrownBy(()->authorization.require(employee,tenantB,
                DomainPermission.SALES_ORDER_READ)).isInstanceOf(SecurityException.class);

        VerifiedActor previousSession=actor(employee);
        accounts.suspendAccount(actor(admin),employee);
        assertThatThrownBy(()->myAccess.myTenants(previousSession))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->myAccess.myGlobalRoles(previousSession))
                .isInstanceOf(SecurityException.class);
    }


    @Test void ownerRevokesAssignmentsAndDeactivatesRolesWithoutChangingGlobalIdentity() {
        UUID admin=admin(),owner=user("Owner"),employee=user("Employee");
        UUID tenant=UUID.randomUUID();
        provisioning.provision(actor(admin),tenant,owner,"Review LLP","Review","KZ");
        enrollment.invite(actor(owner),tenant,employee);
        enrollment.accept(actor(employee),tenant);
        var role=roleCommands.createRole(actor(owner),tenant,"CRM_OPERATOR","CRM operator");
        roleCommands.grant(actor(owner),tenant,role.id(),DomainPermission.CRM_READ);
        roleCommands.assign(actor(owner),tenant,employee,role.id());
        authorization.require(employee,tenant,DomainPermission.CRM_READ);

        roleCommands.unassign(actor(owner),tenant,employee,role.id());
        assertThatThrownBy(()->authorization.require(employee,tenant,DomainPermission.CRM_READ))
                .isInstanceOf(SecurityException.class);
        roleCommands.assign(actor(owner),tenant,employee,role.id());
        authorization.require(employee,tenant,DomainPermission.CRM_READ);

        roleCommands.activateRole(actor(owner),tenant,role.id(),false);
        assertThat(myAccess.myFunctionalRoles(actor(employee),tenant)).isEmpty();
        assertThatThrownBy(()->authorization.require(employee,tenant,DomainPermission.CRM_READ))
                .isInstanceOf(SecurityException.class);
        roleCommands.activateRole(actor(owner),tenant,role.id(),true);
        authorization.require(employee,tenant,DomainPermission.CRM_READ);

        roleCommands.revoke(actor(owner),tenant,role.id(),DomainPermission.CRM_READ);
        assertThatThrownBy(()->authorization.require(employee,tenant,DomainPermission.CRM_READ))
                .isInstanceOf(SecurityException.class);
        assertThat(myAccess.myTenants(actor(employee))).hasSize(1);
    }


    @Test void postgresInviteWaitsForEmployeeBeforeWorkspaceAndAcceptCanProceed() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.TRUE.equals(jdbc.execute(
                (org.springframework.jdbc.core.ConnectionCallback<Boolean>) connection ->
                        "PostgreSQL".equals(connection.getMetaData().getDatabaseProductName()))));
        UUID admin=admin(),owner=user("Owner"),staff=user("Staff"),tenant=UUID.randomUUID();
        provisioning.provision(actor(admin),tenant,owner,"Fence LLP","Fence","KZ");
        try(var issuer=new JourneySignedActorFixture();
            var pool=Executors.newFixedThreadPool(2)) {
            var ownerActor=issuer.resolve(jdbc,users,owner);
            var staffActor=issuer.resolve(jdbc,users,staff);
            var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
            var holder=new java.util.concurrent.CompletableFuture<Integer>();
            var waiter=new java.util.concurrent.CompletableFuture<Integer>();
            var release=new CountDownLatch(1);
            var first=pool.submit(()->tx.execute(status->{
                jdbc.queryForObject("SELECT id FROM public.iam_user_account WHERE id=? FOR UPDATE",UUID.class,staff);
                holder.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                try {
                    if(!release.await(20,TimeUnit.SECONDS))throw new AssertionError("release timeout");
                } catch(InterruptedException ex){Thread.currentThread().interrupt();throw new AssertionError(ex);}
                // Acceptance must be able to acquire the workspace while invite waits
                // for this account. No invitation exists yet, so denial is expected.
                assertThatThrownBy(()->enrollment.accept(staffActor,tenant))
                        .isInstanceOf(SecurityException.class).hasMessage("Employee invitation required");
                status.setRollbackOnly();
                return true;
            }));
            try {
                int blocker=holder.get(10,TimeUnit.SECONDS);
                var second=pool.submit(()->tx.execute(status->{
                    waiter.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    return enrollment.invite(ownerActor,tenant,staff);
                }));
                int waiting=waiter.get(10,TimeUnit.SECONDS);
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
                boolean blocked=false;
                do {
                    blocked=Boolean.TRUE.equals(jdbc.queryForObject(
                            "SELECT ? = ANY(pg_blocking_pids(?))",Boolean.class,blocker,waiting));
                    if(blocked||second.isDone())break;
                    Thread.sleep(25);
                } while(System.nanoTime()<deadline);
                assertThat(blocked).as("invite waits on the employee account").isTrue();
                // Independent transaction must still acquire the workspace NOWAIT.
                tx.executeWithoutResult(status->jdbc.queryForObject(
                        "SELECT id FROM public.iam_workspace WHERE id=? FOR UPDATE NOWAIT",UUID.class,tenant));
                release.countDown();
                assertThat(first.get(20,TimeUnit.SECONDS)).isTrue();
                assertThat(second.get(20,TimeUnit.SECONDS).status()).isEqualTo("INVITED");
            } finally {release.countDown();}
            assertThat(enrollment.accept(staffActor,tenant).status()).isEqualTo("ACTIVE");
            assertThat(enrollment.accept(staffActor,tenant).status()).isEqualTo("ACTIVE");
            for(String action:java.util.List.of("MEMBER_INVITED","MEMBER_JOINED")){
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM public.iam_tenant_rbac_event
                        WHERE tenant_id=? AND target_user_id=? AND action_code=?
                        """,Integer.class,tenant,staff,action)).isEqualTo(1);
            }
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM public.iam_org_membership m
                    JOIN public.iam_workspace w ON w.organization_id=m.organization_id
                    WHERE w.id=? AND m.user_id=? AND m.status='ACTIVE' AND m.role='MEMBER'
                    """,Integer.class,tenant,staff)).isEqualTo(1);
            assertThatThrownBy(()->authorization.require(staff,tenant,DomainPermission.CRM_READ))
                    .isInstanceOf(SecurityException.class);
        }
    }

    @Test void postgresRoleTransferAndWarehouseGrantWaitBeforeWorkspace() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.TRUE.equals(jdbc.execute(
                (org.springframework.jdbc.core.ConnectionCallback<Boolean>) connection ->
                        "PostgreSQL".equals(connection.getMetaData().getDatabaseProductName()))));
        UUID admin=admin(),owner=user("Owner"),staff=user("Staff"),tenant=UUID.randomUUID();
        provisioning.provision(actor(admin),tenant,owner,"Writer fence LLP","Writer fence","KZ");
        try(var issuer=new JourneySignedActorFixture()) {
            var ownerActor=issuer.resolve(jdbc,users,owner);
            var staffActor=issuer.resolve(jdbc,users,staff);
            enrollment.invite(ownerActor,tenant,staff);
            enrollment.accept(staffActor,tenant);
            var role=roleCommands.createRole(ownerActor,tenant,"FENCE_READER","Fence reader");
            roleCommands.grant(ownerActor,tenant,role.id(),DomainPermission.CRM_READ);
            assertThatThrownBy(()->authorization.require(staff,tenant,DomainPermission.CRM_READ))
                    .isInstanceOf(SecurityException.class);
            assertWriterWaitsBeforeWorkspace(staff,tenant,staffActor,
                    ()->roleCommands.assign(ownerActor,tenant,staff,role.id()));
            authorization.require(staff,tenant,DomainPermission.CRM_READ);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM public.iam_tenant_user_role
                    WHERE tenant_id=? AND user_id=? AND role_id=?
                    """,Integer.class,tenant,staff,role.id())).isEqualTo(1);
            assertWriterWaitsBeforeWorkspace(staff,tenant,staffActor,
                    ()->assertThat(transfers.requestTransfer(ownerActor,tenant,staff).state()).isEqualTo("PENDING"));
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM public.iam_owner_transfer_request
                    WHERE tenant_id=? AND from_user_id=? AND to_user_id=? AND state='PENDING'
                    """,Integer.class,tenant,owner,staff)).isEqualTo(1);
            UUID warehouse=UUID.randomUUID();
            String kato=jdbc.queryForObject("""
                    SELECT code FROM public.ref_kato_territory
                    WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
                    """,String.class);
            Timestamp now=Timestamp.from(Instant.now());
            jdbc.update("""
                    INSERT INTO public.org_location
                     (id,workspace_id,location_type,name,kato_code,status,created_at,updated_at,row_version)
                    VALUES (?,?,'WAREHOUSE','Fence warehouse',?,'ACTIVE',?,?,0)
                    """,warehouse,tenant,kato,now,now);
            assertWriterWaitsBeforeWorkspace(staff,tenant,staffActor,
                    ()->warehouseScopes.assign(ownerActor,tenant,warehouse,staff));
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM public.iam_warehouse_staff_scope
                    WHERE tenant_id=? AND warehouse_id=? AND actor_user_id=? AND state='ACTIVE'
                    """,Integer.class,tenant,warehouse,staff)).isEqualTo(1);
            for(String action:java.util.List.of("MEMBER_JOINED","ROLE_ASSIGNED","OWNER_TRANSFER_REQUESTED")){
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM public.iam_tenant_rbac_event
                        WHERE tenant_id=? AND target_user_id=? AND action_code=?
                        """,Integer.class,tenant,staff,action)).isEqualTo(1);
            }
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.audit_event
                    WHERE tenant_id=? AND actor_user_id=? AND entity_id=? AND action_code='WAREHOUSE_SCOPE_ASSIGNED'
                    """,Integer.class,tenant,owner,warehouse)).isEqualTo(1);
        }
    }

    private void assertWriterWaitsBeforeWorkspace(UUID staff,UUID tenant,VerifiedActor staffActor,
                                                  Runnable writer) throws Exception {
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        var holder=new java.util.concurrent.CompletableFuture<Integer>();
        var waiter=new java.util.concurrent.CompletableFuture<Integer>();
        var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->tx.execute(status->{
                jdbc.queryForObject("SELECT id FROM public.iam_user_account WHERE id=? FOR UPDATE",UUID.class,staff);
                holder.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                try {
                    if(!release.await(20,TimeUnit.SECONDS))throw new AssertionError("release timeout");
                } catch(InterruptedException ex){Thread.currentThread().interrupt();throw new AssertionError(ex);}
                // Existing member can replay accept while the other writer waits.
                assertThat(enrollment.accept(staffActor,tenant).status()).isEqualTo("ACTIVE");
                return true;
            }));
            try {
                int blocker=holder.get(10,TimeUnit.SECONDS);
                var second=pool.submit(()->tx.executeWithoutResult(status->{
                    waiter.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    writer.run();
                }));
                int waiting=waiter.get(10,TimeUnit.SECONDS);
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
                boolean blocked=false;
                do {
                    blocked=Boolean.TRUE.equals(jdbc.queryForObject(
                            "SELECT ? = ANY(pg_blocking_pids(?))",Boolean.class,blocker,waiting));
                    if(blocked||second.isDone())break;
                    Thread.sleep(25);
                } while(System.nanoTime()<deadline);
                assertThat(blocked).as("writer waits on target before workspace").isTrue();
                tx.executeWithoutResult(status->jdbc.queryForObject(
                        "SELECT id FROM public.iam_workspace WHERE id=? FOR UPDATE NOWAIT",UUID.class,tenant));
                release.countDown();
                assertThat(first.get(20,TimeUnit.SECONDS)).isTrue();
                second.get(20,TimeUnit.SECONDS);
            } finally {release.countDown();}
        }
    }

    @Test void signedDualTenantEmployeeHasIndependentGrantsAndReadmission() throws Exception {
        UUID administrator=admin(),ownerA=user("A"),ownerB=user("B"),staff=user("AB");
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        try(var issuer=new JourneySignedActorFixture()){
            var adminActor=issuer.resolve(jdbc,users,administrator);
            var aa=issuer.resolve(jdbc,users,ownerA);
            var bb=issuer.resolve(jdbc,users,ownerB);
            var employee=issuer.resolve(jdbc,users,staff);
            provisioning.provision(adminActor,a,ownerA,"A LLP","A","KZ");
            provisioning.provision(adminActor,b,ownerB,"B LLP","B","KZ");
            enrollment.invite(aa,a,staff);
            enrollment.invite(bb,b,staff);
            enrollment.accept(employee,a);
            enrollment.accept(employee,b);
            var ar=roleCommands.createRole(aa,a,"A_STORE","A store");
            var br=roleCommands.createRole(bb,b,"B_SALES","B sales");
            roleCommands.grant(aa,a,ar.id(),DomainPermission.STOREFRONT_OFFER_MANAGE);
            roleCommands.grant(bb,b,br.id(),DomainPermission.SALES_ORDER_READ);
            roleCommands.assign(aa,a,staff,ar.id());
            roleCommands.assign(bb,b,staff,br.id());
            assertThat(myAccess.myTenants(employee)).extracting(MyAccessService.Tenant::tenantId)
                    .containsExactlyInAnyOrder(a,b);
            assertThat(myAccess.myFunctionalRoles(employee,a)).containsExactly("A_STORE");
            assertThat(myAccess.myFunctionalRoles(employee,b)).containsExactly("B_SALES");
            storefront.createDraft(employee,a,"ab-"+UUID.randomUUID().toString().substring(0,12));
            assertThatThrownBy(()->storefront.createDraft(employee,b,"foreign-ab"))
                    .isInstanceOf(SecurityException.class);
            assertThatThrownBy(()->roleCommands.assign(aa,a,staff,br.id()))
                    .isInstanceOf(SecurityException.class);
            access.suspendMember(aa,a,staff);
            assertThatThrownBy(()->myAccess.myFunctionalRoles(employee,a)).isInstanceOf(SecurityException.class);
            assertThat(myAccess.myTenants(employee)).extracting(MyAccessService.Tenant::tenantId).containsExactly(b);
            assertThat(myAccess.myFunctionalRoles(employee,b)).containsExactly("B_SALES");
            authorization.require(staff,b,DomainPermission.SALES_ORDER_READ);
            assertThatThrownBy(()->storefront.createDraft(employee,a,"revoked-ab"))
                    .isInstanceOf(SecurityException.class);
            for(UUID tenant:java.util.List.of(a,b)){
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_front WHERE tenant_id=?",
                        Integer.class,tenant)).isEqualTo(tenant.equals(a)?1:0);
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM crm.audit_event WHERE tenant_id=? AND action_code='STOREFRONT_CREATED'
                        """,Integer.class,tenant)).isEqualTo(tenant.equals(a)?1:0);
            }
        }
    }

    @Test void postgresFunctionalRoleReadAndMembershipRevocationFenceBothCommitOrders() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.TRUE.equals(jdbc.execute(
                (org.springframework.jdbc.core.ConnectionCallback<Boolean>) connection ->
                        "PostgreSQL".equals(connection.getMetaData().getDatabaseProductName()))));
        try(var issuer=new JourneySignedActorFixture()){
            for(boolean revokeFirst:java.util.List.of(false,true)){
                UUID administrator=admin(),owner=user("Owner"),staff=user("Staff"),tenant=UUID.randomUUID();
                var aa=issuer.resolve(jdbc,users,owner);
                var employee=issuer.resolve(jdbc,users,staff);
                provisioning.provision(issuer.resolve(jdbc,users,administrator),tenant,owner,"Read LLP","Read","KZ");
                enrollment.invite(aa,tenant,staff);
                enrollment.accept(employee,tenant);
                var role=roleCommands.createRole(aa,tenant,"READ_FENCE","Read fence");
                roleCommands.grant(aa,tenant,role.id(),DomainPermission.CRM_READ);
                roleCommands.assign(aa,tenant,staff,role.id());
                Runnable read=()->assertThat(myAccess.myFunctionalRoles(employee,tenant)).containsExactly("READ_FENCE");
                Runnable revoke=()->access.suspendMember(aa,tenant,staff);
                var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
                var applied=new java.util.concurrent.CompletableFuture<Integer>();
                var started=new java.util.concurrent.CompletableFuture<Integer>();
                var release=new CountDownLatch(1);
                try(var pool=Executors.newFixedThreadPool(2)){
                    var first=pool.submit(()->tx.executeWithoutResult(status->{
                        int pid=jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class);
                        (revokeFirst?revoke:read).run();
                        applied.complete(pid);
                        try {
                            if(!release.await(30,TimeUnit.SECONDS))throw new AssertionError("release timeout");
                        }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new AssertionError(ex);}
                    }));
                    try{
                        int blocker=applied.get(10,TimeUnit.SECONDS);
                        var second=pool.submit(()->{
                            try{
                                tx.executeWithoutResult(status->{
                                    started.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                                    (revokeFirst?read:revoke).run();
                                });
                                if(revokeFirst)throw new AssertionError("Revoked read unexpectedly admitted");
                            }catch(SecurityException ex){
                                if(!revokeFirst)throw ex;
                                assertThat(ex).hasMessage("Active tenant membership required");
                            }
                        });
                        int waiter=started.get(10,TimeUnit.SECONDS);
                        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
                        boolean blocked=false;
                        do{
                            blocked=Boolean.TRUE.equals(jdbc.queryForObject(
                                    "SELECT ? = ANY(pg_blocking_pids(?))",Boolean.class,blocker,waiter));
                            if(blocked||second.isDone())break;
                            Thread.sleep(25);
                        }while(System.nanoTime()<deadline);
                        assertThat(blocked).as("read/revocation PG fence").isTrue();
                        release.countDown();
                        first.get(20,TimeUnit.SECONDS);
                        second.get(20,TimeUnit.SECONDS);
                    }finally{release.countDown();}
                }
                assertThatThrownBy(()->myAccess.myFunctionalRoles(employee,tenant)).isInstanceOf(SecurityException.class);
                assertThat(myAccess.myTenants(employee)).isEmpty();
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM public.iam_tenant_rbac_event
                        WHERE tenant_id=? AND target_user_id=? AND action_code='MEMBER_SUSPENDED'
                        """,Integer.class,tenant,staff)).isEqualTo(1);
            }
        }
    }
    @Test void pendingInvitationsAreSelfScopedAndNeverAuthorizeTenantAccess() {
        UUID platform=admin(),owner=user("Owner"),staff=user("Staff"),outside=user("Outside");
        UUID tenant=UUID.randomUUID();
        provisioning.provision(actor(platform),tenant,owner,"Invite LLP","Invite","KZ");
        enrollment.invite(actor(owner),tenant,staff);
        assertThat(myAccess.myPendingInvitations(actor(staff))).extracting(MyAccessService.PendingInvitation::tenantId)
            .containsExactly(tenant);
        assertThat(myAccess.myPendingInvitations(actor(outside))).isEmpty();
        assertThat(myAccess.myPendingInvitations(actor(owner))).isEmpty();
        assertThat(myAccess.myTenants(actor(staff))).isEmpty();
        assertThatThrownBy(()->myAccess.myEffectiveAccess(actor(staff),tenant)).isInstanceOf(SecurityException.class);
        enrollment.accept(actor(staff),tenant);
        assertThat(myAccess.myPendingInvitations(actor(staff))).isEmpty();
        assertThat(myAccess.myTenants(actor(staff))).extracting(MyAccessService.Tenant::tenantId).containsExactly(tenant);
        assertThat(myAccess.myEffectiveAccess(actor(staff),tenant).permissions()).isEmpty();
    }

    @Test void effectivePermissionsUnionRoleChangesAndTenantIsolation() {
        UUID platform=admin(),owner=user("Owner"),staff=user("Staff"),outside=user("Outside");
        UUID tenant=UUID.randomUUID();
        provisioning.provision(actor(platform),tenant,owner,"Roles LLP","Roles","KZ");
        var o=actor(owner);var employee=actor(staff);
        enrollment.invite(o,tenant,staff);enrollment.accept(employee,tenant);
        var r1=roleCommands.createRole(o,tenant,"READ_A","Read A");
        var r2=roleCommands.createRole(o,tenant,"READ_B","Read B");
        roleCommands.grant(o,tenant,r1.id(),DomainPermission.SALES_ORDER_READ);
        roleCommands.grant(o,tenant,r2.id(),DomainPermission.SALES_ORDER_READ);
        roleCommands.grant(o,tenant,r2.id(),DomainPermission.CRM_READ);
        roleCommands.assign(o,tenant,staff,r1.id());
        roleCommands.assign(o,tenant,staff,r2.id());
        var initial=myAccess.myEffectiveAccess(employee,tenant);
        assertThat(initial.rbacEnforced()).isTrue();
        assertThat(initial.functionalRoles()).containsExactly("READ_A","READ_B");
        assertThat(initial.permissions()).containsExactlyInAnyOrder(DomainPermission.SALES_ORDER_READ,DomainPermission.CRM_READ);
        roleCommands.revoke(o,tenant,r1.id(),DomainPermission.SALES_ORDER_READ);
        assertThat(myAccess.myEffectiveAccess(employee,tenant).permissions()).containsExactlyInAnyOrder(
            DomainPermission.SALES_ORDER_READ,DomainPermission.CRM_READ);
        roleCommands.activateRole(o,tenant,r2.id(),false);
        assertThat(myAccess.myEffectiveAccess(employee,tenant).permissions()).isEmpty();
        assertThat(myAccess.myEffectiveAccess(employee,tenant).functionalRoles()).containsExactly("READ_A");
        roleCommands.activateRole(o,tenant,r2.id(),true);
        assertThat(myAccess.myEffectiveAccess(employee,tenant).permissions()).containsExactlyInAnyOrder(
            DomainPermission.SALES_ORDER_READ,DomainPermission.CRM_READ);
        roleCommands.assignOwnWorkingRole(o,tenant,r2.id());
        assertThat(myAccess.myEffectiveAccess(o,tenant).permissions()).containsExactlyInAnyOrder(
            DomainPermission.TENANT_RBAC_MANAGE,DomainPermission.SALES_ORDER_READ,DomainPermission.CRM_READ);
        assertThatThrownBy(()->myAccess.myEffectiveAccess(actor(outside),tenant)).isInstanceOf(SecurityException.class);
        access.suspendMember(o,tenant,staff);
        assertThatThrownBy(()->myAccess.myEffectiveAccess(employee,tenant)).isInstanceOf(SecurityException.class);
        access.restoreMember(o,tenant,staff);
        assertThat(myAccess.myEffectiveAccess(employee,tenant).permissions()).containsExactlyInAnyOrder(
            DomainPermission.SALES_ORDER_READ,DomainPermission.CRM_READ);
    }


    @Autowired TenantEmployeeSeparationService separation;

    @Test void permanentSeparationRevokesRoleAndPreservesMembership(){
        UUID admin=admin(),owner=user("Owner"),staff=user("Staff"),tenant=UUID.randomUUID();
        var org=provisioning.provision(actor(admin),tenant,owner,"Separation LLP","Separation","KZ");
        var role=roleCommands.createRole(actor(owner),tenant,"STAFF_READ","Staff read");
        roleCommands.grant(actor(owner),tenant,role.id(),DomainPermission.CRM_READ);
        enrollment.invite(actor(owner),tenant,staff);
        enrollment.accept(actor(staff),tenant);
        roleCommands.assign(actor(owner),tenant,staff,role.id());
        UUID membership=jdbc.queryForObject("SELECT id FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",UUID.class,org.organizationId(),staff);
        long version=jdbc.queryForObject("SELECT row_version FROM public.iam_org_membership WHERE id=?",Long.class,membership);
        assertThatThrownBy(()->separation.offboard(actor(owner),tenant,staff,version-1)).isInstanceOf(IllegalStateException.class);
        assertThat(separation.offboard(actor(owner),tenant,staff,version).revokedRoles()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM public.iam_org_membership WHERE id=?",String.class,membership)).isEqualTo("LEFT");
        assertThatThrownBy(()->authorization.require(staff,tenant,DomainPermission.CRM_READ)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->access.restoreMember(actor(owner),tenant,staff)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->enrollment.accept(actor(staff),tenant)).isInstanceOf(SecurityException.class);
    }

    @Test void warehouseScopeCannotBeGrantedToSuspendedAccountOrResurrectedByRehire(){
        UUID platform=admin(),owner=user("Owner"),staff=user("Staff"),tenant=UUID.randomUUID();
        var org=provisioning.provision(actor(platform),tenant,owner,"Warehouse lifecycle LLP","Warehouse lifecycle","KZ");
        var invite=enrollment.inviteVersioned(actor(owner),tenant,staff);
        enrollment.acceptVersioned(actor(staff),tenant,invite.invitationId(),1,0);
        UUID warehouse=UUID.randomUUID();
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("""
            INSERT INTO public.org_location
              (id,workspace_id,location_type,name,kato_code,status,created_at,updated_at,row_version)
            VALUES (?,?,'WAREHOUSE','Lifecycle warehouse',?,'ACTIVE',?,?,0)
            """,warehouse,tenant,kato,now,now);
        accounts.suspendAccount(actor(platform),staff);
        assertThatThrownBy(()->warehouseScopes.assign(actor(owner),tenant,warehouse,staff))
            .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_warehouse_staff_scope WHERE tenant_id=? AND actor_user_id=?",Integer.class,tenant,staff)).isZero();
        accounts.restoreAccount(actor(platform),staff);
        warehouseScopes.assign(actor(owner),tenant,warehouse,staff);
        long version=jdbc.queryForObject("SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",Long.class,org.organizationId(),staff);
        var left=separation.offboard(actor(owner),tenant,staff,version);
        assertThat(left.revokedScopes()).isEqualTo(1);
        var renewed=enrollment.rehire(actor(owner),tenant,staff,left.rowVersion(),UUID.randomUUID());
        enrollment.acceptVersioned(actor(staff),tenant,renewed.invitationId(),renewed.generation(),0);
        assertThat(jdbc.queryForObject("SELECT state FROM public.iam_warehouse_staff_scope WHERE tenant_id=? AND actor_user_id=? AND warehouse_id=?",String.class,tenant,staff,warehouse)).isEqualTo("REVOKED");
        warehouseScopes.assign(actor(owner),tenant,warehouse,staff);
        assertThat(jdbc.queryForObject("SELECT state FROM public.iam_warehouse_staff_scope WHERE tenant_id=? AND actor_user_id=? AND warehouse_id=?",String.class,tenant,staff,warehouse)).isEqualTo("ACTIVE");
    }

    @Test void cancelledInvitationCannotBeAccepted(){
        UUID admin=admin(),owner=user("Owner"),staff=user("Staff"),tenant=UUID.randomUUID();
        var org=provisioning.provision(actor(admin),tenant,owner,"Cancellation LLP","Cancellation","KZ");
        enrollment.invite(actor(owner),tenant,staff);
        long version=jdbc.queryForObject("SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",Long.class,org.organizationId(),staff);
        separation.cancelInvitation(actor(owner),tenant,staff,version);
        assertThatThrownBy(()->enrollment.accept(actor(staff),tenant)).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=? AND action_code='MEMBER_INVITATION_CANCELLED'",Integer.class,tenant)).isEqualTo(1);
    }

    @Test void versionedInvitationRejectsForeignRecipientAndStaleDecision(){
        UUID platform=admin(),owner=user("Owner"),staff=user("Staff"),outside=user("Outside"),tenant=UUID.randomUUID();
        var org=provisioning.provision(actor(platform),tenant,owner,"Versioned LLP","Versioned","KZ");
        var invite=enrollment.inviteVersioned(actor(owner),tenant,staff);
        assertThat(enrollment.inviteVersioned(actor(owner),tenant,staff)).isEqualTo(invite);
        assertThat(enrollment.pendingInvitations(actor(staff))).containsExactly(invite);
        assertThat(enrollment.pendingInvitations(actor(outside))).isEmpty();
        assertThatThrownBy(()->enrollment.acceptVersioned(actor(outside),tenant,invite.invitationId(),1,0))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->enrollment.acceptVersioned(actor(staff),tenant,invite.invitationId(),1,1))
            .isInstanceOf(IamLifecycleException.class);
        long version=jdbc.queryForObject("SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",Long.class,org.organizationId(),staff);
        assertThatThrownBy(()->separation.cancelVersioned(actor(owner),tenant,staff,UUID.randomUUID(),1,0,version))
            .isInstanceOf(IamLifecycleException.class);
        var accepted=enrollment.acceptVersioned(actor(staff),tenant,invite.invitationId(),1,0);
        assertThat(accepted.status()).isEqualTo("ACTIVE");
        var decided=jdbc.queryForObject("SELECT decided_at FROM public.iam_member_invitation WHERE invitation_id=?",Timestamp.class,invite.invitationId());
        assertThat(decided).isNotNull();
        assertThat(decided.toInstant()).isBefore(invite.expiresAt());
        assertThat(enrollment.acceptVersioned(actor(staff),tenant,invite.invitationId(),1,0)).isEqualTo(accepted);
        assertThat(jdbc.queryForObject("SELECT decided_at FROM public.iam_member_invitation WHERE invitation_id=?",Timestamp.class,invite.invitationId())).isEqualTo(decided);
        assertThat(jdbc.queryForObject("SELECT row_version FROM public.iam_member_invitation WHERE invitation_id=?",Long.class,invite.invitationId())).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=? AND target_user_id=? AND action_code='MEMBER_JOINED'",Long.class,tenant,staff)).isEqualTo(1L);
        assertThatThrownBy(()->separation.cancelVersioned(actor(owner),tenant,staff,invite.invitationId(),1,0,version))
            .isInstanceOf(IamLifecycleException.class);
        assertThat(enrollment.pendingInvitations(actor(staff))).isEmpty();
    }

    @Autowired kz.rm.tasks.TaskService lifecycleTasks;
    @Autowired ReportingHierarchyService lifecycleHierarchy;
    @Autowired EmployeeResponsibilityRecoveryService lifecycleRecovery;

    @Test void rehireRequiresRecoveryAndNeverRestoresPreviousRole() throws Exception {
        UUID platform=admin(),owner=user("Owner"),staff=user("Staff"),tenant=UUID.randomUUID();
        var org=provisioning.provision(actor(platform),tenant,owner,"Rehire LLP","Rehire","KZ");
        var initial=enrollment.inviteVersioned(actor(owner),tenant,staff);
        enrollment.acceptVersioned(actor(staff),tenant,initial.invitationId(),1,0);
        var manager=roleCommands.createRole(actor(owner),tenant,"RECOVERY_MANAGER","Recovery manager");
        roleCommands.grant(actor(owner),tenant,manager.id(),DomainPermission.TASK_MANAGE);
        roleCommands.assignOwnWorkingRole(actor(owner),tenant,manager.id());
        var staffRole=roleCommands.createRole(actor(owner),tenant,"OLD_STAFF_READ","Old staff read");
        roleCommands.grant(actor(owner),tenant,staffRole.id(),DomainPermission.CRM_READ);
        roleCommands.grant(actor(owner),tenant,staffRole.id(),DomainPermission.TASK_EXECUTE);
        roleCommands.assign(actor(owner),tenant,staff,staffRole.id());
        roleCommands.grant(actor(owner),tenant,manager.id(),DomainPermission.TASK_READ);
        lifecycleHierarchy.setManager(actor(owner),tenant,staff,owner,0);
        var task=lifecycleTasks.create(actor(owner),tenant,"Review order",staff,Instant.now().plusSeconds(3600),"rehire-task-001");
        // Revoke read after valid creation; cancellation must fail until restored.
        roleCommands.revoke(actor(owner),tenant,manager.id(),DomainPermission.TASK_READ);
        UUID membership=jdbc.queryForObject("SELECT id FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",UUID.class,org.organizationId(),staff);
        long activeVersion=jdbc.queryForObject("SELECT row_version FROM public.iam_org_membership WHERE id=?",Long.class,membership);
        long leftVersion=separation.offboard(actor(owner),tenant,staff,activeVersion).rowVersion();
        UUID request=UUID.randomUUID();
        assertThat(lifecycleRecovery.review(actor(owner),tenant,staff).pending().get(EmployeeResponsibilityProbe.Domain.TASKS)).isEqualTo(1L);
        assertThatThrownBy(()->enrollment.rehire(actor(owner),tenant,staff,leftVersion,request))
            .isInstanceOfSatisfying(IamLifecycleException.class,e->assertThat(e.code()).isEqualTo(IamLifecycleException.Code.IAM_RESPONSIBILITY_RECOVERY_REQUIRED));
        // A management-only grant must not authorize a scoped cancellation.
        assertThatThrownBy(()->lifecycleTasks.cancel(actor(owner),tenant,task.id(),task.version(),"rehire-task-cancel-001"))
            .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?",
            Long.class,tenant,task.id())).isEqualTo(task.version());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",
            Long.class,tenant,task.id())).isEqualTo(1L);
        assertThat(lifecycleRecovery.review(actor(owner),tenant,staff).pending().get(EmployeeResponsibilityProbe.Domain.TASKS)).isEqualTo(1L);
        roleCommands.grant(actor(owner),tenant,manager.id(),DomainPermission.TASK_READ);
        lifecycleTasks.cancel(actor(owner),tenant,task.id(),task.version(),"rehire-task-cancel-001");
        assertThat(lifecycleRecovery.review(actor(owner),tenant,staff).clear()).isTrue();
        // Two independent service transactions race the same durable command.
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            java.util.concurrent.Callable<TenantMemberEnrollmentService.Invitation> command=()->{
                if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                return enrollment.rehire(actor(owner),tenant,staff,leftVersion,request);
            };
            var a=pool.submit(command);var b=pool.submit(command);start.countDown();
            var second=a.get(30,TimeUnit.SECONDS);
            assertThat(b.get(30,TimeUnit.SECONDS)).isEqualTo(second);
            assertThat(second.generation()).isEqualTo(2);
            assertThat(second.invitationId()).isNotEqualTo(initial.invitationId());
            assertThatThrownBy(()->enrollment.accept(actor(staff),tenant)).isInstanceOf(SecurityException.class);
            assertThatThrownBy(()->enrollment.acceptVersioned(actor(staff),tenant,initial.invitationId(),1,0)).isInstanceOf(SecurityException.class);
            assertThatThrownBy(()->enrollment.rehire(actor(owner),tenant,staff,leftVersion+1,request))
                .isInstanceOfSatisfying(IamLifecycleException.class,e->assertThat(e.code()).isEqualTo(IamLifecycleException.Code.IAM_IDEMPOTENCY_CONFLICT));
            assertThat(enrollment.acceptVersioned(actor(staff),tenant,second.invitationId(),2,0).status()).isEqualTo("ACTIVE");
            assertThat(enrollment.rehire(actor(owner),tenant,staff,leftVersion,request)).isEqualTo(second);
        }
        assertThat(jdbc.queryForObject("SELECT status FROM public.iam_org_membership WHERE id=?",String.class,membership)).isEqualTo("ACTIVE");
        assertThat(myAccess.myEffectiveAccess(actor(staff),tenant).permissions()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_member_invitation WHERE tenant_id=? AND user_id=?",Integer.class,tenant,staff)).isEqualTo(2);
    }

    @Test void expiredInvitationCannotBeAcceptedOrResurrectedByRenewal(){
        UUID platform=admin(),owner=user("Owner"),staff=user("Staff"),tenant=UUID.randomUUID();
        var org=provisioning.provision(actor(platform),tenant,owner,"Renewal LLP","Renewal","KZ");
        var old=enrollment.inviteVersioned(actor(owner),tenant,staff);
        jdbc.update("UPDATE public.iam_member_invitation SET created_at=? WHERE invitation_id=?",
            Timestamp.from(Instant.now().minusSeconds(8*86400)),old.invitationId());
        assertThat(enrollment.pendingInvitations(actor(staff))).isEmpty();
        assertThatThrownBy(()->enrollment.accept(actor(staff),tenant))
            .isInstanceOfSatisfying(IamLifecycleException.class,e->assertThat(e.code()).isEqualTo(IamLifecycleException.Code.IAM_INVITATION_EXPIRED));
        assertThatThrownBy(()->enrollment.acceptVersioned(actor(staff),tenant,old.invitationId(),1,0))
            .isInstanceOfSatisfying(IamLifecycleException.class,e->assertThat(e.code()).isEqualTo(IamLifecycleException.Code.IAM_INVITATION_EXPIRED));
        long version=jdbc.queryForObject("SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",Long.class,org.organizationId(),staff);
        var renewed=enrollment.rehire(actor(owner),tenant,staff,version,UUID.randomUUID());
        assertThat(renewed.generation()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT expired_at IS NOT NULL FROM public.iam_member_invitation WHERE invitation_id=?",Boolean.class,old.invitationId())).isTrue();
        assertThatThrownBy(()->enrollment.acceptVersioned(actor(staff),tenant,old.invitationId(),1,0)).isInstanceOf(SecurityException.class);
        assertThat(enrollment.acceptVersioned(actor(staff),tenant,renewed.invitationId(),2,0).status()).isEqualTo("ACTIVE");
    }

    @Test void historicalPendingMembershipRequiresOwnerMaterialization(){
        UUID platform=admin(),owner=user("Owner"),staff=user("Legacy staff"),tenant=UUID.randomUUID();
        var org=provisioning.provision(actor(platform),tenant,owner,"Legacy invitation LLP","Legacy invitation","KZ");
        jdbc.update("""
            INSERT INTO public.iam_org_membership(id,organization_id,user_id,role,status,joined_at,row_version)
            VALUES(?,?,?,'MEMBER','INVITED',?,0)
            """,UUID.randomUUID(),org.organizationId(),staff,Timestamp.from(Instant.now().minusSeconds(30L*86400)));
        assertThatThrownBy(()->enrollment.accept(actor(staff),tenant)).isInstanceOf(SecurityException.class);
        assertThat(enrollment.pendingInvitations(actor(staff))).isEmpty();
        assertThat(jdbc.queryForObject("SELECT status FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",String.class,org.organizationId(),staff)).isEqualTo("INVITED");
        var issued=enrollment.inviteVersioned(actor(owner),tenant,staff);
        assertThat(issued.generation()).isEqualTo(1L);
        assertThat(enrollment.inviteVersioned(actor(owner),tenant,staff)).isEqualTo(issued);
        assertThat(enrollment.acceptVersioned(actor(staff),tenant,issued.invitationId(),1,0).status()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_member_invitation WHERE tenant_id=? AND user_id=?",Long.class,tenant,staff)).isEqualTo(1L);
    }

    @Test void concurrentInvitationAcceptanceAndCancellationHaveSingleWinner() throws Exception {
        UUID platform=admin(),owner=user("Owner"),staff=user("Race staff"),tenant=UUID.randomUUID();
        var org=provisioning.provision(actor(platform),tenant,owner,"Invitation race LLP","Invitation race","KZ");
        var issued=enrollment.inviteVersioned(actor(owner),tenant,staff);
        long version=jdbc.queryForObject("SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",Long.class,org.organizationId(),staff);
        var start=new CountDownLatch(1);
        boolean accepted,cancelled;
        try(var pool=Executors.newFixedThreadPool(2)){
            var accept=pool.submit(()->{
                if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                try{enrollment.acceptVersioned(actor(staff),tenant,issued.invitationId(),1,0);return true;}
                catch(IamLifecycleException e){assertThat(e.code()).isEqualTo(IamLifecycleException.Code.IAM_INVITATION_VERSION_CONFLICT);return false;}
            });
            var cancel=pool.submit(()->{
                if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                try{separation.cancelVersioned(actor(owner),tenant,staff,issued.invitationId(),1,0,version);return true;}
                catch(IamLifecycleException e){assertThat(e.code()).isEqualTo(IamLifecycleException.Code.IAM_INVITATION_VERSION_CONFLICT);return false;}
            });
            start.countDown();accepted=accept.get(30,TimeUnit.SECONDS);cancelled=cancel.get(30,TimeUnit.SECONDS);
        }
        assertThat(accepted^cancelled).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM public.iam_member_invitation WHERE invitation_id=?",String.class,issued.invitationId())).isEqualTo(accepted?"ACCEPTED":"CANCELLED");
        assertThat(jdbc.queryForObject("SELECT status FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",String.class,org.organizationId(),staff)).isEqualTo(accepted?"ACTIVE":"LEFT");
        assertThat(jdbc.queryForObject("SELECT row_version FROM public.iam_member_invitation WHERE invitation_id=?",Long.class,issued.invitationId())).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=? AND target_user_id=? AND action_code IN ('MEMBER_JOINED','MEMBER_INVITATION_CANCELLED')",Long.class,tenant,staff)).isEqualTo(1L);
        if(cancelled)assertThatThrownBy(()->enrollment.acceptVersioned(actor(staff),tenant,issued.invitationId(),1,0)).isInstanceOf(IamLifecycleException.class);
    }

    @Test void separationRollbackAndRehirePreserveTenantIsolationAndHistory(){
        UUID platform=admin(),owner=user("Owner"),otherOwner=user("Other owner"),staff=user("Staff"),employee=user("Employee");
        UUID tenant=UUID.randomUUID(),other=UUID.randomUUID();
        var org=provisioning.provision(actor(platform),tenant,owner,"Atomic separation LLP","Atomic separation","KZ");
        provisioning.provision(actor(platform),other,otherOwner,"Independent LLP","Independent","KZ");
        enrollment.invite(actor(owner),tenant,staff);enrollment.accept(actor(staff),tenant);
        enrollment.invite(actor(owner),tenant,employee);enrollment.accept(actor(employee),tenant);
        enrollment.invite(actor(otherOwner),other,staff);enrollment.accept(actor(staff),other);
        var role=roleCommands.createRole(actor(owner),tenant,"SEPARATION_READ","Separation read");
        roleCommands.grant(actor(owner),tenant,role.id(),DomainPermission.CRM_READ);
        roleCommands.assign(actor(owner),tenant,staff,role.id());
        var otherRole=roleCommands.createRole(actor(otherOwner),other,"OTHER_READ","Other read");
        roleCommands.grant(actor(otherOwner),other,otherRole.id(),DomainPermission.CRM_READ);
        roleCommands.assign(actor(otherOwner),other,staff,otherRole.id());
        // Direct reporting evidence stays immutable; membership generation fences
        // invalidate the edge, rather than deleting or rewriting history.
        lifecycleHierarchy.setManager(actor(owner),tenant,staff,owner,0);
        var transfer=transfers.requestTransfer(actor(owner),tenant,staff);
        long version=jdbc.queryForObject("SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",Long.class,org.organizationId(),staff);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status->{
            separation.offboard(actor(owner),tenant,staff,version);
            assertThat(jdbc.queryForObject("SELECT state FROM public.iam_owner_transfer_request WHERE tenant_id=?",String.class,tenant)).isEqualTo("CANCELLED");
            status.setRollbackOnly();
        });
        authorization.require(staff,tenant,DomainPermission.CRM_READ);
        assertThat(jdbc.queryForObject("SELECT state FROM public.iam_owner_transfer_request WHERE tenant_id=?",String.class,tenant)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_effective_reporting_line WHERE tenant_id=? AND employee_id=?",Long.class,tenant,staff)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=? AND target_user_id=? AND action_code='MEMBER_OFFBOARDED'",Long.class,tenant,staff)).isZero();
        var left=separation.offboard(actor(owner),tenant,staff,version);
        assertThat(left.revokedRoles()).isEqualTo(1);
        assertThatThrownBy(()->authorization.require(staff,tenant,DomainPermission.CRM_READ)).isInstanceOf(SecurityException.class);
        authorization.require(staff,other,DomainPermission.CRM_READ);
        assertThat(jdbc.queryForObject("SELECT state FROM public.iam_owner_transfer_request WHERE tenant_id=?",String.class,tenant)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_effective_reporting_line WHERE tenant_id=? AND employee_id=?",Long.class,tenant,staff)).isZero();
        var issued=enrollment.rehire(actor(owner),tenant,staff,left.rowVersion(),UUID.randomUUID());
        enrollment.acceptVersioned(actor(staff),tenant,issued.invitationId(),issued.generation(),0);
        assertThatThrownBy(()->transfers.acceptTransfer(actor(staff),tenant,transfer.id())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->authorization.require(staff,tenant,DomainPermission.CRM_READ)).isInstanceOf(SecurityException.class);
        authorization.require(staff,other,DomainPermission.CRM_READ);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_effective_reporting_line WHERE tenant_id=? AND employee_id=?",Long.class,tenant,staff)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_reporting_event WHERE tenant_id=? AND employee_id=?",Long.class,tenant,staff)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=? AND target_user_id=? AND action_code='MEMBER_OFFBOARDED'",Long.class,tenant,staff)).isEqualTo(1L);
    }
}
