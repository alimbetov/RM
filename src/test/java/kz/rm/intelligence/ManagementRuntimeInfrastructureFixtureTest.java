package kz.rm.intelligence;

import kz.rm.autoorder.AutoOrderService;
import kz.rm.files.ReportFilePublicationGate;
import kz.rm.files.TrustedReportUpload;
import kz.rm.iam.*;
import kz.rm.organization.TenantCurrencyPolicyService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Disposable infrastructure fixtures only. No application route or production worker activation. */
@SpringBootTest(properties={
    "rm.url.scheme=https","rm.url.hostname=media-rm.example.test","rm.url.port=443","rm.url.context-path=",
    "rm.files.clamav.enabled=true","rm.files.clamav.host=127.0.0.1","rm.files.clamav.port=3310",
    "rm.files.rustfs.enabled=true","rm.files.encrypted-local.enabled=false",
    "rm.files.rustfs.endpoint=http://127.0.0.1:9000",
    "rm.files.rustfs.bucket=rm-files-e2e","rm.files.rustfs.access-key=rm-rustfs-ci",
    "rm.files.rustfs.secret-key=rm-rustfs-ci-only-secret","rm.files.rustfs.region=us-east-1",
    "rm.files.report-upload.enabled=true",
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
    "RM_IAM_NATIVE_SESSION_KEY_BASE64=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=",
    "RM_IAM_NATIVE_RATE_KEY_BASE64=BQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQU=",
    "RM_IAM_PROFILE_ENCRYPTION_KEY_BASE64=AwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwM=",
    "RM_IAM_PHONE_LOOKUP_KEY_BASE64=BAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQ="
})
@EnabledIfEnvironmentVariable(named="RM_URL_MANAGEMENT_SEED",matches="true")
class ManagementRuntimeInfrastructureFixtureTest {
    @Autowired ApplicationContext ctx;
    @Autowired JdbcTemplate jdbc;
    @Autowired NativeSessionService sessions;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired UserAccountRepository users;
    @Autowired ReportWorkerAdmission admission;
    @Autowired NativeReportRequestService requests;
    private final tools.jackson.databind.ObjectMapper mapper=new tools.jackson.databind.ObjectMapper();
    private final Path credentials=Path.of("target/rm-url-native-credentials.json");
    private final Path fixture=Path.of("target/rm-url-management-fixture.json");

    private void ciOnly() throws Exception {
        assertEquals("true",System.getenv("GITHUB_ACTIONS"));
        assertEquals("jdbc:postgresql://localhost:5432/rm_test",System.getenv("RM_TEST_DB_URL"));
        assertEquals("http://127.0.0.1:9000",System.getenv("RM_RUSTFS_E2E_ENDPOINT"));
        assertTrue(System.getenv("GITHUB_SHA").matches("[0-9a-f]{40}"));
        try(var db=ctx.getBean(javax.sql.DataSource.class).getConnection()){
            assertEquals("PostgreSQL",db.getMetaData().getDatabaseProductName());
        }
    }

