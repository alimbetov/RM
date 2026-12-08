package kz.rm.evt;

import kz.rm.iam.*;
import kz.rm.autoorder.AutoOrderService;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={
    "rm.security.native.qualification-enabled=true",
    "rm.security.native.management-http-qualification-enabled=true",
    "rm.evt.management.qualification-enabled=true",
    "rm.url.scheme=https",
    "rm.url.hostname=evt-rm.example.test",
    "rm.url.port=443",
    "rm.url.context-path=",
    "RM_KMS_ROOT_KEY_BASE64=BwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwc=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
    "RM_IAM_NATIVE_SESSION_KEY_BASE64=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=",
    "RM_IAM_NATIVE_RATE_KEY_BASE64=BQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQU=",
    "RM_IAM_PROFILE_ENCRYPTION_KEY_BASE64=AwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwM=",
    "RM_IAM_PHONE_LOOKUP_KEY_BASE64=BAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQ=",
    "rm.evt.inapp-qualification.enabled=true",
    "rm.evt.worker-discovery.enabled=true",
    "rm.evt.worker-discovery.jwks-uri=https://evt-qualification.invalid/jwks",
    "rm.evt.worker-discovery.issuer=https://evt-qualification.invalid",
    "rm.evt.worker-discovery.audience=rm-evt-service",
    "rm.evt.worker-discovery.client-id=rm-evt-discovery"
})
class AuthorizedPlacedPreviewQualificationTest {
    @Autowired EvtPreviewAdmission admission;
    @Autowired EventPolicyService eventPolicies;
    @Autowired AutoOrderService checkout;
    @Autowired AuthorizedPlacedPreviewService previews;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired UserAccountRepository users;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @Autowired DataSource dataSource;

