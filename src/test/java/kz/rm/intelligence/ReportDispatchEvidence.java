package kz.rm.intelligence;

import jakarta.servlet.http.Cookie;
import kz.rm.evt.ReportEventDiscovery;
import kz.rm.evt.ReportInAppDispatch;
import kz.rm.files.*;
import kz.rm.iam.*;
import kz.rm.organization.TenantCurrencyPolicyService;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Uses a real R02 publication, a signed discovery worker and two native sessions. */
public final class ReportDispatchEvidence {
    private ReportDispatchEvidence() {}

    public static void verify(ApplicationContext ctx, MockMvc mvc, Cookie ownerCookie, Cookie readerCookie, Cookie csrf, String origin) throws Exception {
        var jdbc = ctx.getBean(JdbcTemplate.class);
        var manager = ctx.getBean(PlatformTransactionManager.class);
        var sessions = ctx.getBean(NativeSessionService.class);
        var roles = ctx.getBean(VerifiedTenantRoleCommands.class);
        var users = ctx.getBean(UserAccountRepository.class);
        var auth = ctx.getBean(TenantAuthorization.class);
        var tenant = UUID.randomUUID();
        var operatorId = users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(), "report-op-"+tenant, "Report operator")).getId();
        var workerId = users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(), "report-worker-"+tenant, "Report worker")).getId();
        var reportWorkerId = users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(), "report-execution-"+tenant, "Report execution worker")).getId();
        var readerId = sessions.withActor(readerCookie.getValue(), VerifiedActor::userId);
        var organizationId = sessions.withActor(ownerCookie.getValue(), owner -> {
            var onboarded = ctx.getBean(SelfServiceTenantOnboardingService.class)
                .createFirstTenant(owner, tenant, "Report qualification LLP", "Reporting", "KZ");
            return onboarded.organizationId();
        });
        // Synthetic membership fixtures, grants and current admission through the owner services.
        for (var id : List.of(operatorId, workerId, readerId, reportWorkerId))
            ctx.getBean(OrganizationMembershipRepository.class).saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(), organizationId, id, OrganizationMembershipEntity.Role.MEMBER));
        assertEquals(1, jdbc.update("UPDATE public.iam_user_account SET principal_kind='SERVICE' WHERE id=?",workerId));
        assertEquals(1, jdbc.update("UPDATE public.iam_user_account SET principal_kind='SERVICE' WHERE id=?",reportWorkerId));
        var readerRole = sessions.withActor(ownerCookie.getValue(), owner -> {
            var operatorRole = roles.createRole(owner, tenant, "REPORT_OPERATOR", "Reporting operator").id();
            for (var p : List.of(DomainPermission.REPORT_GENERATE, DomainPermission.FILES_ATTACH,
                    DomainPermission.FILES_UPLOAD, DomainPermission.REPORT_READ, DomainPermission.FILES_READ,
                    DomainPermission.SALES_ORDER_READ, DomainPermission.EVT_POLICY_MANAGE, DomainPermission.EVT_INAPP_QUALIFY,
                    DomainPermission.EVT_INBOX_READ))
                roles.grant(owner, tenant, operatorRole, p);
            roles.assign(owner, tenant, operatorId, operatorRole);
            var workerRole = roles.createRole(owner, tenant, "REPORT_WORKER", "Report discovery").id();
            roles.grant(owner, tenant, workerRole, DomainPermission.EVT_WORKER_DISCOVER);
            roles.assign(owner, tenant, workerId, workerRole);
            var role = roles.createRole(owner, tenant, "REPORT_READER", "Report recipient").id();
            for (var p : List.of(DomainPermission.REPORT_READ, DomainPermission.FILES_READ,
                    DomainPermission.SALES_ORDER_READ, DomainPermission.EVT_INBOX_READ))
                roles.grant(owner, tenant, role, p);
            roles.assign(owner, tenant, readerId, role);
            return role;
        });
        jdbc.update("INSERT INTO public.iam_evt_worker_scope(account_id,tenant_id,enabled) VALUES(?,?,true)",workerId,tenant);
        jdbc.update("INSERT INTO public.iam_report_worker_scope(account_id,tenant_id,enabled) VALUES(?,?,true)",reportWorkerId,tenant);
        var calendar = sessions.withActor(ownerCookie.getValue(), owner -> {
            ctx.getBean(TenantCurrencyPolicyService.class).initialize(owner, tenant);
            return ctx.getBean(CalendarPolicyService.class).append(owner, tenant, "Etc/UTC", 0).version();
        });
        qualifyAnalytics(mvc, tenant, calendar, readerCookie, csrf, origin);
        // Native registration owns no rendering, file IO or asynchronous principal.
        var requests=ctx.getBean(NativeReportRequestService.class);
        boolean managementHttp=ctx.getEnvironment().getProperty("rm.security.native.management-http-qualification-enabled",Boolean.class,false);
        String stagedRoot="/api/v1/tenants/"+tenant+"/reports";
        var month=LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).minusMonths(1);
        String requestKey="native-r02-"+tenant;
        assertThrows(SecurityException.class,()->sessions.withActor(readerCookie.getValue(),a->
            requests.register(a,tenant,calendar,month,requestKey)));
        sessions.withActor(ownerCookie.getValue(),owner->{
            for(var permission:List.of(DomainPermission.REPORT_GENERATE,DomainPermission.FILES_UPLOAD,DomainPermission.FILES_ATTACH))
                roles.grant(owner,tenant,readerRole,permission);
            return null;
        });
        assertThrows(IllegalStateException.class,()->sessions.withActor(readerCookie.getValue(),a->{
            requests.register(a,tenant,calendar,month,requestKey);
            throw new IllegalStateException("FORCED_NATIVE_ROLLBACK");
        }));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_instance WHERE tenant_id=? AND idempotency_key=?",
            Long.class,tenant,requestKey));
        if(managementHttp){
            String payload=new tools.jackson.databind.ObjectMapper().writeValueAsString(java.util.Map.of(
                "reportCode","RM-R02","calendarVersion",calendar,"lastClosedMonth",month.toString(),"requestKey",requestKey));
            mvc.perform(get(stagedRoot+"/templates").secure(true).cookie(readerCookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reportCode").value("RM-R02")).andExpect(header().string("Cache-Control","no-store"));
            System.out.println("RM-MGMT-HTTP rmReportTemplates");
            var first=mvc.perform(post(stagedRoot+"/jobs").secure(true).cookie(readerCookie,csrf)
                .header("Origin",origin).header("X-RM-CSRF",csrf.getValue()).contentType("application/json").content(payload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stage").value("REGISTERED"))
                .andReturn().getResponse().getContentAsString();
            var second=mvc.perform(post(stagedRoot+"/jobs").secure(true).cookie(readerCookie,csrf)
                .header("Origin",origin).header("X-RM-CSRF",csrf.getValue()).contentType("application/json").content(payload))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertEquals(first,second);
            assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_instance WHERE tenant_id=? AND idempotency_key=?",
                Long.class,tenant,requestKey));
            System.out.println("RM-MGMT-HTTP rmReportJobRegister");
        }
        var admitted=sessions.withActor(readerCookie.getValue(),a->requests.register(a,tenant,calendar,month,requestKey));
        assertEquals(NativeReportRequestService.Stage.REGISTERED,admitted.stage());
        assertEquals(admitted,sessions.withActor(readerCookie.getValue(),a->requests.register(a,tenant,calendar,month,requestKey)));
        assertEquals(admitted,sessions.withActor(readerCookie.getValue(),a->requests.status(a,tenant,calendar,month,requestKey)));
        assertEquals("RM-R02",sessions.withActor(readerCookie.getValue(),a->requests.templates(a,tenant)).getFirst().reportCode());
        if(managementHttp){
            mvc.perform(get(stagedRoot+"/jobs").secure(true).cookie(readerCookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].instanceId").value(admitted.instanceId().toString()));
            System.out.println("RM-MGMT-HTTP rmReportJobs");
            mvc.perform(get(stagedRoot+"/jobs/"+admitted.instanceId()).secure(true).cookie(readerCookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.executionState").value("NOT_CLAIMED"));
            System.out.println("RM-MGMT-HTTP rmReportJobDetail");
            mvc.perform(get(stagedRoot+"/jobs").secure(true)).andExpect(status().isUnauthorized());
            mvc.perform(get(stagedRoot+"/jobs").secure(true).cookie(readerCookie).param("limit","101")).andExpect(status().isBadRequest());
            mvc.perform(get("/api/v1/tenants/"+UUID.randomUUID()+"/reports/jobs").secure(true).cookie(readerCookie)).andExpect(status().isForbidden());
            mvc.perform(post(stagedRoot+"/jobs").secure(true).cookie(readerCookie,csrf)
                .header("Origin",origin).header("X-RM-CSRF",csrf.getValue()).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
            mvc.perform(post(stagedRoot+"/jobs/"+admitted.instanceId()+"/retry").secure(true).cookie(readerCookie,csrf)
                .header("Origin",origin).header("X-RM-CSRF",csrf.getValue())).andExpect(status().isConflict());
            mvc.perform(get(stagedRoot+"/jobs/"+admitted.instanceId()+"/unknown").secure(true).cookie(readerCookie)).andExpect(status().isForbidden());
            mvc.perform(post(stagedRoot+"/jobs").secure(true).cookie(readerCookie).header("Origin",origin)
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
            mvc.perform(post(stagedRoot+"/jobs").secure(true).cookie(readerCookie,csrf)
                .header("Origin","https://foreign.example.test").header("X-RM-CSRF",csrf.getValue())
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        }else{
            for(String suffix:List.of("/templates","/jobs","/jobs/"+admitted.instanceId())){
                mvc.perform(get(stagedRoot+suffix).secure(true).cookie(readerCookie)).andExpect(status().isForbidden());
            }
            mvc.perform(post(stagedRoot+"/jobs")
                .secure(true).cookie(readerCookie,csrf).header("Origin",origin).header("X-RM-CSRF",csrf.getValue())
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
            mvc.perform(post(stagedRoot+"/jobs/"+admitted.instanceId()+"/retry")
                .secure(true).cookie(readerCookie,csrf).header("Origin",origin).header("X-RM-CSRF",csrf.getValue()))
                .andExpect(status().isForbidden());
        }
        // EVT candidate stays closed in both Reporting contexts.
        String evtRoot="/api/v1/tenants/"+tenant+"/evt/policies";
        String evtRule=evtRoot+"/"+UUID.randomUUID();
        for(String path:List.of(evtRoot,evtRoot+"/catalog",evtRule,evtRule+"/history"))
            mvc.perform(get(path).secure(true).cookie(readerCookie)).andExpect(status().isForbidden());
        for(String path:List.of(evtRoot,evtRule+"/preview"))
            mvc.perform(post(path).secure(true).cookie(readerCookie,csrf).header("Origin",origin)
                .header("X-RM-CSRF",csrf.getValue()).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        for(String path:List.of(evtRule,evtRule+"/state"))
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path).secure(true)
                .cookie(readerCookie,csrf).header("Origin",origin).header("X-RM-CSRF",csrf.getValue())
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        var job=sessions.withActor(readerCookie.getValue(),a->requests.detail(a,tenant,admitted.instanceId()));
        assertEquals(NativeReportRequestService.ExecutionState.NOT_CLAIMED,job.executionState());
        assertEquals(admitted.instanceId(),job.instanceId());
        assertEquals(calendar,job.calendarVersion());
        assertEquals(month,job.lastClosedMonth());
        assertEquals(admitted.stage(),job.stage());
        // Same authenticated owner, concurrent retries of one logical request.
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try{
            var start=new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<NativeReportRequestService.RequestStatus> retry=()->{
                start.await();
                return sessions.withActor(readerCookie.getValue(),a->
                    requests.register(a,tenant,calendar,month,requestKey+"-second"));
            };
            var first=pool.submit(retry);var second=pool.submit(retry);start.countDown();
            assertEquals(first.get(30,java.util.concurrent.TimeUnit.SECONDS),second.get(30,java.util.concurrent.TimeUnit.SECONDS));
        }finally{pool.shutdownNow();}
        var page=sessions.withActor(readerCookie.getValue(),a->requests.list(a,tenant,null,1));
        assertEquals(1,page.items().size());assertNotNull(page.nextAfterInstanceId());
        var next=sessions.withActor(readerCookie.getValue(),a->requests.list(a,tenant,page.nextAfterInstanceId(),1));
        assertEquals(1,next.items().size());assertNull(next.nextAfterInstanceId());
        assertNotEquals(page.items().getFirst().instanceId(),next.items().getFirst().instanceId());
        assertEquals(2L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_request_provenance WHERE tenant_id=? AND requester_id=?",
            Long.class,tenant,readerId));
        assertThrows(IllegalArgumentException.class,()->sessions.withActor(readerCookie.getValue(),a->requests.list(a,tenant,null,101)));
        assertThrows(SecurityException.class,()->sessions.withActor(readerCookie.getValue(),a->requests.detail(a,tenant,UUID.randomUUID())));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "UPDATE reporting.int_report_request_provenance SET last_closed_month=? WHERE tenant_id=? AND instance_id=?",
            month.minusMonths(1),tenant,admitted.instanceId()));
        assertThrows(SecurityException.class,()->sessions.withActor(readerCookie.getValue(),a->
            requests.status(a,tenant,calendar,month.minusMonths(1),requestKey)));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_request_attempt WHERE tenant_id=? AND instance_id=?",
            Long.class,tenant,admitted.instanceId()));
        sessions.withActor(ownerCookie.getValue(),owner->{
            for(var permission:List.of(DomainPermission.REPORT_GENERATE,DomainPermission.FILES_UPLOAD,DomainPermission.FILES_ATTACH))
                roles.revoke(owner,tenant,readerRole,permission);
            return null;
        });
        assertThrows(SecurityException.class,()->sessions.withActor(readerCookie.getValue(),a->
            requests.status(a,tenant,calendar,month,requestKey)));
        if(managementHttp){
            for(String suffix:List.of("/templates","/jobs","/jobs/"+admitted.instanceId()))
                mvc.perform(get(stagedRoot+suffix).secure(true).cookie(readerCookie)).andExpect(status().isForbidden());
            mvc.perform(post(stagedRoot+"/jobs/"+admitted.instanceId()+"/retry").secure(true).cookie(readerCookie,csrf)
                .header("Origin",origin).header("X-RM-CSRF",csrf.getValue())).andExpect(status().isForbidden());
        }
        assertThrows(SecurityException.class,()->sessions.withActor(readerCookie.getValue(),a->requests.list(a,tenant,null,10)));
        assertThrows(SecurityException.class,()->sessions.withActor(readerCookie.getValue(),a->requests.detail(a,tenant,admitted.instanceId())));
        try (var issuer = new JourneySignedActorFixture()) {
            var operator = issuer.resolve(jdbc, users, operatorId);
            var worker = issuer.resolveEvtService(jdbc, users, workerId, JourneySignedActorFixture.ServiceToken.VALID);
            var materializer = new SalesReportMaterializer(ctx.getBean(AuthorizedAnalyticalReadService.class), jdbc, manager);
            var report = materializer.prepareFile(operator, tenant, calendar,
                LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).minusMonths(1), "dispatch-"+tenant);
            var lifecycle = new ReportPublicationLifecycle(jdbc, ctx.getBean(ReportFilePublicationGate.class), manager);
            var uploader = ReportUploadQualificationEvidence.uploaderFor(ctx, report);
            var publication = materializer.materializeAndPublish(operator,tenant,calendar,
                LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).minusMonths(1),"dispatch-"+tenant,
                uploader,lifecycle,UUID.randomUUID());
            // Reconstruct the owner components after a lost response. No second
            // publication, consumer, intent or attachment may be created.
            var restarted = new SalesReportMaterializer(ctx.getBean(AuthorizedAnalyticalReadService.class),jdbc,manager);
            assertEquals(publication,restarted.materializeAndPublish(operator,tenant,calendar,
                LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).minusMonths(1),"dispatch-"+tenant,
                ReportUploadQualificationEvidence.uploaderFor(ctx,report),
                new ReportPublicationLifecycle(jdbc,ctx.getBean(ReportFilePublicationGate.class),manager),UUID.randomUUID()));
            assertEquals(report.instance(),publication.instanceId());
            assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_publication WHERE tenant_id=? AND instance_id=?",
                Long.class,tenant,report.instance()));
            assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_file_intent WHERE tenant_id=? AND instance_id=?",
                Long.class,tenant,report.instance()));
            assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_consumer WHERE tenant_id=? AND instance_id=?",
                Long.class,tenant,report.instance()));
            assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=?",
                Long.class,tenant,publication.fileId()));
            UUID event = publication.eventId();
            var dispatch = new ReportInAppDispatch(jdbc, auth, ctx.getBean(PublishedReportAccess.class), manager);
            assertThrows(SecurityException.class, () -> dispatch.approve(operator, tenant, event, readerId));
            var discovery = new ReportEventDiscovery(jdbc, auth, manager);
            assertEquals(event, discovery.step(worker, tenant).orElseThrow().eventId());
            assertTrue(discovery.step(worker, tenant).isEmpty());
            assertTrue(dispatch.deliver(operator, tenant, event, readerId).isEmpty());
            assertTrue(dispatch.approve(operator, tenant, event, readerId));
            assertTrue(dispatch.approve(operator, tenant, event, readerId));
            assertTrue(dispatch.readNative(sessions, readerCookie.getValue(), tenant, event).isEmpty());
            kz.rm.evt.ReportDispatchCrashWorker.qualify(jdbc, tenant, event, operatorId, readerId);
            assertEquals(report.instance(), dispatch.readNative(sessions, readerCookie.getValue(), tenant, event).orElseThrow().instanceId());
            assertTrue(dispatch.read(operator, tenant, event).isEmpty());
            kz.rm.evt.ReportDispatchCrashWorker.concurrentFirstDelivery(jdbc, dispatch, operator, tenant, event);
            String root = "/api/v1/tenants/"+tenant;
            String detail = root+"/reports/"+report.instance();
            mvc.perform(get(root+"/reports").secure(true).cookie(readerCookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].instanceId").value(report.instance().toString()));
            mvc.perform(get(detail).secure(true).cookie(readerCookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$.reportCode").value("RM-R02"));
            var radar = new tools.jackson.databind.ObjectMapper().readTree(
                mvc.perform(get(root+"/radar/reports").secure(true).cookie(readerCookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$.signals[0].target.instanceId").value(report.instance().toString()))
                .andReturn().getResponse().getContentAsString());
            var target=radar.path("signals").get(0).path("target");
            String targetDetail="/api/v1/tenants/"+target.path("tenantId").asText()+"/reports/"+target.path("instanceId").asText();
            assertEquals(detail,targetDetail);
            var urls=ctx.getBean(kz.rm.url.PublicUrlResolver.class);
            var fileUrls=ctx.getBean(kz.rm.url.FileUrlResolver.class);
            var detailResponse=mvc.perform(get(fileUrls.reportDetail(tenant,report.instance())).secure(true).cookie(readerCookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reportCode").value("RM-R02"))
                .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse();
            String expectedLink="<"+urls.baseUrl()+targetDetail+"/content>; rel=\"enclosure\"";
            assertEquals(java.util.List.of(expectedLink),detailResponse.getHeaders("Link"));
            String actualLink=detailResponse.getHeader("Link");
            var downloadUri=java.net.URI.create(actualLink.substring(1,actualLink.indexOf('>')));
            assertEquals(fileUrls.report(tenant,report.instance()),downloadUri);
            try(var expected=report.open()){
                mvc.perform(get(downloadUri).secure(true).cookie(readerCookie)).andExpect(status().isOk())
                    .andExpect(content().bytes(expected.readAllBytes()));
            }
            mvc.perform(get(downloadUri).secure(true)).andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Link"));
            // FAS route-level negative and pagination evidence on the existing real publication.
            var foreignRoot = "/api/v1/tenants/"+UUID.randomUUID();
            for(String suffix : List.of("/reports","/reports/"+report.instance(),
                    "/reports/"+report.instance()+"/content","/radar/reports")){
                mvc.perform(get(root+suffix).secure(true)).andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(jsonPath("$.status").value(401)).andExpect(jsonPath("$.code").isString());
                mvc.perform(get(root+suffix).secure(true).header("Authorization","Bearer invalid"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
                mvc.perform(get(foreignRoot+suffix).secure(true).cookie(readerCookie))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(jsonPath("$.status").value(403)).andExpect(jsonPath("$.code").isString());
            }
            for(String suffix : List.of("/reports","/radar/reports")){
                String collection = suffix.equals("/reports")?"items":"signals";
                mvc.perform(get(root+suffix).secure(true).cookie(readerCookie)
                    .param("reportCode","RM-R02").param("limit","1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$."+collection+".length()").value(1));
                mvc.perform(get(root+suffix).secure(true).cookie(readerCookie)
                    .param("afterInstanceId",report.instance().toString()))
                    .andExpect(status().isBadRequest());
                mvc.perform(get(root+suffix).secure(true).cookie(readerCookie).param("limit","0"))
                    .andExpect(status().isBadRequest());
                mvc.perform(get(root+suffix).secure(true).cookie(readerCookie).param("limit","101"))
                    .andExpect(status().isBadRequest());
                mvc.perform(get(root+suffix).secure(true).cookie(readerCookie).param("reportCode","RM-R99"))
                    .andExpect(status().isBadRequest());
                var published = jdbc.queryForObject("""
                    SELECT published_at FROM reporting.int_report_publication
                    WHERE tenant_id=? AND instance_id=?
                    """,(rs,n)->rs.getObject(1,java.time.OffsetDateTime.class),tenant,report.instance());
                mvc.perform(get(root+suffix).secure(true).cookie(readerCookie)
                    .param("afterPublishedAt",published.toString()).param("afterInstanceId",report.instance().toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$."+collection+".length()").value(0));
            }
            String missing = root+"/reports/"+UUID.randomUUID();
            mvc.perform(get(missing).secure(true).cookie(readerCookie)).andExpect(status().isForbidden());
            mvc.perform(get(missing+"/content").secure(true).cookie(readerCookie)).andExpect(status().isForbidden());
            mvc.perform(get(detail).secure(true).cookie(readerCookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.sha256").doesNotExist())
                .andExpect(jsonPath("$.storageKey").doesNotExist())
                .andExpect(jsonPath("$.fileId").doesNotExist());
            mvc.perform(get(root+"/radar/reports").secure(true).cookie(readerCookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.signals[0].target.tenantId").value(tenant.toString()))
                .andExpect(jsonPath("$.signals[0].kind").value("REPORT_READY"))
                .andExpect(jsonPath("$.signals[0].length()").value(5));
            try (var expected = report.open()) {
                byte[] expectedBytes=expected.readAllBytes();
                mvc.perform(get(detail+"/content").secure(true).cookie(readerCookie)).andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .andExpect(header().string("Cache-Control","no-store"))
                    .andExpect(header().string("Content-Disposition","attachment; filename=\"report.xlsx\""))
                    .andExpect(header().string("Content-Length",Integer.toString(expectedBytes.length)))
                    .andExpect(header().string("X-Content-Type-Options","nosniff"))
                    .andExpect(content().bytes(expectedBytes));
            }
            mvc.perform(get(detail+"/content").secure(true)).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/v1/tenants/"+UUID.randomUUID()+"/reports/"+report.instance()+"/content")
                .secure(true).cookie(readerCookie)).andExpect(status().isForbidden());
            sessions.withActor(ownerCookie.getValue(), owner -> {
                roles.revoke(owner, tenant, readerRole, DomainPermission.REPORT_READ);
                return null;
            });
            assertThrows(SecurityException.class, () -> dispatch.readNative(sessions, readerCookie.getValue(), tenant, event));
            for(String suffix : List.of("/reports","/reports/"+report.instance(),"/radar/reports"))
                mvc.perform(get(root+suffix).secure(true).cookie(readerCookie)).andExpect(status().isForbidden());

            mvc.perform(get(detail+"/content").secure(true).cookie(readerCookie)).andExpect(status().isForbidden());
            sessions.withActor(ownerCookie.getValue(), owner -> {
                roles.grant(owner, tenant, readerRole, DomainPermission.REPORT_READ);
                return null;
            });
            assertTrue(dispatch.readNative(sessions, readerCookie.getValue(), tenant, event).isPresent());
            mvc.perform(get(targetDetail).secure(true).cookie(readerCookie)).andExpect(status().isOk());
            // A second real publication, no notification required for catalog/Radar access.
            var second = materializer.prepareFile(operator, tenant, calendar,
                LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).minusMonths(1), "dispatch-second-"+tenant);
            assertNotEquals(report.instance(),second.instance());
            materializer.materializeAndPublish(operator,tenant,calendar,
                LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).minusMonths(1),"dispatch-second-"+tenant,
                ReportUploadQualificationEvidence.uploaderFor(ctx,second),lifecycle,UUID.randomUUID());
            var ordered=jdbc.query("""
                SELECT instance_id,published_at FROM reporting.int_report_publication
                WHERE tenant_id=? ORDER BY published_at DESC,instance_id DESC
                """,(rs,n)->new PublishedReportAccess.Cursor(rs.getObject(2,java.time.OffsetDateTime.class),
                    rs.getObject(1,UUID.class)),tenant);
            assertEquals(2,ordered.size());
            for(String suffix:List.of("/reports","/radar/reports")){
                String collection=suffix.equals("/reports")?"items":"signals";
                String idPath="$."+collection+"[0]"+(suffix.equals("/reports")?".instanceId":".target.instanceId");
                var firstPage=mvc.perform(get(root+suffix).secure(true).cookie(readerCookie).param("limit","1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$."+collection+".length()").value(1))
                    .andExpect(jsonPath(idPath).value(ordered.getFirst().instanceId().toString()))
                    .andExpect(jsonPath("$.next.instanceId").value(ordered.getFirst().instanceId().toString()))
                    .andReturn();
                var cursor=ctx.getBean(tools.jackson.databind.ObjectMapper.class)
                    .readTree(firstPage.getResponse().getContentAsString()).get("next");
                mvc.perform(get(root+suffix).secure(true).cookie(readerCookie).param("limit","1")
                    .param("afterPublishedAt",cursor.get("publishedAt").asText())
                    .param("afterInstanceId",cursor.get("instanceId").asText()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$."+collection+".length()").value(1))
                    .andExpect(jsonPath(idPath).value(ordered.getLast().instanceId().toString()))
                    .andExpect(jsonPath("$.next").doesNotExist());
            }
            // A real second workspace, owned by the original reader; original owner is not enrolled.
            UUID isolated=UUID.randomUUID();
            sessions.withActor(readerCookie.getValue(), reader->ctx.getBean(SelfServiceTenantOnboardingService.class)
                .createAdditionalTenant(reader,isolated,"Isolated report LLP","Isolated report","KZ"));
            String isolatedRoot="/api/v1/tenants/"+isolated;
            // Ownership is administrative, not an implicit operational RBAC grant.
            mvc.perform(get(isolatedRoot+"/reports").secure(true).cookie(readerCookie))
                .andExpect(status().isForbidden());
            sessions.withActor(readerCookie.getValue(), owner -> {
                var role = roles.createRole(owner, isolated, "REPORT_READER", "Report recipient").id();
                for (var permission : List.of(DomainPermission.REPORT_READ, DomainPermission.FILES_READ,
                        DomainPermission.SALES_ORDER_READ))
                    roles.grant(owner, isolated, role, permission);
                roles.assignOwnWorkingRole(owner, isolated, role);
                return null;
            });
            mvc.perform(get(isolatedRoot+"/reports").secure(true).cookie(readerCookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
            mvc.perform(get(isolatedRoot+"/radar/reports").secure(true).cookie(readerCookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.signals.length()").value(0));
            mvc.perform(get(isolatedRoot+"/reports/"+report.instance()).secure(true).cookie(readerCookie))
                .andExpect(status().isForbidden());
            mvc.perform(get(isolatedRoot+"/reports/"+report.instance()+"/content").secure(true).cookie(readerCookie))
                .andExpect(status().isForbidden());
            mvc.perform(get(isolatedRoot+"/reports").secure(true).cookie(ownerCookie))
                .andExpect(status().isForbidden());
            for(var permission:List.of(DomainPermission.REPORT_READ,DomainPermission.FILES_READ,DomainPermission.SALES_ORDER_READ)){
                kz.rm.files.ReportBinaryBoundaryEvidence.verify(ctx,readerCookie.getValue(),report,
                    ()->sessions.withActor(ownerCookie.getValue(),owner->{
                        roles.revoke(owner,tenant,readerRole,permission);return null;
                    }),
                    ()->sessions.withActor(ownerCookie.getValue(),owner->{
                        roles.grant(owner,tenant,readerRole,permission);return null;
                    }));
            }
            // Native registration does not provision an OIDC identity. A signed
            // JWT alone cannot authorize this requester; the separate Reporting
            // workload below is the actual execution path.
            var execution=new RegisteredReportExecution(jdbc,auth,ctx.getBean(AuthorizedAnalyticalReadService.class),manager);
            assertThrows(SecurityException.class,()->execution.prepare(operator,tenant,admitted.instanceId()));
            assertThrows(SecurityException.class,()->issuer.resolve(jdbc,users,readerId));
            sessions.withActor(ownerCookie.getValue(),owner->{
                for(var permission:List.of(DomainPermission.REPORT_GENERATE,DomainPermission.FILES_UPLOAD,DomainPermission.FILES_ATTACH))
                    roles.grant(owner,tenant,readerRole,permission);
                return null;
            });
            assertThrows(SecurityException.class,()->execution.prepare(operator,isolated,admitted.instanceId()));
            assertThrows(IllegalStateException.class,()->sessions.withActor(readerCookie.getValue(),a->
                execution.prepare(a,tenant,admitted.instanceId())));
            // Actual distinct workload identity, not a user principal or an EVT permit.
            var admission=ctx.getBean(ReportWorkerAdmission.class);
            var serviceActor=issuer.resolveReportService(jdbc,users,reportWorkerId,JourneySignedActorFixture.ServiceToken.VALID);
            assertThrows(SecurityException.class,()->issuer.resolveReportService(jdbc,users,reportWorkerId,JourneySignedActorFixture.ServiceToken.WRONG_CLIENT));
            assertThrows(SecurityException.class,()->admission.claim(worker,tenant,admitted.instanceId(),300));
            assertThrows(SecurityException.class,()->admission.candidates(serviceActor,isolated,null,1));
            assertTrue(admission.candidates(serviceActor,tenant,null,16).contains(admitted.instanceId()));
            var executor=new ReportJobWorker(admission,ctx.getBean(AuthorizedAnalyticalReadService.class),jdbc,manager,lifecycle);
            // Independent worker transactions contend for one durable lease.
            var contenders=java.util.concurrent.Executors.newFixedThreadPool(2);
            ReportWorkerAdmission.Permit firstClaim;
            try{
                var barrier=new java.util.concurrent.CountDownLatch(1);
                java.util.concurrent.Callable<java.util.Optional<ReportWorkerAdmission.Permit>> claim=()->{
                    barrier.await();return admission.claim(serviceActor,tenant,admitted.instanceId(),300);
                };
                var leftClaim=contenders.submit(claim);var rightClaim=contenders.submit(claim);barrier.countDown();
                var l=leftClaim.get(30,java.util.concurrent.TimeUnit.SECONDS);
                var r=rightClaim.get(30,java.util.concurrent.TimeUnit.SECONDS);
                assertTrue(l.isPresent()^r.isPresent());firstClaim=l.orElseGet(r::orElseThrow);
            }finally{contenders.shutdownNow();}
            assertEquals(NativeReportRequestService.ExecutionState.RUNNING,
                sessions.withActor(readerCookie.getValue(),a->requests.detail(a,tenant,admitted.instanceId())).executionState());
            assertThrows(ReportJobConflict.class,()->sessions.withActor(readerCookie.getValue(),a->requests.retry(a,tenant,admitted.instanceId())));
            // Fault injection: process disappears before doing work.
            jdbc.update("UPDATE reporting.int_report_execution SET lease_until=clock_timestamp()-interval '1 second' WHERE tenant_id=? AND instance_id=?",tenant,admitted.instanceId());
            assertThrows(SecurityException.class,()->executor.prepare(firstClaim));
            if(managementHttp){
                mvc.perform(post(stagedRoot+"/jobs/"+admitted.instanceId()+"/retry").secure(true).cookie(readerCookie,csrf)
                    .header("Origin",origin).header("X-RM-CSRF",csrf.getValue())).andExpect(status().isOk())
                    .andExpect(jsonPath("$.executionState").value("RETRY_PENDING"));
                System.out.println("RM-MGMT-HTTP rmReportJobRetry");
            }
            var pending=sessions.withActor(readerCookie.getValue(),a->requests.retry(a,tenant,admitted.instanceId()));
            assertEquals(NativeReportRequestService.ExecutionState.RETRY_PENDING,pending.executionState());
            assertEquals(pending,sessions.withActor(readerCookie.getValue(),a->requests.retry(a,tenant,admitted.instanceId())));
            var secondClaim=admission.claim(serviceActor,tenant,admitted.instanceId(),300).orElseThrow();
            assertEquals(firstClaim.token()+1,secondClaim.token());
            assertThrows(SecurityException.class,()->executor.prepare(firstClaim));
            // Disabling the worker binding invalidates a previously issued permit.
            assertEquals(1,jdbc.update("UPDATE public.iam_report_worker_scope SET enabled=false WHERE account_id=?",reportWorkerId));
            assertThrows(SecurityException.class,()->executor.prepare(secondClaim));
            assertThrows(SecurityException.class,()->admission.candidates(serviceActor,tenant,null,1));
            assertEquals(1,jdbc.update("UPDATE public.iam_report_worker_scope SET enabled=true WHERE account_id=?",reportWorkerId));
            var resumed=executor.prepare(secondClaim);
            assertEquals(admitted.instanceId(),resumed.instance());
            // Simulate a failed upload after the sealed dataset was committed.
            admission.finish(secondClaim,false);
            assertEquals(NativeReportRequestService.ExecutionState.FAILED,
                sessions.withActor(readerCookie.getValue(),a->requests.detail(a,tenant,admitted.instanceId())).executionState());
            sessions.withActor(readerCookie.getValue(),a->requests.retry(a,tenant,admitted.instanceId()));
            var thirdClaim=admission.claim(serviceActor,tenant,admitted.instanceId(),300).orElseThrow();
            var restored=executor.prepare(thirdClaim);
            assertEquals(resumed.dataset(),restored.dataset());
            assertEquals(resumed.sha256(),restored.sha256());
            var recovered=executor.executeClaim(thirdClaim,ReportUploadQualificationEvidence.uploaderFor(ctx,restored));
            assertEquals(admitted.instanceId(),recovered.instanceId());
            assertTrue(admission.claim(serviceActor,tenant,admitted.instanceId(),300).isEmpty());
            assertEquals(NativeReportRequestService.ExecutionState.COMPLETED,
                sessions.withActor(readerCookie.getValue(),a->requests.detail(a,tenant,admitted.instanceId())).executionState());
            assertThrows(ReportJobConflict.class,()->sessions.withActor(readerCookie.getValue(),a->requests.retry(a,tenant,admitted.instanceId())));
            assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_publication WHERE tenant_id=? AND instance_id=?",
                Long.class,tenant,admitted.instanceId()));
            assertEquals(NativeReportRequestService.Stage.PUBLICATION_RECORDED,
                sessions.withActor(readerCookie.getValue(),a->requests.detail(a,tenant,admitted.instanceId())).stage());
            if(managementHttp){
                mvc.perform(get(stagedRoot+"/jobs/"+admitted.instanceId()).secure(true).cookie(readerCookie))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.executionState").value("COMPLETED"))
                    .andExpect(jsonPath("$.stage").value("PUBLICATION_RECORDED"));
                mvc.perform(post(stagedRoot+"/jobs/"+admitted.instanceId()+"/retry").secure(true).cookie(readerCookie,csrf)
                    .header("Origin",origin).header("X-RM-CSRF",csrf.getValue())).andExpect(status().isConflict());
            }
            var publishedDetail=mvc.perform(get(root+"/reports/"+admitted.instanceId()).secure(true).cookie(readerCookie))
                .andExpect(status().isOk()).andReturn().getResponse();
            String enclosure=publishedDetail.getHeader("Link");
            var completedUri=ctx.getBean(kz.rm.url.FileUrlResolver.class).report(tenant,admitted.instanceId());
            assertEquals("<"+completedUri+">; rel=\"enclosure\"",enclosure);
            try(var expected=restored.open()){
                byte[] bytes=expected.readAllBytes();
                var downloaded=mvc.perform(get(completedUri).secure(true).cookie(readerCookie))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                    .andExpect(content().bytes(bytes)).andReturn().getResponse().getContentAsByteArray();
                try(var workbook=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(downloaded))){
                    assertTrue(workbook.getNumberOfSheets()>0);
                }
            }
            mvc.perform(get(completedUri).secure(true)).andExpect(status().isUnauthorized());
            try(var expected=restored.open()){
                mvc.perform(get(root+"/reports/"+admitted.instanceId()+"/content").secure(true).cookie(readerCookie))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                    .andExpect(content().bytes(expected.readAllBytes()));
            }
            sessions.withActor(ownerCookie.getValue(),owner->{
                for(var permission:List.of(DomainPermission.REPORT_GENERATE,DomainPermission.FILES_UPLOAD,DomainPermission.FILES_ATTACH))
                    roles.revoke(owner,tenant,readerRole,permission);
                return null;
            });
            assertThrows(SecurityException.class,()->sessions.withActor(readerCookie.getValue(),a->
                requests.detail(a,tenant,admitted.instanceId())));
            // Revoked owner cannot claim the remaining unexecuted registered request.
            UUID remaining=page.items().getFirst().instanceId().equals(admitted.instanceId())?
                next.items().getFirst().instanceId():page.items().getFirst().instanceId();
            assertThrows(SecurityException.class,()->admission.claim(serviceActor,tenant,remaining,300));
            var version = jdbc.queryForObject("""
                SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=?
                """, Long.class, organizationId, readerId);
            var enrollment = ctx.getBean(TenantMemberEnrollmentService.class);
            var separation = ctx.getBean(TenantEmployeeSeparationService.class);
            kz.rm.evt.ReportDispatchCrashWorker.checkOffboardRace(jdbc, manager, dispatch, operator, tenant, event, readerId,
                () -> sessions.withActorAndAccounts(ownerCookie.getValue(), Set.of(readerId),
                    owner -> separation.offboard(owner, tenant, readerId, version)));
            var left = jdbc.queryForObject("""
                SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=? AND status='LEFT'
                """, Long.class, organizationId, readerId);
            var invitation = sessions.withActorAndAccounts(ownerCookie.getValue(), Set.of(readerId),
                owner -> enrollment.rehire(owner, tenant, readerId, left, UUID.randomUUID()));
            var accepted = sessions.withActor(readerCookie.getValue(), reader -> enrollment.acceptVersioned(reader, tenant,
                invitation.invitationId(), invitation.generation(), invitation.rowVersion()));
            assertEquals("ACTIVE", accepted.status());
            sessions.withActorAndAccounts(ownerCookie.getValue(), Set.of(readerId), owner -> {
                roles.assign(owner, tenant, readerId, readerRole);
                return null;
            });
            assertFalse(dispatch.approve(operator, tenant, event, readerId));
            assertTrue(dispatch.deliver(operator, tenant, event, readerId).isEmpty());
            assertTrue(dispatch.readNative(sessions, readerCookie.getValue(), tenant, event).isEmpty());
            // Retain the old effect as evidence without restoring visibility or creating a new one.
            assertEquals(1L,jdbc.queryForObject("""
                SELECT count(*) FROM reporting.int_report_inapp
                WHERE tenant_id=? AND event_id=? AND recipient_id=?
                """,Long.class,tenant,event,readerId));
            // Publication belongs to the tenant, not to a recipient generation.
            mvc.perform(get(detail).secure(true).cookie(readerCookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$.reportCode").value("RM-R02"));
        }
    }

    private static void qualifyAnalytics(MockMvc mvc, UUID tenant, long calendar, Cookie reader, Cookie csrf, String origin) throws Exception {
        var mapper=new tools.jackson.databind.ObjectMapper();
        String root="/api/v1/tenants/"+tenant+"/intelligence/metrics";
        String scope="{\"metric\":\"BOOKED_ORDERS\",\"calendarVersion\":"+calendar+",\"period\":\"D\",\"anchor\":\"2026-01-02\",\"warehouses\":[]}";
        String other=scope.replace("BOOKED_ORDERS","BOOKED_LINES");
        String anchors="[\"2026-01-01\",\"2026-01-02\"]";
        String window="{\"scope\":"+scope+",\"anchors\":"+anchors+"}";
        String dashboard="{\"scopes\":["+scope+","+other+"],\"anchors\":"+anchors+"}";
        java.util.function.BiFunction<String,String,org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> post =
            (path,body)->org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .secure(true).cookie(reader,csrf).header("Origin",origin).header("X-RM-CSRF",csrf.getValue())
                .contentType("application/json").content(body);
        var history=mapper.readTree(mvc.perform(post.apply(root+"/window",window)).andExpect(status().isOk())
            .andExpect(jsonPath("$.points.length()").value(2)).andReturn().getResponse().getContentAsString());
        var board=mapper.readTree(mvc.perform(post.apply(root+"/dashboard",dashboard)).andExpect(status().isOk())
            .andExpect(jsonPath("$.series.length()").value(2)).andReturn().getResponse().getContentAsString());
        var first=board.path("series").get(0).path("window").path("points");
        var second=board.path("series").get(1).path("window").path("points");
        for(int i=0;i<2;i++){
            var a=first.get(i).path("result");var b=second.get(i).path("result");
            assertEquals(history.path("points").get(i).path("anchor"),first.get(i).path("anchor"));
            assertEquals(a.path("sourceRevision"),b.path("sourceRevision"));
            assertEquals(a.path("observedAt"),b.path("observedAt"));
            assertEquals(a.path("period"),b.path("period"));
            assertTrue(a.path("value").isNull());assertTrue(b.path("value").isNull());
            assertEquals("MISSING",a.path("quality").asText());
            assertEquals("MISSING",b.path("quality").asText());
        }
        assertEquals(first.get(0).path("result").path("observedAt"),first.get(1).path("result").path("observedAt"));
        mvc.perform(post.apply(root+"/dashboard",dashboard.replace(other,scope))).andExpect(status().isBadRequest());
        mvc.perform(post.apply(root+"/dashboard",dashboard.replace(other,other.replace("\"period\":\"D\"","\"period\":\"M\""))))
            .andExpect(status().isBadRequest());
        mvc.perform(post.apply(root.replace(tenant.toString(),UUID.randomUUID().toString())+"/dashboard",dashboard))
            .andExpect(status().isForbidden());
    }
}