    @Test void seedManagementRuntimePg() throws Exception {
        ciOnly();
        assertFalse(Files.exists(fixture));
        String email="tls-management-"+UUID.randomUUID()+"@example.kz";
        String password=UUID.randomUUID().toString()+UUID.randomUUID();
        NativeTlsIdentityFixture.register(ctx.getBean(EmailIdentityService.class),
            ctx.getBean(EmailIdentityCrypto.class),jdbc,email,password);
        var auth=sessions.login(email,password);
        String token=auth.token();
        UUID tenant=UUID.randomUUID();
        var onboarded=sessions.withActor(token,a->ctx.getBean(SelfServiceTenantOnboardingService.class)
            .createFirstTenant(a,tenant,"Management TLS LLP","Management TLS","KZ"));
        UUID user=onboarded.ownerUserId();
        UUID role=sessions.withActor(token,a->{
            UUID id=roles.createRole(a,tenant,"TLS_MANAGEMENT","Management runtime").id();
            for(var grant:List.of(DomainPermission.REPORT_GENERATE,DomainPermission.REPORT_READ,
                DomainPermission.SALES_ORDER_READ,DomainPermission.FILES_UPLOAD,DomainPermission.FILES_READ,
                DomainPermission.FILES_ATTACH,DomainPermission.EVT_POLICY_MANAGE,DomainPermission.EVT_PREVIEW))
                roles.grant(a,tenant,id,grant);
            roles.assignOwnWorkingRole(a,tenant,id);
            return id;
        });
        long calendar=sessions.withActor(token,a->{
            ctx.getBean(TenantCurrencyPolicyService.class).initialize(a,tenant);
            return ctx.getBean(CalendarPolicyService.class).append(a,tenant,"Etc/UTC",0).version();
        });
        // Only the synthetic catalog is seeded; checkout owns the order and canonical fact.
        String slug=jdbc.query("SELECT slug FROM crm.store_front WHERE tenant_id=?",rs->rs.next()?rs.getString(1):null,tenant);
        if(slug==null){
            slug="tls-mgmt-"+UUID.randomUUID();
            jdbc.update("INSERT INTO crm.store_front(tenant_id,id,slug,state,created_at) VALUES (?,?,?,'PUBLISHED',CURRENT_TIMESTAMP)",tenant,UUID.randomUUID(),slug);
        }
        UUID item=UUID.randomUUID(),offer=UUID.randomUUID();
        jdbc.update("INSERT INTO crm.cat_item(tenant_id,id,sku,kind,source_locale,state,created_at) VALUES (?,?,?,'PRODUCT','ru','PUBLISHED',CURRENT_TIMESTAMP)",tenant,item,"tls-"+UUID.randomUUID());
        jdbc.update("INSERT INTO crm.store_offer(tenant_id,id,title,unit_price,currency,state,catalog_item_id) VALUES (?,?,?,?,'KZT','PUBLISHED',?)",tenant,offer,"TLS item",new BigDecimal("100"),item);
        UUID order=ctx.getBean(AutoOrderService.class).checkout(slug,"tls-buyer-"+UUID.randomUUID()+"@example.kz",
            "tls-"+UUID.randomUUID(),List.of(new AutoOrderService.Line(offer,1))).order().orderId();
        UUID event=CheckoutCanonicalEvidence.assertPlaced(jdbc,tenant,order);
        UUID worker=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),"tls-report-"+tenant,"TLS report worker")).getId();
        ctx.getBean(OrganizationMembershipRepository.class).saveAndFlush(new OrganizationMembershipEntity(
            UUID.randomUUID(),onboarded.organizationId(),worker,OrganizationMembershipEntity.Role.MEMBER));
        // Workload identity/binding is a synthetic IAM fixture, never a business state mutation.
        assertEquals(1,jdbc.update("UPDATE public.iam_user_account SET principal_kind='SERVICE' WHERE id=?",worker));
        jdbc.update("INSERT INTO public.iam_report_worker_scope(account_id,tenant_id,enabled) VALUES(?,?,true)",worker,tenant);
        LocalDate month=LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).minusMonths(1);
        List<UUID> failures=new ArrayList<>();
        try(var issuer=new JourneySignedActorFixture()){
            var service=issuer.resolveReportService(jdbc,users,worker,JourneySignedActorFixture.ServiceToken.VALID);
            for(int n=0;n<2;n++){
                String key="tls-failed-"+n+"-"+tenant;
                var job=sessions.withActor(token,a->requests.register(a,tenant,calendar,month,key));
                var permit=admission.claim(service,tenant,job.instanceId(),300).orElseThrow();
                admission.finish(permit,false);
                assertEquals(NativeReportRequestService.ExecutionState.FAILED,
                    sessions.withActor(token,a->requests.detail(a,tenant,job.instanceId())).executionState());
                failures.add(job.instanceId());
            }
        }
        sessions.logout(token);
        var identities=mapper.readTree(Files.readString(credentials));
        var object=(tools.jackson.databind.node.ObjectNode)identities;
        object.put("managementEmail",email);object.put("managementPassword",password);
        Files.writeString(credentials,mapper.writeValueAsString(object));
        Files.writeString(fixture,mapper.writeValueAsString(Map.ofEntries(
            Map.entry("sha",System.getenv("GITHUB_SHA")),Map.entry("tenant",tenant),Map.entry("user",user),
            Map.entry("role",role),Map.entry("worker",worker),Map.entry("calendar",calendar),
            Map.entry("month",month.toString()),Map.entry("order",order),Map.entry("event",event),
            Map.entry("failedOld",failures.get(0)),Map.entry("failedNew",failures.get(1)))),
            java.nio.file.StandardOpenOption.CREATE_NEW);
        System.out.println("RM_MANAGEMENT_RUNTIME_FIXTURE_SEEDED");
    }

    /** CI-only provider accounts; actual owner services create all business state. */
    @Test void seedOidcTlsRuntimePg() throws Exception {
        ciOnly();
        var oidcFile=Path.of("target/rm-url-oidc-credentials.json");
        var jwksFile=Path.of("target/rm-url-oidc-jwks.json");
        assertFalse(Files.exists(oidcFile)); assertFalse(Files.exists(jwksFile));
        String adminEmail="tls-oidc-admin-"+UUID.randomUUID()+"@example.kz";
        String password=UUID.randomUUID().toString()+UUID.randomUUID();
        var emails=ctx.getBean(EmailIdentityService.class);
        var crypto=ctx.getBean(EmailIdentityCrypto.class);
        NativeTlsIdentityFixture.register(emails,crypto,jdbc,adminEmail,password);
        String session=sessions.login(adminEmail,password).token();
        UUID tenant=UUID.randomUUID(),foreignTenant=UUID.randomUUID();
        String staffSubject="tls-oidc-staff-"+UUID.randomUUID(),buyerSubject="tls-oidc-buyer-"+UUID.randomUUID();
        UUID staffId=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),staffSubject,"TLS OIDC staff")).getId();
        UUID buyerId=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),buyerSubject,"TLS OIDC buyer")).getId();
        try(var issuer=SignedJwtTestAuthority.start()){
            long expires=java.time.Instant.now().plusSeconds(1800).getEpochSecond();
            var trusted=SignedJwtTestAuthority.SigningKey.TRUSTED;
            String staffToken=issuer.issue(staffSubject,"Bearer",SignedJwtTestAuthority.ISSUER,
                SignedJwtTestAuthority.AUDIENCE,expires,trusted,null,null,null);
            String buyerToken=issuer.issue(buyerSubject,"Bearer",SignedJwtTestAuthority.ISSUER,
                SignedJwtTestAuthority.AUDIENCE,expires,trusted,null,null,null);
            var resolver=new OidcActorResolver(issuer.decoder(),users);
            var staff=resolver.resolve(staffToken);var buyer=resolver.resolve(buyerToken);
            assertEquals(staffId,staff.userId());assertEquals(buyerId,buyer.userId());
            VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,staff,"tls-oidc-"+UUID.randomUUID()+"@example.kz");
            VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,buyer,"tls-oidc-"+UUID.randomUUID()+"@example.kz");
            var onboard=ctx.getBean(SelfServiceTenantOnboardingService.class);
            sessions.withActor(session,a->onboard.createFirstTenant(a,tenant,"OIDC TLS LLP","OIDC TLS","KZ"));
            sessions.withActor(session,a->onboard.createAdditionalTenant(a,foreignTenant,"OIDC Foreign LLP","OIDC Foreign","KZ"));
            sessions.withActor(session,a->ctx.getBean(TenantCurrencyPolicyService.class).initialize(a,tenant));
            var enrollment=ctx.getBean(TenantMemberEnrollmentService.class);
            var tx=new org.springframework.transaction.support.TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));
            var invite=tx.execute(status->sessions.withActorAndAccounts(session,Set.of(staffId),
                a->enrollment.inviteVersioned(a,tenant,staffId)));
            assertNotNull(invite);
            enrollment.acceptVersioned(staff,tenant,invite.invitationId(),invite.generation(),invite.rowVersion());
            UUID role=sessions.withActor(session,a->{
                UUID id=roles.createRole(a,tenant,"TLS_OIDC","OIDC TLS staff").id();
                for(var perm:List.of(DomainPermission.CRM_READ,DomainPermission.CRM_WRITE,DomainPermission.CRM_PII_READ,
                    DomainPermission.FILES_READ,DomainPermission.FILES_UPLOAD,DomainPermission.FILES_ATTACH,
                    DomainPermission.FILES_DETACH,DomainPermission.SALES_ORDER_READ,DomainPermission.SALES_ORDER_CONFIRM,
                    DomainPermission.SALES_ORDER_FULFILL,DomainPermission.INVENTORY_RESERVE,DomainPermission.INVENTORY_FULFILL,
                    DomainPermission.INVENTORY_RECEIVE,DomainPermission.ORGANIZATION_LOCATION_WRITE,
                    DomainPermission.CATALOG_READ,DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_PRICE_MANAGE,
                    DomainPermission.CATALOG_PUBLISH,DomainPermission.STOREFRONT_OFFER_MANAGE,DomainPermission.STOREFRONT_OFFER_PUBLISH))
                    roles.grant(a,tenant,id,perm);
                return id;
            });
            tx.executeWithoutResult(status->sessions.withActorAndAccounts(session,Set.of(staffId),a->{
                roles.assign(a,tenant,staffId,role);return null;
            }));
            var catalog=ctx.getBean(kz.rm.catalog.CatalogItemService.class);
            var item=catalog.createDraft(staff,tenant,"TLS-"+UUID.randomUUID(),kz.rm.catalog.CatalogItem.Kind.PRODUCT,
                "ru","TLS product",null);
            item=catalog.addPriceRevision(staff,tenant,item.id(),new BigDecimal("100"),"KZT",
                java.time.Instant.now().minusSeconds(1),item.rowVersion());
            item=catalog.publish(staff,tenant,item.id(),item.rowVersion());
            var stores=ctx.getBean(kz.rm.storefront.StorefrontManagementService.class);
            var store=stores.createDraft(staff,tenant,"oidc-tls-"+UUID.randomUUID());
            stores.publish(staff,tenant,store.id(),store.rowVersion());
            var offers=ctx.getBean(kz.rm.storefront.StorefrontOfferService.class);
            var offer=offers.createDraft(staff,tenant,item.id(),"TLS product",new BigDecimal("100"),"KZT");
            offer=offers.publish(staff,tenant,offer.id(),offer.rowVersion());
            String publicRef=ctx.getBean(kz.rm.storefront.PublishedOfferQrService.class)
                .issueOrGet(staff,tenant,offer.id(),offer.rowVersion(),"TLS_OIDC_"+UUID.randomUUID()).publicRef();
            UUID order=ctx.getBean(kz.rm.autoorder.PublishedQrCheckoutService.class)
                .checkoutVerified(buyer,publicRef,1,offer.rowVersion(),offer.unitPrice(),"KZT","tls_oidc_"+UUID.randomUUID()).order().orderId();
            assertEquals(1L,jdbc.queryForObject(
                "SELECT count(*) FROM crm.sales_order WHERE tenant_id=? AND id=? AND buyer_user_id=? AND status='PLACED'",
                Long.class,tenant,order,buyerId));
            UUID customer=ctx.getBean(kz.rm.crm.AuthenticatedCrmCommands.class)
                .createCompany(staff,tenant,"TLS OIDC customer",null).id();
            byte[] pdf="%PDF-1.4\n1 0 obj\n<< >>\nendobj\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            var intent=ctx.getBean(kz.rm.files.AuthenticatedFilesCommands.class)
                .begin(staff,tenant,"application/pdf",pdf.length,"tls_oidc_"+UUID.randomUUID());
            var uploaded=ctx.getBean(kz.rm.files.FileUploadCompletionService.class)
                .acceptAndComplete(staff,tenant,intent.fileId(),new java.io.ByteArrayInputStream(pdf));
            assertEquals("AVAILABLE",uploaded.state());assertEquals("CLEAN",uploaded.scanStatus());
            UUID attachment=ctx.getBean(kz.rm.files.AuthenticatedFilesAttachments.class)
                .attachCustomer(staff,tenant,intent.fileId(),customer,"DOCUMENT");
            String digest=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(pdf));
            assertEquals("AVAILABLE|CLEAN|"+digest+"|"+pdf.length+"|RUSTFS|ACTIVE",jdbc.queryForObject("""
                SELECT f.state||'|'||f.scan_status||'|'||f.sha256||'|'||f.size_bytes||'|'||s.provider||'|'||s.state
                FROM crm.file_object f JOIN crm.file_storage s ON s.tenant_id=f.tenant_id AND s.file_id=f.id
                WHERE f.tenant_id=? AND f.id=? AND s.state='ACTIVE'
                """,String.class,tenant,intent.fileId()));
            assertEquals(1L,jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND id=? AND file_id=?
                AND owner_type='CRM_CUSTOMER' AND owner_id=? AND detached_at IS NULL
                """,Long.class,tenant,attachment,intent.fileId(),customer));
            var secrets=mapper.createObjectNode();
            secrets.put("sha",System.getenv("GITHUB_SHA"));
            secrets.put("tenant",tenant.toString());secrets.put("foreignTenant",foreignTenant.toString());
            secrets.put("role",role.toString());secrets.put("order",order.toString());
            secrets.put("item",item.id().toString());secrets.put("offer",offer.id().toString());
            secrets.put("publicOffer",publicRef);
            // Each hostname receives independent STANDARD orders and an actual
            // warehouse stock receipt. The QR order above stays PLACED and proof-gated.
            var standard=secrets.putObject("standard");
            var locations=ctx.getBean(kz.rm.organization.AuthenticatedOrganizationLocations.class);
            var scopes=ctx.getBean(WarehouseStaffScopeService.class);
            var inventory=ctx.getBean(kz.rm.inventory.AuthenticatedInventoryCommands.class);
            var checkout=ctx.getBean(AutoOrderService.class);
            String kato=jdbc.queryForObject("""
                SELECT code FROM public.ref_kato_territory
                WHERE is_deleted=FALSE AND territory_type IN ('OBLAST','REPUBLICAN_CITY')
                  AND parent_source_id IS NULL AND semantic_release IS NOT NULL
                  AND length(code)=9 ORDER BY code LIMIT 1
                """,String.class);
            assertNotNull(kato);
            for(String phase:List.of("old","new")){
                UUID warehouse=locations.create(staff,tenant,kz.rm.organization.OrganizationLocationEntity.Type.WAREHOUSE,
                    "OIDC TLS "+phase,kato,"Qualification warehouse").id();
                tx.executeWithoutResult(status->sessions.withActorAndAccounts(session,Set.of(staffId),a->{
                    scopes.assign(a,tenant,warehouse,staffId);return null;
                }));
                inventory.receive(staff,tenant,warehouse,item.id(),"oidc_receipt_"+UUID.randomUUID(),BigDecimal.ONE);
                UUID standardOrder=checkout.checkout(store.slug(),"tls-standard-"+UUID.randomUUID()+"@example.kz",
                    "oidc_standard_"+UUID.randomUUID(),List.of(new AutoOrderService.Line(offer.id(),1))).order().orderId();
                UUID competingOrder=checkout.checkout(store.slug(),"tls-competing-"+UUID.randomUUID()+"@example.kz",
                    "oidc_competing_"+UUID.randomUUID(),List.of(new AutoOrderService.Line(offer.id(),1))).order().orderId();
                assertEquals(2L,jdbc.queryForObject("""
                    SELECT count(*) FROM crm.sales_order
                    WHERE tenant_id=? AND id IN (?,?) AND status='PLACED' AND fulfillment_mode='STANDARD'
                    """,Long.class,tenant,standardOrder,competingOrder));
                var balance=jdbc.queryForMap("""
                    SELECT on_hand,reserved FROM crm.inv_stock_balance
                    WHERE tenant_id=? AND location_id=? AND item_id=?
                    """,tenant,warehouse,item.id());
                assertEquals(0,BigDecimal.ONE.compareTo((BigDecimal)balance.get("on_hand")));
                assertEquals(0,BigDecimal.ZERO.compareTo((BigDecimal)balance.get("reserved")));
                var phaseFixture=standard.putObject(phase);
                phaseFixture.put("warehouse",warehouse.toString());
                phaseFixture.put("order",standardOrder.toString());
                phaseFixture.put("competing",competingOrder.toString());
            }
            secrets.put("attachment",attachment.toString());secrets.put("file",intent.fileId().toString());
            secrets.put("size",pdf.length);secrets.put("digest",digest);
            secrets.put("staff",staffToken);secrets.put("buyer",buyerToken);
            var invalid=secrets.putObject("invalid");
            invalid.put("issuer",issuer.issue(staffSubject,"Bearer","https://foreign-issuer.example.test",
                SignedJwtTestAuthority.AUDIENCE,expires,trusted,null,null,null));
            invalid.put("audience",issuer.issue(staffSubject,"Bearer",SignedJwtTestAuthority.ISSUER,
                "foreign-api",expires,trusted,null,null,null));
            invalid.put("expired",issuer.issue(staffSubject,"Bearer",SignedJwtTestAuthority.ISSUER,
                SignedJwtTestAuthority.AUDIENCE,java.time.Instant.now().minusSeconds(300).getEpochSecond(),trusted,null,null,null));
            invalid.put("idToken",issuer.issue(staffSubject,"ID",SignedJwtTestAuthority.ISSUER,
                SignedJwtTestAuthority.AUDIENCE,expires,trusted,null,null,null));
            invalid.put("signature",issuer.issue(staffSubject,"Bearer",SignedJwtTestAuthority.ISSUER,
                SignedJwtTestAuthority.AUDIENCE,expires,SignedJwtTestAuthority.SigningKey.UNTRUSTED,null,null,null));
            try(var input=issuer.jwksUri().toURL().openStream()){
                Files.write(jwksFile,input.readAllBytes(),java.nio.file.StandardOpenOption.CREATE_NEW);
            }
            Files.createFile(oidcFile,java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
            Files.writeString(oidcFile,mapper.writeValueAsString(secrets));
        } finally { sessions.logout(session); }
        var identities=(tools.jackson.databind.node.ObjectNode)mapper.readTree(Files.readString(credentials));
        identities.put("oidcAdminEmail",adminEmail);identities.put("oidcAdminPassword",password);
        Files.writeString(credentials,mapper.writeValueAsString(identities));
        System.out.println("RM_OIDC_RUNTIME_FIXTURE_SEEDED");
    }

    @Test void completeTlsRegisteredJobsPg() throws Exception {
        ciOnly();
        var seed=mapper.readTree(Files.readString(fixture));
        assertEquals(System.getenv("GITHUB_SHA"),seed.path("sha").asText());
        var state=mapper.readTree(Files.readString(Path.of(System.getProperty("rm.management.runtime.state"))));
        UUID tenant=UUID.fromString(seed.path("tenant").asText());
        UUID worker=UUID.fromString(seed.path("worker").asText());
        UUID registered=UUID.fromString(state.path("registeredJob").asText());
        UUID retried=UUID.fromString(seed.path("failedOld").asText());
        var results=mapper.createObjectNode();
        var manager=ctx.getBean(PlatformTransactionManager.class);
        var executor=new ReportJobWorker(admission,ctx.getBean(AuthorizedAnalyticalReadService.class),jdbc,manager,
            new ReportPublicationLifecycle(jdbc,ctx.getBean(ReportFilePublicationGate.class),manager));
        try(var issuer=new JourneySignedActorFixture()){
            var service=issuer.resolveReportService(jdbc,users,worker,JourneySignedActorFixture.ServiceToken.VALID);
            for(UUID instance:List.of(registered,retried)){
                var claim=admission.claim(service,tenant,instance,300).orElseThrow();
                assertEquals(instance.equals(retried)?2L:1L,claim.token());
                var rendered=executor.prepare(claim);
                var receipt=executor.executeClaim(claim,ctx.getBean(TrustedReportUpload.class));
                assertEquals(instance,receipt.instanceId());
                assertEquals(rendered.sha256(),receipt.sha256());
                assertTrue(admission.claim(service,tenant,instance,300).isEmpty());
                String storage=jdbc.queryForObject("""
                    SELECT f.state||'|'||f.scan_status||'|'||s.provider||'|'||s.state
                    FROM crm.file_object f JOIN crm.file_storage s ON s.tenant_id=f.tenant_id AND s.file_id=f.id
                    WHERE f.tenant_id=? AND f.id=? AND s.state='ACTIVE'
                    """,String.class,tenant,receipt.fileId());
                assertEquals("AVAILABLE|CLEAN|RUSTFS|ACTIVE",storage);
                assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_publication WHERE tenant_id=? AND instance_id=?",
                    Long.class,tenant,instance));
                var result=results.putObject(instance.toString());
                result.put("sha256",receipt.sha256());result.put("size",rendered.size());
                result.put("file",receipt.fileId().toString());
            }
        }
        Files.writeString(Path.of(System.getProperty("rm.management.runtime.completion")),mapper.writeValueAsString(results),
            java.nio.file.StandardOpenOption.CREATE_NEW);
        System.out.println("RM_MANAGEMENT_RUNTIME_REAL_REPORT_PUBLICATION_PASS");
    }
}