    record Fixture(UUID tenant, VerifiedActor owner, VerifiedActor operator, UUID recipient,
                   UUID recipientRole, UUID operatorRole) {}
    private UUID user(UUID org, OrganizationMembershipEntity.Role role) {
        UUID id = users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "evt-"+UUID.randomUUID(), "EVT test")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(), org, id, role));
        return id;
    }
    private Fixture setup() throws Exception {return setup(null);}
    private Fixture setup(UUID nativeRecipient) throws Exception {
        UUID org = organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),
                "EVT test LLP", "EVT test", "KZ")).getId();
        UUID tenant = workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(), org)).getId();
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?", tenant);
        UUID ownerId = user(org, OrganizationMembershipEntity.Role.OWNER);
        UUID operatorId = user(org, OrganizationMembershipEntity.Role.MEMBER);
        UUID recipient = nativeRecipient==null?user(org, OrganizationMembershipEntity.Role.MEMBER):nativeRecipient;
        if(nativeRecipient!=null)
            memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org,recipient,OrganizationMembershipEntity.Role.MEMBER));
        try (var issuer = new JourneySignedActorFixture()) {
            var owner = issuer.resolve(jdbc, users, ownerId);
            var operator = issuer.resolve(jdbc, users, operatorId);
            UUID opRole = roles.createRole(owner, tenant, "EVT_OPERATOR", "EVT operator").id();
            UUID recipientRole = roles.createRole(owner, tenant, "EVT_RECIPIENT", "EVT recipient").id();
            roles.grant(owner, tenant, opRole, DomainPermission.EVT_PREVIEW);
            roles.grant(owner, tenant, opRole, DomainPermission.EVT_POLICY_MANAGE);
            roles.grant(owner, tenant, opRole, DomainPermission.SALES_ORDER_READ);
            roles.grant(owner, tenant, recipientRole, DomainPermission.SALES_ORDER_READ);
            roles.assign(owner, tenant, operatorId, opRole);
            roles.assign(owner, tenant, recipient, recipientRole);
            var tx = new TransactionTemplate(manager);
            assertThrows(SecurityException.class, () -> tx.execute(s ->
                    admission.require(operator, tenant, recipient))); // no legacy fallback
            roles.enable(owner, tenant);
            return new Fixture(tenant, owner, operator, recipient, recipientRole, opRole);
        }
    }
    private PlacedNotificationPolicy policy(Fixture f) {
        return new PlacedNotificationPolicy(new PlacedNotificationRule.Draft(f.tenant(), UUID.randomUUID(),
                1, new PlacedNotificationRule.AllPlaced(), Set.of(f.recipient())),
                PlacedNotificationPolicy.TemplateRevision.compile(f.tenant(), UUID.randomUUID(), 1, "{{order.id}}"));
    }
    @Test void explicitGrantsAndTransactionBoundPermit() throws Exception {
        Fixture f=setup();
        var tx=new TransactionTemplate(manager);
        var permit=tx.execute(s -> {
            var p=admission.require(f.operator(),f.tenant(),f.recipient());
            p.assertCurrent(f.tenant(),f.recipient());
            assertThrows(SecurityException.class,()->p.assertCurrent(f.tenant(),UUID.randomUUID()));
            return p;
        });
        assertNotNull(permit);
        assertThrows(SecurityException.class,()->permit.assertCurrent(f.tenant(),f.recipient()));
        assertThrows(SecurityException.class,()->tx.execute(s->admission.require(f.owner(),f.tenant(),f.recipient())));
        assertThrows(SecurityException.class,()->tx.execute(s->admission.require(f.operator(),UUID.randomUUID(),f.recipient())));
        assertThrows(SecurityException.class,()->tx.execute(s->admission.require(f.operator(),f.tenant(),UUID.randomUUID())));
        assertThrows(SecurityException.class,()->previews.preview(f.operator(),f.tenant(),policy(f),UUID.randomUUID(),f.recipient()));
        roles.revoke(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_PREVIEW);
        assertThrows(SecurityException.class,()->tx.execute(s->admission.require(f.operator(),f.tenant(),f.recipient())));
    }


    // Synthetic storefront/catalog fixtures; the order and canonical event are
    // produced by the actual checkout service, not fabricated journal rows.
    private record Source(UUID event, UUID order) {}
    private Source placed(Fixture f) {
        UUID item=UUID.randomUUID(), offer=UUID.randomUUID();
        String slug=jdbc.query("SELECT slug FROM crm.store_front WHERE tenant_id=?",rs->rs.next()?rs.getString(1):null,f.tenant());
        if(slug==null){
            slug="evt-"+UUID.randomUUID();
            jdbc.update("""
                INSERT INTO crm.store_front(tenant_id,id,slug,state,created_at)
                VALUES (?,?,?,'PUBLISHED',CURRENT_TIMESTAMP)
                """,f.tenant(),UUID.randomUUID(),slug);
        }
        jdbc.update("""
            INSERT INTO crm.cat_item(tenant_id,id,sku,kind,source_locale,state,created_at)
            VALUES (?,?,?,'PRODUCT','ru','PUBLISHED',CURRENT_TIMESTAMP)
            """,f.tenant(),item,"evt-"+UUID.randomUUID());
        jdbc.update("""
            INSERT INTO crm.store_offer(tenant_id,id,title,unit_price,currency,state,catalog_item_id)
            VALUES (?,?,?,?,'KZT','PUBLISHED',?)
            """,f.tenant(),offer,"EVT test item",new BigDecimal("100"),item);
        UUID order=checkout.checkout(slug,"evt-"+UUID.randomUUID()+"@example.kz",
                "evt-"+UUID.randomUUID(),List.of(new AutoOrderService.Line(offer,1))).order().orderId();
        UUID event=CheckoutCanonicalEvidence.assertPlaced(jdbc,f.tenant(),order);
        return new Source(event,order);
    }
    private List<Long> ownerCounts(UUID tenant) {
        return List.of(
                jdbc.queryForObject("SELECT count(*) FROM crm.sales_order WHERE tenant_id=?",Long.class,tenant),
                jdbc.queryForObject("SELECT count(*) FROM crm.sales_order_status_event WHERE tenant_id=?",Long.class,tenant),
                jdbc.queryForObject("SELECT count(*) FROM crm.int_canonical_fact WHERE tenant_id=?",Long.class,tenant),
                jdbc.queryForObject("SELECT count(*) FROM crm.audit_event WHERE tenant_id=?",Long.class,tenant));
    }
    @Test void checkoutSourcePreviewIsTenantBoundAndDoesNotWriteOwnerData() throws Exception {
        Fixture f=setup(), foreign=setup();
        Source source=placed(f), other=placed(foreign);
        var policy=policy(f);
        var before=ownerCounts(f.tenant());
        var preview=previews.preview(f.operator(),f.tenant(),policy,source.event(),f.recipient()).orElseThrow();
        assertEquals(source.order(),preview.orderId());
        assertEquals(source.event(),preview.eventKey().sourceId());
        assertEquals(f.recipient(),preview.recipientId());
        assertEquals(source.order().toString(),preview.plainText());
        assertEquals(preview,previews.preview(f.operator(),f.tenant(),policy,source.event(),f.recipient()).orElseThrow());
        assertThrows(SecurityException.class,()->previews.preview(f.operator(),f.tenant(),policy,other.event(),f.recipient()));
        assertThrows(SecurityException.class,()->previews.preview(f.operator(),foreign.tenant(),policy,source.event(),f.recipient()));
        assertThrows(SecurityException.class,()->previews.preview(f.operator(),f.tenant(),policy,source.event(),foreign.recipient()));
        assertEquals(before,ownerCounts(f.tenant()));
        roles.revoke(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        assertThrows(SecurityException.class,()->previews.preview(f.operator(),f.tenant(),policy,source.event(),f.recipient()));
    }


    @Test void storedPolicyRevisionsArePinnedAndPreviewUsesPersistedAudiencePg() throws Exception {
        pgOnly();
        Fixture f=setup(), foreign=setup();
        Source source=placed(f), other=placed(foreign);
        var a=new EventPolicyService.DraftInput(null,"Old {{order.id}}",Set.of(f.recipient()));
        var created=eventPolicies.create(f.operator(),f.tenant(),a);
        assertEquals(1L,created.currentRevision());
        assertEquals(0L,created.rowVersion());
        var b=new EventPolicyService.DraftInput(source.order(),"New {{order.status}}",Set.of(f.recipient()));
        var changed=eventPolicies.revise(f.operator(),f.tenant(),created.ruleId(),0,b);
        assertEquals(2L,changed.currentRevision());
        assertEquals(1L,changed.rowVersion());
        assertEquals(a,eventPolicies.get(f.operator(),f.tenant(),created.ruleId(),1).draft());
        assertEquals(b,eventPolicies.get(f.operator(),f.tenant(),created.ruleId(),2).draft());
        assertEquals("Old "+source.order(),previews.previewStored(f.operator(),f.tenant(),created.ruleId(),
            1,source.event(),f.recipient()).orElseThrow().plainText());
        assertEquals("New PLACED",previews.previewStored(f.operator(),f.tenant(),created.ruleId(),
            2,source.event(),f.recipient()).orElseThrow().plainText());
        assertThrows(SecurityException.class,()->previews.previewStored(f.operator(),f.tenant(),created.ruleId(),
            2,other.event(),f.recipient()));
        assertThrows(SecurityException.class,()->eventPolicies.get(foreign.operator(),foreign.tenant(),created.ruleId(),1));
        assertThrows(SecurityException.class,()->eventPolicies.create(f.operator(),f.tenant(),
            new EventPolicyService.DraftInput(null,"foreign",Set.of(foreign.recipient()))));
        assertThrows(SecurityException.class,()->eventPolicies.create(f.owner(),f.tenant(),a));
        assertThrows(IllegalStateException.class,()->eventPolicies.revise(f.operator(),f.tenant(),created.ruleId(),0,b));
        assertThrows(IllegalArgumentException.class,()->new EventPolicyService.DraftInput(null,"{{buyer.email}}",Set.of(f.recipient())));
        assertEquals(2L,policyCount("evt_policy_event",f.tenant(),created.ruleId()));
        roles.revoke(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_POLICY_MANAGE);
        assertThrows(SecurityException.class,()->eventPolicies.get(f.operator(),f.tenant(),created.ruleId(),1));
        // Preview permission is separate from mutation permission.
        assertTrue(previews.previewStored(f.operator(),f.tenant(),created.ruleId(),1,source.event(),f.recipient()).isPresent());
    }

    private long policyCount(String table,UUID tenant,UUID rule){
        // Internal test helper, table names are constants at call sites.
        return jdbc.queryForObject("SELECT count(*) FROM crm."+table+" WHERE tenant_id=? AND rule_id=?",
            Long.class,tenant,rule);
    }

    @Test void policyLifecycleAndHistoryAreDatabaseFencedPg() throws Exception {
        pgOnly();
        Fixture f=setup();
        var draft=new EventPolicyService.DraftInput(null,"{{order.status}}",Set.of(f.recipient()));
        var s=eventPolicies.create(f.operator(),f.tenant(),draft);
        UUID rule=s.ruleId(),tenant=f.tenant();
        var paused=eventPolicies.transition(f.operator(),tenant,rule,0,EventPolicyService.State.PAUSED);
        assertEquals(EventPolicyService.State.PAUSED,paused.state());
        assertThrows(IllegalStateException.class,()->eventPolicies.revise(f.operator(),tenant,rule,1,draft));
        var reopened=eventPolicies.transition(f.operator(),tenant,rule,1,EventPolicyService.State.DRAFT);
        assertEquals(2L,reopened.rowVersion());
        var archived=eventPolicies.transition(f.operator(),tenant,rule,2,EventPolicyService.State.ARCHIVED);
        assertEquals(EventPolicyService.State.ARCHIVED,archived.state());
        assertEquals(1L,archived.currentRevision());
        assertThrows(IllegalStateException.class,()->eventPolicies.transition(f.operator(),tenant,rule,3,EventPolicyService.State.DRAFT));
        assertEquals(4L,policyCount("evt_policy_event",tenant,rule));
        assertEquals(1L,policyCount("evt_rule_revision",tenant,rule));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "UPDATE crm.evt_template_revision SET body='changed' WHERE tenant_id=? AND rule_id=?",tenant,rule));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "DELETE FROM crm.evt_rule_recipient WHERE tenant_id=? AND rule_id=?",tenant,rule));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "INSERT INTO crm.evt_rule_recipient(tenant_id,rule_id,revision,user_id) VALUES(?,?,1,?)",
            tenant,rule,f.operator().userId()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "UPDATE crm.evt_rule SET state='ACTIVE',row_version=4 WHERE tenant_id=? AND id=?",tenant,rule));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "DELETE FROM crm.evt_policy_event WHERE tenant_id=? AND rule_id=?",tenant,rule));
        assertEquals(4L,policyCount("evt_policy_event",tenant,rule));
    }

    @Test void policyDiscoveryAndHistoryAreBoundedAndTenantScopedPg() throws Exception {
        pgOnly();
        var f=setup();var foreign=setup();
        var draft=new EventPolicyService.DraftInput(null,"Policy",Set.of(f.recipient()));
        var first=eventPolicies.create(f.operator(),f.tenant(),draft);
        var second=eventPolicies.create(f.operator(),f.tenant(),draft);
        eventPolicies.create(foreign.operator(),foreign.tenant(),
            new EventPolicyService.DraftInput(null,"Foreign",Set.of(foreign.recipient())));
        eventPolicies.transition(f.operator(),f.tenant(),first.ruleId(),0,EventPolicyService.State.PAUSED);
        var p=eventPolicies.list(f.operator(),f.tenant(),null,1);
        assertEquals(1,p.items().size());
        assertNotNull(p.nextAfterRuleId());
        var q=eventPolicies.list(f.operator(),f.tenant(),p.nextAfterRuleId(),1);
        assertEquals(1,q.items().size());
        assertNull(q.nextAfterRuleId());
        assertEquals(Set.of(first.ruleId(),second.ruleId()),
            Set.of(p.items().getFirst().ruleId(),q.items().getFirst().ruleId()));
        var h=eventPolicies.history(f.operator(),f.tenant(),first.ruleId(),-1,1);
        assertEquals("CREATED",h.items().getFirst().actionCode());
        assertEquals(Long.valueOf(0),h.nextAfterVersion());
        var h2=eventPolicies.history(f.operator(),f.tenant(),first.ruleId(),h.nextAfterVersion(),1);
        assertEquals("PAUSED",h2.items().getFirst().actionCode());
        assertNull(h2.nextAfterVersion());
        assertThrows(SecurityException.class,()->eventPolicies.history(foreign.operator(),foreign.tenant(),first.ruleId(),-1,10));
        assertThrows(SecurityException.class,()->eventPolicies.list(foreign.operator(),f.tenant(),null,10));
        assertThrows(IllegalArgumentException.class,()->eventPolicies.list(f.operator(),f.tenant(),null,101));
        assertThrows(IllegalArgumentException.class,()->eventPolicies.history(f.operator(),f.tenant(),first.ruleId(),-2,1));
        assertEquals(2L,policyCount("evt_policy_event",f.tenant(),first.ruleId()));
        roles.revoke(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_POLICY_MANAGE);
        assertThrows(SecurityException.class,()->eventPolicies.list(f.operator(),f.tenant(),null,10));
        assertThrows(SecurityException.class,()->eventPolicies.history(f.operator(),f.tenant(),first.ruleId(),-1,10));
    }

    @Test void nativePolicyManagementRetainsSessionTransactionPg() throws Exception {
        pgOnly();
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(nativeWeb)
            .addFilters(nativeWeb.getBean("springSecurityFilterChain",jakarta.servlet.Filter.class)).build();
        String token=nativeRecipient(mvc);
        UUID user=nativeSessions.withActor(token,VerifiedActor::userId);
        var f=setup(user);
        roles.assign(f.owner(),f.tenant(),user,f.operatorRole());
        var draft=new EventPolicyService.DraftInput(null,"Native {{order.id}}",Set.of(user));
        // Spring rejects a MANDATORY call before entering the service when no
        // transaction exists. In an actual transaction the non-Native actor
        // must independently fail the service principal check.
        assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,
            ()->eventPolicies.nativeList(f.operator(),f.tenant(),null,10));
        assertThrows(SecurityException.class,()->new TransactionTemplate(manager).execute(
            tx->eventPolicies.nativeList(f.operator(),f.tenant(),null,10)));
        assertThrows(IllegalStateException.class,()->nativeSessions.withActorAndAccounts(token,Set.of(user),a->{
            eventPolicies.nativeCreate(a,f.tenant(),draft);
            throw new IllegalStateException("FORCED_NATIVE_ROLLBACK");
        }));
        assertTrue(nativeSessions.withActor(token,a->eventPolicies.nativeList(a,f.tenant(),null,10)).items().isEmpty());
        var rule=nativeSessions.withActorAndAccounts(token,Set.of(user),a->eventPolicies.nativeCreate(a,f.tenant(),draft));
        assertEquals(rule,nativeSessions.withActor(token,a->eventPolicies.nativeGet(a,f.tenant(),rule.ruleId(),1)));
        assertFalse(nativeSessions.withActor(token,a->eventPolicies.nativeCatalog(a,f.tenant())).isEmpty());
        var changed=nativeSessions.withActorAndAccounts(token,Set.of(user),a->
            eventPolicies.nativeRevise(a,f.tenant(),rule.ruleId(),0,draft));
        assertEquals(2L,changed.currentRevision());
        var paused=nativeSessions.withActor(token,a->eventPolicies.nativeTransition(a,f.tenant(),rule.ruleId(),1,EventPolicyService.State.PAUSED));
        assertEquals(EventPolicyService.State.PAUSED,paused.state());
        assertEquals(3,nativeSessions.withActor(token,a->eventPolicies.nativeHistory(a,f.tenant(),rule.ruleId(),-1,10)).items().size());
        roles.revoke(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_POLICY_MANAGE);
        assertThrows(SecurityException.class,()->nativeSessions.withActor(token,a->eventPolicies.nativeList(a,f.tenant(),null,10)));
    }

    @Test void candidatePolicyManagementHttpLifecyclePg() throws Exception {
        pgOnly();
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(nativeWeb)
            .addFilters(nativeWeb.getBean("springSecurityFilterChain",jakarta.servlet.Filter.class)).build();
        String token=nativeRecipient(mvc);
        UUID user=nativeSessions.withActor(token,VerifiedActor::userId);
        var f=setup(user);
        roles.assign(f.owner(),f.tenant(),user,f.operatorRole());
        var source=placed(f);
        String root="/api/v1/tenants/"+f.tenant()+"/evt/policies";
        var cookie=new jakarta.servlet.http.Cookie(NativeSessionCookie.NAME,token);
        var mapper=new tools.jackson.databind.ObjectMapper();
        var ok=org.springframework.test.web.servlet.result.MockMvcResultMatchers.status();
        java.util.function.Function<String,org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> get=
            path->org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path).secure(true).cookie(cookie);
        var csrf=nativeCsrf(mvc);
        java.util.function.Function<String,org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> put=
            path->org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path).secure(true).cookie(cookie,csrf)
                .header("Origin",canonicalUrls.origin().toString()).header("X-RM-CSRF",csrf.getValue()).contentType("application/json");
        String draft=mapper.writeValueAsString(java.util.Map.of("body","Native {{order.id}}","recipients",List.of(user),
            "eventKind","ORDER_PLACED"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(root).secure(true)).andExpect(ok.isUnauthorized());
        mvc.perform(get.apply(root)).andExpect(ok.isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.items.length()").value(0));
        mvc.perform(get.apply(root+"/catalog")).andExpect(ok.isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$").isArray());
        System.out.println("RM-MGMT-HTTP rmEvtPolicyCatalog");
        mvc.perform(nativeWrite(mvc,root).cookie(cookie).content("{}")).andExpect(ok.isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(root).secure(true)
            .cookie(cookie).header("Origin",canonicalUrls.origin().toString()).contentType("application/json").content(draft))
            .andExpect(ok.isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(root).secure(true)
            .cookie(cookie,csrf).header("Origin","https://foreign.example.test").header("X-RM-CSRF",csrf.getValue())
            .contentType("application/json").content(draft)).andExpect(ok.isForbidden());
        assertTrue(nativeSessions.withActor(token,a->eventPolicies.nativeList(a,f.tenant(),null,10)).items().isEmpty());
        var created=mapper.readTree(mvc.perform(nativeWrite(mvc,root).cookie(cookie).content(draft))
            .andExpect(ok.isCreated()).andReturn().getResponse().getContentAsString());
        String rule=root+"/"+created.get("ruleId").asText();
        assertEquals("DRAFT",created.get("state").asText());
        assertEquals(0L,created.get("rowVersion").asLong());
        System.out.println("RM-MGMT-HTTP rmEvtPolicyCreate");
        mvc.perform(get.apply(rule)).andExpect(ok.isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.currentRevision").value(1));
        System.out.println("RM-MGMT-HTTP rmEvtPolicyGet");
        String revision=mapper.writeValueAsString(java.util.Map.of("expectedVersion",0,"draft",mapper.readTree(draft)));
        mvc.perform(put.apply(rule).content(revision)).andExpect(ok.isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.currentRevision").value(2));
        mvc.perform(put.apply(rule).content(revision)).andExpect(ok.isConflict());
        System.out.println("RM-MGMT-HTTP rmEvtPolicyRevise");
        String preview=mapper.writeValueAsString(java.util.Map.of("revision",2,"eventId",source.event(),"recipientId",user));
        var beforePreview=ownerCounts(f.tenant());
        mvc.perform(nativeWrite(mvc,rule+"/preview").cookie(cookie).content(preview)).andExpect(ok.isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.matched").value(true))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.plainText").value("Native "+source.order()));
        assertEquals(beforePreview,ownerCounts(f.tenant()));
        var other=placed(setup());
        String foreignPreview=mapper.writeValueAsString(java.util.Map.of("revision",2,"eventId",other.event(),"recipientId",user));
        mvc.perform(nativeWrite(mvc,rule+"/preview").cookie(cookie).content(foreignPreview)).andExpect(ok.isForbidden());
        assertEquals(beforePreview,ownerCounts(f.tenant()));
        System.out.println("RM-MGMT-HTTP rmEvtPolicyPreview");
        mvc.perform(put.apply(rule+"/state").content("{\"expectedVersion\":1,\"state\":\"PAUSED\"}")).andExpect(ok.isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.state").value("PAUSED"));
        System.out.println("RM-MGMT-HTTP rmEvtPolicyTransition");
        mvc.perform(get.apply(rule+"/history")).andExpect(ok.isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.items.length()").value(3));
        System.out.println("RM-MGMT-HTTP rmEvtPolicyHistory");
        mvc.perform(get.apply(root)).andExpect(ok.isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.items.length()").value(1));
        System.out.println("RM-MGMT-HTTP rmEvtPolicyList");
        mvc.perform(get.apply(root).param("limit","101")).andExpect(ok.isBadRequest());
        mvc.perform(get.apply("/api/v1/tenants/"+UUID.randomUUID()+"/evt/policies")).andExpect(ok.isForbidden());
        mvc.perform(get.apply(root+"/unknown/route")).andExpect(ok.isForbidden());
        mvc.perform(get.apply("/api/v1/tenants/"+f.tenant()+"/reports/jobs")).andExpect(ok.isForbidden());
        String foreignRoot="/api/v1/tenants/"+UUID.randomUUID()+"/evt/policies";
        mvc.perform(get.apply(foreignRoot+"/"+created.get("ruleId").asText())).andExpect(ok.isForbidden());
        mvc.perform(get.apply(rule+"/history").param("limit","0")).andExpect(ok.isBadRequest());
        roles.revoke(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_POLICY_MANAGE);
        mvc.perform(get.apply(root)).andExpect(ok.isForbidden());
        mvc.perform(nativeWrite(mvc,root).cookie(cookie).content(draft)).andExpect(ok.isForbidden());
        roles.revoke(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_PREVIEW);
        mvc.perform(nativeWrite(mvc,rule+"/preview").cookie(cookie).content(preview)).andExpect(ok.isForbidden());
    }

    @Test void concurrentPolicyRevisionHasOneWinnerPg() throws Exception {
        pgOnly();
        Fixture f=setup();
        var draft=new EventPolicyService.DraftInput(null,"First",Set.of(f.recipient()));
        var initial=eventPolicies.create(f.operator(),f.tenant(),draft);
        var start=new CountDownLatch(1);
        java.util.function.Function<String,Callable<Boolean>> edit=body->()->{
            await(start);
            try{
                eventPolicies.revise(f.operator(),f.tenant(),initial.ruleId(),0,
                    new EventPolicyService.DraftInput(null,body,Set.of(f.recipient())));
                return true;
            }catch(IllegalStateException e){
                assertEquals("EVT_VERSION_CONFLICT",e.getMessage());return false;
            }
        };
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(edit.apply("Second A"));var b=pool.submit(edit.apply("Second B"));
            start.countDown();
            assertNotEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
        }
        var latest=eventPolicies.get(f.operator(),f.tenant(),initial.ruleId(),2);
        assertEquals(1L,latest.rowVersion());
        assertEquals(2L,latest.currentRevision());
        assertEquals(2L,policyCount("evt_rule_revision",f.tenant(),initial.ruleId()));
        assertEquals(2L,policyCount("evt_template_revision",f.tenant(),initial.ruleId()));
        assertEquals(2L,policyCount("evt_rule_recipient",f.tenant(),initial.ruleId()));
        assertEquals(2L,policyCount("evt_policy_event",f.tenant(),initial.ruleId()));
    }

    private static void await(CountDownLatch latch) {
        try { if(!latch.await(15,TimeUnit.SECONDS)) throw new AssertionError("latch timeout"); }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
    }
    void pgOnly() throws Exception {
        try(var c=dataSource.getConnection()) {
            Assumptions.assumeTrue(c.getMetaData().getDatabaseProductName().toLowerCase(java.util.Locale.ROOT)
                    .contains("postgresql"), "EVT_POSTGRESQL_REQUIRED");
        }
    }
    private void race(boolean revokeFirst, boolean suspend) throws Exception {
        Fixture f=setup();
        var tx=new TransactionTemplate(manager);
        var held=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var started=new CountDownLatch(1);
        Runnable change=()->{
            if(suspend) jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",f.recipient());
            else roles.revoke(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        };
        try(var pool=Executors.newFixedThreadPool(2)) {
            Future<Boolean> first=pool.submit(()->tx.execute(s->{
                if(revokeFirst) change.run();
                else admission.require(f.operator(),f.tenant(),f.recipient());
                held.countDown(); await(release); return true;
            }));
            await(held);
            Future<Boolean> second=pool.submit(()->{
                started.countDown();
                try { return tx.execute(s->{
                    if(revokeFirst) admission.require(f.operator(),f.tenant(),f.recipient());
                    else change.run();
                    return true;
                }); } catch(SecurityException denied) { return false; }
            });
            try {
                await(started);
                assertThrows(TimeoutException.class,()->second.get(250,TimeUnit.MILLISECONDS));
            } finally { release.countDown(); }
            assertTrue(first.get(20,TimeUnit.SECONDS));
            assertEquals(!revokeFirst,second.get(20,TimeUnit.SECONDS));
        }
        assertThrows(SecurityException.class,()->tx.execute(s->admission.require(f.operator(),f.tenant(),f.recipient())));
    }
    @Test void recipientGrantRevocationAfterAdmissionPg() throws Exception { pgOnly(); race(false,false); }
    @Test void recipientGrantRevocationBeforeAdmissionPg() throws Exception { pgOnly(); race(true,false); }
    @Test void recipientSuspensionAfterAdmissionPg() throws Exception { pgOnly(); race(false,true); }
    @Test void recipientSuspensionBeforeAdmissionPg() throws Exception { pgOnly(); race(true,true); }

    @Autowired EvtSimulationService simulation;

    record SimulationFixture(Fixture f,UUID rule,Source source,UUID intent) {}
    SimulationFixture simulationFixture() throws Exception {
        Fixture f=setup();
        Source s=placed(f);
        var rule=eventPolicies.create(f.operator(),f.tenant(),
            new EventPolicyService.DraftInput(null,"Order {{order.id}}",Set.of(f.recipient())));
        roles.grant(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_SIMULATE);
        UUID intent=simulation.enqueue(f.operator(),f.tenant(),rule.ruleId(),1,s.event(),f.recipient()).orElseThrow();
        return new SimulationFixture(f,rule.ruleId(),s,intent);
    }
    String simulationState(SimulationFixture x){
        return jdbc.queryForObject("SELECT state FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?",
            String.class,x.f().tenant(),x.intent());
    }
    List<String> simulationHistory(SimulationFixture x){
        return jdbc.queryForList("""
            SELECT result FROM crm.evt_delivery_attempt WHERE tenant_id=? AND intent_id=? ORDER BY attempt_no
            """,String.class,x.f().tenant(),x.intent());
    }

    @Autowired GlobalAccountStatusService globalAccounts;
    @Autowired GlobalAccountDeletionService globalDeletion;

    private VerifiedActor simulationAdmin(JourneySignedActorFixture issuer) {
        UUID id=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "evt-admin-"+UUID.randomUUID(),"EVT admin")).getId();
        jdbc.update("""
            INSERT INTO public.iam_global_role_assignment(id,user_id,role,granted_at)
            VALUES (?,?,'PLATFORM_ADMIN',clock_timestamp())
            """,UUID.randomUUID(),id);
        return issuer.resolve(jdbc,users,id);
    }

    private long accountVersion(UUID user) {
        return jdbc.queryForObject("SELECT row_version FROM public.iam_user_account WHERE id=?",Long.class,user);
    }

    private List<Long> pinnedGeneration(SimulationFixture x) {
        return jdbc.queryForObject("""
            SELECT recipient_membership_version,recipient_account_version
            FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?
            """,(rs,n)->List.of(rs.getLong(1),rs.getLong(2)),x.f().tenant(),x.intent());
    }

    private void assertRetired(SimulationFixture x, EvtSimulationService.Claim claim) {
        var f=x.f();
        assertEquals("DEAD",simulationState(x));
        assertEquals(claim==null?List.of():List.of("PERMANENT"),simulationHistory(x));
        assertEquals(1L,jdbc.queryForObject("""
            SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?
              AND state='DEAD' AND lease_token IS NULL AND lease_actor IS NULL
              AND leased_until IS NULL AND attempt_count=?
            """,Long.class,f.tenant(),x.intent(),claim==null?0:1));
        assertEquals(0L,jdbc.queryForObject("""
            SELECT count(*) FROM crm.evt_notification WHERE tenant_id=?
            """,Long.class,f.tenant()));
        if(claim!=null)assertFalse(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
        assertTrue(simulation.claim(f.operator(),f.tenant()).isEmpty());
    }

    private void globalAccountLifecycle(boolean leased,boolean restore) throws Exception {
        var x=simulationFixture();var f=x.f();
        var claim=leased?simulation.claim(f.operator(),f.tenant()).orElseThrow():null;
        long old=accountVersion(f.recipient());
        var generation=pinnedGeneration(x);
        assertEquals(List.of(membershipVersion(f.tenant(),f.recipient()),old),generation);
        try(var issuer=new JourneySignedActorFixture()){
            var admin=simulationAdmin(issuer);
            globalAccounts.suspendAccount(admin,f.recipient());
            assertEquals(old+1,accountVersion(f.recipient()));
            assertEquals("SUSPENDED",jdbc.queryForObject(
                "SELECT status FROM public.iam_user_account WHERE id=?",String.class,f.recipient()));
            if(restore){
                globalAccounts.restoreAccount(admin,f.recipient());
                assertEquals(old+2,accountVersion(f.recipient()));
                assertEquals("ACTIVE",jdbc.queryForObject(
                    "SELECT status FROM public.iam_user_account WHERE id=?",String.class,f.recipient()));
            }
            if(leased)assertFalse(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
            else assertTrue(simulation.claim(f.operator(),f.tenant()).isEmpty());
            assertRetired(x,claim);
            assertEquals(generation,pinnedGeneration(x));
            assertEquals(restore?2L:1L,jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_account_status_event WHERE target_user_id=?
                """,Long.class,f.recipient()));
            if(restore){
                assertEquals(x.intent(),simulation.enqueue(f.operator(),f.tenant(),x.rule(),1,x.source().event(),f.recipient()).orElseThrow());
                assertRetired(x,claim);
                assertEquals(generation,pinnedGeneration(x));
                var fresh=placed(f);
                UUID id=simulation.enqueue(f.operator(),f.tenant(),x.rule(),1,fresh.event(),f.recipient()).orElseThrow();
                var freshClaim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
                assertEquals(id,freshClaim.intent());
                assertTrue(simulation.complete(f.operator(),f.tenant(),freshClaim,EvtSimulationService.Result.ACCEPTED));
                assertEquals("DEAD",simulationState(x));
            }
        }
    }

    @Test void simulationGlobalAccountSuspensionBeforeClaimPg() throws Exception {
        pgOnly();globalAccountLifecycle(false,false);
    }

    @Test void simulationGlobalAccountSuspensionBeforeCompletePg() throws Exception {
        pgOnly();globalAccountLifecycle(true,false);
    }

    @Test void simulationGlobalAccountRestoreDoesNotReviveOldGenerationPg() throws Exception {
        pgOnly();globalAccountLifecycle(false,true);globalAccountLifecycle(true,true);
    }


    private void globalAccountDeletion(boolean leased,boolean expired) throws Exception {
        var x=simulationFixture();var f=x.f();
        var claim=leased?simulation.claim(f.operator(),f.tenant()).orElseThrow():null;
        var generation=pinnedGeneration(x);
        long old=accountVersion(f.recipient());
        try(var issuer=new JourneySignedActorFixture()){
            var admin=simulationAdmin(issuer);
            String request=UUID.randomUUID().toString();
            globalDeletion.deleteAccount(admin,f.recipient(),request);
            globalDeletion.deleteAccount(admin,f.recipient(),request); // exact IAM replay
            assertEquals(old+1,accountVersion(f.recipient()));
            assertEquals("DELETED",jdbc.queryForObject(
                "SELECT status FROM public.iam_user_account WHERE id=?",String.class,f.recipient()));
            assertEquals(1L,jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_account_deletion_event
                WHERE target_user_id=? AND request_key=?
                """,Long.class,f.recipient(),request));
            if(expired)expireCrashLease(x);
            if(leased&&!expired)
                assertFalse(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
            else assertTrue(simulation.claim(f.operator(),f.tenant()).isEmpty());
            assertRetired(x,claim);
            assertEquals(generation,pinnedGeneration(x));
            assertThrows(SecurityException.class,()->simulation.enqueue(f.operator(),f.tenant(),
                x.rule(),1,x.source().event(),f.recipient()));
            assertEquals(1L,jdbc.queryForObject(
                "SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=?",Long.class,f.tenant()));
        }
    }

    @Test void simulationGlobalAccountDeletionBeforeClaimPg() throws Exception {
        pgOnly();globalAccountDeletion(false,false);
    }

    @Test void simulationGlobalAccountDeletionBeforeCompletePg() throws Exception {
        pgOnly();globalAccountDeletion(true,false);
    }

    @Test void simulationDeletedRecipientExpiredLeaseCannotBeReclaimedPg() throws Exception {
        pgOnly();globalAccountDeletion(true,true);
    }

    @Test void simulationRecipientGenerationCannotBeRewrittenPg() throws Exception {
        pgOnly();
        var x=simulationFixture();var f=x.f();
        var pinned=pinnedGeneration(x);
        for(String column:List.of("recipient_membership_version","recipient_account_version")){
            var denied=assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
                "UPDATE crm.evt_delivery_intent SET "+column+"="+column+"+1 WHERE tenant_id=? AND id=?",
                f.tenant(),x.intent()));
            assertTrue(denied.getMostSpecificCause().getMessage().contains("EVT_RECIPIENT_GENERATION_IMMUTABLE"));
        }
        assertEquals(pinned,pinnedGeneration(x));
        assertEquals("PENDING",simulationState(x));
        assertTrue(simulationHistory(x).isEmpty());
    }

    @Test void simulationEnqueueIsIdempotentAndTenantAuthorizedPg() throws Exception {
        pgOnly();
        var x=simulationFixture();
        var f=x.f();
        assertEquals(x.intent(),simulation.enqueue(f.operator(),f.tenant(),x.rule(),1,
            x.source().event(),f.recipient()).orElseThrow());
        var foreign=setup();
        roles.grant(foreign.owner(),foreign.tenant(),foreign.operatorRole(),DomainPermission.EVT_SIMULATE);
        assertThrows(SecurityException.class,()->simulation.enqueue(foreign.operator(),foreign.tenant(),
            x.rule(),1,x.source().event(),f.recipient()));
        assertTrue(simulation.claim(foreign.operator(),foreign.tenant()).isEmpty());
        assertThrows(SecurityException.class,()->simulation.claim(f.owner(),f.tenant()));
        roles.revoke(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        assertThrows(SecurityException.class,()->simulation.enqueue(f.operator(),f.tenant(),x.rule(),1,
            x.source().event(),f.recipient()));
        roles.revoke(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_SIMULATE);
        assertThrows(SecurityException.class,()->simulation.claim(f.operator(),f.tenant()));
        assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=?",
            Long.class,f.tenant()));
        assertEquals("PENDING",simulationState(x));
    }

    @Test void simulationOffboardingBeforeClaimAndCompletionPg() throws Exception {
        pgOnly();
        var pending=simulationFixture();var p=pending.f();
        separation.offboard(p.owner(),p.tenant(),p.recipient(),membershipVersion(p.tenant(),p.recipient()));
        assertTrue(simulation.claim(p.operator(),p.tenant()).isEmpty());
        assertEquals("DEAD",simulationState(pending));
        assertTrue(simulationHistory(pending).isEmpty());
        var leased=simulationFixture();var f=leased.f();
        var claim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        separation.offboard(f.owner(),f.tenant(),f.recipient(),membershipVersion(f.tenant(),f.recipient()));
        assertFalse(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
        assertEquals("DEAD",simulationState(leased));
        assertEquals(List.of("PERMANENT"),simulationHistory(leased));
        assertFalse(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
    }

    @Autowired TenantMemberEnrollmentService lifecycleEnrollment;

    private void simulationOffboardRace(boolean complete, boolean offboardFirst) throws Exception {
        var x=simulationFixture(); var f=x.f();
        var lease=complete?simulation.claim(f.operator(),f.tenant()).orElseThrow():null;
        long version=membershipVersion(f.tenant(),f.recipient());
        var held=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var started=new CountDownLatch(1);
        var tx=new TransactionTemplate(manager);
        Callable<Boolean> offboard=()->tx.execute(status->{
            separation.offboard(f.owner(),f.tenant(),f.recipient(),version);
            if(offboardFirst){held.countDown();await(release);}
            return true;
        });
        Callable<Boolean> execute=()->complete
            ?simulation.complete(f.operator(),f.tenant(),lease,EvtSimulationService.Result.ACCEPTED)
            :simulation.claim(f.operator(),f.tenant()).isPresent();
        // EVT uses REQUIRES_NEW. For EVT-first ordering hold the same IAM
        // admission fence in an independent transaction, not an outer EVT transaction.
        try(var pool=Executors.newFixedThreadPool(2)){
            if(offboardFirst){
                var first=pool.submit(offboard);
                try {
                    await(held);
                    var second=pool.submit(()->{started.countDown();return execute.call();});
                    await(started);
                    assertThrows(TimeoutException.class,()->second.get(250,TimeUnit.MILLISECONDS));
                    release.countDown();
                    assertTrue(first.get(20,TimeUnit.SECONDS));
                    assertFalse(second.get(20,TimeUnit.SECONDS));
                } finally {release.countDown();}
            }else{
                // Commit EVT before offboarding; a simultaneous start alone
                // cannot prove which operation owns the transaction fence.
                assertTrue(execute.call());
                assertTrue(pool.submit(offboard).get(20,TimeUnit.SECONDS));
            }
        }
        if(offboardFirst){
            assertEquals("DEAD",simulationState(x));
            assertEquals(complete?List.of("PERMANENT"):List.of(),simulationHistory(x));
        }else if(complete){
            assertEquals("SIMULATED",simulationState(x));
            assertEquals(List.of("ACCEPTED"),simulationHistory(x));
        }else{
            assertEquals("LEASED",simulationState(x));
            assertEquals(List.of("CLAIMED"),simulationHistory(x));
        }
    }

    @Test void simulationOffboardHoldsFenceBeforeClaimPg() throws Exception {
        pgOnly();simulationOffboardRace(false,true);
    }
    @Test void simulationOffboardHoldsFenceBeforeCompletePg() throws Exception {
        pgOnly();simulationOffboardRace(true,true);
    }
    @Test void simulationCompletionCommittedBeforeOffboardPg() throws Exception {
        pgOnly();simulationOffboardRace(true,false);
    }

    // Use PostgreSQL's actual blocking graph rather than a timing-only assertion.
    private int awaitBlockedBy(int blocker) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        do {
            Integer waiter=jdbc.query("""
                SELECT pid FROM pg_stat_activity
                WHERE datname=current_database() AND ?=ANY(pg_blocking_pids(pid))
                ORDER BY pid LIMIT 1
                """,rs->rs.next()?rs.getInt(1):null,blocker);
            if(waiter!=null)return waiter;
            Thread.sleep(25);
        }while(System.nanoTime()<deadline);
        throw new AssertionError("Expected PostgreSQL blocking edge");
    }

    private void simulationEvtFirstRace(boolean complete) throws Exception {
        var x=simulationFixture();var f=x.f();
        var initial=complete?simulation.claim(f.operator(),f.tenant()).orElseThrow():null;
        long version=membershipVersion(f.tenant(),f.recipient());
        var tx=new TransactionTemplate(manager);
        var held=new CompletableFuture<Integer>();
        var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(3)){
            // Test-only downstream row lock stalls the real REQUIRES_NEW EVT
            // transaction after IAM admission, without a production hook.
            var blocker=pool.submit(()->tx.execute(status->{
                if(complete)jdbc.queryForObject("""
                    SELECT id FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=? FOR UPDATE
                    """,UUID.class,f.tenant(),x.intent());
                else jdbc.queryForObject("""
                    SELECT tenant_id FROM crm.evt_tenant_resource_budget WHERE tenant_id=? FOR UPDATE
                    """,UUID.class,f.tenant());
                held.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                await(release);
                return true;
            }));
            Future<EvtSimulationService.Claim> evt;
            Future<?> offboard;
            try{
                int gate=held.get(10,TimeUnit.SECONDS);
                evt=pool.submit(()->{
                    if(!complete)return simulation.claim(f.operator(),f.tenant()).orElseThrow();
                    assertTrue(simulation.complete(f.operator(),f.tenant(),initial,EvtSimulationService.Result.ACCEPTED));
                    return initial;
                });
                int evtPid=awaitBlockedBy(gate);
                offboard=pool.submit(()->separation.offboard(f.owner(),f.tenant(),f.recipient(),version));
                awaitBlockedBy(evtPid);
            }finally{release.countDown();}
            assertTrue(blocker.get(20,TimeUnit.SECONDS));
            var claim=evt.get(20,TimeUnit.SECONDS);
            offboard.get(20,TimeUnit.SECONDS);
            if(complete){
                assertEquals("SIMULATED",simulationState(x));
                assertEquals(List.of("ACCEPTED"),simulationHistory(x));
            }else{
                assertEquals("LEASED",simulationState(x));
                assertFalse(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
                assertEquals("DEAD",simulationState(x));
                assertEquals(List.of("PERMANENT"),simulationHistory(x));
            }
        }
    }

    @Test void simulationClaimOwnsFenceBeforeConcurrentOffboardPg() throws Exception {
        pgOnly();simulationEvtFirstRace(false);
    }

    @Test void simulationCompleteOwnsFenceBeforeConcurrentOffboardPg() throws Exception {
        pgOnly();simulationEvtFirstRace(true);
    }

    @Test void simulationRealRehireDoesNotRevivePendingOrLeasedIntentPg() throws Exception {
        pgOnly();
        for(boolean leased:List.of(false,true)){
            var x=simulationFixture();var f=x.f();
            var claim=leased?simulation.claim(f.operator(),f.tenant()).orElseThrow():null;
            long oldVersion=membershipVersion(f.tenant(),f.recipient());
            long left=separation.offboard(f.owner(),f.tenant(),f.recipient(),oldVersion).rowVersion();
            var invite=lifecycleEnrollment.rehire(f.owner(),f.tenant(),f.recipient(),left,UUID.randomUUID());
            try(var issuer=new JourneySignedActorFixture()){
                var recipient=issuer.resolve(jdbc,users,f.recipient());
                assertEquals("ACTIVE",lifecycleEnrollment.acceptVersioned(recipient,f.tenant(),
                    invite.invitationId(),invite.generation(),invite.rowVersion()).status());
            }
            roles.assign(f.owner(),f.tenant(),f.recipient(),f.recipientRole());
            assertTrue(membershipVersion(f.tenant(),f.recipient())>oldVersion);
            if(leased)assertFalse(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
            else assertTrue(simulation.claim(f.operator(),f.tenant()).isEmpty());
            assertEquals("DEAD",simulationState(x));
            assertEquals(leased?List.of("PERMANENT"):List.of(),simulationHistory(x));
            var generation=pinnedGeneration(x);
            assertEquals(oldVersion,generation.getFirst());
            assertEquals(x.intent(),simulation.enqueue(f.operator(),f.tenant(),x.rule(),1,x.source().event(),f.recipient()).orElseThrow());
            assertRetired(x,claim);
            assertEquals(generation,pinnedGeneration(x));
            var fresh=placed(f);
            var newIntent=simulation.enqueue(f.operator(),f.tenant(),x.rule(),1,fresh.event(),f.recipient()).orElseThrow();
            assertNotEquals(x.intent(),newIntent);
            var newClaim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
            assertEquals(newIntent,newClaim.intent());
            assertTrue(simulation.complete(f.operator(),f.tenant(),newClaim,EvtSimulationService.Result.ACCEPTED));
            assertEquals("DEAD",simulationState(x));
        }
    }

    @Test void simulationRecipientGrantRevocationBeforeCompletionPg() throws Exception {
        pgOnly();
        var x=simulationFixture();var f=x.f();
        var claim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        roles.revoke(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        assertFalse(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
        assertEquals("DEAD",simulationState(x));
        assertEquals(List.of("PERMANENT"),simulationHistory(x));
    }

    @Test void simulationConcurrentConflictingCompletePg() throws Exception {
        pgOnly();
        var x=simulationFixture();var f=x.f();
        var claim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{await(start);return simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED);});
            var b=pool.submit(()->{await(start);return simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.RETRYABLE);});
            start.countDown();
            boolean accepted=a.get(20,TimeUnit.SECONDS),retry=b.get(20,TimeUnit.SECONDS);
            assertNotEquals(accepted,retry);
            assertEquals(accepted?"SIMULATED":"PENDING",simulationState(x));
            assertEquals(List.of(accepted?"ACCEPTED":"RETRYABLE"),simulationHistory(x));
        }
        assertFalse(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
        assertEquals(1L,jdbc.queryForObject("""
            SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?
            AND attempt_count=1 AND lease_token IS NULL AND lease_actor IS NULL AND leased_until IS NULL
            """,Long.class,f.tenant(),x.intent()));
    }

    @Test void simulationAuthorizedForeignLeaseOwnerCannotCompletePg() throws Exception {
        pgOnly();
        var x=simulationFixture();var f=x.f();
        var claim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        UUID org=jdbc.queryForObject("SELECT organization_id FROM public.iam_workspace WHERE id=?",UUID.class,f.tenant());
        UUID other=user(org,OrganizationMembershipEntity.Role.MEMBER);
        roles.assign(f.owner(),f.tenant(),other,f.operatorRole());
        try(var issuer=new JourneySignedActorFixture()){
            var actor=issuer.resolve(jdbc,users,other);
            assertFalse(simulation.complete(actor,f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
        }
        assertEquals("LEASED",simulationState(x));
        assertEquals(List.of("CLAIMED"),simulationHistory(x));
        assertEquals(claim.token(),jdbc.queryForObject("SELECT lease_token FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?",UUID.class,f.tenant(),x.intent()));
        assertTrue(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
        assertEquals(List.of("ACCEPTED"),simulationHistory(x));
    }

    private void evtChild(String mode,SimulationFixture x,EvtSimulationService.Claim claim,int exit) throws Exception {
        var args=new java.util.ArrayList<String>(List.of(
            java.nio.file.Path.of(System.getProperty("java.home"),"bin","java").toString(),
            "-cp",System.getProperty("surefire.test.class.path",System.getProperty("java.class.path")),
            EvtCrashWorker.class.getName(),mode,x.f().tenant().toString(),x.intent().toString(),x.f().operator().userId().toString()));
        if(claim!=null){args.add(claim.token().toString());args.add(Integer.toString(claim.attempt()));}
        var log=java.nio.file.Files.createTempFile("evt-crash-", ".log");
        Process child=new ProcessBuilder(args).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try{
            assertTrue(child.waitFor(120,TimeUnit.SECONDS),"EVT child timeout: "+mode);
            assertEquals(exit,child.exitValue(),()->{
                try{return mode+" "+java.nio.file.Files.readString(log);}
                catch(java.io.IOException e){return mode+" "+e;}
            });
            System.out.println("EVT-JVM-EXIT "+mode+" "+exit);
        }finally{
            if(child.isAlive()){child.destroyForcibly();child.waitFor(10,TimeUnit.SECONDS);}
            java.nio.file.Files.deleteIfExists(log);
        }
    }

    private void expireCrashLease(SimulationFixture x){
        assertEquals(1,jdbc.update("UPDATE crm.evt_delivery_intent SET leased_until=clock_timestamp()-interval '1 second' WHERE tenant_id=? AND id=?",x.f().tenant(),x.intent()));
    }

    @Test void simulationIndependentJvmClaimCrashPg() throws Exception {
        pgOnly();
        var x=simulationFixture();
        evtChild("CLAIM_PRE",x,null,81);
        assertEquals("PENDING",simulationState(x));
        assertTrue(simulationHistory(x).isEmpty());
        assertEquals(0,jdbc.queryForObject("SELECT attempt_count FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?",Integer.class,x.f().tenant(),x.intent()));
        evtChild("CLAIM_POST",x,null,82);
        assertEquals("LEASED",simulationState(x));
        assertEquals(List.of("CLAIMED"),simulationHistory(x));
        expireCrashLease(x);
        evtChild("CLAIM_RECOVER",x,null,0);
        assertEquals("SIMULATED",simulationState(x));
        assertEquals(List.of("EXPIRED","ACCEPTED"),simulationHistory(x));
    }

    @Test void simulationIndependentJvmCompleteCrashPg() throws Exception {
        pgOnly();
        var x=simulationFixture();var f=x.f();
        var claim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        // Extend synthetic lease only to isolate process-start latency from crash semantics.
        jdbc.update("UPDATE crm.evt_delivery_intent SET leased_until=clock_timestamp()+interval '10 minutes' WHERE tenant_id=? AND id=?",f.tenant(),x.intent());
        evtChild("COMPLETE_PRE",x,claim,83);
        assertEquals("LEASED",simulationState(x));
        assertEquals(List.of("CLAIMED"),simulationHistory(x));
        evtChild("COMPLETE_POST",x,claim,84);
        assertEquals("SIMULATED",simulationState(x));
        assertEquals(List.of("ACCEPTED"),simulationHistory(x));
        evtChild("COMPLETE_REPLAY",x,claim,0);
        assertEquals(List.of("ACCEPTED"),simulationHistory(x));
    }

    @Test void simulationIndependentJvmDurableRetryPg() throws Exception {
        pgOnly();
        var x=simulationFixture();var f=x.f();
        var claim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        jdbc.update("UPDATE crm.evt_delivery_intent SET leased_until=clock_timestamp()+interval '10 minutes' WHERE tenant_id=? AND id=?",f.tenant(),x.intent());
        evtChild("RETRY_POST",x,claim,85);
        assertEquals("PENDING",simulationState(x));
        assertEquals(List.of("RETRYABLE"),simulationHistory(x));
        assertEquals(60L,jdbc.queryForObject("""
            SELECT CAST(EXTRACT(EPOCH FROM (i.next_attempt_at-a.finished_at)) AS bigint)
            FROM crm.evt_delivery_intent i JOIN crm.evt_delivery_attempt a
              ON a.tenant_id=i.tenant_id AND a.intent_id=i.id
            WHERE i.tenant_id=? AND i.id=? AND a.attempt_no=1
            """,Long.class,f.tenant(),x.intent()));
        jdbc.update("UPDATE crm.evt_delivery_intent SET next_attempt_at=clock_timestamp()-interval '1 second' WHERE tenant_id=? AND id=?",f.tenant(),x.intent());
        evtChild("CLAIM_RECOVER",x,null,0);
        assertEquals("SIMULATED",simulationState(x));
        assertEquals(List.of("RETRYABLE","ACCEPTED"),simulationHistory(x));
    }


    @Test void simulationIndependentJvmExpiredLeaseAfterRehirePg() throws Exception {
        pgOnly();
        var x=simulationFixture();var f=x.f();
        var generation=pinnedGeneration(x);
        evtChild("CLAIM_POST",x,null,82);
        assertEquals("LEASED",simulationState(x));
        assertEquals(List.of("CLAIMED"),simulationHistory(x));
        UUID token=jdbc.queryForObject(
            "SELECT lease_token FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?",
            UUID.class,f.tenant(),x.intent());
        assertNotNull(token);
        var oldClaim=new EvtSimulationService.Claim(f.tenant(),x.intent(),token,1);
        long left=separation.offboard(f.owner(),f.tenant(),f.recipient(),generation.getFirst()).rowVersion();
        var invitation=lifecycleEnrollment.rehire(f.owner(),f.tenant(),f.recipient(),left,UUID.randomUUID());
        try(var issuer=new JourneySignedActorFixture()){
            var recipient=issuer.resolve(jdbc,users,f.recipient());
            assertEquals("ACTIVE",lifecycleEnrollment.acceptVersioned(recipient,f.tenant(),
                invitation.invitationId(),invitation.generation(),invitation.rowVersion()).status());
        }
        roles.assign(f.owner(),f.tenant(),f.recipient(),f.recipientRole());
        assertTrue(membershipVersion(f.tenant(),f.recipient())>generation.getFirst());
        expireCrashLease(x);
        // A newly started process must retire the original lease, not create attempt 2.
        evtChild("CLAIM_EMPTY",x,null,0);
        assertRetired(x,oldClaim);
        assertEquals(generation,pinnedGeneration(x));
        assertEquals(x.intent(),simulation.enqueue(f.operator(),f.tenant(),x.rule(),1,
            x.source().event(),f.recipient()).orElseThrow());
        assertRetired(x,oldClaim);
        var fresh=placed(f);
        UUID newId=simulation.enqueue(f.operator(),f.tenant(),x.rule(),1,fresh.event(),f.recipient()).orElseThrow();
        assertNotEquals(x.intent(),newId);
        var newClaim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        assertEquals(newId,newClaim.intent());
        assertTrue(simulation.complete(f.operator(),f.tenant(),newClaim,EvtSimulationService.Result.ACCEPTED));
        assertEquals("DEAD",simulationState(x));
    }

    @Test void simulationIndependentJvmUnknownOutcomeIsTerminalPg() throws Exception {
        pgOnly();
        var x=simulationFixture();var f=x.f();
        var claim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        assertEquals(1,jdbc.update(
            "UPDATE crm.evt_delivery_intent SET leased_until=clock_timestamp()+interval '10 minutes' WHERE tenant_id=? AND id=?",
            f.tenant(),x.intent()));
        evtChild("UNKNOWN_POST",x,claim,86);
        assertEquals("UNKNOWN",simulationState(x));
        assertEquals(List.of("UNKNOWN"),simulationHistory(x));
        evtChild("CLAIM_EMPTY",x,null,0);
        assertFalse(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.ACCEPTED));
        assertFalse(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.RETRYABLE));
        assertEquals(x.intent(),simulation.enqueue(f.operator(),f.tenant(),x.rule(),1,
            x.source().event(),f.recipient()).orElseThrow());
        assertTrue(simulation.claim(f.operator(),f.tenant()).isEmpty());
        assertEquals("UNKNOWN",simulationState(x));
        assertEquals(List.of("UNKNOWN"),simulationHistory(x));
        assertEquals(1L,jdbc.queryForObject("""
            SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?
              AND state='UNKNOWN' AND attempt_count=1 AND lease_token IS NULL
              AND lease_actor IS NULL AND leased_until IS NULL
            """,Long.class,f.tenant(),x.intent()));
        assertEquals(0L,jdbc.queryForObject(
            "SELECT count(*) FROM crm.evt_notification WHERE tenant_id=?",Long.class,f.tenant()));
    }

    @Test void simulationConcurrentClaimAndStaleLeaseFencingPg() throws Exception {
        pgOnly();
        var x=simulationFixture();var f=x.f();
        var start=new CountDownLatch(1);
        java.util.concurrent.Callable<java.util.Optional<EvtSimulationService.Claim>> claim=()->{
            await(start);return simulation.claim(f.operator(),f.tenant());
        };
        EvtSimulationService.Claim first;
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(claim);var b=pool.submit(claim);start.countDown();
            var left=a.get(20,TimeUnit.SECONDS);var right=b.get(20,TimeUnit.SECONDS);
            assertNotEquals(left.isPresent(),right.isPresent());
            first=left.or(()->right).orElseThrow();
        }
        jdbc.update("UPDATE crm.evt_delivery_intent SET leased_until=clock_timestamp()-interval '1 second' WHERE tenant_id=? AND id=?",
            f.tenant(),x.intent());
        assertFalse(simulation.complete(f.operator(),f.tenant(),first,EvtSimulationService.Result.ACCEPTED));
        var second=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        assertEquals(2,second.attempt());
        assertNotEquals(first.token(),second.token());
        assertFalse(simulation.complete(f.operator(),f.tenant(),first,EvtSimulationService.Result.ACCEPTED));
        assertTrue(simulation.complete(f.operator(),f.tenant(),second,EvtSimulationService.Result.ACCEPTED));
        assertFalse(simulation.complete(f.operator(),f.tenant(),second,EvtSimulationService.Result.ACCEPTED));
        assertEquals("SIMULATED",simulationState(x));
        assertEquals(List.of("EXPIRED","ACCEPTED"),simulationHistory(x));
        assertTrue(simulation.claim(f.operator(),f.tenant()).isEmpty());
    }

    @Test void simulationRetryBudgetAndUnknownOutcomeAreTerminalPg() throws Exception {
        pgOnly();
        var x=simulationFixture();var f=x.f();
        long[] seconds={60,600,3600};
        for(int i=1;i<=4;i++){
            var claim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
            assertEquals(i,claim.attempt());
            assertTrue(simulation.complete(f.operator(),f.tenant(),claim,EvtSimulationService.Result.RETRYABLE));
            if(i<4){
                assertEquals("PENDING",simulationState(x));
                assertTrue(simulation.claim(f.operator(),f.tenant()).isEmpty());
                Long delay=jdbc.queryForObject("""
                    SELECT CAST(EXTRACT(EPOCH FROM (next_attempt_at-clock_timestamp())) AS bigint)
                    FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?
                    """,Long.class,f.tenant(),x.intent());
                assertTrue(delay>=seconds[i-1]-10 && delay<=seconds[i-1]+1);
                jdbc.update("UPDATE crm.evt_delivery_intent SET next_attempt_at=clock_timestamp()-interval '1 second' WHERE tenant_id=? AND id=?",
                    f.tenant(),x.intent());
            }
        }
        assertEquals("DEAD",simulationState(x));
        assertEquals(List.of("RETRYABLE","RETRYABLE","RETRYABLE","RETRYABLE"),simulationHistory(x));
        assertTrue(simulation.claim(f.operator(),f.tenant()).isEmpty());
        var y=simulationFixture();
        var c=simulation.claim(y.f().operator(),y.f().tenant()).orElseThrow();
        assertTrue(simulation.complete(y.f().operator(),y.f().tenant(),c,EvtSimulationService.Result.UNKNOWN));
        assertEquals("UNKNOWN",simulationState(y));
        assertTrue(simulation.claim(y.f().operator(),y.f().tenant()).isEmpty());
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "UPDATE crm.evt_delivery_attempt SET result='ACCEPTED' WHERE tenant_id=? AND intent_id=?",
            y.f().tenant(),y.intent()));
    }

    @Test void simulationCrashOnFinalClaimTerminatesWithoutFifthAttemptPg() throws Exception {
        pgOnly();
        var x=simulationFixture();var f=x.f();
        for(int i=1;i<=4;i++){
            var claim=simulation.claim(f.operator(),f.tenant()).orElseThrow();
            assertEquals(i,claim.attempt());
            jdbc.update("UPDATE crm.evt_delivery_intent SET leased_until=clock_timestamp()-interval '1 second' WHERE tenant_id=? AND id=?",
                f.tenant(),x.intent());
        }
        assertTrue(simulation.claim(f.operator(),f.tenant()).isEmpty());
        assertEquals("DEAD",simulationState(x));
        assertEquals(List.of("EXPIRED","EXPIRED","EXPIRED","EXPIRED"),simulationHistory(x));
    }


    @Autowired EventDispatcher dispatcher;
    @Autowired EventMaterializer materializer;
    @Autowired NotificationInboxService inbox;

    private record InappFixture(Fixture f,Source source,UUID rule,VerifiedActor recipient) {}
    private InappFixture inappFixture() throws Exception {
        Fixture f=setup();
        Source source=placed(f);
        var draft=eventPolicies.create(f.operator(),f.tenant(),
            new EventPolicyService.DraftInput(null,"Order {{order.id}}",Set.of(f.recipient())));
        roles.grant(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_INAPP_QUALIFY);
        roles.grant(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.EVT_INBOX_READ);
        try(var issuer=new JourneySignedActorFixture()){
            return new InappFixture(f,source,draft.ruleId(),issuer.resolve(jdbc,users,f.recipient()));
        }
    }
    private long candidates(InappFixture x){
        return jdbc.queryForObject("SELECT count(*) FROM crm.evt_event_candidate WHERE tenant_id=?",
            Long.class,x.f().tenant());
    }
    private long receipts(InappFixture x){
        return jdbc.queryForObject("""
            SELECT count(*) FROM crm.int_fact_consumer_receipt WHERE tenant_id=? AND consumer_code=?
            """,Long.class,x.f().tenant(),EventDispatcher.CONSUMER);
    }
    private long notifications(InappFixture x){
        return jdbc.queryForObject("SELECT count(*) FROM crm.evt_notification WHERE tenant_id=?",
            Long.class,x.f().tenant());
    }
    private java.util.Optional<UUID> materialize(InappFixture x){
        return materializer.materialize(x.f().operator(),x.f().tenant(),x.rule(),1,x.source().event(),x.f().recipient());
    }

    @Test void canonicalCandidateAndReceiptRollbackTogetherPg() throws Exception {
        pgOnly();
        var x=inappFixture();UUID tenant=x.f().tenant();
        dispatcher.open(tenant);
        assertThrows(SecurityException.class,()->materialize(x));
        assertThrows(IllegalStateException.class,()->dispatcher.step(tenant,()->{
            throw new IllegalStateException("EVT_TEST_AFTER_CANDIDATE");
        }));
        assertEquals(0L,candidates(x));
        assertEquals(0L,receipts(x));
        assertEquals(0L,notifications(x));
        assertEquals(x.source().event(),dispatcher.step(tenant).orElseThrow().key().sourceId());
        assertEquals(1L,candidates(x));
        assertEquals(1L,receipts(x));
        dispatcher.open(tenant);
        assertTrue(dispatcher.step(tenant).isEmpty());
        assertEquals(0L,notifications(x)); // replay never creates an inbox effect
    }

    @Autowired org.springframework.web.context.WebApplicationContext nativeWeb;
    @Autowired NativeSessionService nativeSessions;
    @Autowired kz.rm.url.PublicUrlResolver canonicalUrls;
    @Autowired kz.rm.url.BusinessUrlResolver businessUrls;
    @Autowired EmailIdentityCrypto nativeCrypto;

    private jakarta.servlet.http.Cookie nativeCsrf(org.springframework.test.web.servlet.MockMvc mvc) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/iam/auth/csrf").secure(true))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
            .andReturn().getResponse().getCookie("__Host-rm-csrf");
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder nativeWrite(
            org.springframework.test.web.servlet.MockMvc mvc,String path) throws Exception {
        var csrf=nativeCsrf(mvc);
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).secure(true)
            .header("Origin",canonicalUrls.origin().toString()).cookie(csrf).header("X-RM-CSRF",csrf.getValue())
            .contentType("application/json");
    }
    private String nativeRecipient(org.springframework.test.web.servlet.MockMvc mvc) throws Exception {
        var mapper=new tools.jackson.databind.ObjectMapper();
        String email="evt-native-"+UUID.randomUUID()+"@example.kz",password="Native EVT test password 123";
        mvc.perform(nativeWrite(mvc,"/api/v1/iam/auth/registrations")
            .content(mapper.writeValueAsString(java.util.Map.of("email",email))))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isAccepted());
        var proof=jdbc.query("""
            SELECT c.id,c.token_envelope FROM public.iam_email_verification_challenge c
            JOIN public.iam_email_identity e ON e.id=c.email_identity_id
            WHERE e.active_lookup_hmac=? AND c.purpose='NATIVE_REGISTRATION'
            """,rs->{if(!rs.next())throw new AssertionError("Missing registration proof");
                return java.util.Map.of("challengeId",rs.getObject(1,UUID.class),"proof",nativeCrypto.decrypt(rs.getBytes(2)),"password",password);
            },nativeCrypto.lookup(email));
        mvc.perform(nativeWrite(mvc,"/api/v1/iam/auth/registrations/verify").content(mapper.writeValueAsString(proof)))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
        return nativeSessions.login(email,password).token();
    }

    @Test void nativeInboxJoinsAdmissionAndAcknowledgesOncePg() throws Exception {
        pgOnly();
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(nativeWeb)
            .addFilters(nativeWeb.getBean("springSecurityFilterChain",jakarta.servlet.Filter.class)).build();
        String token=nativeRecipient(mvc),otherToken=nativeRecipient(mvc);
        UUID recipient=nativeSessions.withActor(token,VerifiedActor::userId);
        UUID other=nativeSessions.withActor(otherToken,VerifiedActor::userId);
        Fixture f=setup(recipient);
        UUID organizationId=jdbc.queryForObject("SELECT organization_id FROM public.iam_workspace WHERE id=?",UUID.class,f.tenant());
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),organizationId,other,OrganizationMembershipEntity.Role.MEMBER));
        roles.assign(f.owner(),f.tenant(),other,f.recipientRole());
        Source source=placed(f);
        var draft=eventPolicies.create(f.operator(),f.tenant(),
            new EventPolicyService.DraftInput(null,"New order received",Set.of(recipient)));
        roles.grant(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_INAPP_QUALIFY);
        roles.grant(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.EVT_INBOX_READ);
        dispatcher.open(f.tenant());dispatcher.step(f.tenant()).orElseThrow();
        UUID id=materializer.materialize(f.operator(),f.tenant(),draft.ruleId(),1,source.event(),recipient).orElseThrow();
        String root="/api/v1/tenants/"+f.tenant()+"/notifications";
        var cookie=new jakarta.servlet.http.Cookie(NativeSessionCookie.NAME,token);
        var otherCookie=new jakarta.servlet.http.Cookie(NativeSessionCookie.NAME,otherToken);
        var get=org.springframework.test.web.servlet.result.MockMvcResultMatchers.status();
        String orderPath="/api/v1/tenants/"+f.tenant()+"/sales/orders/"+source.order();
        var notificationUri=businessUrls.notification(f.tenant(),id);
        String notificationFingerprint=jdbc.queryForObject(
            "SELECT md5(to_jsonb(n)::text) FROM crm.evt_notification n WHERE tenant_id=? AND id=?",
            String.class,f.tenant(),id);
        String orderFingerprint=jdbc.queryForObject(
            "SELECT md5(to_jsonb(o)::text) FROM crm.sales_order o WHERE tenant_id=? AND id=?",
            String.class,f.tenant(),source.order());
        assertNotEquals(source.event(),source.order());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(root).secure(true).cookie(cookie).param("unreadOnly","true"))
            .andExpect(get.isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.totalElements").value(1))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.items[0].id").value(id.toString()))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.items[0].target").doesNotExist());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(root+"/unread-count").secure(true).cookie(cookie))
            .andExpect(get.isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.count").value(1));
        var detailResponse=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(notificationUri).secure(true).cookie(cookie))
            .andExpect(get.isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.event").value(source.event().toString()))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.plainText").value("New order received"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.target.type").value("SALES_ORDER"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.target.id").value(source.order().toString()))
            .andReturn().getResponse();
        String expectedLink="<"+canonicalUrls.baseUrl()+orderPath+">; rel=\"related\"";
        assertEquals(java.util.List.of(expectedLink),detailResponse.getHeaders("Link"));
        assertEquals("no-store",detailResponse.getHeader("Cache-Control"));
        String link=detailResponse.getHeader("Link");
        var target=java.net.URI.create(link.substring(1,link.indexOf('>')));
        assertEquals(businessUrls.salesOrder(f.tenant(),source.order()),target);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(target).secure(true))
            .andExpect(get.isUnauthorized())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().doesNotExist("Link"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(target).secure(true).cookie(cookie))
            .andExpect(get.isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.order.id").value(source.order().toString()));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(root+"/"+UUID.randomUUID()).secure(true).cookie(cookie))
            .andExpect(get.isForbidden());
        assertEquals(notificationFingerprint,jdbc.queryForObject(
            "SELECT md5(to_jsonb(n)::text) FROM crm.evt_notification n WHERE tenant_id=? AND id=?",
            String.class,f.tenant(),id));
        assertEquals(orderFingerprint,jdbc.queryForObject(
            "SELECT md5(to_jsonb(o)::text) FROM crm.sales_order o WHERE tenant_id=? AND id=?",
            String.class,f.tenant(),source.order()));
        assertNull(inboxReadAt(f.tenant(),id));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(root).secure(true).cookie(otherCookie))
            .andExpect(get.isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.totalElements").value(0));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(notificationUri).secure(true).cookie(otherCookie))
            .andExpect(get.isForbidden()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().doesNotExist("Link"));
        mvc.perform(nativeWrite(mvc,root+"/"+id+"/read").cookie(otherCookie)).andExpect(get.isForbidden());
        assertNull(inboxReadAt(f.tenant(),id));
        assertThrows(IllegalStateException.class,()->nativeSessions.withActor(token,a->{
            inbox.nativeMarkRead(a,f.tenant(),id);
            throw new IllegalStateException("FORCED_NATIVE_ROLLBACK");
        }));
        assertNull(inboxReadAt(f.tenant(),id),"ACK must not commit independently of Native session");
        mvc.perform(nativeWrite(mvc,root+"/"+id+"/read").cookie(cookie)).andExpect(get.isOk());
        var first=inboxReadAt(f.tenant(),id);assertNotNull(first);
        mvc.perform(nativeWrite(mvc,root+"/"+id+"/read").cookie(cookie)).andExpect(get.isOk());
        assertEquals(first,inboxReadAt(f.tenant(),id));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(root+"/unread-count").secure(true).cookie(cookie))
            .andExpect(get.isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.count").value(0));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(root).secure(true).cookie(cookie).param("unreadOnly","true"))
            .andExpect(get.isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.totalElements").value(0));
        for(var permission:List.of(DomainPermission.EVT_INBOX_READ,DomainPermission.SALES_ORDER_READ)){
            roles.revoke(f.owner(),f.tenant(),f.recipientRole(),permission);
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(root).secure(true).cookie(cookie)).andExpect(get.isForbidden());
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(notificationUri).secure(true).cookie(cookie)).andExpect(get.isForbidden())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().doesNotExist("Link"));
            if(permission==DomainPermission.SALES_ORDER_READ)
                mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(target).secure(true).cookie(cookie)).andExpect(get.isForbidden());
            mvc.perform(nativeWrite(mvc,root+"/"+id+"/read").cookie(cookie)).andExpect(get.isForbidden());
            assertEquals(first,inboxReadAt(f.tenant(),id));
            roles.grant(f.owner(),f.tenant(),f.recipientRole(),permission);
        }
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/tenants/"+UUID.randomUUID()+"/notifications").secure(true).cookie(cookie))
            .andExpect(get.isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/tenants/"+UUID.randomUUID()+"/notifications/"+id).secure(true).cookie(cookie))
            .andExpect(get.isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(root+"/"+id).secure(true).cookie(cookie))
            .andExpect(get.isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.target.id").value(source.order().toString()));
        assertEquals(first,inboxReadAt(f.tenant(),id));
        assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_notification WHERE tenant_id=?",Long.class,f.tenant()));
    }

    @Test void transactionalInappIsIdempotentAndRecipientOnlyPg() throws Exception {
        pgOnly();
        var x=inappFixture();var f=x.f();
        dispatcher.open(f.tenant());dispatcher.step(f.tenant()).orElseThrow();
        UUID id=materialize(x).orElseThrow();
        assertEquals(id,materialize(x).orElseThrow());
        assertEquals(1L,notifications(x));
        var item=inbox.list(x.recipient(),f.tenant(),10).getFirst();
        assertEquals(id,item.id());
        assertEquals("Order "+x.source().order(),item.plainText());
        assertNull(item.readAt());
        assertThrows(SecurityException.class,()->inbox.list(f.operator(),f.tenant(),10));
        roles.grant(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_INBOX_READ);
        assertTrue(inbox.list(f.operator(),f.tenant(),10).isEmpty());
        assertFalse(inbox.markRead(f.operator(),f.tenant(),id));
        assertTrue(inbox.markRead(x.recipient(),f.tenant(),id));
        var read=inbox.list(x.recipient(),f.tenant(),10).getFirst().readAt();
        assertNotNull(read);
        assertTrue(inbox.markRead(x.recipient(),f.tenant(),id));
        assertEquals(read,inbox.list(x.recipient(),f.tenant(),10).getFirst().readAt());
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "UPDATE crm.evt_notification SET plain_text='changed' WHERE tenant_id=? AND id=?",f.tenant(),id));
        var foreign=inappFixture();
        assertThrows(SecurityException.class,()->inbox.list(x.recipient(),foreign.f().tenant(),10));
        assertFalse(inbox.markRead(foreign.recipient(),foreign.f().tenant(),id));
    }


    private java.time.Instant inboxReadAt(UUID tenant,UUID id){
        return jdbc.queryForObject("""
            SELECT read_at FROM crm.evt_notification WHERE tenant_id=? AND id=?
            """,(rs,n)->rs.getTimestamp(1)==null?null:rs.getTimestamp(1).toInstant(),tenant,id);
    }

    @Test void inboxConcurrentMarkReadPreservesFirstAcknowledgementPg() throws Exception {
        pgOnly();
        var x=inappFixture();var f=x.f();
        dispatcher.open(f.tenant());dispatcher.step(f.tenant()).orElseThrow();
        UUID id=materialize(x).orElseThrow();
        var start=new CountDownLatch(1);
        Callable<Boolean> ack=()->{await(start);return inbox.markRead(x.recipient(),f.tenant(),id);};
        try(var pool=Executors.newFixedThreadPool(2)){
            var first=pool.submit(ack);var second=pool.submit(ack);start.countDown();
            assertTrue(first.get(20,TimeUnit.SECONDS));
            assertTrue(second.get(20,TimeUnit.SECONDS));
        }
        var read=inboxReadAt(f.tenant(),id);
        assertNotNull(read);
        assertEquals(read,inbox.list(x.recipient(),f.tenant(),10).getFirst().readAt());
        assertTrue(inbox.markRead(x.recipient(),f.tenant(),id));
        assertEquals(id,materialize(x).orElseThrow());
        assertEquals(read,inboxReadAt(f.tenant(),id));
        assertEquals(1L,notifications(x));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("""
            UPDATE crm.evt_notification SET read_at=read_at+interval '1 second'
            WHERE tenant_id=? AND id=?
            """,f.tenant(),id));
        assertEquals(read,inboxReadAt(f.tenant(),id));
        for(var permission:List.of(DomainPermission.EVT_INBOX_READ,DomainPermission.SALES_ORDER_READ)){
            roles.revoke(f.owner(),f.tenant(),f.recipientRole(),permission);
            assertThrows(SecurityException.class,()->inbox.list(x.recipient(),f.tenant(),10));
            assertThrows(SecurityException.class,()->inbox.markRead(x.recipient(),f.tenant(),id));
            assertEquals(read,inboxReadAt(f.tenant(),id));
            roles.grant(f.owner(),f.tenant(),f.recipientRole(),permission);
        }
    }

    @Test void inboxOffboardBeforeMarkReadDeniesWithoutMutationPg() throws Exception {
        pgOnly();
        var x=inappFixture();var f=x.f();
        dispatcher.open(f.tenant());dispatcher.step(f.tenant()).orElseThrow();
        UUID id=materialize(x).orElseThrow();
        long version=membershipVersion(f.tenant(),f.recipient());
        var tx=new TransactionTemplate(manager);
        var held=new CompletableFuture<Integer>();
        var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var left=pool.submit(()->tx.execute(status->{
                separation.offboard(f.owner(),f.tenant(),f.recipient(),version);
                held.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                await(release);
                return true;
            }));
            Future<?> ack;
            try{
                int gate=held.get(10,TimeUnit.SECONDS);
                ack=pool.submit(()->assertThrows(SecurityException.class,()->
                    inbox.markRead(x.recipient(),f.tenant(),id)));
                awaitBlockedBy(gate);
            }finally{release.countDown();}
            assertTrue(left.get(20,TimeUnit.SECONDS));
            ack.get(20,TimeUnit.SECONDS);
        }
        assertNull(inboxReadAt(f.tenant(),id));
        assertEquals(1L,notifications(x));
        assertThrows(SecurityException.class,()->inbox.list(x.recipient(),f.tenant(),10));
    }

    @Test void inboxMarkReadBeforeOffboardCommitsOncePg() throws Exception {
        pgOnly();
        var x=inappFixture();var f=x.f();
        dispatcher.open(f.tenant());dispatcher.step(f.tenant()).orElseThrow();
        UUID id=materialize(x).orElseThrow();
        long version=membershipVersion(f.tenant(),f.recipient());
        var tx=new TransactionTemplate(manager);
        var held=new CompletableFuture<Integer>();
        var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(3)){
            var blocker=pool.submit(()->tx.execute(status->{
                jdbc.queryForObject("""
                    SELECT id FROM crm.evt_notification WHERE tenant_id=? AND id=? FOR UPDATE
                    """,UUID.class,f.tenant(),id);
                held.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                await(release);
                return true;
            }));
            Future<Boolean> ack;
            Future<?> left;
            try{
                int gate=held.get(10,TimeUnit.SECONDS);
                ack=pool.submit(()->inbox.markRead(x.recipient(),f.tenant(),id));
                int ackPid=awaitBlockedBy(gate);
                left=pool.submit(()->separation.offboard(f.owner(),f.tenant(),f.recipient(),version));
                awaitBlockedBy(ackPid);
            }finally{release.countDown();}
            assertTrue(blocker.get(20,TimeUnit.SECONDS));
            assertTrue(ack.get(20,TimeUnit.SECONDS));
            left.get(20,TimeUnit.SECONDS);
        }
        var read=inboxReadAt(f.tenant(),id);
        assertNotNull(read);
        assertThrows(SecurityException.class,()->inbox.markRead(x.recipient(),f.tenant(),id));
        assertEquals(read,inboxReadAt(f.tenant(),id));
        assertEquals(1L,notifications(x));
    }

    // Characterizes existing delivered Sales history; does not approve a new retention policy.
    @Test void inboxHistoricalVisibilityAfterRehireCharacterizationPg() throws Exception {
        pgOnly();
        var x=inappFixture();var f=x.f();
        dispatcher.open(f.tenant());dispatcher.step(f.tenant()).orElseThrow();
        UUID id=materialize(x).orElseThrow();
        assertTrue(inbox.markRead(x.recipient(),f.tenant(),id));
        var original=inbox.list(x.recipient(),f.tenant(),10).getFirst();
        long version=membershipVersion(f.tenant(),f.recipient());
        long left=separation.offboard(f.owner(),f.tenant(),f.recipient(),version).rowVersion();
        assertThrows(SecurityException.class,()->inbox.list(x.recipient(),f.tenant(),10));
        assertThrows(SecurityException.class,()->inbox.markRead(x.recipient(),f.tenant(),id));
        assertThrows(SecurityException.class,()->materialize(x));
        var invite=lifecycleEnrollment.rehire(f.owner(),f.tenant(),f.recipient(),left,UUID.randomUUID());
        try(var issuer=new JourneySignedActorFixture()){
            var recipient=issuer.resolve(jdbc,users,f.recipient());
            assertEquals("ACTIVE",lifecycleEnrollment.acceptVersioned(recipient,f.tenant(),
                invite.invitationId(),invite.generation(),invite.rowVersion()).status());
            assertThrows(SecurityException.class,()->inbox.list(recipient,f.tenant(),10));
            roles.assign(f.owner(),f.tenant(),f.recipient(),f.recipientRole());
            assertTrue(membershipVersion(f.tenant(),f.recipient())>version);
            assertEquals(original,inbox.list(recipient,f.tenant(),10).getFirst());
            assertEquals(id,materialize(x).orElseThrow());
            assertTrue(inbox.markRead(recipient,f.tenant(),id));
            assertEquals(original,inbox.list(recipient,f.tenant(),10).getFirst());
        }
        assertEquals(1L,notifications(x));
    }

    @Autowired TenantEmployeeSeparationService separation;

    @Autowired kz.rm.iam.ReportingHierarchyService hierarchy;
    @Autowired kz.rm.tasks.TaskService tasks;
    @Autowired kz.rm.tasks.TaskOverdueQueryService radar;

    @Test void virtualShiftHandsOffAnOverdueTaskAfterNotificationRecipientLeavesPg() throws Exception {
        pgOnly();
        var x = inappFixture();
        var f = x.f();
        for (var permission : List.of(DomainPermission.TASK_READ, DomainPermission.TASK_EXECUTE)) {
            roles.grant(f.owner(), f.tenant(), f.recipientRole(), permission);
            roles.grant(f.owner(), f.tenant(), f.operatorRole(), permission);
        }
        var manager = roles.createRole(f.owner(), f.tenant(), "VE_TASK_MANAGER", "Simulation task management");
        roles.grant(f.owner(), f.tenant(), manager.id(), DomainPermission.TASK_MANAGE);
        roles.grant(f.owner(), f.tenant(), manager.id(), DomainPermission.TASK_READ);
        roles.assignOwnWorkingRole(f.owner(), f.tenant(), manager.id());
        hierarchy.setManager(f.owner(), f.tenant(), f.recipient(), f.owner().userId(), 0);
        hierarchy.setManager(f.owner(), f.tenant(), f.operator().userId(), f.owner().userId(), 0);
        var start = java.time.Instant.parse("2025-01-06T08:00:00Z");
        var shift = new kz.rm.simulation.engine.SimulationEngine(start, java.time.ZoneOffset.UTC, 16_080_365L);
        shift.schedule(start, "placed-fact-to-inbox", () -> {
            dispatcher.open(f.tenant());
            assertEquals(x.source().event(), dispatcher.step(f.tenant()).orElseThrow().key().sourceId());
            UUID id = materialize(x).orElseThrow();
            assertEquals(id, materialize(x).orElseThrow());
            assertEquals(1L, notifications(x));
        });
        shift.runUntil(start, 1);
        var message = inbox.list(x.recipient(), f.tenant(), 10).getFirst();
        assertEquals("Order " + x.source().order(), message.plainText());

        // Manager follows up the order identified in the inbox. Due time belongs to the TASK clock.
        var due = java.time.Instant.now().minusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var task = tasks.create(f.owner(), f.tenant(), "Review order", f.recipient(), due, UUID.randomUUID().toString());
        var running = tasks.start(x.recipient(), f.tenant(), task.id(), task.version());
        shift.schedule(start.plusSeconds(3600), "radar-overdue", () -> {
            var signal = radar.listMine(x.recipient(), f.tenant(), 10, null).items().getFirst();
            assertEquals(task.id(), signal.taskId());
            assertEquals(due, signal.dueAt());
            assertEquals(running.version(), signal.sourceVersion());
        });
        shift.schedule(start.plusSeconds(7200), "offboard-and-reassign", () -> {
            separation.offboard(f.owner(), f.tenant(), f.recipient(), membershipVersion(f.tenant(), f.recipient()));
            assertThrows(SecurityException.class, () -> inbox.list(x.recipient(), f.tenant(), 10));
            assertThrows(SecurityException.class, () -> materialize(x));
            assertThrows(SecurityException.class, () -> radar.listMine(x.recipient(), f.tenant(), 10, null));
            var stopped = tasks.stopUnavailableAssigneeWork(f.owner(), f.tenant(), task.id(),
                    running.version(), UUID.randomUUID().toString());
            var assigned = tasks.ownerAssignForRecovery(f.owner(), f.tenant(), task.id(), f.operator().userId(),
                    stopped.version(), UUID.randomUUID().toString());
            var signal = radar.listMine(f.operator(), f.tenant(), 10, null).items().getFirst();
            assertEquals(task.id(), signal.taskId());
            assertEquals(assigned.version(), signal.sourceVersion());
            var resumed = tasks.resume(f.operator(), f.tenant(), task.id(), assigned.version());
            assertEquals("COMPLETED", tasks.complete(f.operator(), f.tenant(), task.id(), resumed.version()).state().name());
        });
        shift.schedule(start.plusSeconds(10800), "reconcile", () -> {
            assertTrue(radar.listMine(f.operator(), f.tenant(), 10, null).items().isEmpty());
            assertEquals(1L, candidates(x));
            assertEquals(1L, receipts(x));
            assertEquals(1L, notifications(x));
            assertEquals(List.of("CREATED", "STARTED", "BLOCKED", "ASSIGNED", "RESUMED", "COMPLETED"),
                    jdbc.queryForList("""
                            SELECT action_code FROM crm.task_event
                            WHERE tenant_id = ? AND task_id = ? ORDER BY new_version
                            """, String.class, f.tenant(), task.id()));
        });
        shift.runUntil(start.plusSeconds(10800), 3);
        assertEquals(List.of("placed-fact-to-inbox", "radar-overdue", "offboard-and-reassign", "reconcile"),
                shift.trace().stream().map(kz.rm.simulation.engine.SimulationEngine.Trace::id).toList());
    }

    @Test void offboardedRecipientAndOperatorCannotUseEvtPg() throws Exception {
        pgOnly();
        var x=inappFixture();var f=x.f();
        dispatcher.open(f.tenant());dispatcher.step(f.tenant()).orElseThrow();
        UUID id=materialize(x).orElseThrow();
        assertEquals(id,inbox.list(x.recipient(),f.tenant(),10).getFirst().id());
        long version=membershipVersion(f.tenant(),f.recipient());
        var receipt=separation.offboard(f.owner(),f.tenant(),f.recipient(),version);
        assertEquals(version+1,receipt.rowVersion());
        assertTrue(receipt.revokedRoles()>0);
        assertThrows(SecurityException.class,()->materialize(x));
        assertThrows(SecurityException.class,()->inbox.list(x.recipient(),f.tenant(),10));
        assertThrows(SecurityException.class,()->inbox.markRead(x.recipient(),f.tenant(),id));
        assertThrows(SecurityException.class,()->previews.previewStored(f.operator(),f.tenant(),x.rule(),1,x.source().event(),f.recipient()));
        assertEquals(1L,notifications(x));
        assertThrows(IamLifecycleException.class,()->separation.offboard(f.owner(),f.tenant(),f.recipient(),version));
        // Operator loses authority as well; immutable policy and historical message remain.
        separation.offboard(f.owner(),f.tenant(),f.operator().userId(),membershipVersion(f.tenant(),f.operator().userId()));
        assertThrows(SecurityException.class,()->eventPolicies.create(f.operator(),f.tenant(),
            new EventPolicyService.DraftInput(null,"Order {{order.id}}",Set.of(f.recipient()))));
        assertEquals(1L,notifications(x));
    }
    private long membershipVersion(UUID tenant,UUID user){
        return jdbc.queryForObject("""
            SELECT m.row_version FROM public.iam_org_membership m
            JOIN public.iam_workspace w ON w.organization_id=m.organization_id
            WHERE w.id=? AND m.user_id=?
            """,Long.class,tenant,user);
    }

    @Test void materializationAndInboxRecheckRecipientAndPolicyPg() throws Exception {
        pgOnly();
        var x=inappFixture();var f=x.f();
        dispatcher.open(f.tenant());dispatcher.step(f.tenant()).orElseThrow();
        roles.revoke(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        assertThrows(SecurityException.class,()->materialize(x));
        assertEquals(0L,notifications(x));
        roles.grant(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        roles.revoke(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.EVT_INBOX_READ);
        assertThrows(SecurityException.class,()->materialize(x));
        roles.grant(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.EVT_INBOX_READ);
        materialize(x).orElseThrow();
        roles.revoke(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        assertThrows(SecurityException.class,()->inbox.list(x.recipient(),f.tenant(),10));
        roles.grant(f.owner(),f.tenant(),f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        eventPolicies.revise(f.operator(),f.tenant(),x.rule(),0,
            new EventPolicyService.DraftInput(null,"New {{order.status}}",Set.of(f.recipient())));
        assertThrows(SecurityException.class,()->materialize(x));
        eventPolicies.transition(f.operator(),f.tenant(),x.rule(),1,EventPolicyService.State.PAUSED);
        assertThrows(SecurityException.class,()->materializer.materialize(f.operator(),f.tenant(),x.rule(),2,
            x.source().event(),f.recipient()));
        assertEquals(1L,notifications(x));
    }

    @Test void concurrentInappMaterializationHasSingleEffectPg() throws Exception {
        pgOnly();
        var x=inappFixture();UUID tenant=x.f().tenant();
        dispatcher.open(tenant);dispatcher.step(tenant).orElseThrow();
        var start=new CountDownLatch(1);
        Callable<UUID> call=()->{await(start);return materialize(x).orElseThrow();};
        try(var pool=Executors.newFixedThreadPool(2)){
            var first=pool.submit(call);var second=pool.submit(call);start.countDown();
            assertEquals(first.get(20,TimeUnit.SECONDS),second.get(20,TimeUnit.SECONDS));
        }
        assertEquals(1L,notifications(x));
    }


    @Test void databaseRejectsForeignAudienceAndNonAppliedReceiptPg() throws Exception {
        pgOnly();
        var a=inappFixture();var b=inappFixture();UUID tenant=a.f().tenant();
        var tx=new TransactionTemplate(manager);
        var denied=assertThrows(org.springframework.dao.DataAccessException.class,()->tx.execute(status->{
            jdbc.update("INSERT INTO crm.evt_template_revision(tenant_id,rule_id,revision,body) VALUES(?,?,2,'probe')",
                tenant,a.rule());
            jdbc.update("INSERT INTO crm.evt_rule_revision(tenant_id,rule_id,revision,audience_count) VALUES(?,?,2,1)",
                tenant,a.rule());
            jdbc.update("INSERT INTO crm.evt_rule_recipient(tenant_id,rule_id,revision,user_id) VALUES(?,?,2,?)",
                tenant,a.rule(),b.f().recipient());
            return null;
        }));
        assertTrue(denied.getMostSpecificCause().getMessage().contains("EVT_RECIPIENT_TENANT_DENIED"));
        assertEquals(1L,policyCount("evt_rule_revision",tenant,a.rule()));
        dispatcher.open(tenant);
        // Force deferred constraint evaluation inside the transaction, not an ambiguous commit wrapper.
        var rejected=assertThrows(org.springframework.dao.DataAccessException.class,()->tx.execute(status->{
            assertEquals(1,jdbc.update("""
                INSERT INTO crm.int_fact_consumer_receipt(tenant_id,consumer_code,owner_module,source_kind,
                    source_id,digest,schema_version,disposition)
                SELECT tenant_id,?,owner_module,source_kind,source_id,digest,schema_version,'OUTSIDE_COVERAGE'
                FROM crm.int_canonical_fact WHERE tenant_id=? AND source_id=?
                """,EventDispatcher.CONSUMER,tenant,a.source().event()));
            jdbc.update("INSERT INTO crm.evt_event_candidate(tenant_id,source_id) VALUES(?,?)",tenant,a.source().event());
            jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
            return null;
        }));
        assertTrue(rejected.getMostSpecificCause().getMessage().contains("EVT_CANDIDATE_RECEIPT_NOT_APPLIED"));
        assertEquals(0L,candidates(a));
        assertEquals(0L,receipts(a));
        dispatcher.step(tenant).orElseThrow();
        assertEquals(1L,candidates(a));
    }

    private static final List<String> EVT_TABLES=List.of("evt_rule","evt_rule_revision","evt_template_revision",
        "evt_rule_recipient","evt_policy_event","evt_delivery_intent","evt_delivery_attempt",
        "evt_event_candidate","evt_notification","evt_evaluation_receipt");

    private void populateAllEvtTables(InappFixture x) {
        var f=x.f();
        dispatcher.open(f.tenant());dispatcher.step(f.tenant()).orElseThrow();
        materialize(x).orElseThrow();
        roles.grant(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_SIMULATE);
        simulation.enqueue(f.operator(),f.tenant(),x.rule(),1,x.source().event(),f.recipient()).orElseThrow();
        var lease=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        assertTrue(simulation.complete(f.operator(),f.tenant(),lease,EvtSimulationService.Result.ACCEPTED));
    }
    private static long countSql(java.sql.Statement st,String sql) throws Exception {
        try(var rs=st.executeQuery(sql)){assertTrue(rs.next());return rs.getLong(1);}
    }
    private static void denySql(java.sql.Connection c,java.sql.Statement st,String sql) throws Exception {
        var save=c.setSavepoint();
        try {
            var error=assertThrows(java.sql.SQLException.class,()->st.execute(sql));
            assertEquals("42501",error.getSQLState());
        } finally {c.rollback(save);c.releaseSavepoint(save);}
    }

    @Test void restrictedRoleTenantRlsAndContextResetPg() throws Exception {
        pgOnly();
        var a=inappFixture();var b=inappFixture();
        populateAllEvtTables(a);populateAllEvtTables(b);
        for(var x:List.of(a,b))previews.evaluateStored(x.f().operator(),x.f().tenant(),x.rule(),1,x.source().event(),x.f().recipient());
        UUID ta=a.f().tenant(),tb=b.f().tenant();
        // Synthetic NOLOGIN roles, rollback all grants and RLS DDL. No shared datasource deployment.
        String suffix=UUID.randomUUID().toString().replace("-","");
        String ra="evt_a_"+suffix,rb="evt_b_"+suffix;
        try(var c=dataSource.getConnection()){
            c.setAutoCommit(false);
            try(var st=c.createStatement()){
                for(String role:List.of(ra,rb)){
                    st.execute("CREATE ROLE "+role+" NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS");
                    st.execute("GRANT USAGE ON SCHEMA crm TO "+role);
                }
                for(String table:EVT_TABLES){
                    String q="crm."+table;
                    st.execute("ALTER TABLE "+q+" ENABLE ROW LEVEL SECURITY");
                    st.execute("GRANT SELECT ON "+q+" TO "+ra+","+rb);
                    st.execute("CREATE POLICY evt_gate_a ON "+q+" FOR SELECT TO "+ra+" USING(tenant_id='"+ta+"'::uuid)");
                    st.execute("CREATE POLICY evt_gate_b ON "+q+" FOR SELECT TO "+rb+" USING(tenant_id='"+tb+"'::uuid)");
                }
                for(int i=0;i<2;i++){
                    String role=i==0?ra:rb;UUID mine=i==0?ta:tb,other=i==0?tb:ta;
                    st.execute("SET LOCAL ROLE "+role);
                    st.execute("SET LOCAL rm.tenant_id = '"+other+"'");
                    for(String table:EVT_TABLES){
                        String q="crm."+table;
                        assertTrue(countSql(st,"SELECT count(*) FROM "+q)>0,table);
                        assertEquals(0L,countSql(st,"SELECT count(*) FROM "+q+" WHERE tenant_id<>'"+mine+"'::uuid"),table);
                        assertEquals(0L,countSql(st,"SELECT count(*) FROM "+q+" WHERE tenant_id='"+other+"'::uuid"),table);
                        denySql(c,st,"DELETE FROM "+q);
                        denySql(c,st,"TRUNCATE "+q);
                    }
                    denySql(c,st,"UPDATE crm.evt_notification SET read_at=clock_timestamp()");
                    denySql(c,st,"INSERT INTO crm.evt_rule(tenant_id,id,current_revision,row_version,state) VALUES('"+other+"',gen_random_uuid(),1,0,'DRAFT')");
                    st.execute("SET LOCAL ROLE NONE");
                }
            }finally{c.rollback();c.setAutoCommit(true);}
            try(var st=c.createStatement()){
                assertEquals(0L,countSql(st,"SELECT count(*) FROM pg_roles WHERE rolname IN ('"+ra+"','"+rb+"')"));
                assertEquals(0L,countSql(st,"SELECT count(*) FROM pg_policies WHERE schemaname='crm' AND policyname IN ('evt_gate_a','evt_gate_b')"));
                assertTrue(countSql(st,"SELECT count(*) FROM crm.evt_rule WHERE tenant_id IN ('"+ta+"','"+tb+"')")>=2);
            }
        }
    }

    @Test void concurrentTenantExecutionDoesNotMixCandidatesOrInboxPg() throws Exception {
        pgOnly();
        var a=inappFixture();var b=inappFixture();
        var start=new CountDownLatch(1);
        java.util.function.Function<InappFixture,Callable<UUID>> work=x->()->{
            await(start);
            dispatcher.open(x.f().tenant());dispatcher.step(x.f().tenant()).orElseThrow();
            return materialize(x).orElseThrow();
        };
        UUID first,second;
        try(var pool=Executors.newFixedThreadPool(2)){
            var left=pool.submit(work.apply(a));var right=pool.submit(work.apply(b));start.countDown();
            first=left.get(20,TimeUnit.SECONDS);second=right.get(20,TimeUnit.SECONDS);
        }
        assertNotEquals(first,second);
        assertEquals(1L,candidates(a));assertEquals(1L,candidates(b));
        assertEquals(1L,receipts(a));assertEquals(1L,receipts(b));
        assertEquals(first,inbox.list(a.recipient(),a.f().tenant(),10).getFirst().id());
        assertEquals(second,inbox.list(b.recipient(),b.f().tenant(),10).getFirst().id());
        assertFalse(inbox.markRead(a.recipient(),a.f().tenant(),second));
        assertFalse(inbox.markRead(b.recipient(),b.f().tenant(),first));
        assertThrows(SecurityException.class,()->materializer.materialize(a.f().operator(),a.f().tenant(),
            a.rule(),1,b.source().event(),a.f().recipient()));
    }


    @Autowired EvtWorkerDiscoveryService workerDiscovery;
    @Autowired TenantAuthorization workerAuthorization;
    @Autowired kz.rm.intelligence.CanonicalFactDeliveryService canonicalDelivery;

    private record WorkerFixture(InappFixture x,UUID account,UUID role,VerifiedServiceActor actor) {}
    private UUID activateOrg(Fixture f){
        UUID org=jdbc.queryForObject("SELECT organization_id FROM public.iam_workspace WHERE id=?",UUID.class,f.tenant());
        jdbc.update("UPDATE public.org_organization SET status='ACTIVE' WHERE id=?",org);
        return org;
    }
    private WorkerFixture workerFixture() throws Exception {
        var x=inappFixture();var f=x.f();UUID org=activateOrg(f);
        UUID id=user(org,OrganizationMembershipEntity.Role.MEMBER);
        jdbc.update("UPDATE public.iam_user_account SET principal_kind='SERVICE' WHERE id=?",id);
        UUID role=roles.createRole(f.owner(),f.tenant(),"EVT_WORKLOAD","EVT discovery").id();
        roles.grant(f.owner(),f.tenant(),role,DomainPermission.EVT_WORKER_DISCOVER);
        roles.assign(f.owner(),f.tenant(),id,role);
        jdbc.update("INSERT INTO public.iam_evt_worker_scope(account_id,tenant_id) VALUES(?,?)",id,f.tenant());
        try(var issuer=new JourneySignedActorFixture()){
            return new WorkerFixture(x,id,role,issuer.resolveEvtService(jdbc,users,id,JourneySignedActorFixture.ServiceToken.VALID));
        }
    }

    @Test void signedEvtWorkerPurposeAndScopeAreMandatoryPg() throws Exception {
        pgOnly();
        var w=workerFixture();var x=w.x();var f=x.f();UUID tenant=f.tenant();
        assertThrows(SecurityException.class,()->workerDiscovery.open(w.actor(),tenant)); // default disabled binding
        jdbc.update("UPDATE public.iam_evt_worker_scope SET enabled=true WHERE account_id=?",w.account());
        try(var issuer=new JourneySignedActorFixture()){
            for(var variant:JourneySignedActorFixture.ServiceToken.values()){
                if(variant!=JourneySignedActorFixture.ServiceToken.VALID)
                    assertThrows(SecurityException.class,()->issuer.resolveEvtService(jdbc,users,w.account(),variant),variant.name());
            }
            assertThrows(SecurityException.class,()->issuer.resolveEvtService(jdbc,users,f.recipient(),
                JourneySignedActorFixture.ServiceToken.VALID));
            var intelligence=issuer.resolveService(jdbc,users,w.account(),JourneySignedActorFixture.ServiceToken.VALID);
            assertThrows(SecurityException.class,()->workerDiscovery.open(intelligence,tenant));
        }
        var tx=new TransactionTemplate(manager);
        assertThrows(SecurityException.class,()->tx.execute(s->workerAuthorization.requireIntradayRead(w.actor(),tenant)));
        var permit=tx.execute(s->{
            var p=workerAuthorization.requireEvtWorkerDiscovery(w.actor(),tenant);
            p.assertCurrent(tenant);
            assertThrows(SecurityException.class,()->p.assertCurrent(UUID.randomUUID()));
            return p;
        });
        assertThrows(SecurityException.class,()->permit.assertCurrent(tenant));
        assertThrows(IllegalArgumentException.class,()->canonicalDelivery.openConsumer(tenant,EventDispatcher.CONSUMER));
        assertThrows(IllegalArgumentException.class,()->canonicalDelivery.consumeNext(tenant,EventDispatcher.CONSUMER,
            fact->kz.rm.intelligence.CanonicalFactDeliveryService.Effect.APPLIED));
        workerDiscovery.open(w.actor(),tenant);
        assertEquals(x.source().event(),workerDiscovery.step(w.actor(),tenant).orElseThrow().key().sourceId());
        assertEquals(1L,candidates(x));assertEquals(1L,receipts(x));assertEquals(0L,notifications(x));
        assertTrue(workerDiscovery.step(w.actor(),tenant).isEmpty());
    }

    @Test void workerCannotCrossTenantEvenWithAdditionalMembershipPg() throws Exception {
        pgOnly();
        var w=workerFixture();var a=w.x();var b=inappFixture();UUID ta=a.f().tenant(),tb=b.f().tenant();
        UUID orgB=activateOrg(b.f());
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),orgB,w.account(),
            OrganizationMembershipEntity.Role.MEMBER));
        UUID foreignRole=roles.createRole(b.f().owner(),tb,"EVT_FOREIGN_WORKLOAD","EVT foreign").id();
        roles.grant(b.f().owner(),tb,foreignRole,DomainPermission.EVT_WORKER_DISCOVER);
        roles.assign(b.f().owner(),tb,w.account(),foreignRole);
        jdbc.update("UPDATE public.iam_evt_worker_scope SET enabled=true WHERE account_id=?",w.account());
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "UPDATE public.iam_evt_worker_scope SET tenant_id=? WHERE account_id=?",tb,w.account()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "INSERT INTO public.iam_evt_worker_scope(account_id,tenant_id,enabled) VALUES(?,?,true)",w.account(),tb));
        assertThrows(SecurityException.class,()->workerDiscovery.open(w.actor(),tb));
        assertThrows(SecurityException.class,()->workerDiscovery.step(w.actor(),tb));
        assertEquals(0L,candidates(b));assertEquals(0L,receipts(b));
        workerDiscovery.open(w.actor(),ta);
        workerDiscovery.step(w.actor(),ta).orElseThrow();
        assertEquals(1L,candidates(a));assertEquals(0L,candidates(b));
    }

    @Test void workerGrantAndBindingRevocationFailClosedPg() throws Exception {
        pgOnly();
        var w=workerFixture();var x=w.x();var f=x.f();UUID tenant=f.tenant();
        jdbc.update("UPDATE public.iam_evt_worker_scope SET enabled=true WHERE account_id=?",w.account());
        workerDiscovery.open(w.actor(),tenant);
        roles.grant(f.owner(),tenant,w.role(),DomainPermission.SALES_ORDER_READ);
        assertThrows(SecurityException.class,()->workerDiscovery.step(w.actor(),tenant)); // overprivileged
        roles.revoke(f.owner(),tenant,w.role(),DomainPermission.SALES_ORDER_READ);
        roles.revoke(f.owner(),tenant,w.role(),DomainPermission.EVT_WORKER_DISCOVER);
        assertThrows(SecurityException.class,()->workerDiscovery.step(w.actor(),tenant));
        roles.grant(f.owner(),tenant,w.role(),DomainPermission.EVT_WORKER_DISCOVER);
        jdbc.update("UPDATE public.iam_evt_worker_scope SET enabled=false WHERE account_id=?",w.account());
        assertThrows(SecurityException.class,()->workerDiscovery.step(w.actor(),tenant));
        jdbc.update("UPDATE public.iam_evt_worker_scope SET enabled=true WHERE account_id=?",w.account());
        jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",w.account());
        assertThrows(SecurityException.class,()->workerDiscovery.step(w.actor(),tenant));
        assertEquals(0L,candidates(x));assertEquals(0L,receipts(x));
    }

    @Test void workerAdmissionFencesConcurrentBindingDisablePg() throws Exception {
        pgOnly();
        var w=workerFixture();var x=w.x();UUID tenant=x.f().tenant();
        jdbc.update("UPDATE public.iam_evt_worker_scope SET enabled=true WHERE account_id=?",w.account());
        workerDiscovery.open(w.actor(),tenant);
        var admitted=new CountDownLatch(1);var release=new CountDownLatch(1);var started=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var processing=pool.submit(()->canonicalDelivery.consumeEvtWorkerNext(tenant,w.actor(),fact->{
                var result=EventDispatcher.register(jdbc,tenant,fact,()->{});
                admitted.countDown();await(release);return result;
            }));
            try{
                assertTrue(admitted.await(10,TimeUnit.SECONDS));
                var disable=pool.submit(()->{
                    started.countDown();
                    return jdbc.update("UPDATE public.iam_evt_worker_scope SET enabled=false WHERE account_id=?",w.account());
                });
                assertTrue(started.await(10,TimeUnit.SECONDS));
                assertThrows(TimeoutException.class,()->disable.get(250,TimeUnit.MILLISECONDS));
                release.countDown();
                assertTrue(processing.get(20,TimeUnit.SECONDS).isPresent());
                assertEquals(1,disable.get(20,TimeUnit.SECONDS));
            }finally{release.countDown();}
        }
        assertEquals(1L,candidates(x));assertEquals(1L,receipts(x));
        assertThrows(SecurityException.class,()->workerDiscovery.step(w.actor(),tenant));
    }


    @Test void humanCannotUseWorkerPermissionEvenWhenGrantedPg() throws Exception {
        pgOnly();
        var w=workerFixture();var f=w.x().f();UUID tenant=f.tenant();
        roles.grant(f.owner(),tenant,f.operatorRole(),DomainPermission.EVT_WORKER_DISCOVER);
        assertThrows(SecurityException.class,()->workerAuthorization.require(
            f.operator().userId(),tenant,DomainPermission.EVT_WORKER_DISCOVER));
        var tx=new TransactionTemplate(manager);
        assertThrows(SecurityException.class,()->tx.execute(s->workerAuthorization.requireForCommand(
            f.operator().userId(),tenant,DomainPermission.EVT_WORKER_DISCOVER)));
        // Existing human business permission remains usable.
        assertNotNull(workerAuthorization.require(f.operator().userId(),tenant,DomainPermission.EVT_PREVIEW));
        assertEquals(0L,candidates(w.x()));assertEquals(0L,receipts(w.x()));
    }

    @Test void independentTenantWorkersDiscoverOnlyOwnFactsPg() throws Exception {
        pgOnly();
        var a=workerFixture();var b=workerFixture();
        UUID ta=a.x().f().tenant(),tb=b.x().f().tenant();
        jdbc.update("UPDATE public.iam_evt_worker_scope SET enabled=true WHERE account_id IN (?,?)",
            a.account(),b.account());
        var start=new CountDownLatch(1);
        java.util.function.Function<WorkerFixture,Callable<UUID>> work=w->()->{
            await(start);
            UUID tenant=w.x().f().tenant();
            workerDiscovery.open(w.actor(),tenant);
            return workerDiscovery.step(w.actor(),tenant).orElseThrow().key().sourceId();
        };
        try(var pool=Executors.newFixedThreadPool(2)){
            var left=pool.submit(work.apply(a));var right=pool.submit(work.apply(b));start.countDown();
            assertEquals(a.x().source().event(),left.get(20,TimeUnit.SECONDS));
            assertEquals(b.x().source().event(),right.get(20,TimeUnit.SECONDS));
        }
        assertEquals(1L,candidates(a.x()));assertEquals(1L,candidates(b.x()));
        assertEquals(1L,receipts(a.x()));assertEquals(1L,receipts(b.x()));
        assertEquals(0L,notifications(a.x()));assertEquals(0L,notifications(b.x()));
        assertThrows(SecurityException.class,()->workerDiscovery.step(a.actor(),tb));
        assertThrows(SecurityException.class,()->workerDiscovery.step(b.actor(),ta));
        jdbc.update("UPDATE public.iam_evt_worker_scope SET enabled=false WHERE account_id=?",a.account());
        assertThrows(SecurityException.class,()->workerDiscovery.step(a.actor(),ta));
        assertTrue(workerDiscovery.step(b.actor(),tb).isEmpty());
    }


    @Autowired EvtDeliveryHealthService deliveryHealth;

    private void grantObserve(Fixture f){
        roles.grant(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_OBSERVE);
    }

    @Test void deliveryHealthIsTenantScopedAndReportsCommittedStatesPg() throws Exception {
        pgOnly();
        var a=simulationFixture();var b=simulationFixture();
        var fa=a.f();var fb=b.f();
        assertThrows(SecurityException.class,()->deliveryHealth.snapshot(fa.operator(),fa.tenant()));
        grantObserve(fa);grantObserve(fb);
        assertThrows(SecurityException.class,()->deliveryHealth.snapshot(fa.operator(),fb.tenant()));
        var initial=deliveryHealth.snapshot(fa.operator(),fa.tenant());
        assertEquals(1L,initial.pending());assertEquals(1L,initial.due());
        assertEquals(0L,initial.liveLeases());assertEquals(0L,initial.attempts());
        assertEquals(1000,initial.maxOutstanding());assertEquals(16,initial.maxLiveLeases());
        assertEquals(60,initial.maxDiscoveryPerMinute());
        var claim=simulation.claim(fa.operator(),fa.tenant()).orElseThrow();
        var leased=deliveryHealth.snapshot(fa.operator(),fa.tenant());
        assertEquals(1L,leased.liveLeases());assertEquals(1L,leased.attempts());
        assertEquals(0L,leased.pending());
        assertTrue(simulation.complete(fa.operator(),fa.tenant(),claim,EvtSimulationService.Result.RETRYABLE));
        var retry=deliveryHealth.snapshot(fa.operator(),fa.tenant());
        assertEquals(1L,retry.pending());assertEquals(0L,retry.due());
        assertEquals(1L,retry.retryableAttempts());
        var other=deliveryHealth.snapshot(fb.operator(),fb.tenant());
        assertEquals(1L,other.pending());assertEquals(1L,other.due());assertEquals(0L,other.attempts());
        roles.revoke(fa.owner(),fa.tenant(),fa.operatorRole(),DomainPermission.EVT_OBSERVE);
        assertThrows(SecurityException.class,()->deliveryHealth.snapshot(fa.operator(),fa.tenant()));
    }

    @Test void simulationBudgetPreservesDedupAndOtherTenantCapacityPg() throws Exception {
        pgOnly();
        var a=simulationFixture();var b=simulationFixture();var f=a.f();var other=b.f();
        jdbc.update("UPDATE crm.evt_tenant_resource_budget SET max_outstanding=1,max_live_leases=1 WHERE tenant_id=?",f.tenant());
        var duplicate=simulation.enqueue(f.operator(),f.tenant(),a.rule(),1,a.source().event(),f.recipient()).orElseThrow();
        assertEquals(a.intent(),duplicate);
        var second=eventPolicies.create(f.operator(),f.tenant(),
            new EventPolicyService.DraftInput(null,"second {{order.id}}",Set.of(f.recipient())));
        assertThrows(IllegalStateException.class,()->simulation.enqueue(f.operator(),f.tenant(),
            second.ruleId(),1,a.source().event(),f.recipient()));
        jdbc.update("UPDATE crm.evt_tenant_resource_budget SET max_outstanding=2 WHERE tenant_id=?",f.tenant());
        simulation.enqueue(f.operator(),f.tenant(),second.ruleId(),1,a.source().event(),f.recipient()).orElseThrow();
        var first=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        assertTrue(simulation.claim(f.operator(),f.tenant()).isEmpty());
        var foreignClaim=simulation.claim(other.operator(),other.tenant()).orElseThrow();
        assertEquals(b.intent(),foreignClaim.intent());
        assertTrue(simulation.complete(f.operator(),f.tenant(),first,EvtSimulationService.Result.ACCEPTED));
        var next=simulation.claim(f.operator(),f.tenant()).orElseThrow();
        assertNotEquals(first.intent(),next.intent());
        grantObserve(f);grantObserve(other);
        var sa=deliveryHealth.snapshot(f.operator(),f.tenant());
        var sb=deliveryHealth.snapshot(other.operator(),other.tenant());
        assertEquals(1L,sa.simulated());assertEquals(1L,sa.liveLeases());
        assertEquals(0L,sb.simulated());assertEquals(1L,sb.liveLeases());
    }

    @Test void concurrentEnqueueCannotOverspendTenantOutstandingBudgetPg() throws Exception {
        pgOnly();
        var f=setup();var source=placed(f);
        roles.grant(f.owner(),f.tenant(),f.operatorRole(),DomainPermission.EVT_SIMULATE);
        var one=eventPolicies.create(f.operator(),f.tenant(),new EventPolicyService.DraftInput(null,"one",Set.of(f.recipient())));
        var two=eventPolicies.create(f.operator(),f.tenant(),new EventPolicyService.DraftInput(null,"two",Set.of(f.recipient())));
        jdbc.update("INSERT INTO crm.evt_tenant_resource_budget(tenant_id,max_outstanding) VALUES(?,1)",f.tenant());
        var start=new CountDownLatch(1);
        java.util.function.Function<UUID,Callable<Boolean>> work=rule->()->{
            await(start);
            try{
                simulation.enqueue(f.operator(),f.tenant(),rule,1,source.event(),f.recipient()).orElseThrow();
                return true;
            }catch(IllegalStateException ex){
                assertEquals("EVT_OUTSTANDING_BUDGET_EXHAUSTED",ex.getMessage());
                return false;
            }
        };
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(work.apply(one.ruleId()));var b=pool.submit(work.apply(two.ruleId()));start.countDown();
            assertNotEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
        }
        assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=?",Long.class,f.tenant()));
    }

    @Test void discoveryBudgetCommitsWithReceiptAndIsolatesTenantPg() throws Exception {
        pgOnly();
        var a=workerFixture();var b=workerFixture();
        UUID ta=a.x().f().tenant(),tb=b.x().f().tenant();
        jdbc.update("UPDATE public.iam_evt_worker_scope SET enabled=true WHERE account_id IN (?,?)",a.account(),b.account());
        workerDiscovery.open(a.actor(),ta);workerDiscovery.open(b.actor(),tb);
        // Freeze the test window ahead of the current minute to avoid wall-clock boundary flakiness.
        // A future persisted window never resets early; production windows use the database clock.
        jdbc.update("""
            INSERT INTO crm.evt_tenant_resource_budget(tenant_id,max_discovery_per_minute,discovery_window)
            VALUES(?,1,date_trunc('minute',clock_timestamp())+interval '5 minutes')
            """,ta);
        assertThrows(IllegalStateException.class,()->canonicalDelivery.consumeEvtWorkerNext(ta,a.actor(),fact->{
            EventDispatcher.register(jdbc,ta,fact,()->{});
            throw new IllegalStateException("EVT_TEST_ROLLBACK");
        }));
        assertEquals(0L,candidates(a.x()));assertEquals(0L,receipts(a.x()));
        assertEquals(0,jdbc.queryForObject("SELECT discovery_count FROM crm.evt_tenant_resource_budget WHERE tenant_id=?",Integer.class,ta));
        assertTrue(workerDiscovery.step(a.actor(),ta).isPresent());
        var exhausted=assertThrows(IllegalStateException.class,()->workerDiscovery.step(a.actor(),ta));
        assertEquals("EVT_DISCOVERY_BUDGET_EXHAUSTED",exhausted.getMessage());
        assertTrue(workerDiscovery.step(b.actor(),tb).isPresent());
        assertEquals(1L,candidates(a.x()));assertEquals(1L,candidates(b.x()));
        assertEquals(1L,receipts(a.x()));assertEquals(1L,receipts(b.x()));
        // Simulate a completed minute; a successful empty poll is also a committed unit.
        jdbc.update("UPDATE crm.evt_tenant_resource_budget SET discovery_window=date_trunc('minute',clock_timestamp())-interval '1 minute' WHERE tenant_id=?",ta);
        assertTrue(workerDiscovery.step(a.actor(),ta).isEmpty());
        assertEquals(1,jdbc.queryForObject("SELECT discovery_count FROM crm.evt_tenant_resource_budget WHERE tenant_id=?",Integer.class,ta));
        assertEquals(0L,notifications(a.x()));assertEquals(0L,notifications(b.x()));
    }


    @Test void typedConditionRevisionUsesSealedOwnerFieldsAndPreservesHistoryPg() throws Exception {
        pgOnly();
        var x=inappFixture();var f=x.f();UUID tenant=f.tenant();
        var first=new EventPolicyService.DraftInput(null,"matched {{order.id}}",Set.of(f.recipient()),
            "AND GE order.booked_total 100 KZT AND EQ order.booked_line_count 1 EQ order.status PLACED");
        var revised=eventPolicies.revise(f.operator(),tenant,x.rule(),0,first);
        assertEquals(2L,revised.currentRevision());
        assertEquals(first,eventPolicies.get(f.operator(),tenant,x.rule(),2).draft());
        assertNull(eventPolicies.get(f.operator(),tenant,x.rule(),1).draft().conditionExpression());
        var original=previews.previewStored(f.operator(),tenant,x.rule(),1,x.source().event(),f.recipient()).orElseThrow();
        var current=previews.previewStored(f.operator(),tenant,x.rule(),2,x.source().event(),f.recipient()).orElseThrow();
        assertEquals(1L,original.ruleRevision());assertEquals(2L,current.ruleRevision());
        assertEquals("matched "+x.source().order(),current.plainText());
        var next=new EventPolicyService.DraftInput(null,"not matched",Set.of(f.recipient()),
            "GT order.booked_total 100 KZT");
        eventPolicies.revise(f.operator(),tenant,x.rule(),1,next);
        assertTrue(previews.previewStored(f.operator(),tenant,x.rule(),3,x.source().event(),f.recipient()).isEmpty());
        assertEquals(current,previews.previewStored(f.operator(),tenant,x.rule(),2,x.source().event(),f.recipient()).orElseThrow());
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "UPDATE crm.evt_rule_revision SET condition_expression='EQ order.status PLACED' WHERE tenant_id=? AND rule_id=? AND revision=2",
            tenant,x.rule()));
        var foreign=inappFixture();
        assertThrows(SecurityException.class,()->previews.previewStored(f.operator(),tenant,x.rule(),2,
            foreign.source().event(),f.recipient()));
    }
    @Test void typedConditionsFailClosedAcrossCurrencyAndDeliveryPathsPg() throws Exception {
        pgOnly();
        var x=inappFixture();var f=x.f();UUID tenant=f.tenant();
        var input=new EventPolicyService.DraftInput(null,"must not send",Set.of(f.recipient()),
            "NOT GE order.booked_total 1 USD");
        eventPolicies.revise(f.operator(),tenant,x.rule(),0,input);
        assertTrue(previews.previewStored(f.operator(),tenant,x.rule(),2,x.source().event(),f.recipient()).isEmpty());
        roles.grant(f.owner(),tenant,f.operatorRole(),DomainPermission.EVT_SIMULATE);
        assertTrue(simulation.enqueue(f.operator(),tenant,x.rule(),2,x.source().event(),f.recipient()).isEmpty());
        dispatcher.open(tenant);dispatcher.step(tenant).orElseThrow();
        assertTrue(materializer.materialize(f.operator(),tenant,x.rule(),2,x.source().event(),f.recipient()).isEmpty());
        assertEquals(0L,notifications(x));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=?",Long.class,tenant));
        assertThrows(IllegalArgumentException.class,()->new EventPolicyService.DraftInput(x.source().order(),"conflict",
            Set.of(f.recipient()),"EQ order.status PLACED"));
        roles.revoke(f.owner(),tenant,f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        assertThrows(SecurityException.class,()->previews.previewStored(f.operator(),tenant,x.rule(),2,x.source().event(),f.recipient()));
    }


    @Test void newTypedRulesUseSharedCurrencyRegistryWithoutRewritingHistoryPg() throws Exception {
        pgOnly();
        var x=inappFixture();var f=x.f();UUID tenant=f.tenant();
        for(String invalid:List.of("EQ order.booked_currency ZZZ","GE order.booked_total 100 ZZZ")){
            var draft=new EventPolicyService.DraftInput(null,"invalid",Set.of(f.recipient()),invalid);
            assertThrows(IllegalArgumentException.class,()->eventPolicies.revise(f.operator(),tenant,x.rule(),0,draft));
        }
        assertEquals(1L,eventPolicies.get(f.operator(),tenant,x.rule(),1).currentRevision());
        var valid=new EventPolicyService.DraftInput(null,"currency comparison",Set.of(f.recipient()),
            "GE order.booked_total 100 USD");
        assertEquals(2L,eventPolicies.revise(f.operator(),tenant,x.rule(),0,valid).currentRevision());
        assertTrue(previews.previewStored(f.operator(),tenant,x.rule(),2,x.source().event(),f.recipient()).isEmpty());
        assertNotNull(previews.previewStored(f.operator(),tenant,x.rule(),1,x.source().event(),f.recipient()).orElseThrow());
    }


    @Autowired EvtProjectionRegistry sourceProjections;
    @Autowired kz.rm.sales.AuthenticatedSalesCommands salesCommands;
    @Autowired kz.rm.inventory.AuthenticatedInventoryCommands inventoryCommands;
    @Autowired WarehouseStaffScopeService warehouseScopes;

    private UUID evtWarehouse(Fixture f){
        String kato=jdbc.queryForObject("""
            SELECT code FROM public.ref_kato_territory
            WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
            """,String.class);
        UUID warehouse=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO public.org_location
            (id,workspace_id,location_type,name,kato_code,status,created_at,updated_at,row_version)
            VALUES (?,?,'WAREHOUSE','EVT source warehouse',?,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)
            """,warehouse,f.tenant(),kato);
        return warehouse;
    }
    private UUID evtOrderItem(Fixture f,Source source){
        return jdbc.queryForObject("""
            SELECT catalog_item_id_snapshot FROM crm.sales_order_line WHERE tenant_id=? AND order_id=?
            """,UUID.class,f.tenant(),source.order());
    }
    private void grantOperator(Fixture f,DomainPermission... permissions){
        for(var p:permissions)roles.grant(f.owner(),f.tenant(),f.operatorRole(),p);
    }
    private kz.rm.intelligence.CanonicalFactKey salesKey(Fixture f,Source source,String state){
        return new kz.rm.intelligence.CanonicalFactKey(f.tenant(),kz.rm.intelligence.CanonicalFactKey.Owner.SALES,
            kz.rm.intelligence.CanonicalFactKey.Kind.valueOf("ORDER_"+state),
            CheckoutCanonicalEvidence.assertStatus(jdbc,f.tenant(),source.order(),state));
    }

    @Test void salesLifecycleProjectionUsesActualOwnerTransitionsPg() throws Exception {
        pgOnly();
        var f=setup();UUID tenant=f.tenant(),warehouse=evtWarehouse(f);
        grantOperator(f,DomainPermission.INVENTORY_RECEIVE,DomainPermission.INVENTORY_RESERVE,
            DomainPermission.INVENTORY_RELEASE,DomainPermission.INVENTORY_FULFILL,
            DomainPermission.SALES_ORDER_CONFIRM,DomainPermission.SALES_ORDER_CANCEL,DomainPermission.SALES_ORDER_FULFILL);
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.operator().userId());
        var cancelled=placed(f);var completed=placed(f);
        for(var source:List.of(cancelled,completed)){
            inventoryCommands.receive(f.operator(),tenant,warehouse,evtOrderItem(f,source),
                "evt-"+UUID.randomUUID(),new BigDecimal("10"));
            salesCommands.confirm(f.operator(),tenant,source.order(),warehouse);
        }
        salesCommands.cancel(f.operator(),tenant,cancelled.order());
        salesCommands.fulfill(f.operator(),tenant,completed.order());
        CanonicalProducerEvidence.assertSales(jdbc,tenant);
        var before=ownerCounts(tenant);
        for(var state:List.of("PLACED","CONFIRMED","CANCELLED","COMPLETED")){
            var source=state.equals("COMPLETED")?completed:cancelled;
            var key=salesKey(f,source,state);
            var projection=sourceProjections.qualifySales(f.operator(),tenant,f.recipient(),key,2);
            assertEquals(state,projection.eventStatus());
            assertEquals(source.order(),projection.booked().orderId());
            assertEquals(0,new BigDecimal("100").compareTo(projection.booked().total()));
            assertEquals("KZT",projection.booked().currency());
            assertEquals(1L,projection.booked().lineCount());
        }
        var key=salesKey(f,cancelled,"CANCELLED");
        assertThrows(SecurityException.class,()->sourceProjections.qualifySales(f.operator(),tenant,f.recipient(),key,1));
        assertThrows(SecurityException.class,()->sourceProjections.qualifySales(f.operator(),tenant,f.recipient(),
            new kz.rm.intelligence.CanonicalFactKey(tenant,key.owner(),kz.rm.intelligence.CanonicalFactKey.Kind.ORDER_COMPLETED,key.sourceId()),2));
        var foreign=setup();
        assertThrows(SecurityException.class,()->sourceProjections.qualifySales(foreign.operator(),foreign.tenant(),foreign.recipient(),key,2));
        assertEquals(before,ownerCounts(tenant));
        roles.revoke(f.owner(),tenant,f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        assertThrows(SecurityException.class,()->sourceProjections.qualifySales(f.operator(),tenant,f.recipient(),key,2));
    }

    @Test void inventoryProjectionRequiresBothWarehouseAssignmentsAndGrantsPg() throws Exception {
        pgOnly();
        var f=setup();UUID tenant=f.tenant(),warehouse=evtWarehouse(f);
        var source=placed(f);UUID item=evtOrderItem(f,source);
        grantOperator(f,DomainPermission.INVENTORY_RECEIVE,DomainPermission.INVENTORY_STOCK_READ,DomainPermission.INVENTORY_ADJUST);
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.operator().userId());
        var movement=inventoryCommands.receive(f.operator(),tenant,warehouse,item,"evt-"+UUID.randomUUID(),new BigDecimal("10"));
        var key=new kz.rm.intelligence.CanonicalFactKey(tenant,kz.rm.intelligence.CanonicalFactKey.Owner.INVENTORY,
            kz.rm.intelligence.CanonicalFactKey.Kind.STOCK_MOVEMENT,movement.id());
        CanonicalProducerEvidence.assertMovement(jdbc,tenant,movement.id());
        assertThrows(SecurityException.class,()->sourceProjections.qualifyInventory(f.operator(),tenant,f.recipient(),key,2));
        roles.grant(f.owner(),tenant,f.recipientRole(),DomainPermission.INVENTORY_STOCK_READ);
        assertThrows(SecurityException.class,()->sourceProjections.qualifyInventory(f.operator(),tenant,f.recipient(),key,2));
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.recipient());
        var projection=sourceProjections.qualifyInventory(f.operator(),tenant,f.recipient(),key,2);
        assertEquals(warehouse,projection.warehouse());assertEquals(item,projection.item());assertEquals("IN",projection.direction());
        assertTrue(projection.postingVersion()>0);
        var absent=new kz.rm.intelligence.CanonicalFactKey(tenant,key.owner(),key.kind(),UUID.randomUUID());
        assertThrows(SecurityException.class,()->sourceProjections.qualifyInventory(f.operator(),tenant,f.recipient(),absent,2));
        var wrongOwner=new kz.rm.intelligence.CanonicalFactKey(tenant,kz.rm.intelligence.CanonicalFactKey.Owner.SALES,
            kz.rm.intelligence.CanonicalFactKey.Kind.ORDER_PLACED,source.event());
        assertThrows(SecurityException.class,()->sourceProjections.qualifyInventory(f.operator(),tenant,f.recipient(),wrongOwner,2));
        assertThrows(SecurityException.class,()->sourceProjections.qualifyInventory(f.operator(),tenant,f.recipient(),key,3));
        var out=inventoryCommands.correct(f.operator(),tenant,warehouse,item,"evt-"+UUID.randomUUID(),new BigDecimal("-2"));
        var outKey=new kz.rm.intelligence.CanonicalFactKey(tenant,key.owner(),key.kind(),out.id());
        assertEquals("OUT",sourceProjections.qualifyInventory(f.operator(),tenant,f.recipient(),outKey,2).direction());
        assertEquals(projection,sourceProjections.qualifyInventory(f.operator(),tenant,f.recipient(),key,2));
        assertThrows(SecurityException.class,()->sourceProjections.qualifyInventory(f.operator(),tenant,f.recipient(),key,1));
        var foreign=setup();
        assertThrows(SecurityException.class,()->sourceProjections.qualifyInventory(foreign.operator(),foreign.tenant(),foreign.recipient(),key,2));
        warehouseScopes.revoke(f.owner(),tenant,warehouse,f.recipient());
        assertThrows(SecurityException.class,()->sourceProjections.qualifyInventory(f.operator(),tenant,f.recipient(),key,2));
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.recipient());
        warehouseScopes.revoke(f.owner(),tenant,warehouse,f.operator().userId());
        assertThrows(SecurityException.class,()->sourceProjections.qualifyInventory(f.operator(),tenant,f.recipient(),key,2));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_notification WHERE tenant_id=?",Long.class,tenant));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_event_candidate WHERE tenant_id=?",Long.class,tenant));
    }


    @Test void persistedSalesLifecycleDraftsPreviewOnlyAndCannotWriteEffectsPg() throws Exception {
        pgOnly();
        var f=setup();UUID tenant=f.tenant(),warehouse=evtWarehouse(f);
        grantOperator(f,DomainPermission.INVENTORY_RECEIVE,DomainPermission.INVENTORY_RESERVE,
            DomainPermission.INVENTORY_RELEASE,DomainPermission.INVENTORY_FULFILL,
            DomainPermission.SALES_ORDER_CONFIRM,DomainPermission.SALES_ORDER_CANCEL,DomainPermission.SALES_ORDER_FULFILL,
            DomainPermission.EVT_SIMULATE,DomainPermission.EVT_INAPP_QUALIFY);
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.operator().userId());
        var cancelled=placed(f);var completed=placed(f);
        for(var source:List.of(cancelled,completed)){
            inventoryCommands.receive(f.operator(),tenant,warehouse,evtOrderItem(f,source),
                "evt-"+UUID.randomUUID(),new BigDecimal("10"));
            salesCommands.confirm(f.operator(),tenant,source.order(),warehouse);
        }
        salesCommands.cancel(f.operator(),tenant,cancelled.order());
        salesCommands.fulfill(f.operator(),tenant,completed.order());
        var first=eventPolicies.create(f.operator(),tenant,new EventPolicyService.DraftInput(null,"{{order.status}}",Set.of(f.recipient())));
        long version=0;
        for(String status:List.of("CONFIRMED","CANCELLED","COMPLETED")){
            var source=status.equals("COMPLETED")?completed:cancelled;
            var key=salesKey(f,source,status);
            var draft=new EventPolicyService.DraftInput(null,"{{order.status}} {{order.id}}",Set.of(f.recipient()),
                "AND EQ order.status "+status+" GE order.booked_total 100 KZT",key.kind());
            var saved=eventPolicies.revise(f.operator(),tenant,first.ruleId(),version++,draft);
            long rev=saved.currentRevision();
            assertEquals(draft,eventPolicies.get(f.operator(),tenant,first.ruleId(),rev).draft());
            assertEquals(status+" "+source.order(),previews.previewStored(f.operator(),tenant,first.ruleId(),rev,key.sourceId(),f.recipient()).orElseThrow().plainText());
            assertThrows(SecurityException.class,()->previews.previewStored(f.operator(),tenant,first.ruleId(),rev,source.event(),f.recipient()));
            assertThrows(SecurityException.class,()->simulation.enqueue(f.operator(),tenant,first.ruleId(),rev,key.sourceId(),f.recipient()));
            assertThrows(SecurityException.class,()->materializer.materialize(f.operator(),tenant,first.ruleId(),rev,key.sourceId(),f.recipient()));
            var denied=assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("""
                INSERT INTO crm.evt_delivery_intent(tenant_id,id,rule_id,revision,recipient_id,source_id)
                VALUES(?,?,?,?,?,?)
                """,tenant,UUID.randomUUID(),first.ruleId(),rev,f.recipient(),source.event()));
            assertTrue(denied.getMostSpecificCause().getMessage().contains("EVT_DELIVERY_SOURCE_NOT_ADMITTED"));
            var inboxDenied=assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("""
                INSERT INTO crm.evt_notification(tenant_id,id,rule_id,revision,recipient_id,source_id,plain_text,created_by)
                VALUES(?,?,?,?,?,?,'probe',?)
                """,tenant,UUID.randomUUID(),first.ruleId(),rev,f.recipient(),source.event(),f.operator().userId()));
            assertTrue(inboxDenied.getMostSpecificCause().getMessage().contains("EVT_DELIVERY_SOURCE_NOT_ADMITTED"));
        }
        assertEquals("PLACED",previews.previewStored(f.operator(),tenant,first.ruleId(),1,cancelled.event(),f.recipient()).orElseThrow().plainText());
        assertEquals(kz.rm.intelligence.CanonicalFactKey.Kind.ORDER_PLACED,eventPolicies.get(f.operator(),tenant,first.ruleId(),1).draft().eventKind());
        assertThrows(IllegalArgumentException.class,()->new EventPolicyService.DraftInput(null,"stock",Set.of(f.recipient()),null,
            kz.rm.intelligence.CanonicalFactKey.Kind.STOCK_MOVEMENT));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=?",Long.class,tenant));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_notification WHERE tenant_id=?",Long.class,tenant));
        roles.revoke(f.owner(),tenant,f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        var last=salesKey(f,completed,"COMPLETED");
        assertThrows(SecurityException.class,()->previews.previewStored(f.operator(),tenant,first.ruleId(),4,last.sourceId(),f.recipient()));
    }
    @Test void persistedInventoryRuleUsesOwnerProjectionAndCannotDeliverPg() throws Exception {
        pgOnly();
        var f=setup();UUID tenant=f.tenant(),warehouse=evtWarehouse(f);
        var source=placed(f);UUID item=evtOrderItem(f,source);
        grantOperator(f,DomainPermission.INVENTORY_RECEIVE,DomainPermission.INVENTORY_ADJUST,DomainPermission.INVENTORY_STOCK_READ,
            DomainPermission.EVT_SIMULATE,DomainPermission.EVT_INAPP_QUALIFY);
        roles.grant(f.owner(),tenant,f.recipientRole(),DomainPermission.INVENTORY_STOCK_READ);
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.operator().userId());
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.recipient());
        var in=inventoryCommands.receive(f.operator(),tenant,warehouse,item,"evt-"+UUID.randomUUID(),new BigDecimal("10"));
        var out=inventoryCommands.correct(f.operator(),tenant,warehouse,item,"evt-"+UUID.randomUUID(),new BigDecimal("-2"));
        var kind=kz.rm.intelligence.CanonicalFactKey.Kind.STOCK_MOVEMENT;
        var draft=new EventPolicyService.DraftInput(null,"{{movement.direction}} {{movement.item_id}}",Set.of(f.recipient()),
            "AND EQ movement.warehouse_id "+warehouse+" EQ movement.direction IN",kind);
        var saved=eventPolicies.create(f.operator(),tenant,draft);
        assertEquals(draft,eventPolicies.get(f.operator(),tenant,saved.ruleId(),1).draft());
        assertThrows(SecurityException.class,()->previews.previewStored(f.operator(),tenant,saved.ruleId(),1,source.event(),f.recipient()));
        assertThrows(SecurityException.class,()->previews.evaluateStored(f.operator(),tenant,saved.ruleId(),1,source.event(),f.recipient()));
        assertEquals("IN "+item,previews.previewStored(f.operator(),tenant,saved.ruleId(),1,in.id(),f.recipient()).orElseThrow().plainText());
        assertTrue(previews.previewStored(f.operator(),tenant,saved.ruleId(),1,out.id(),f.recipient()).isEmpty());
        assertThrows(SecurityException.class,()->simulation.enqueue(f.operator(),tenant,saved.ruleId(),1,in.id(),f.recipient()));
        assertThrows(SecurityException.class,()->materializer.materialize(f.operator(),tenant,saved.ruleId(),1,in.id(),f.recipient()));
        var denied=assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("""
            INSERT INTO crm.evt_delivery_intent(tenant_id,id,rule_id,revision,recipient_id,source_id) VALUES(?,?,?,?,?,?)
            """,tenant,UUID.randomUUID(),saved.ruleId(),1,f.recipient(),source.event()));
        assertTrue(denied.getMostSpecificCause().getMessage().contains("EVT_DELIVERY_SOURCE_NOT_ADMITTED"));
        var inboxDenied=assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("""
            INSERT INTO crm.evt_notification(tenant_id,id,rule_id,revision,recipient_id,source_id,plain_text,created_by)
            VALUES(?,?,?,?,?,?,'probe',?)
            """,tenant,UUID.randomUUID(),saved.ruleId(),1,f.recipient(),source.event(),f.operator().userId()));
        assertTrue(inboxDenied.getMostSpecificCause().getMessage().contains("EVT_DELIVERY_SOURCE_NOT_ADMITTED"));
        roles.revoke(f.owner(),tenant,f.operatorRole(),DomainPermission.SALES_ORDER_READ);
        roles.revoke(f.owner(),tenant,f.recipientRole(),DomainPermission.SALES_ORDER_READ);
        assertEquals("IN "+item,previews.previewStored(f.operator(),tenant,saved.ruleId(),1,in.id(),f.recipient()).orElseThrow().plainText());
        var matched=previews.evaluateStored(f.operator(),tenant,saved.ruleId(),1,in.id(),f.recipient());
        assertEquals(AuthorizedPlacedPreviewService.EvaluationOutcome.MATCHED,matched.outcome());
        assertEquals(matched,previews.evaluateStored(f.operator(),tenant,saved.ruleId(),1,in.id(),f.recipient()));
        var noMatch=previews.evaluateStored(f.operator(),tenant,saved.ruleId(),1,out.id(),f.recipient());
        assertEquals(AuthorizedPlacedPreviewService.EvaluationOutcome.NO_MATCH,noMatch.outcome());
        assertEquals(2L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_evaluation_receipt WHERE tenant_id=?",Long.class,tenant));
        warehouseScopes.revoke(f.owner(),tenant,warehouse,f.recipient());
        assertThrows(SecurityException.class,()->previews.previewStored(f.operator(),tenant,saved.ruleId(),1,in.id(),f.recipient()));
        assertThrows(SecurityException.class,()->previews.evaluateStored(f.operator(),tenant,saved.ruleId(),1,in.id(),f.recipient()));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_notification WHERE tenant_id=?",Long.class,tenant));
    }

    @Test void mixedOwnerCanonicalDiscoveryNeverCreatesUnadmittedEffectsPg() throws Exception {
        pgOnly();
        var x=inappFixture();var f=x.f();UUID tenant=f.tenant(),warehouse=evtWarehouse(f);
        grantOperator(f,DomainPermission.INVENTORY_RECEIVE,DomainPermission.INVENTORY_RESERVE,
            DomainPermission.INVENTORY_RELEASE,DomainPermission.SALES_ORDER_CONFIRM,DomainPermission.SALES_ORDER_CANCEL);
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.operator().userId());
        var movement=inventoryCommands.receive(f.operator(),tenant,warehouse,evtOrderItem(f,x.source()),
            "evt-"+UUID.randomUUID(),new BigDecimal("10"));
        salesCommands.confirm(f.operator(),tenant,x.source().order(),warehouse);
        salesCommands.cancel(f.operator(),tenant,x.source().order());
        CanonicalProducerEvidence.assertSales(jdbc,tenant);
        CanonicalProducerEvidence.assertMovement(jdbc,tenant,movement.id());
        var confirmed=salesKey(f,x.source(),"CONFIRMED");
        var cancelled=salesKey(f,x.source(),"CANCELLED");
        var before=ownerCounts(tenant);
        var foreign=inappFixture();
        long total=jdbc.queryForObject("SELECT count(*) FROM crm.int_canonical_fact WHERE tenant_id=?",Long.class,tenant);
        assertTrue(total>=4 && total<=32);
        dispatcher.open(tenant);
        var seen=new java.util.HashSet<kz.rm.intelligence.CanonicalFactKey>();
        for(long i=0;i<total;i++){
            var step=dispatcher.step(tenant).orElseThrow();
            assertEquals(tenant,step.key().tenantId());
            assertTrue(seen.add(step.key()));
            boolean admitted=step.key().kind()==kz.rm.intelligence.CanonicalFactKey.Kind.ORDER_PLACED;
            assertEquals(admitted?"APPLIED":"OUTSIDE_COVERAGE",step.disposition().name());
        }
        assertTrue(seen.contains(confirmed));
        assertTrue(seen.contains(cancelled));
        assertTrue(seen.stream().anyMatch(k->k.sourceId().equals(movement.id())));
        assertTrue(dispatcher.step(tenant).isEmpty());
        dispatcher.open(tenant);
        assertTrue(dispatcher.step(tenant).isEmpty());
        assertEquals(total,receipts(x));
        assertEquals(1L,candidates(x));
        assertEquals(0L,notifications(x));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=?",Long.class,tenant));
        assertEquals(0L,jdbc.queryForObject("""
            SELECT count(*) FROM crm.int_fact_consumer_receipt r
            JOIN crm.int_canonical_fact f USING (tenant_id,owner_module,source_kind,source_id)
            WHERE r.tenant_id=? AND r.consumer_code=? AND
              (r.digest IS DISTINCT FROM f.digest OR r.schema_version IS DISTINCT FROM f.schema_version)
            """,Long.class,tenant,EventDispatcher.CONSUMER));
        assertEquals(before.subList(0,3),ownerCounts(tenant).subList(0,3));
        assertEquals(0L,receipts(foreign));
        assertEquals(0L,candidates(foreign));
        UUID id=materialize(x).orElseThrow();
        assertEquals(id,materialize(x).orElseThrow());
        assertEquals(1L,notifications(x));
        assertEquals("Order "+x.source().order(),inbox.list(x.recipient(),tenant,10).getFirst().plainText());
        assertEquals(0L,notifications(foreign));
    }

    @Test void concurrentInventoryEvaluationPinsOwnerEvidenceWithoutDeliveryPg() throws Exception {
        pgOnly();
        var f=setup();UUID tenant=f.tenant(),warehouse=evtWarehouse(f);
        var source=placed(f);UUID item=evtOrderItem(f,source);
        grantOperator(f,DomainPermission.INVENTORY_RECEIVE,DomainPermission.INVENTORY_STOCK_READ);
        roles.grant(f.owner(),tenant,f.recipientRole(),DomainPermission.INVENTORY_STOCK_READ);
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.operator().userId());
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.recipient());
        var movement=inventoryCommands.receive(f.operator(),tenant,warehouse,item,"evt-"+UUID.randomUUID(),new BigDecimal("10"));
        CanonicalProducerEvidence.assertMovement(jdbc,tenant,movement.id());
        var kind=kz.rm.intelligence.CanonicalFactKey.Kind.STOCK_MOVEMENT;
        var saved=eventPolicies.create(f.operator(),tenant,new EventPolicyService.DraftInput(
            null,"{{movement.direction}}",Set.of(f.recipient()),"EQ movement.direction IN",kind));
        var before=ownerCounts(tenant);
        var start=new CountDownLatch(1);
        Callable<AuthorizedPlacedPreviewService.EvaluationReceipt> call=()->{
            await(start);return previews.evaluateStored(f.operator(),tenant,saved.ruleId(),1,movement.id(),f.recipient());
        };
        AuthorizedPlacedPreviewService.EvaluationReceipt receipt;
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(call);var b=pool.submit(call);start.countDown();
            receipt=a.get(20,TimeUnit.SECONDS);
            assertEquals(receipt,b.get(20,TimeUnit.SECONDS));
        }
        assertEquals(AuthorizedPlacedPreviewService.EvaluationOutcome.MATCHED,receipt.outcome());
        assertEquals(1L,jdbc.queryForObject("""
            SELECT count(*) FROM crm.evt_evaluation_receipt e
            JOIN crm.int_canonical_fact f USING (tenant_id,owner_module,source_kind,source_id)
            WHERE e.tenant_id=? AND e.id=? AND e.source_digest=f.digest
              AND e.source_schema_version=f.schema_version AND e.outcome='MATCHED'
            """,Long.class,tenant,receipt.id()));
        warehouseScopes.revoke(f.owner(),tenant,warehouse,f.operator().userId());
        assertThrows(SecurityException.class,()->previews.evaluateStored(f.operator(),tenant,saved.ruleId(),1,movement.id(),f.recipient()));
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.operator().userId());
        warehouseScopes.revoke(f.owner(),tenant,warehouse,f.recipient());
        assertThrows(SecurityException.class,()->previews.evaluateStored(f.operator(),tenant,saved.ruleId(),1,movement.id(),f.recipient()));
        warehouseScopes.assign(f.owner(),tenant,warehouse,f.recipient());
        assertEquals(receipt,previews.evaluateStored(f.operator(),tenant,saved.ruleId(),1,movement.id(),f.recipient()));
        assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_evaluation_receipt WHERE tenant_id=?",Long.class,tenant));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=?",Long.class,tenant));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_notification WHERE tenant_id=?",Long.class,tenant));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_event_candidate WHERE tenant_id=?",Long.class,tenant));
        // Canonical owner facts and orders must not change during evaluation/replay.
        assertEquals(before.subList(0,3),ownerCounts(tenant).subList(0,3));
    }

    @Test void durableSalesEvaluationPinsRevisionAndUnknownPg() throws Exception {
        pgOnly();
        var f=setup();UUID tenant=f.tenant();
        var source=placed(f);
        var first=eventPolicies.create(f.operator(),tenant,new EventPolicyService.DraftInput(null,"{{order.id}}",Set.of(f.recipient()),"EQ order.status PLACED"));
        var matched=previews.evaluateStored(f.operator(),tenant,first.ruleId(),1,source.event(),f.recipient());
        assertEquals(AuthorizedPlacedPreviewService.EvaluationOutcome.MATCHED,matched.outcome());
        eventPolicies.revise(f.operator(),tenant,first.ruleId(),0,new EventPolicyService.DraftInput(null,"{{order.id}}",Set.of(f.recipient()),"NOT GE order.booked_total 1 USD"));
        var unknown=previews.evaluateStored(f.operator(),tenant,first.ruleId(),2,source.event(),f.recipient());
        assertEquals(AuthorizedPlacedPreviewService.EvaluationOutcome.UNKNOWN,unknown.outcome());
        assertEquals(matched,previews.evaluateStored(f.operator(),tenant,first.ruleId(),1,source.event(),f.recipient()));
        assertNotEquals(matched.id(),unknown.id());
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("DELETE FROM crm.evt_evaluation_receipt WHERE tenant_id=? AND id=?",tenant,matched.id()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("UPDATE crm.evt_evaluation_receipt SET outcome='NO_MATCH' WHERE tenant_id=? AND id=?",tenant,matched.id()));
        var foreign=setup();
        assertThrows(SecurityException.class,()->previews.evaluateStored(foreign.operator(),foreign.tenant(),first.ruleId(),1,source.event(),foreign.recipient()));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_notification WHERE tenant_id=?",Long.class,tenant));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=?",Long.class,tenant));
    }
}
