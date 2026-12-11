package kz.rm.iam;

import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.UUID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties={
    "rm.security.native.qualification-enabled=true",
    "rm.security.public-storefront.qualification-enabled=true",
    "rm.url.scheme=https",
    "rm.url.hostname=rm.example.test",
    "rm.url.port=443",
    "rm.url.context-path=",
    "RM_KMS_ROOT_KEY_BASE64=BwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwc=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
    "RM_IAM_NATIVE_SESSION_KEY_BASE64=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=",
    "RM_IAM_NATIVE_RATE_KEY_BASE64=BQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQU=",
    "RM_IAM_PROFILE_ENCRYPTION_KEY_BASE64=AwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwM=",
    "RM_IAM_PHONE_LOOKUP_KEY_BASE64=BAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQ="
})
@org.springframework.context.annotation.Import({IamNativeHttpQualificationTest.AvatarProbeConfig.class,
    kz.rm.files.NativeUploadQualificationFixture.CleanScannerConfig.class})
class IamNativeHttpQualificationTest {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    static class AvatarProbeConfig {
        @org.springframework.context.annotation.Bean static org.springframework.beans.factory.config.BeanPostProcessor avatarProbeDataSource(){
            return new org.springframework.beans.factory.config.BeanPostProcessor(){
                @Override public Object postProcessAfterInitialization(Object bean,String name){
                    if("dataSource".equals(name)&&bean instanceof javax.sql.DataSource ds)
                        return new kz.rm.tasks.RadarSqlProbe.Wrapped(ds);
                    return bean;
                }
            };
        }
    }
    @Autowired WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") Filter securityFilter;
    @Autowired EmailIdentityService emails;
    @Autowired EmailIdentityCrypto crypto;
    @Autowired JdbcTemplate jdbc;
    @Autowired NativeSessionService nativeSessions;
    @Autowired kz.rm.tasks.TaskService taskService;
    MockMvc mvc;
    @Autowired kz.rm.url.PublicUrlResolver canonicalUrls;
    private String ORIGIN;
    @BeforeEach void setup(){ORIGIN=canonicalUrls.origin().toString();mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilter).build();}
    @Test void anonymousOriginAndCsrfAreEnforced() throws Exception {
        mvc.perform(get("/api/v1/iam/me/tenants").secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/iam/auth/login").secure(true).header("Origin","https://wrong.test")
            .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/iam/auth/login").secure(true).header("Origin",ORIGIN)
            .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/iam/auth/csrf").secure(true).header("Authorization","Bearer invalid"))
            .andExpect(status().isUnauthorized());
    }
    @Test void loginCookieTenantReadAndLogout() throws Exception {
        String email="http-"+UUID.randomUUID()+"@example.kz", password="long http password 123";
        emails.registerNativeEmail(email);
        var proof=jdbc.query("""
            SELECT c.id,c.token_envelope FROM public.iam_email_verification_challenge c
            JOIN public.iam_email_identity e ON e.id=c.email_identity_id
            WHERE e.active_lookup_hmac=? AND c.purpose='NATIVE_REGISTRATION'
            """,rs->{if(!rs.next())throw new AssertionError("missing proof");
            return new Proof(rs.getObject(1,UUID.class),crypto.decrypt(rs.getBytes(2)));},crypto.lookup(email));
        emails.confirmNativeRegistration(proof.id(),proof.token(),password);
        var csrf=mvc.perform(get("/api/v1/iam/auth/csrf").secure(true)).andExpect(status().isOk()).andReturn().getResponse();
        Cookie csrfCookie=csrf.getCookie("__Host-rm-csrf");
        assertThat(csrfCookie).isNotNull();
        var login=mvc.perform(post("/api/v1/iam/auth/login").secure(true).header("Origin",ORIGIN)
            .cookie(csrfCookie).header("X-RM-CSRF",csrfCookie.getValue())
            .contentType("application/json").content("{\"email\":\""+email+"\",\"password\":\""+password+"\"}"))
            .andExpect(status().isNoContent()).andReturn().getResponse();
        String setCookie=login.getHeaders("Set-Cookie").stream()
                .filter(value->value.startsWith(NativeSessionCookie.NAME+"=")).findFirst().orElseThrow();
        assertThat(login.getHeaders("Set-Cookie")).anyMatch(value->value.startsWith("__Host-rm-csrf=")&&value.contains("Max-Age=0"));
        assertThat(setCookie).contains("__Host-rm-session=","Secure","HttpOnly","SameSite=Strict");
        String token=setCookie.substring(setCookie.indexOf('=')+1,setCookie.indexOf(';'));
        var cookie=new Cookie(NativeSessionCookie.NAME,token);
        mvc.perform(get("/api/v1/iam/me/tenants").secure(true).cookie(cookie))
            .andExpect(status().isOk()).andExpect(content().json("[]"));
        Cookie freshCsrf=mvc.perform(get("/api/v1/iam/auth/csrf").secure(true))
            .andExpect(status().isOk()).andReturn().getResponse().getCookie("__Host-rm-csrf");
        assertThat(freshCsrf).isNotNull();
        assertThat(freshCsrf.getValue()).isNotEqualTo(csrfCookie.getValue());
        mvc.perform(post("/api/v1/iam/auth/logout").secure(true).header("Origin",ORIGIN)
            .cookie(cookie,freshCsrf).header("X-RM-CSRF",freshCsrf.getValue()))
            .andExpect(status().isNoContent());
        Cookie retryCsrf=mvc.perform(get("/api/v1/iam/auth/csrf").secure(true))
            .andExpect(status().isOk()).andReturn().getResponse().getCookie("__Host-rm-csrf");
        mvc.perform(post("/api/v1/iam/auth/logout").secure(true).header("Origin",ORIGIN)
            .cookie(cookie,retryCsrf).header("X-RM-CSRF",retryCsrf.getValue()))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/iam/me/tenants").secure(true).cookie(cookie)).andExpect(status().isUnauthorized());
    }
    private record GazInventoryTenant(UUID tenant,Cookie owner,Cookie csrf,String prefix,String role,UUID ownerId){}
    private GazInventoryTenant gazInventoryTenant(String address)throws Exception{
        Cookie owner=registeredSession(address),csrf=csrfCookie();
        UUID tenant=UUID.randomUUID();
        var mapper=new tools.jackson.databind.ObjectMapper();
        var created=mapper.readTree(mvc.perform(write(post("/api/v1/iam/me/tenants"),owner,csrf)
            .content(mapper.writeValueAsString(java.util.Map.of("tenantId",tenant,"legalName","GAZ Inventory LLP",
                "displayName","GAZ Inventory","countryCode","KZ","additional",false))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        UUID ownerId=UUID.fromString(created.get("ownerUserId").asText());
        String prefix="/api/v1/tenants/"+tenant;
        String role=mapper.readTree(mvc.perform(write(post(prefix+"/iam/roles"),owner,csrf)
            .content("{\"code\":\"GAZ_INVENTORY\",\"displayName\":\"GAZ Inventory\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        for(String permission:java.util.List.of("ORGANIZATION_LOCATION_READ","ORGANIZATION_LOCATION_WRITE",
                "CATALOG_READ","CATALOG_WRITE","CATALOG_PRICE_MANAGE","CATALOG_PUBLISH",
                "INVENTORY_RECEIVE","INVENTORY_STOCK_READ","INVENTORY_ADJUST"))
            mvc.perform(write(put(prefix+"/iam/roles/"+role+"/permissions/"+permission),owner,csrf)).andExpect(status().isNoContent());
        mvc.perform(write(put(prefix+"/iam/roles/"+role+"/own-working-role"),owner,csrf)).andExpect(status().isNoContent());
        mvc.perform(write(post(prefix+"/organization/currency-policy/initialize"),owner,csrf)).andExpect(status().isOk());
        mvc.perform(write(post(prefix+"/iam/readiness/prepare"),owner,csrf)).andExpect(status().isOk());
        return new GazInventoryTenant(tenant,owner,csrf,prefix,role,ownerId);
    }
    private UUID gazWarehouse(GazInventoryTenant t,String name)throws Exception{
        var mapper=new tools.jackson.databind.ObjectMapper();
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        UUID warehouse=UUID.fromString(mapper.readTree(mvc.perform(write(post(t.prefix()+"/organization/locations"),t.owner(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("type","WAREHOUSE","name",name,"katoCode",kato,"addressLine","GAZ stock address"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());
        mvc.perform(write(put(t.prefix()+"/iam/warehouses/"+warehouse+"/staff/"+t.ownerId()),t.owner(),t.csrf()))
            .andExpect(status().isNoContent());
        return warehouse;
    }

    // Intentional IAM mutations must append precisely one authorized audit row.
    // Do not exclude the audit table from the read-only or replay oracle.
    private NativeBusinessInvariantEvidence.Snapshot gazPermissionTransition(
            GazInventoryTenant t,NativeBusinessInvariantEvidence.Snapshot before,
            String action,boolean granted)throws Exception{
        var after=NativeBusinessInvariantEvidence.capture(jdbc,t.tenant(),true);
        assertThat(before).isNotNull();
        assertThat(after).isNotNull();
        String audit="public.iam_tenant_rbac_event";
        assertThat(after.fingerprints().keySet()).isEqualTo(before.fingerprints().keySet());
        for(String table:before.fingerprints().keySet()){
            if(!audit.equals(table))
                assertThat(after.fingerprints().get(table)).as(action+" / "+table)
                    .containsExactlyElementsOf(before.fingerprints().get(table));
        }
        var prior=before.fingerprints().get(audit);
        var current=after.fingerprints().get(audit);
        assertThat(current).containsAll(prior).hasSize(prior.size()+1);
        var added=new java.util.ArrayList<>(current);
        for(String hash:prior)assertThat(added.remove(hash)).isTrue();
        var matching=jdbc.queryForList("""
            SELECT md5(to_jsonb(e)::text) FROM public.iam_tenant_rbac_event e
            WHERE tenant_id=? AND role_id=? AND actor_user_id=? AND action_code=?
              AND permission_code='INVENTORY_STOCK_READ' AND target_user_id IS NULL
            """,String.class,t.tenant(),UUID.fromString(t.role()),t.ownerId(),action);
        assertThat(added).hasSize(1);
        assertThat(matching).contains(added.get(0));
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM public.iam_tenant_role_permission
            WHERE tenant_id=? AND role_id=? AND permission_code='INVENTORY_STOCK_READ'
            """,Integer.class,t.tenant(),UUID.fromString(t.role()))).isEqualTo(granted?1:0);
        return after;
    }

    // Independent inventory evidence includes transfer headers and reservation events,
    // which are not part of the shared commerce fingerprint inventory.
    private java.util.Map<String,java.util.List<String>> gazInventoryReadFingerprint(UUID tenant)throws Exception{
        if(!NativeBusinessInvariantEvidence.postgres(jdbc))return java.util.Map.of();
        var rows=new java.util.TreeMap<String,java.util.List<String>>();
        for(String table:java.util.List.of("crm.inv_stock_transfer","crm.inv_stock_balance",
                "crm.inv_stock_movement","crm.inv_stock_reservation","crm.inv_reservation_event",
                "crm.int_canonical_fact"))
            rows.put(table,jdbc.queryForList("SELECT md5(to_jsonb(t)::text) FROM "+table+
                " t WHERE tenant_id=? ORDER BY 1",String.class,tenant));
        return rows;
    }

    @Test void gazInventoryPostedTransferReceiptAndRevocationPg()throws Exception{
        w3Postgres17();
        var t=gazInventoryTenant("192.0.2.220");
        var foreign=gazInventoryTenant("192.0.2.221");
        var mapper=new tools.jackson.databind.ObjectMapper();
        UUID from=gazWarehouse(t,"GAZ source"),to=gazWarehouse(t,"GAZ destination");
        UUID item=UUID.fromString(mapper.readTree(mvc.perform(write(post(t.prefix()+"/catalog/items"),t.owner(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("sku","GAZ-"+UUID.randomUUID(),"kind","PRODUCT","locale","ru","sourceName","GAZ item"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());
        String itemPath=t.prefix()+"/catalog/items/"+item;
        mvc.perform(write(put(itemPath+"/model"),t.owner(),t.csrf()).content("{\"modelCode\":\"GAZ-MODEL\",\"expectedVersion\":0}"))
            .andExpect(status().isOk());
        mvc.perform(write(put(itemPath+"/translation"),t.owner(),t.csrf())
            .content("{\"locale\":\"ru\",\"name\":\"GAZ item\",\"expectedVersion\":1}")).andExpect(status().isOk());
        var priced=mapper.readTree(mvc.perform(write(post(itemPath+"/prices"),t.owner(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("amount",100,"currency","KZT",
                "validFrom",java.time.Instant.now().minusSeconds(100).toString(),"expectedVersion",2))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        mvc.perform(write(post(itemPath+"/publish"),t.owner(),t.csrf()).content("{\"expectedVersion\":"+priced.get("rowVersion").asLong()+"}"))
            .andExpect(status().isOk());
        String root=t.prefix()+"/inventory", receipts=root+"/receipts",transfers=root+"/transfers";
        String receiptBody=mapper.writeValueAsString(java.util.Map.of("locationId",from,"itemId",item,"quantity",10,"requestKey","gaz-receive-"+UUID.randomUUID()));
        String receiptId=mapper.readTree(mvc.perform(write(post(receipts),t.owner(),t.csrf()).content(receiptBody))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String body=mapper.writeValueAsString(java.util.Map.of("sourceLocationId",from,"targetLocationId",to,"itemId",item,
            "quantity",3,"requestKey","gaz-move-"+UUID.randomUUID()));
        String transferId=mapper.readTree(mvc.perform(write(post(transfers),t.owner(),t.csrf()).content(body))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        var posted=NativeBusinessInvariantEvidence.capture(jdbc,t.tenant(),true);
        var postedInventory=gazInventoryReadFingerprint(t.tenant());
        mvc.perform(write(post(transfers),t.owner(),t.csrf()).content(body)).andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(transferId));
        for(UUID location:java.util.List.of(from,to))
            mvc.perform(get(transfers).secure(true).cookie(t.owner()).param("locationId",location.toString()).param("itemId",item.toString()).param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.items[0].id").value(transferId));
        mvc.perform(get(transfers+"/"+transferId).secure(true).cookie(t.owner())).andExpect(status().isOk())
            .andExpect(jsonPath("$.sourceLocationId").value(from.toString())).andExpect(jsonPath("$.targetLocationId").value(to.toString()))
            .andExpect(jsonPath("$.quantity").value(3))
            .andExpect(jsonPath("$.status").value("POSTED"))
            .andExpect(jsonPath("$.transferOut.reasonCode").value("TRANSFER_OUT"))
            .andExpect(jsonPath("$.transferOut.locationId").value(from.toString()))
            .andExpect(jsonPath("$.transferOut.delta").value(-3))
            .andExpect(jsonPath("$.transferOut.beforeQuantity").value(10))
            .andExpect(jsonPath("$.transferOut.afterQuantity").value(7))
            .andExpect(jsonPath("$.transferIn.reasonCode").value("TRANSFER_IN"))
            .andExpect(jsonPath("$.transferIn.locationId").value(to.toString()))
            .andExpect(jsonPath("$.transferIn.delta").value(3))
            .andExpect(jsonPath("$.transferIn.beforeQuantity").value(0))
            .andExpect(jsonPath("$.transferIn.afterQuantity").value(3));
        mvc.perform(get(receipts+"/"+receiptId).secure(true).cookie(t.owner())).andExpect(status().isOk())
            .andExpect(jsonPath("$.delta").value(10));
        mvc.perform(get(receipts+"/"+transferId).secure(true).cookie(t.owner())).andExpect(status().isBadRequest());
        mvc.perform(get(transfers+"/"+receiptId).secure(true).cookie(t.owner())).andExpect(status().isBadRequest());
        mvc.perform(get(foreign.prefix()+"/inventory/transfers/"+transferId).secure(true).cookie(foreign.owner())).andExpect(status().isBadRequest());
        mvc.perform(get(foreign.prefix()+"/inventory/receipts/"+receiptId).secure(true).cookie(foreign.owner())).andExpect(status().isBadRequest());
        mvc.perform(get(transfers+"/"+transferId).secure(true).cookie(foreign.owner())).andExpect(status().isForbidden());
        mvc.perform(get(foreign.prefix()+"/inventory/transfers").secure(true).cookie(foreign.owner())).andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(receipts).secure(true).cookie(t.owner()).param("locationId",from.toString()).param("itemId",item.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.items[0].id").value(receiptId));
        for(String path:java.util.List.of(receipts,transfers)){
            mvc.perform(get(path).secure(true).cookie(t.owner()).param("itemId",UUID.randomUUID().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
            mvc.perform(get(path).secure(true).cookie(t.owner()).param("page","1").param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get(path).secure(true).cookie(t.owner()).param("size","101")).andExpect(status().isBadRequest());
            mvc.perform(get(path).secure(true).cookie(t.owner()).param("page","-1")).andExpect(status().isBadRequest());
            mvc.perform(get(path).secure(true).cookie(t.owner()).param("from","2026-01-01T00:00:00Z")
                .param("before","2026-01-01T00:00:00Z")).andExpect(status().isBadRequest());
        }
        assertThat(gazInventoryReadFingerprint(t.tenant())).isEqualTo(postedInventory);
        NativeBusinessInvariantEvidence.unchanged(jdbc,posted,"GAZ discovery and exact transfer replay");
        String permission=t.prefix()+"/iam/roles/"+t.role()+"/permissions/INVENTORY_STOCK_READ";
        mvc.perform(write(delete(permission),t.owner(),t.csrf())).andExpect(status().isNoContent());
        var revoked=gazPermissionTransition(t,posted,"GRANT_REVOKED",false);
        for(String path:java.util.List.of(receipts,receipts+"/"+receiptId,transfers,transfers+"/"+transferId,root+"/reservations",
                root+"/reservations/"+UUID.randomUUID()))
            mvc.perform(get(path).secure(true).cookie(t.owner())).andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,revoked,"GAZ denied reads after permission revoke");
        mvc.perform(write(put(permission),t.owner(),t.csrf())).andExpect(status().isNoContent());
        var restored=gazPermissionTransition(t,revoked,"GRANT_ADDED",true);
        mvc.perform(get(transfers+"/"+transferId).secure(true).cookie(t.owner())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_transfer WHERE tenant_id=? AND id=?",Integer.class,t.tenant(),UUID.fromString(transferId))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND source_type='TRANSFER' AND source_id=?",Integer.class,t.tenant(),UUID.fromString(transferId))).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",java.math.BigDecimal.class,t.tenant(),from,item)).isEqualByComparingTo("7");
        assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",java.math.BigDecimal.class,t.tenant(),to,item)).isEqualByComparingTo("3");
        NativeBusinessInvariantEvidence.unchanged(jdbc,restored,"GAZ restored permission read-only detail");
        var original=mapper.readTree(mvc.perform(get(transfers+"/"+transferId).secure(true).cookie(t.owner()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for(String reason:java.util.List.of("TRANSFER_OUT","TRANSFER_IN")){
            UUID legId=jdbc.queryForObject("SELECT id FROM crm.inv_stock_movement WHERE tenant_id=? AND source_type='TRANSFER' AND source_id=? AND reason_code=?",
                UUID.class,t.tenant(),UUID.fromString(transferId),reason);
            String field=reason.equals("TRANSFER_OUT")?"transferOut":"transferIn";
            assertThat(original.get(field).get("id").asText()).isEqualTo(legId.toString());
        }
        var originalReceipt=mapper.readTree(mvc.perform(get(receipts+"/"+receiptId).secure(true).cookie(t.owner()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String laterReceipt=mapper.writeValueAsString(java.util.Map.of("locationId",to,"itemId",item,
            "quantity",2,"requestKey","gaz-later-receive-"+UUID.randomUUID()));
        String reverseBody=mapper.writeValueAsString(java.util.Map.of("sourceLocationId",to,"targetLocationId",from,
            "itemId",item,"quantity",1,"requestKey","gaz-reverse-"+UUID.randomUUID()));
        NativeBusinessInvariantEvidence.withInventoryInsertTimestampTie(jdbc,t.tenant(),item,UUID.fromString(receiptId),
            UUID.fromString(transferId),()->{
                mvc.perform(write(post(receipts),t.owner(),t.csrf()).content(laterReceipt)).andExpect(status().isOk());
                mvc.perform(write(post(transfers),t.owner(),t.csrf()).content(reverseBody)).andExpect(status().isOk());
                return null;
            });
        assertThat(jdbc.queryForObject("""
            SELECT count(DISTINCT recorded_at) FROM crm.inv_stock_movement WHERE tenant_id=? AND item_id=? AND reason_code='RECEIPT'
            """,Long.class,t.tenant(),item)).as("FC03 forced persisted timestamp tie").isEqualTo(1L);
        assertThat(jdbc.queryForObject("""
            SELECT count(DISTINCT posted_at) FROM crm.inv_stock_transfer WHERE tenant_id=? AND item_id=?
            """,Long.class,t.tenant(),item)).as("FC04 forced persisted timestamp tie").isEqualTo(1L);
        var afterLaterWrite=NativeBusinessInvariantEvidence.capture(jdbc,t.tenant(),true);
        var afterLaterInventory=gazInventoryReadFingerprint(t.tenant());
        // SQL ordering is the independent oracle, including ties in persisted timestamp.
        for(String path:java.util.List.of(receipts,transfers)){
            boolean receipt=path.equals(receipts);
            var ids=jdbc.queryForList(receipt?
                "SELECT id FROM crm.inv_stock_movement WHERE tenant_id=? AND item_id=? AND reason_code='RECEIPT' ORDER BY recorded_at DESC,id DESC":
                "SELECT id FROM crm.inv_stock_transfer WHERE tenant_id=? AND item_id=? ORDER BY posted_at DESC,id DESC",
                UUID.class,t.tenant(),item);
            assertThat(ids).hasSize(2);
            for(int page=0;page<2;page++)
                mvc.perform(get(path).secure(true).cookie(t.owner()).param("itemId",item.toString())
                    .param("size","1").param("page",Integer.toString(page)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                    .andExpect(jsonPath("$.totalPages").value(2))
                    .andExpect(jsonPath("$.items[0].id").value(ids.get(page).toString()));
            mvc.perform(get(path).secure(true).cookie(t.owner()).param("itemId",item.toString())
                .param("size","1").param("page","2")).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
            String timeSql=receipt?
                "SELECT recorded_at FROM crm.inv_stock_movement WHERE tenant_id=? AND id=?":
                "SELECT posted_at FROM crm.inv_stock_transfer WHERE tenant_id=? AND id=?";
            var boundary=jdbc.queryForObject(timeSql,java.sql.Timestamp.class,t.tenant(),ids.getFirst()).toInstant();
            assertThat(jdbc.queryForObject(timeSql,java.sql.Timestamp.class,t.tenant(),ids.getLast()).toInstant()).isEqualTo(boundary);
            var included=jdbc.queryForList(receipt?
                "SELECT id FROM crm.inv_stock_movement WHERE tenant_id=? AND item_id=? AND reason_code='RECEIPT' AND recorded_at>=? AND recorded_at<? ORDER BY recorded_at DESC,id DESC":
                "SELECT id FROM crm.inv_stock_transfer WHERE tenant_id=? AND item_id=? AND posted_at>=? AND posted_at<? ORDER BY posted_at DESC,id DESC",
                UUID.class,t.tenant(),item,java.sql.Timestamp.from(boundary),java.sql.Timestamp.from(boundary.plusSeconds(1)));
            var page=mapper.readTree(mvc.perform(get(path).secure(true).cookie(t.owner()).param("itemId",item.toString())
                .param("from",boundary.toString()).param("before",boundary.plusSeconds(1).toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertThat(included).containsExactlyElementsOf(ids);
            assertThat(page.path("totalElements").asLong()).isEqualTo(included.size());
            assertThat(page.path("items").size()).isEqualTo(included.size());
            for(int index=0;index<included.size();index++)
                assertThat(page.path("items").get(index).path("id").asText()).isEqualTo(included.get(index).toString());
            mvc.perform(get(path).secure(true).cookie(t.owner()).param("itemId",item.toString())
                .param("from",boundary.plusSeconds(1).toString()).param("before",boundary.plusSeconds(2).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
        var reopened=mapper.readTree(mvc.perform(get(transfers+"/"+transferId).secure(true).cookie(t.owner()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(reopened).isEqualTo(original);
        assertThat(mapper.readTree(mvc.perform(get(receipts+"/"+receiptId).secure(true).cookie(t.owner()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())).isEqualTo(originalReceipt);
        assertThat(gazInventoryReadFingerprint(t.tenant())).isEqualTo(afterLaterInventory);
        NativeBusinessInvariantEvidence.unchanged(jdbc,afterLaterWrite,"FC03/04 immutable historical receipt and transfer detail");

        // Archive/close only through real owner commands, preserving the physical ledger.
        long itemVersion=jdbc.queryForObject("SELECT row_version FROM crm.cat_item WHERE tenant_id=? AND id=?",
            Long.class,t.tenant(),item);
        mvc.perform(write(post(itemPath+"/archive"),t.owner(),t.csrf())
            .content("{\"expectedVersion\":"+itemVersion+"}")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CATALOG_ARCHIVE_BLOCKED_BY_INVENTORY"));
        for(UUID location:java.util.List.of(from,to)){
            var quantity=jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                java.math.BigDecimal.class,t.tenant(),location,item);
            assertThat(quantity.signum()).isPositive();
            mvc.perform(write(post(root+"/write-offs"),t.owner(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("locationId",location,"itemId",item,
                    "quantity",quantity,"cause","OTHER","requestKey","gaz-drain-"+UUID.randomUUID()))))
                .andExpect(status().isOk());
        }
        mvc.perform(write(post(itemPath+"/archive"),t.owner(),t.csrf())
            .content("{\"expectedVersion\":"+itemVersion+"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("ARCHIVED"));
        for(UUID location:java.util.List.of(from,to)){
            String locationPath=t.prefix()+"/organization/locations/"+location;
            var active=mapper.readTree(mvc.perform(get(locationPath).secure(true).cookie(t.owner()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            var inactive=mapper.readTree(mvc.perform(write(post(locationPath+"/deactivate"),t.owner(),t.csrf())
                .content("{\"expectedVersion\":"+active.path("rowVersion").asLong()+"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"))
                .andReturn().getResponse().getContentAsString());
            mvc.perform(write(post(locationPath+"/close"),t.owner(),t.csrf())
                .content("{\"expectedVersion\":"+inactive.path("rowVersion").asLong()+"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
        }
        var archived=NativeBusinessInvariantEvidence.capture(jdbc,t.tenant(),true);
        var archivedInventory=gazInventoryReadFingerprint(t.tenant());
        assertThat(mapper.readTree(mvc.perform(get(receipts+"/"+receiptId).secure(true).cookie(t.owner()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())).isEqualTo(originalReceipt);
        assertThat(mapper.readTree(mvc.perform(get(transfers+"/"+transferId).secure(true).cookie(t.owner()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())).isEqualTo(original);
        mvc.perform(get(receipts).secure(true).cookie(t.owner()).param("itemId",item.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get(transfers).secure(true).cookie(t.owner()).param("itemId",item.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get(foreign.prefix()+"/inventory/transfers/"+transferId).secure(true).cookie(foreign.owner()))
            .andExpect(status().isBadRequest());
        assertThat(gazInventoryReadFingerprint(t.tenant())).isEqualTo(archivedInventory);
        NativeBusinessInvariantEvidence.unchanged(jdbc,archived,"FC03/04 archived SKU and closed warehouse history");
        System.out.println("RM_GAZ_FC03_FC04_TIMESTAMP_TIE_PASS");
    }

    @Test void notificationTransportFailsClosedWithoutEvtAdmission() throws Exception {
        Cookie actor=registeredSession("192.0.2.219"), csrf=csrfCookie();
        String root="/api/v1/tenants/"+UUID.randomUUID()+"/notifications";
        mvc.perform(get(root).secure(true).cookie(actor)).andExpect(status().isForbidden());
        mvc.perform(get(root+"/unread-count").secure(true).cookie(actor)).andExpect(status().isForbidden());
        String detail=root+"/"+UUID.randomUUID();
        mvc.perform(get(detail).secure(true).cookie(actor)).andExpect(status().isForbidden());
        mvc.perform(write(post(detail+"/read"),actor,csrf)).andExpect(status().isForbidden());
    }

    @Test void organizationRoutesRejectAnonymousBearerAndMissingCsrf() throws Exception {
        String root="/api/v1/tenants/"+UUID.randomUUID()+"/organization/locations";
        mvc.perform(get(root).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(root).secure(true).header("Authorization","Bearer invalid"))
            .andExpect(status().isUnauthorized());
        mvc.perform(post(root).secure(true).header("Origin",ORIGIN)
            .contentType("application/json").content("{}")).andExpect(status().isForbidden());
    }
    @Test void organizationLifecycleAndCurrencyPolicyUseNativeAdmission() throws Exception {
        String email="org-http-"+UUID.randomUUID()+"@example.kz", password="long http password 123";
        emails.registerNativeEmail(email);
        var proof=jdbc.query("""
            SELECT c.id,c.token_envelope FROM public.iam_email_verification_challenge c
            JOIN public.iam_email_identity e ON e.id=c.email_identity_id
            WHERE e.active_lookup_hmac=? AND c.purpose='NATIVE_REGISTRATION'
            """,rs->{if(!rs.next())throw new AssertionError("missing proof");
            return new Proof(rs.getObject(1,UUID.class),crypto.decrypt(rs.getBytes(2)));},crypto.lookup(email));
        emails.confirmNativeRegistration(proof.id(),proof.token(),password);
        Cookie csrf=csrfCookie();
        var login=mvc.perform(post("/api/v1/iam/auth/login").secure(true).header("Origin",ORIGIN)
            .cookie(csrf).header("X-RM-CSRF",csrf.getValue()).contentType("application/json")
            .content("{\"email\":\""+email+"\",\"password\":\""+password+"\"}"))
            .andExpect(status().isNoContent()).andReturn().getResponse();
        String header=login.getHeaders("Set-Cookie").stream().filter(v->v.startsWith(NativeSessionCookie.NAME+"="))
            .findFirst().orElseThrow();
        Cookie session=new Cookie(NativeSessionCookie.NAME,header.substring(header.indexOf('=')+1,header.indexOf(';')));
        Cookie fresh=csrfCookie();
        UUID tenant=UUID.randomUUID();
        mvc.perform(write(post("/api/v1/iam/me/tenants"),session,fresh)
            .content("{\"tenantId\":\""+tenant+"\",\"legalName\":\"HTTP LLP\",\"displayName\":\"HTTP\",\"countryCode\":\"KZ\",\"additional\":false}"))
            .andExpect(status().isOk());
        String prefix="/api/v1/tenants/"+tenant;
        // No separate initialize request is required on the native setup path.
        mvc.perform(get(prefix+"/organization/currency-policy").secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.publicPriceCurrency").value("KZT"))
            .andExpect(jsonPath("$.rowVersion").value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.tenant_currency_policy_event WHERE tenant_id=? AND action_code='INITIALIZED'",Integer.class,tenant)).isEqualTo(1);
        mvc.perform(write(post("/api/v1/iam/me/tenants"),session,fresh)
            .content("{\"tenantId\":\""+tenant+"\",\"legalName\":\"HTTP LLP\",\"displayName\":\"HTTP\",\"countryCode\":\"KZ\",\"additional\":false}"))
            .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.tenant_currency_policy_event WHERE tenant_id=? AND action_code='INITIALIZED'",Integer.class,tenant)).isEqualTo(1);
        String katoApi="/api/v1/reference/kato";
        mvc.perform(get(katoApi+"/regions").secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(katoApi+"/regions").secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(20));
        mvc.perform(get(katoApi+"/territories").secure(true).cookie(session)
                .param("regionCode","750000000").param("type","CITY_DISTRICT"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(8));
        mvc.perform(get(katoApi+"/territories/751410000").secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.regionCode").value("750000000"));
        mvc.perform(get(katoApi+"/territories/751410000/ancestors").secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].code").value("750000000"));
        mvc.perform(get(katoApi+"/territories/000000000").secure(true).cookie(session))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("KATO_TERRITORY_NOT_FOUND"));
        mvc.perform(get(katoApi+"/territories").secure(true).cookie(session).param("size","101"))
            .andExpect(status().isBadRequest());
        mvc.perform(write(post(katoApi+"/territories"),session,fresh).content("{}"))
            .andExpect(status().isForbidden());
        String profile="/api/v1/iam/me/profile";
        for(String malformed:java.util.List.of(
                "{}",
                "{\"displayName\":\"Safe\",\"expectedVersion\":0,\"unexpected\":true}",
                "{\"displayName\":\"Safe\",\"expectedVersion\":0,\"expectedVersion\":1}",
                "{\"displayName\":\"Safe\",\"expectedVersion\":\"0\"}",
                "{\"displayName\":\"Safe\",\"expectedVersion\":0.5}",
                "{\"displayName\":\"Safe\",\"expectedVersion\":null}",
                "{\"displayName\":\"Safe\",\"expectedVersion\":-1}",
                "{\"displayName\":\"Safe\",\"expectedVersion\":0}{}",
                "{\"displayName\":123,\"expectedVersion\":0}")) {
            mvc.perform(write(put(profile),session,fresh).content(malformed))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        mvc.perform(write(put(profile),session,fresh)
                .content("{\"displayName\":\"Safe\",\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(0));
        String management=prefix+"/iam";
        var ownerList=mvc.perform(get(management+"/members/search").secure(true).cookie(session)
                .param("role","OWNER").param("status","ACTIVE"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
            .andReturn().getResponse().getContentAsString();
        String ownerId=new tools.jackson.databind.ObjectMapper().readTree(ownerList).get("items").get(0).get("userId").asText();
        mvc.perform(get(management+"/members/"+ownerId).secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.member.membershipRole").value("OWNER"))
            .andExpect(jsonPath("$.roles.length()").value(0));
        mvc.perform(get(management+"/members/"+UUID.randomUUID()).secure(true).cookie(session))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("IAM_MEMBER_NOT_FOUND"));
        mvc.perform(get(management+"/members/search").secure(true).cookie(session).param("size","101"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(management+"/ownership-transfers/current").secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(management+"/ownership-transfers/"+UUID.randomUUID()).secure(true).cookie(session))
            .andExpect(status().isNotFound());
        mvc.perform(get(management+"/audit-events").secure(true).cookie(session).param("actionCode","TENANT_PROVISIONED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(management+"/members/"+ownerId+"/warehouse-scopes").secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(management+"/audit-events").secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(management+"/audit-events").secure(true).header("Authorization","Bearer invalid"))
            .andExpect(status().isUnauthorized());
        UUID foreignTenant=UUID.randomUUID();
        mvc.perform(write(post("/api/v1/iam/me/tenants"),session,fresh)
            .content("{\"tenantId\":\""+foreignTenant+"\",\"legalName\":\"Second HTTP LLP\",\"displayName\":\"Second\",\"countryCode\":\"KZ\",\"additional\":true}"))
            .andExpect(status().isOk());
        mvc.perform(get("/api/v1/tenants/"+foreignTenant+"/iam/members/search").secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/tenants/"+foreignTenant+"/organization/currency-policy").secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.publicPriceCurrency").value("KZT"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM security.kms_tenant_key WHERE tenant_id=?",Integer.class,foreignTenant)).isEqualTo(1);
        mvc.perform(get("/api/v1/tenants/"+UUID.randomUUID()+"/iam/audit-events").secure(true).cookie(session))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM security.kms_tenant_key WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(1);
        mvc.perform(write(post(management+"/readiness/prepare"),session,fresh))
            .andExpect(status().isOk()).andExpect(jsonPath("$.kmsReady").value(true));
        String employee=management+"/members/"+ownerId+"/personnel";
        String personnel="{\"employeeNumber\":\"000125\",\"lastName\":\"Testov\",\"firstName\":\"Test\",\"middleName\":null,\"expectedVersion\":0}";
        mvc.perform(write(put(employee),session,fresh).content(personnel))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(1))
            .andExpect(jsonPath("$.employeeNumber").value("000125"));
        mvc.perform(write(put(employee),session,fresh).content(personnel))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IAM_EMPLOYEE_VERSION_CONFLICT"));
        mvc.perform(get(employee).secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(write(post(management+"/members/search"),session,fresh)
            .content("{\"fullName\":\"testov test\",\"page\":0,\"size\":20}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(write(post(management+"/members/search"),session,fresh)
            .content("{\"employeeNumber\":\"000125\",\"page\":0,\"size\":20}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/tenants/"+foreignTenant+"/iam/members/"+ownerId+"/personnel").secure(true).cookie(session))
            .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM iam_pii.tenant_employee_event WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(1);
        String locations=prefix+"/organization/locations";
        mvc.perform(get(locations).secure(true).cookie(session)).andExpect(status().isForbidden());
        String roleJson=mvc.perform(write(post(prefix+"/iam/roles"),session,fresh)
            .content("{\"code\":\"ORG_HTTP\",\"displayName\":\"Organization operator\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String role=new tools.jackson.databind.ObjectMapper().readTree(roleJson).get("id").asText();
        String rolePath=prefix+"/iam/roles/"+role;
        for(String permission:java.util.List.of("ORGANIZATION_LOCATION_READ","ORGANIZATION_LOCATION_WRITE"))
            mvc.perform(write(put(rolePath+"/permissions/"+permission),session,fresh)).andExpect(status().isNoContent());
        mvc.perform(write(put(rolePath+"/own-working-role"),session,fresh)).andExpect(status().isNoContent());
        String kato=jdbc.queryForObject("""
            SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
            """,String.class);
        String created=mvc.perform(write(post(locations),session,fresh)
            .content("{\"type\":\"WAREHOUSE\",\"name\":\"HTTP depot\",\"katoCode\":\""+kato+"\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.rowVersion").value(0))
            .andReturn().getResponse().getContentAsString();
        String id=new tools.jackson.databind.ObjectMapper().readTree(created).get("id").asText();
        String item=locations+"/"+id;
        String warehouseStaff=management+"/warehouses/"+id+"/staff";
        mvc.perform(write(put(warehouseStaff+"/"+ownerId),session,fresh)).andExpect(status().isNoContent());
        mvc.perform(get(warehouseStaff).secure(true).cookie(session).param("state","ACTIVE"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(write(delete(warehouseStaff+"/"+ownerId),session,fresh)).andExpect(status().isNoContent());
        mvc.perform(get(warehouseStaff).secure(true).cookie(session).param("state","REVOKED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].rowVersion").value(1));
        mvc.perform(get(management+"/management-audit").secure(true).cookie(session).param("source","WAREHOUSE"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get(management+"/management-audit").secure(true).cookie(session).param("source","PERSONNEL"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(locations).secure(true).cookie(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(locations).secure(true).cookie(session).param("size","101"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get(item).secure(true).cookie(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("HTTP depot"));
        mvc.perform(write(put(item),session,fresh).content("{\"name\":\"Renamed\",\"katoCode\":\""+kato+"\",\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(1));
        mvc.perform(write(post(item+"/deactivate"),session,fresh).content("{\"expectedVersion\":0}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_LOCATION_VERSION"));
        mvc.perform(write(post(item+"/deactivate"),session,fresh).content("{\"expectedVersion\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
        mvc.perform(write(post(item+"/reactivate"),session,fresh).content("{\"expectedVersion\":2}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(write(post(item+"/deactivate"),session,fresh).content("{\"expectedVersion\":3}"))
            .andExpect(status().isOk());
        mvc.perform(write(post(item+"/close"),session,fresh).content("{\"expectedVersion\":4}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
        mvc.perform(write(post(item+"/reactivate"),session,fresh).content("{\"expectedVersion\":5}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LOCATION_CLOSED"));
        // All location types use the same native admission and independent lifecycle.
        var locationMapper=new tools.jackson.databind.ObjectMapper();
        for(String type:java.util.List.of("BRANCH","POINT_OF_SALE","WAREHOUSE")){
            String name="HTTP final "+type;
            String response=mvc.perform(write(post(locations),session,fresh)
                    .content("{\"type\":\""+type+"\",\"name\":\""+name+"\",\"katoCode\":\""+kato+"\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.type").value(type))
                .andExpect(jsonPath("$.rowVersion").value(0))
                .andReturn().getResponse().getContentAsString();
            String extraId=locationMapper.readTree(response).get("id").asText();
            String extra=locations+"/"+extraId;
            mvc.perform(get(locations).secure(true).cookie(session)
                    .param("type",type).param("status","ACTIVE").param("name","HTTP final"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(extraId));
            mvc.perform(get("/api/v1/tenants/"+foreignTenant+"/organization/locations/"+extraId)
                    .secure(true).cookie(session)).andExpect(status().isForbidden());
            mvc.perform(write(post(extra+"/deactivate"),session,fresh).content("{\"expectedVersion\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
            mvc.perform(write(post(extra+"/close"),session,fresh).content("{\"expectedVersion\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.rowVersion").value(2));
        }
        mvc.perform(get(locations).secure(true).cookie(session).param("type","WAREHOUSE").param("status","CLOSED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(write(delete(rolePath+"/permissions/ORGANIZATION_LOCATION_WRITE"),session,fresh))
            .andExpect(status().isNoContent());
        mvc.perform(write(post(locations),session,fresh)
            .content("{\"type\":\"WAREHOUSE\",\"name\":\"Denied\",\"katoCode\":\""+kato+"\"}"))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.org_location WHERE workspace_id=?",Integer.class,tenant)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.audit_event WHERE tenant_id=? AND entity_id=? AND action_code LIKE 'ORG_LOCATION_%'",
                Integer.class,tenant,UUID.fromString(id))).isEqualTo(6);

        String currency=prefix+"/organization/currency-policy";
        mvc.perform(write(post(currency+"/initialize"),session,fresh)).andExpect(status().isOk())
            .andExpect(jsonPath("$.publicPriceCurrency").value("KZT"));
        mvc.perform(get(currency).secure(true).cookie(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.rowVersion").value(0));
        mvc.perform(get(currency+"/allowed").secure(true).cookie(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(4));
        mvc.perform(write(put(currency+"/allowed/USD/PURCHASE"),session,fresh).content("{\"enabled\":true,\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(1));
        mvc.perform(write(put(currency+"/pricing-anchors/USD"),session,fresh).content("{\"enabled\":true,\"expectedVersion\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(2));
        mvc.perform(write(put(currency+"/allowed/USD/PURCHASE"),session,fresh).content("{\"enabled\":false,\"expectedVersion\":1}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TENANT_CURRENCY_STALE_VERSION"));
        mvc.perform(write(put(currency+"/allowed/KZT/PUBLIC_PRICE"),session,fresh).content("{\"enabled\":false,\"expectedVersion\":2}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TENANT_CURRENCY_MANDATORY_KZT"));
        mvc.perform(write(put(currency+"/allowed/USD/PURCHASE"),session,fresh).content("{\"enabled\":false}"))
            .andExpect(status().isBadRequest());
        mvc.perform(write(put(currency+"/allowed/USD/PURCHASE"),session,fresh).content("{\"enabled\":false,\"expectedVersion\":2}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(3));
        // Read the complete persisted policy and all allowlist rows, not only count/version.
        var policySql=jdbc.queryForList("""
            SELECT tenant_id,accounting_currency,market_country,public_price_currency,status,row_version
            FROM public.tenant_currency_policy WHERE tenant_id=?
            """,tenant);
        var allowedSql=jdbc.queryForList("""
            SELECT trim(currency_code) AS currency,purpose,state FROM public.tenant_allowed_currency
            WHERE tenant_id=? ORDER BY purpose,currency_code
            """,tenant);
        var policyEvents=jdbc.queryForList("SELECT * FROM public.tenant_currency_policy_event WHERE tenant_id=? ORDER BY revision_no",tenant);
        var currencyMapper=new tools.jackson.databind.ObjectMapper();
        var policyRead=currencyMapper.readTree(mvc.perform(get(currency).secure(true).cookie(session))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(policySql).hasSize(1);
        var policyRow=policySql.getFirst();
        assertThat(policyRead.path("tenantId").asText()).isEqualTo(tenant.toString());
        assertThat(policyRead.path("accountingCurrency").asText()).isEqualTo(policyRow.get("accounting_currency").toString().trim());
        assertThat(policyRead.path("marketCountry").asText()).isEqualTo(policyRow.get("market_country").toString().trim());
        assertThat(policyRead.path("publicPriceCurrency").asText()).isEqualTo(policyRow.get("public_price_currency").toString().trim());
        assertThat(policyRead.path("status").asText()).isEqualTo(policyRow.get("status").toString());
        assertThat(policyRead.path("rowVersion").asLong()).isEqualTo(((Number)policyRow.get("row_version")).longValue());
        var allowedRead=currencyMapper.readTree(mvc.perform(get(currency+"/allowed").secure(true).cookie(session))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(allowedRead.size()).isEqualTo(allowedSql.size());
        for(int i=0;i<allowedSql.size();i++){
            for(String field:java.util.List.of("currency","purpose","state"))
                assertThat(allowedRead.get(i).path(field).asText()).isEqualTo(allowedSql.get(i).get(field).toString());
        }
        String foreign="/api/v1/tenants/"+UUID.randomUUID()+"/organization";
        for(String suffix:java.util.List.of("","/allowed")){
            mvc.perform(get(currency+suffix).secure(true)).andExpect(status().isUnauthorized());
            mvc.perform(get(foreign+"/currency-policy"+suffix).secure(true).cookie(session)).andExpect(status().isForbidden());
        }
        assertThat(jdbc.queryForList("""
            SELECT tenant_id,accounting_currency,market_country,public_price_currency,status,row_version
            FROM public.tenant_currency_policy WHERE tenant_id=?
            """,tenant)).isEqualTo(policySql);
        assertThat(jdbc.queryForList("""
            SELECT trim(currency_code) AS currency,purpose,state FROM public.tenant_allowed_currency
            WHERE tenant_id=? ORDER BY purpose,currency_code
            """,tenant)).isEqualTo(allowedSql);
        assertThat(jdbc.queryForList("SELECT * FROM public.tenant_currency_policy_event WHERE tenant_id=? ORDER BY revision_no",tenant))
            .isEqualTo(policyEvents);
        mvc.perform(get(foreign+"/locations/"+id).secure(true).cookie(session)).andExpect(status().isForbidden());
        mvc.perform(put(currency+"/allowed/USD/PURCHASE").secure(true).cookie(session).header("Origin",ORIGIN)
            .contentType("application/json").content("{\"enabled\":true,\"expectedVersion\":3}"))
            .andExpect(status().isForbidden());
        mvc.perform(write(post("/api/v1/iam/auth/logout"),session,fresh)).andExpect(status().isNoContent());
        mvc.perform(get(currency).secure(true).cookie(session)).andExpect(status().isUnauthorized());
    }
    // Test-only committed state fixtures: exercise the actual Native admission
    // without pretending to execute the IAM lifecycle. Restore only this fresh
    // test buyer so the existing successful journey can proceed.
    private void assertBuyerPickupStateFences(UUID tenant,UUID order,UUID buyerId,Cookie buyer,Cookie csrf,
                                              String proofPath,String changePath,long version) throws Exception {
        assertThat(jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=? AND status='ACTIVE'",buyerId)).isEqualTo(1);
        try{
            assertBuyerPickupDenied(tenant,order,buyer,csrf,proofPath,changePath,version,"suspended fixture");
        }finally{
            assertThat(jdbc.update("UPDATE public.iam_user_account SET status='ACTIVE' WHERE id=? AND status='SUSPENDED'",buyerId)).isEqualTo(1);
        }
        UUID identity=jdbc.queryForObject("""
            SELECT id FROM public.iam_email_identity
            WHERE current_owner_id=? AND lifecycle_state='CURRENT' AND verified_at IS NOT NULL
            """,UUID.class,buyerId);
        assertThat(jdbc.update("""
            UPDATE public.iam_email_identity
            SET lifecycle_state='HISTORICAL',current_owner_id=NULL,active_lookup_hmac=NULL
            WHERE id=? AND current_owner_id=? AND lifecycle_state='CURRENT'
            """,identity,buyerId)).isEqualTo(1);
        try{
            assertBuyerPickupDenied(tenant,order,buyer,csrf,proofPath,changePath,version,"no current verified identity fixture");
        }finally{
            assertThat(jdbc.update("""
                UPDATE public.iam_email_identity
                SET lifecycle_state='CURRENT',current_owner_id=user_id,active_lookup_hmac=lookup_hmac
                WHERE id=? AND user_id=? AND lifecycle_state='HISTORICAL' AND verified_at IS NOT NULL
                """,identity,buyerId)).isEqualTo(1);
        }
    }

    private void assertBuyerPickupDenied(UUID tenant,UUID order,Cookie buyer,Cookie csrf,
                                         String proofPath,String changePath,long version,String phase) throws Exception {
        var before=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        // The shared commerce snapshot does not include preparation exceptions;
        // explicitly protect that owner table as well.
        var exceptions=jdbc.queryForList("""
            SELECT *
            FROM crm.sales_preparation_exception WHERE tenant_id=? ORDER BY id
            """,tenant);
        for(String requestKey:java.util.List.of("qr_http_proof_001","hq_lifecycle_new_proof")){
            mvc.perform(write(post(proofPath),buyer,csrf)
                .content("{\"requestKey\":\""+requestKey+"\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_SESSION"))
                .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.rawProof").doesNotExist());
        }
        long currentVersion=jdbc.queryForObject("SELECT row_version FROM crm.sales_order WHERE tenant_id=? AND id=?",Long.class,tenant,order);
        for(String requestKey:java.util.List.of("qr_http_buyer_change","hq_lifecycle_new_change")){
            long submittedVersion=requestKey.equals("qr_http_buyer_change")?version:currentVersion;
            mvc.perform(write(post(changePath),buyer,csrf)
                .content("{\"expectedVersion\":"+submittedVersion+",\"requestKey\":\""+requestKey+"\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_SESSION"))
                .andExpect(header().string("Cache-Control","no-store"));
        }
        NativeBusinessInvariantEvidence.unchanged(jdbc,before,phase);
        assertThat(jdbc.queryForList("""
            SELECT *
            FROM crm.sales_preparation_exception WHERE tenant_id=? ORDER BY id
            """,tenant)).as(phase+" / preparation exceptions").isEqualTo(exceptions);
    }

    // Actual IAM lifecycle on a terminal order. Old sessions must be rejected;
    // replacement/restored sessions must retain ownership of the same order.
    private void assertBuyerPickupTerminalLifecycle(UUID tenant,UUID order,UUID buyerId,UUID adminId,
            Cookie admin,Cookie buyer,Cookie csrf,String ref,long version) throws Exception {
        String buyerRoot="/api/v1/buyer/orders/by-qr/"+ref;
        String proofPath=buyerRoot+"/pickup-proof",changePath=buyerRoot+"/request-change";
        var beforeLifecycle=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        String source="198.51.100.83",newEmail=unusedLifecycleMailbox(-1);
        mvc.perform(write(post("/api/v1/iam/me/email-change-requests"),buyer,csrf)
            .with(r->{r.setRemoteAddr(source);return r;})
            .content("{\"email\":\""+newEmail+"\"}")).andExpect(status().isOk());
        Proof change=queuedProof(newEmail,"CHANGE_EMAIL");
        mvc.perform(write(post("/api/v1/iam/me/email-change-confirmations"),buyer,csrf)
            .with(r->{r.setRemoteAddr(source);return r;})
            .content("{\"challengeId\":\""+change.id()+"\",\"proof\":\""+change.token()+"\"}"))
            .andExpect(status().isNoContent());
        assertBuyerPickupDenied(tenant,order,buyer,csrf,proofPath,changePath,version,"old session after real email replacement");
        Cookie replacement=loginForLifecycle(newEmail,"long http password 123",source);
        assertThat(nativeSessions.withActor(replacement.getValue(),VerifiedActor::userId)).isEqualTo(buyerId);
        mvc.perform(get(buyerRoot).secure(true).cookie(replacement)).andExpect(status().isOk())
            .andExpect(jsonPath("$.orderId").value(order.toString())).andExpect(jsonPath("$.status").value("CANCELLED"));

        // Explicit test-only platform administrator grant; actual owner
        // lifecycle services perform suspension, restoration and deletion.
        assertThat(jdbc.update("""
            INSERT INTO public.iam_global_role_assignment(id,user_id,role,granted_at)
            VALUES (?,?,'PLATFORM_ADMIN',?)
            """,UUID.randomUUID(),adminId,java.sql.Timestamp.from(java.time.Instant.now()))).isEqualTo(1);
        try{
            var statusService=context.getBean(GlobalAccountStatusService.class);
            nativeSessions.withActorAndAccounts(admin.getValue(),java.util.Set.of(buyerId),actor->{
                statusService.suspendAccount(actor,buyerId);return null;
            });
            assertThat(jdbc.queryForObject("SELECT status FROM public.iam_user_account WHERE id=?",String.class,buyerId)).isEqualTo("SUSPENDED");
            assertBuyerPickupDenied(tenant,order,replacement,csrf,proofPath,changePath,version,"real global suspension");
            nativeSessions.withActorAndAccounts(admin.getValue(),java.util.Set.of(buyerId),actor->{
                statusService.restoreAccount(actor,buyerId);return null;
            });
            assertBuyerPickupDenied(tenant,order,replacement,csrf,proofPath,changePath,version,"revoked session after real restoration");
            Cookie restored=loginForLifecycle(newEmail,"long http password 123",source);
            assertThat(nativeSessions.withActor(restored.getValue(),VerifiedActor::userId)).isEqualTo(buyerId);
            mvc.perform(get(buyerRoot).secure(true).cookie(restored)).andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(order.toString())).andExpect(jsonPath("$.status").value("CANCELLED"));
            nativeSessions.withActorAndAccounts(admin.getValue(),java.util.Set.of(buyerId),actor->{
                context.getBean(GlobalAccountDeletionService.class).deleteAccount(actor,buyerId,"hq_buyer_delete_"+UUID.randomUUID());return null;
            });
            assertThat(jdbc.queryForObject("SELECT status FROM public.iam_user_account WHERE id=?",String.class,buyerId)).isEqualTo("DELETED");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_identity WHERE current_owner_id=?",Integer.class,buyerId)).isZero();
            assertBuyerPickupDenied(tenant,order,restored,csrf,proofPath,changePath,version,"real global deletion");
            assertThat(jdbc.queryForObject("SELECT buyer_user_id FROM crm.sales_order WHERE tenant_id=? AND id=?",UUID.class,tenant,order)).isEqualTo(buyerId);
        }finally{
            jdbc.update("DELETE FROM public.iam_global_role_assignment WHERE user_id=? AND role='PLATFORM_ADMIN'",adminId);
        }
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeLifecycle,"actual buyer lifecycle retains terminal commerce state");
    }

    private Cookie registeredSession() throws Exception {
        return registeredSession("127.0.0.1");
    }

    private Cookie registeredSession(String source) throws Exception {
        // Positive fixtures must not randomly collide with an exhausted subject bucket.
        String email=unusedLifecycleMailbox(-1),password="long http password 123";
        emails.registerNativeEmail(email);
        var proof=jdbc.query("""
            SELECT c.id,c.token_envelope FROM public.iam_email_verification_challenge c
            JOIN public.iam_email_identity e ON e.id=c.email_identity_id
            WHERE e.active_lookup_hmac=? AND c.purpose='NATIVE_REGISTRATION'
            """,rs->{if(!rs.next())throw new AssertionError("missing proof");
            return new Proof(rs.getObject(1,UUID.class),crypto.decrypt(rs.getBytes(2)));},crypto.lookup(email));
        emails.confirmNativeRegistration(proof.id(),proof.token(),password);
        var csrf=csrfCookie();
        var response=mvc.perform(post("/api/v1/iam/auth/login").secure(true).header("Origin",ORIGIN)
            .with(r->{r.setRemoteAddr(source);return r;})
            .cookie(csrf).header("X-RM-CSRF",csrf.getValue()).contentType("application/json")
            .content("{\"email\":\""+email+"\",\"password\":\""+password+"\"}"))
            .andExpect(status().isNoContent()).andReturn().getResponse();
        String header=response.getHeaders("Set-Cookie").stream().filter(v->v.startsWith(NativeSessionCookie.NAME+"="))
            .findFirst().orElseThrow();
        return new Cookie(NativeSessionCookie.NAME,header.substring(header.indexOf('=')+1,header.indexOf(';')));
    }

    @Test void recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions() throws Exception {
        Cookie owner=registeredSession(),employee=registeredSession(),outsider=registeredSession();
        Cookie ownerCsrf=csrfCookie(),employeeCsrf=csrfCookie(),outsiderCsrf=csrfCookie();
        UUID tenant=UUID.randomUUID();
        var mapper=new tools.jackson.databind.ObjectMapper();
        String tenantJson=mvc.perform(write(post("/api/v1/iam/me/tenants"),owner,ownerCsrf)
            .content("{\"tenantId\":\""+tenant+"\",\"legalName\":\"FC Ownership LLP\",\"displayName\":\"FC Ownership\",\"countryCode\":\"KZ\",\"additional\":false}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String ownerId=mapper.readTree(tenantJson).get("ownerUserId").asText();
        String root="/api/v1/tenants/"+tenant+"/iam";
        String code=mapper.readTree(mvc.perform(write(post("/api/v1/iam/me/invitation-code"),employee,employeeCsrf)
            .content("{\"tenantId\":\""+tenant+"\"}")).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString()).get("token").asText();
        String redeem="{\"token\":\""+code+"\"}";
        mvc.perform(write(post(root+"/invitations/redeem-code"),outsider,outsiderCsrf).content(redeem))
            .andExpect(status().isForbidden());
        String employeeId=mapper.readTree(mvc.perform(write(post(root+"/invitations/redeem-code"),owner,ownerCsrf)
            .content(redeem)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INVITED"))
            .andReturn().getResponse().getContentAsString()).get("userId").asText();
        mvc.perform(write(post(root+"/invitations/redeem-code"),owner,ownerCsrf).content(redeem)).andExpect(status().isForbidden());
        mvc.perform(get(root+"/members/"+employeeId+"/effective-access").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.eligible").value(false));
        mvc.perform(write(post(root+"/invitations/accept"),employee,employeeCsrf)).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ACTIVE"));
        var inviteBefore=jdbc.queryForList("SELECT invitation_id,status,row_version,decided_at FROM public.iam_member_invitation WHERE tenant_id=? AND user_id=?",
            tenant,UUID.fromString(employeeId));
        for(String endpoint:java.util.List.of("/invitations","/invitations/versioned")){
            mvc.perform(write(post(root+endpoint),owner,ownerCsrf)
                .content("{\"userId\":\""+employeeId+"\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.code").value("IAM_INVITATION_STATUS"));
        }
        assertThat(jdbc.queryForList("SELECT invitation_id,status,row_version,decided_at FROM public.iam_member_invitation WHERE tenant_id=? AND user_id=?",
            tenant,UUID.fromString(employeeId))).isEqualTo(inviteBefore);
        mvc.perform(get(root+"/management-audit").secure(true).cookie(employee)).andExpect(status().isForbidden());
        String roleId=mapper.readTree(mvc.perform(write(post(root+"/roles"),owner,ownerCsrf)
            .content("{\"code\":\"FC_READER\",\"displayName\":\"FC reader\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(write(put(root+"/roles/"+roleId+"/permissions/CRM_READ"),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(write(put(root+"/roles/"+roleId+"/members/"+employeeId),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(get(root+"/members/"+employeeId+"/effective-access").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.eligible").value(true))
            .andExpect(jsonPath("$.effective.permissions[0]").value("CRM_READ"));
        mvc.perform(get(root+"/roles/page").secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(root+"/roles/assignments/page").secure(true).cookie(owner).param("userId",employeeId))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(write(delete(root+"/roles/"+roleId+"/permissions/CRM_READ"),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(get(root+"/members/"+employeeId+"/effective-access").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.effective.permissions.length()").value(0));
        UUID foreignTenant=UUID.randomUUID();
        String foreignOwner=mapper.readTree(mvc.perform(write(post("/api/v1/iam/me/tenants"),outsider,outsiderCsrf)
            .content("""
                {"tenantId":"%s","legalName":"Foreign LLP","displayName":"Foreign","countryCode":"KZ","additional":false}
                """.formatted(foreignTenant))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
            .get("ownerUserId").asText();
        var memberReads=java.util.List.of("", "/effective-access", "/offboarding");
        for(String suffix:memberReads){
            String path=root+"/members/"+employeeId+suffix;
            mvc.perform(get(path).secure(true).cookie(owner)).andExpect(status().isOk());
            mvc.perform(get(path).secure(true).cookie(employee)).andExpect(status().isForbidden());
            mvc.perform(get(path).secure(true).cookie(outsider)).andExpect(status().isForbidden());
            var foreignObject=mvc.perform(get(root+"/members/"+foreignOwner+suffix).secure(true).cookie(owner));
            if(suffix.equals("/offboarding")){
                foreignObject.andExpect(status().isForbidden());
            }else{
                foreignObject.andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("IAM_MEMBER_NOT_FOUND"));
            }
        }
        String transfer=mapper.readTree(mvc.perform(write(post(root+"/ownership-transfers"),owner,ownerCsrf)
            .content("{\"successorUserId\":\""+employeeId+"\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(get(root+"/ownership-transfers/"+transfer).secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PENDING"));
        mvc.perform(get(root+"/ownership-transfers/"+transfer).secure(true).cookie(outsider)).andExpect(status().isForbidden());
        mvc.perform(write(post(root+"/ownership-transfers/"+transfer+"/accept"),outsider,outsiderCsrf)).andExpect(status().isForbidden());
        mvc.perform(write(post(root+"/ownership-transfers/"+transfer+"/accept"),employee,employeeCsrf))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ACCEPTED"));
        for(String suffix:memberReads){
            String path=root+"/members/"+employeeId+suffix;
            mvc.perform(get(path).secure(true).cookie(owner)).andExpect(status().isForbidden());
            mvc.perform(get(path).secure(true).cookie(employee)).andExpect(status().isOk());
        }
        mvc.perform(get(root+"/management-audit").secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(get(root+"/management-audit").secure(true).cookie(employee).param("source","RBAC").param("actionCode","OWNER_TRANSFER_ACCEPTED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(root+"/members/"+ownerId).secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.member.membershipRole").value("MEMBER"));
    }

    @Test void xdTaskOffboardIndependentCommitOrdersPg() throws Exception {
        w3Postgres17();
        xdIndependentOffboardRace(false,false,0);
        xdIndependentOffboardRace(false,true,1);
    }

    @Test void xdCrmOffboardIndependentCommitOrdersAndKmsContinuityPg() throws Exception {
        w3Postgres17();
        xdIndependentOffboardRace(true,false,2);
        xdIndependentOffboardRace(true,true,3);
    }

    private void xdIndependentOffboardRace(boolean crm,boolean offboardFirst,int fixture) throws Exception {
        Cookie owner=registeredSession("198.51.100."+(40+fixture*2)),employee=registeredSession("198.51.100."+(41+fixture*2));
        Cookie ownerCsrf=csrfCookie(),employeeCsrf=csrfCookie();
        var mapper=new tools.jackson.databind.ObjectMapper();
        UUID tenant=UUID.randomUUID();
        String tenantJson=mvc.perform(write(post("/api/v1/iam/me/tenants"),owner,ownerCsrf)
            .content("{\"tenantId\":\""+tenant+"\",\"legalName\":\"FC Recovery LLP\",\"displayName\":\"FC Recovery\",\"countryCode\":\"KZ\",\"additional\":false}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID ownerId=UUID.fromString(mapper.readTree(tenantJson).get("ownerUserId").asText());
        String root="/api/v1/tenants/"+tenant+"/iam",queue=root+"/responsibility/tasks";
        String code=mapper.readTree(mvc.perform(write(post("/api/v1/iam/me/invitation-code"),employee,employeeCsrf)
            .content("{\"tenantId\":\""+tenant+"\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("token").asText();
        UUID employeeId=UUID.fromString(mapper.readTree(mvc.perform(write(post(root+"/invitations/redeem-code"),owner,ownerCsrf)
            .content("{\"token\":\""+code+"\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("userId").asText());
        mvc.perform(write(post(root+"/invitations/accept"),employee,employeeCsrf)).andExpect(status().isOk());
        mvc.perform(get(queue).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(queue).secure(true).cookie(owner)).andExpect(status().isForbidden());
        String managerRole=mapper.readTree(mvc.perform(write(post(root+"/roles"),owner,ownerCsrf)
            .content("{\"code\":\"RECOVERY_MANAGER\",\"displayName\":\"Recovery manager\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String staffRole=mapper.readTree(mvc.perform(write(post(root+"/roles"),owner,ownerCsrf)
            .content("{\"code\":\"RECOVERY_STAFF\",\"displayName\":\"Recovery staff\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        for(String permission:java.util.List.of("TASK_MANAGE","TASK_READ","TASK_EXECUTE","CRM_READ","CRM_WRITE","CRM_PII_READ"))
            mvc.perform(write(put(root+"/roles/"+managerRole+"/permissions/"+permission),owner,ownerCsrf)).andExpect(status().isNoContent());
        for(String permission:java.util.List.of("TASK_READ","TASK_EXECUTE","CRM_READ","CRM_WRITE","CRM_PII_READ"))
            mvc.perform(write(put(root+"/roles/"+staffRole+"/permissions/"+permission),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(write(put(root+"/roles/"+managerRole+"/own-working-role"),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(write(put(root+"/roles/"+staffRole+"/members/"+employeeId),owner,ownerCsrf)).andExpect(status().isNoContent());
        String line="/api/v1/tenants/"+tenant+"/employees/"+employeeId+"/manager";
        String assignment="{\"managerUserId\":\""+ownerId+"\",\"expectedVersion\":0}";
        mvc.perform(write(put(line),employee,employeeCsrf).content(assignment)).andExpect(status().isForbidden());
        mvc.perform(write(put(line),owner,ownerCsrf).content(assignment)).andExpect(status().isOk())
            .andExpect(jsonPath("$.rowVersion").value(1));
        mvc.perform(write(put(line),owner,ownerCsrf).content(assignment)).andExpect(status().isConflict());
        mvc.perform(get(line).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.managerId").value(ownerId.toString()));

        String prefix="/api/v1/tenants/"+tenant;
        String due=java.time.Instant.now().plusSeconds(7200).toString();
        String commandPath,body,table,eventTable,eventForeignKey,eventAction,committedState;
        UUID object;
        String contactPath=null;
        java.util.List<String> keyBefore=java.util.List.of(),secretBefore=java.util.List.of();
        UUID contact=null;
        if(crm){
            String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
            String customer=mapper.readTree(mvc.perform(write(post(prefix+"/crm/customers/companies"),owner,ownerCsrf)
                .content(mapper.writeValueAsString(java.util.Map.of("name","XD isolated company","katoCode",kato))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
            object=UUID.fromString(mapper.readTree(mvc.perform(write(post(prefix+"/crm/interactions"),owner,ownerCsrf)
                .content(mapper.writeValueAsString(java.util.Map.of("customerId",customer,"kind","CALL",
                    "responsibleUserId",employeeId,"occurredAt",java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS).toString(),
                    "nextActionAt",due,"requestKey","xd_isolated_crm"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText());
            commandPath=prefix+"/crm/interactions/"+object+"/complete";
            body="{\"expectedVersion\":0}";
            table="crm.customer_interaction";eventTable="crm.customer_interaction_event";
            eventForeignKey="interaction_id";eventAction="COMPLETED";committedState="COMPLETED";
            // Owner-provisioned KMS and actual persisted encrypted CRM contact.
            contact=UUID.fromString(mapper.readTree(mvc.perform(write(post(prefix+"/crm/contacts"),owner,ownerCsrf)
                .content(mapper.writeValueAsString(java.util.Map.of("customerId",customer,"name","XD continuity",
                    "email","continuity@example.test"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());
            contactPath=prefix+"/crm/contacts/"+contact;
            mvc.perform(get(contactPath).secure(true).cookie(employee)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("continuity@example.test"));
            keyBefore=jdbc.queryForList("SELECT md5(to_jsonb(k)::text) FROM security.kms_tenant_key k WHERE tenant_id=?",String.class,tenant);
            secretBefore=jdbc.queryForList("SELECT md5(to_jsonb(s)::text) FROM crm_pii.contact_secret s WHERE tenant_id=? AND contact_id=?",String.class,tenant,contact);
            assertThat(keyBefore).hasSize(1);assertThat(secretBefore).hasSize(1);
        }else{
            object=UUID.fromString(mapper.readTree(mvc.perform(write(post(prefix+"/tasks"),owner,ownerCsrf)
                .content(mapper.writeValueAsString(java.util.Map.of("title","General operations","assigneeUserId",employeeId,
                    "dueAt",due,"requestKey","xd_isolated_task"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText());
            commandPath=prefix+"/tasks/"+object+"/start";
            body="{\"expectedVersion\":0,\"requestKey\":\"xd_isolated_start\"}";
            table="crm.task_item";eventTable="crm.task_event";
            eventForeignKey="task_id";eventAction="STARTED";committedState="IN_PROGRESS";
        }
        long membershipVersion=jdbc.queryForObject("""
            SELECT m.row_version FROM public.iam_org_membership m JOIN public.iam_workspace w
                ON w.organization_id=m.organization_id WHERE w.id=? AND m.user_id=? AND m.status='ACTIVE'
            """,Long.class,tenant,employeeId);
        String member=root+"/members/"+employeeId,offboard="{\"expectedVersion\":"+membershipVersion+"}";
        java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> command=()->mvc.perform(
            write(post(commandPath),employee,employeeCsrf).content(body)).andReturn();
        java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> separate=()->mvc.perform(
            write(post(member+"/offboard"),owner,ownerCsrf).content(offboard)).andReturn();
        var before=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        var waiter=offboardFirst?orderedNativeHttpRace(separate,command,false):orderedNativeHttpRace(command,separate,false);
        assertThat(waiter.getResponse().getStatus()).isEqualTo(offboardFirst?403:200);
        assertThat(jdbc.queryForObject("SELECT status FROM "+table+" WHERE tenant_id=? AND id=?",String.class,tenant,object))
            .isEqualTo(offboardFirst?"OPEN":committedState);
        assertThat(jdbc.queryForObject("SELECT row_version FROM "+table+" WHERE tenant_id=? AND id=?",Long.class,tenant,object))
            .isEqualTo(offboardFirst?0L:1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM "+eventTable+" WHERE tenant_id=? AND "+eventForeignKey+"=? AND action_code=?",
            Integer.class,tenant,object,eventAction)).isEqualTo(offboardFirst?0:1);
        assertThat(jdbc.queryForObject("""
            SELECT m.row_version FROM public.iam_org_membership m JOIN public.iam_workspace w
                ON w.organization_id=m.organization_id WHERE w.id=? AND m.user_id=? AND m.status='LEFT'
            """,Long.class,tenant,employeeId)).isEqualTo(membershipVersion+1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",
            Integer.class,tenant,employeeId)).isZero();
        var after=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        if(offboardFirst)before.fingerprints().forEach((name,rows)->{
            if(name.startsWith("crm."))assertThat(after.fingerprints().get(name)).as(name).containsExactlyElementsOf(rows);
        });
        assertThat(command.call().getResponse().getStatus()).isEqualTo(403);
        NativeBusinessInvariantEvidence.unchanged(jdbc,after,"independent race stale request");
        if(crm){
            mvc.perform(get(contactPath).secure(true).cookie(employee)).andExpect(status().isForbidden());
            mvc.perform(get(contactPath).secure(true).cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("continuity@example.test"));
            if(!offboardFirst){
                String rehireBody=mapper.writeValueAsString(java.util.Map.of("expectedVersion",membershipVersion+1,"requestId",UUID.randomUUID()));
                var invitation=mapper.readTree(mvc.perform(write(post(member+"/rehire"),owner,ownerCsrf).content(rehireBody))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
                mvc.perform(write(post(root+"/invitations/"+invitation.get("invitationId").asText()+"/accept"),employee,employeeCsrf)
                    .content(mapper.writeValueAsString(java.util.Map.of("generation",invitation.get("generation").asLong(),"expectedVersion",0))))
                    .andExpect(status().isOk());
                mvc.perform(get(contactPath).secure(true).cookie(employee)).andExpect(status().isForbidden());
                mvc.perform(get(contactPath).secure(true).cookie(owner)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value("continuity@example.test"));
            }
            assertThat(jdbc.queryForList("SELECT md5(to_jsonb(k)::text) FROM security.kms_tenant_key k WHERE tenant_id=?",String.class,tenant))
                .containsExactlyElementsOf(keyBefore);
            assertThat(jdbc.queryForList("SELECT md5(to_jsonb(s)::text) FROM crm_pii.contact_secret s WHERE tenant_id=? AND contact_id=?",String.class,tenant,contact))
                .containsExactlyElementsOf(secretBefore);
        }
    }

    @Test void suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions() throws Exception {
        Cookie owner=registeredSession(),employee=registeredSession();
        Cookie ownerCsrf=csrfCookie(),employeeCsrf=csrfCookie();
        var mapper=new tools.jackson.databind.ObjectMapper();
        UUID tenant=UUID.randomUUID();
        String tenantJson=mvc.perform(write(post("/api/v1/iam/me/tenants"),owner,ownerCsrf)
            .content("{\"tenantId\":\""+tenant+"\",\"legalName\":\"FC Recovery LLP\",\"displayName\":\"FC Recovery\",\"countryCode\":\"KZ\",\"additional\":false}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID ownerId=UUID.fromString(mapper.readTree(tenantJson).get("ownerUserId").asText());
        String root="/api/v1/tenants/"+tenant+"/iam",queue=root+"/responsibility/tasks";
        String code=mapper.readTree(mvc.perform(write(post("/api/v1/iam/me/invitation-code"),employee,employeeCsrf)
            .content("{\"tenantId\":\""+tenant+"\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("token").asText();
        UUID employeeId=UUID.fromString(mapper.readTree(mvc.perform(write(post(root+"/invitations/redeem-code"),owner,ownerCsrf)
            .content("{\"token\":\""+code+"\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("userId").asText());
        mvc.perform(write(post(root+"/invitations/accept"),employee,employeeCsrf)).andExpect(status().isOk());
        mvc.perform(get(queue).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(queue).secure(true).cookie(owner)).andExpect(status().isForbidden());
        String managerRole=mapper.readTree(mvc.perform(write(post(root+"/roles"),owner,ownerCsrf)
            .content("{\"code\":\"RECOVERY_MANAGER\",\"displayName\":\"Recovery manager\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String staffRole=mapper.readTree(mvc.perform(write(post(root+"/roles"),owner,ownerCsrf)
            .content("{\"code\":\"RECOVERY_STAFF\",\"displayName\":\"Recovery staff\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        for(String permission:java.util.List.of("TASK_MANAGE","TASK_READ","TASK_EXECUTE","CRM_READ","CRM_WRITE"))
            mvc.perform(write(put(root+"/roles/"+managerRole+"/permissions/"+permission),owner,ownerCsrf)).andExpect(status().isNoContent());
        for(String permission:java.util.List.of("TASK_READ","TASK_EXECUTE","CRM_READ","CRM_WRITE"))
            mvc.perform(write(put(root+"/roles/"+staffRole+"/permissions/"+permission),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(write(put(root+"/roles/"+managerRole+"/own-working-role"),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(write(put(root+"/roles/"+staffRole+"/members/"+employeeId),owner,ownerCsrf)).andExpect(status().isNoContent());
        String line="/api/v1/tenants/"+tenant+"/employees/"+employeeId+"/manager";
        String assignment="{\"managerUserId\":\""+ownerId+"\",\"expectedVersion\":0}";
        mvc.perform(write(put(line),employee,employeeCsrf).content(assignment)).andExpect(status().isForbidden());
        mvc.perform(write(put(line),owner,ownerCsrf).content(assignment)).andExpect(status().isOk())
            .andExpect(jsonPath("$.rowVersion").value(1));
        mvc.perform(write(put(line),owner,ownerCsrf).content(assignment)).andExpect(status().isConflict());
        mvc.perform(get(line).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.managerId").value(ownerId.toString()));
        // The same task is now created through Native HTTP, rather than bypassing the adapter.
        String taskPath="/api/v1/tenants/"+tenant+"/tasks";
        var pastDue=java.time.Instant.now().minusSeconds(120).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        String firstTaskBody=mapper.writeValueAsString(java.util.Map.of("title","General operations",
            "assigneeUserId",employeeId.toString(),"dueAt",pastDue.toString(),
            "requestKey","create_"+UUID.randomUUID()));
        var taskJson=mapper.readTree(mvc.perform(write(post(taskPath),owner,ownerCsrf).content(firstTaskBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0))
            .andReturn().getResponse().getContentAsString());
        UUID firstTaskId=UUID.fromString(taskJson.get("id").asText());
        mvc.perform(write(post(taskPath),owner,ownerCsrf).content(firstTaskBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(firstTaskId.toString()));
        // FAS Tasks FINAL.2A: actual personal routes, filters and immutable creation history.
        var taskReadsBefore=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        for(Cookie viewer:java.util.List.of(owner,employee)){
            mvc.perform(get(taskPath).secure(true).cookie(viewer).param("state","OPEN").param("limit","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(firstTaskId.toString()));
            var taskResponse=mvc.perform(get(taskPath+"/"+firstTaskId).secure(true).cookie(viewer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(firstTaskId.toString()))
                .andExpect(jsonPath("$.version").value(0)).andReturn().getResponse();
            var personalUri=requiredCanonicalLink(taskResponse,"self",taskPath+"/"+firstTaskId);
            mvc.perform(get(personalUri).secure(true).cookie(viewer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(firstTaskId.toString()));
            mvc.perform(get(personalUri).secure(true)).andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Link"));
            mvc.perform(get(taskPath+"/"+firstTaskId+"/history").secure(true).cookie(viewer).param("limit","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].action").value("CREATED"))
                .andExpect(jsonPath("$[0].newVersion").value(0));
            mvc.perform(get(taskPath).secure(true).cookie(viewer).param("state","COMPLETED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        }
        mvc.perform(get(taskPath).secure(true).cookie(employee).param("limit","0")).andExpect(status().isBadRequest());
        mvc.perform(get(taskPath+"/"+firstTaskId+"/history").secure(true).cookie(employee).param("limit","101"))
            .andExpect(status().isBadRequest());
        mvc.perform(write(post(taskPath),employee,employeeCsrf).content(firstTaskBody))
            .andExpect(status().isForbidden());
        mvc.perform(write(post(taskPath),owner,ownerCsrf)
            .content(firstTaskBody.replace("General operations","Review order")))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_REQUEST_REPLAY_CONFLICT"));
        mvc.perform(get(taskPath+"/manager/queue").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(taskPath+"/manager/queue").secure(true).cookie(employee))
            .andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,taskReadsBefore,"Tasks personal reads and rejected creation");
        var taskBeforeRejected=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        String recoveryItem=queue+"/"+firstTaskId;
        mvc.perform(write(post(recoveryItem+"/requeue"),owner,ownerCsrf)
            .content("{\"expectedVersion\":0,\"requestKey\":\"available_requeue\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_ASSIGNEE_AVAILABLE"));
        mvc.perform(write(put(recoveryItem+"/assignee"),owner,ownerCsrf)
            .content("{\"assigneeUserId\":\""+ownerId+"\",\"expectedVersion\":0,\"requestKey\":\"available_assign\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_ASSIGNEE_AVAILABLE"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,taskBeforeRejected,"available assignee recovery denials");
        mvc.perform(write(post(taskPath+"/"+firstTaskId+"/start"),employee,employeeCsrf)
            .content("{\"expectedVersion\":0,\"requestKey\":\"journey_initial_start\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        var dueDay=pastDue.atZone(java.time.ZoneOffset.UTC).toLocalDate();
        String from=dueDay.toString(), to=dueDay.plusDays(1).toString();
        String calendar="/api/v1/tenants/"+tenant+"/tasks/manager/calendar";
        mvc.perform(get(calendar).secure(true).cookie(owner).param("dateFrom",from).param("dateTo",to))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].timing.taskId").value(firstTaskId.toString()));
        String overdue=taskPath+"/manager/overdue";
        mvc.perform(get(overdue).secure(true).cookie(owner).param("dateFrom",from).param("dateTo",to))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].taskId").value(firstTaskId.toString()))
            .andExpect(jsonPath("$.items[0].sourceVersion").value(1))
            .andExpect(jsonPath("$.items[0].severity").value("ATTENTION"));
        mvc.perform(get(overdue).secure(true).cookie(employee).param("dateFrom",from).param("dateTo",to))
            .andExpect(status().isForbidden());
        mvc.perform(get(overdue).secure(true).cookie(owner).param("dateFrom",from).param("dateTo",to)
            .param("afterTaskId",firstTaskId.toString())).andExpect(status().isBadRequest());
        mvc.perform(get(overdue).secure(true).cookie(owner).param("dateFrom",from).param("dateTo",to)
            .param("afterDueAt",pastDue.toString()).param("afterTaskId",firstTaskId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        String secondBody=mapper.writeValueAsString(java.util.Map.of("title","General operations",
            "assigneeUserId",employeeId.toString(),"dueAt",pastDue.plusSeconds(1).toString(),
            "requestKey","create_"+UUID.randomUUID()));
        String secondId=mapper.readTree(mvc.perform(write(post(taskPath),owner,ownerCsrf).content(secondBody))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();

        for(String path:java.util.List.of(calendar,taskPath+"/calendar")){
            Cookie viewer=path.equals(calendar)?owner:employee;
            var page=mapper.readTree(mvc.perform(get(path).secure(true).cookie(viewer)
                .param("dateFrom",from).param("dateTo",to).param("limit","1"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.nextCursor.actorId").doesNotExist())
                .andExpect(jsonPath("$.nextCursor.tenantId").doesNotExist())
                .andReturn().getResponse().getContentAsString());
            var cursor=page.get("nextCursor");
            mvc.perform(get(path).secure(true).cookie(viewer).param("dateFrom",from).param("dateTo",to)
                .param("limit","1").param("afterDate",cursor.get("lastDate").asText())
                .param("afterTaskId",cursor.get("lastTaskId").asText()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].timing.taskId").value(secondId));
        }

        String mine=taskPath+"/overdue";
        var overdueBefore=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        var managedFirst=mapper.readTree(mvc.perform(get(overdue).secure(true).cookie(owner)
            .param("dateFrom",from).param("dateTo",to).param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].taskId").value(firstTaskId.toString()))
            .andExpect(jsonPath("$.nextCursor.actorId").doesNotExist())
            .andExpect(jsonPath("$.nextCursor.tenantId").doesNotExist())
            .andReturn().getResponse().getContentAsString());
        var managedCursor=managedFirst.get("nextCursor");
        var managedNext=mapper.readTree(mvc.perform(get(overdue).secure(true).cookie(owner)
            .param("dateFrom",from).param("dateTo",to).param("limit","1")
            .param("afterDueAt",managedCursor.get("afterDueAt").asText())
            .param("afterTaskId",managedCursor.get("afterTaskId").asText()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].taskId").value(secondId))
            .andReturn().getResponse().getContentAsString());
        for(var point:java.util.List.of(managedFirst.get("items").get(0),managedNext.get("items").get(0))){
            UUID task=UUID.fromString(point.get("taskId").asText());
            assertThat(point.get("sourceVersion").asLong()).isEqualTo(jdbc.queryForObject(
                "SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?",Long.class,tenant,task));
            assertThat(java.time.Instant.parse(point.get("dueAt").asText())).isEqualTo(jdbc.queryForObject(
                "SELECT due_at FROM crm.task_item WHERE tenant_id=? AND id=?",java.sql.Timestamp.class,tenant,task).toInstant());
        }
        mvc.perform(get(overdue).secure(true).cookie(owner).param("dateFrom",from).param("dateTo",to)
            .param("afterDueAt",pastDue.toString())).andExpect(status().isBadRequest());
        mvc.perform(get(mine).secure(true).cookie(employee).param("afterTaskId",firstTaskId.toString()))
            .andExpect(status().isBadRequest());
        mvc.perform(get(mine).secure(true).cookie(employee).param("afterDueAt",pastDue.toString()))
            .andExpect(status().isBadRequest());
        NativeBusinessInvariantEvidence.unchanged(jdbc,overdueBefore,"Tasks overdue cursor and SQL parity");
        var signals=mapper.readTree(mvc.perform(get(mine).secure(true).cookie(employee).param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].taskId").value(firstTaskId.toString()))
            .andExpect(jsonPath("$.nextCursor.actorId").doesNotExist())
            .andExpect(jsonPath("$.nextCursor.tenantId").doesNotExist())
            .andReturn().getResponse().getContentAsString());
        var signal=signals.path("items").get(0);
        String radarTarget=taskPath+"/"+signal.path("taskId").asText();
        var beforeTarget=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        var radarResponse=mvc.perform(get(radarTarget).secure(true).cookie(employee)).andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(signal.path("taskId").asText()))
            .andExpect(jsonPath("$.version").value(signal.path("sourceVersion").asLong())).andReturn().getResponse();
        var radarUri=requiredCanonicalLink(radarResponse,"self",radarTarget);
        mvc.perform(get(radarUri).secure(true).cookie(employee)).andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(signal.path("taskId").asText()));
        mvc.perform(get(radarTarget+"/history").secure(true).cookie(employee)).andExpect(status().isOk());
        String managerPath=taskPath+"/manager/"+signal.path("taskId").asText();
        var managerResponse=mvc.perform(get(managerPath).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(signal.path("sourceVersion").asLong()))
            .andReturn().getResponse();
        var managerUri=requiredCanonicalLink(managerResponse,"self",managerPath);
        assertThat(managerUri).isNotEqualTo(radarUri);
        mvc.perform(get(managerUri).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(signal.path("taskId").asText()));
        mvc.perform(get(managerUri).secure(true).cookie(employee))
            .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Link"));
        mvc.perform(get(radarTarget.replace(tenant.toString(),UUID.randomUUID().toString())).secure(true).cookie(employee))
            .andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeTarget,"FC10 Radar task target reopen");
        mvc.perform(get(mine).secure(true).cookie(employee).param("limit","1")
            .param("afterDueAt",signals.get("nextCursor").get("lastDueAt").asText())
            .param("afterTaskId",signals.get("nextCursor").get("lastTaskId").asText()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].taskId").value(secondId));
        mvc.perform(get(taskPath+"/"+firstTaskId+"/timing").secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.timing.timeliness").value("OVERDUE"))
            .andExpect(jsonPath("$.timing.sourceVersion").value(1));
        // FE-RAD-002: exercise the actual commands and verify read-model convergence.
        String secondTask=taskPath+"/"+secondId;
        UUID secondUuid=UUID.fromString(secondId);
        var beforeRadarInvalid=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(post(secondTask+"/complete"),employee,employeeCsrf)
            .content("{\"expectedVersion\":0,\"requestKey\":\"radar_invalid_complete\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_TRANSITION_INVALID"));
        mvc.perform(write(post(secondTask+"/archive"),owner,ownerCsrf)
            .content("{\"expectedVersion\":0,\"requestKey\":\"radar_invalid_archive\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_ARCHIVE_REQUIRES_COMPLETED"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeRadarInvalid,"Radar invalid transitions");
        mvc.perform(write(post(secondTask+"/start"),employee,employeeCsrf)
            .content("{\"expectedVersion\":0,\"requestKey\":\"journey_second_start\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(write(post(secondTask+"/block"),employee,employeeCsrf)
            .content("{\"expectedVersion\":1,\"requestKey\":\"radar_second_block\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        assertTaskTransitionReplayAndRevocation(tenant,secondUuid,secondTask,"block","BLOCKED","BLOCKED",
            1,"radar_second_block",employee,employeeCsrf,owner,ownerCsrf,
            root+"/roles/"+staffRole+"/permissions/TASK_EXECUTE");
        mvc.perform(get(secondTask+"/timing").secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.timing.state").value("BLOCKED"))
            .andExpect(jsonPath("$.timing.timeliness").value("OVERDUE"));
        mvc.perform(write(post(secondTask+"/resume"),employee,employeeCsrf)
            .content("{\"expectedVersion\":2,\"requestKey\":\"radar_second_resume\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        assertTaskTransitionReplayAndRevocation(tenant,secondUuid,secondTask,"resume","RESUMED","IN_PROGRESS",
            2,"radar_second_resume",employee,employeeCsrf,owner,ownerCsrf,
            root+"/roles/"+staffRole+"/permissions/TASK_EXECUTE");
        var radarFutureDue=java.time.Instant.now().plusSeconds(7200).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        String radarFutureBody=mapper.writeValueAsString(java.util.Map.of("dueAt",radarFutureDue.toString(),
            "expectedVersion",3,"requestKey","radar_second_future"));
        for(int replay=0;replay<2;replay++)
            mvc.perform(write(put(secondTask+"/due-at"),owner,ownerCsrf).content(radarFutureBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(4));
        assertThat(jdbc.queryForObject("SELECT due_at FROM crm.task_item WHERE tenant_id=? AND id=?",
            java.sql.Timestamp.class,tenant,secondUuid).toInstant()).isEqualTo(radarFutureDue);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM crm.task_event WHERE tenant_id=? AND task_id=? AND action_code='DUE_DATE_CHANGED'",
            Long.class,tenant,secondUuid)).isEqualTo(1L);
        var beforeNoChange=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        String sameDueBody=mapper.writeValueAsString(java.util.Map.of("dueAt",radarFutureDue.toString(),
            "expectedVersion",4,"requestKey","radar_second_no_change"));
        for(int attempt=0;attempt<2;attempt++)
            mvc.perform(write(put(secondTask+"/due-at"),owner,ownerCsrf).content(sameDueBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_NO_CHANGE"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeNoChange,"Tasks keyed due-date no-op");
        var beforeRadarReads=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(get(secondTask+"/timing").secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.timing.sourceVersion").value(4))
            .andExpect(jsonPath("$.timing.timeliness").value("DUE_SOON"))
            .andExpect(jsonPath("$.timing.deadlineChanged").value(true));
        for(String path:java.util.List.of(mine,overdue)){
            Cookie viewer=path.equals(mine)?employee:owner;
            mvc.perform(get(path).secure(true).cookie(viewer).param("dateFrom",from).param("dateTo",to))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].taskId").value(firstTaskId.toString()));
        }
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeRadarReads,"Radar reads after reschedule");
        mvc.perform(write(put(secondTask+"/due-at"),owner,ownerCsrf)
            .content(mapper.writeValueAsString(java.util.Map.of("dueAt",pastDue.plusSeconds(1).toString(),
                "expectedVersion",4,"requestKey","radar_second_past"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(5));
        for(String path:java.util.List.of(mine,overdue)){
            Cookie viewer=path.equals(mine)?employee:owner;
            mvc.perform(get(path).secure(true).cookie(viewer).param("dateFrom",from).param("dateTo",to))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[1].taskId").value(secondId))
                .andExpect(jsonPath("$.items[1].sourceVersion").value(5));
        }
        for(String path:java.util.List.of(calendar,taskPath+"/calendar")){
            Cookie viewer=path.equals(calendar)?owner:employee;
            mvc.perform(get(path).secure(true).cookie(viewer).param("dateFrom",from).param("dateTo",to)
                .param("timeliness","OVERDUE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[1].timing.taskId").value(secondId))
                .andExpect(jsonPath("$.items[1].timing.sourceVersion").value(5));
        }
        mvc.perform(write(post(secondTask+"/complete"),employee,employeeCsrf)
            .content("{\"expectedVersion\":5,\"requestKey\":\"journey_second_complete\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(6));
        assertTaskTransitionReplayAndRevocation(tenant,secondUuid,secondTask,"complete","COMPLETED","COMPLETED",
            5,"journey_second_complete",employee,employeeCsrf,owner,ownerCsrf,
            root+"/roles/"+staffRole+"/permissions/TASK_EXECUTE");
        mvc.perform(get(secondTask+"/timing").secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.timing.state").value("COMPLETED"))
            .andExpect(jsonPath("$.timing.sourceVersion").value(6))
            .andExpect(jsonPath("$.timing.completionEvidenceCode").value("VALID"))
            .andExpect(jsonPath("$.timing.timeliness").value("COMPLETED_LATE"));
        var beforeRadarTerminal=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(put(secondTask+"/due-at"),owner,ownerCsrf)
            .content(mapper.writeValueAsString(java.util.Map.of("dueAt",radarFutureDue.toString(),
                "expectedVersion",6,"requestKey","radar_terminal_due"))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_RESCHEDULE_TERMINAL"));
        mvc.perform(write(post(secondTask+"/cancel"),owner,ownerCsrf)
            .content("{\"expectedVersion\":6,\"requestKey\":\"radar_terminal_cancel\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_CANCEL_TERMINAL"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeRadarTerminal,"Radar terminal denials");
        for(String path:java.util.List.of(mine,overdue)){
            Cookie viewer=path.equals(mine)?employee:owner;
            mvc.perform(get(path).secure(true).cookie(viewer).param("dateFrom",from).param("dateTo",to))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].taskId").value(firstTaskId.toString()));
        }
        assertThat(jdbc.queryForObject("SELECT status FROM crm.task_item WHERE tenant_id=? AND id=?",
            String.class,tenant,secondUuid)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?",
            Long.class,tenant,secondUuid)).isEqualTo(6L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",
            Long.class,tenant,secondUuid)).isEqualTo(7L);
        // FE-RAD-003: authorization failures must not be mistaken for invalid inputs.
        String missingTiming=taskPath+"/"+UUID.randomUUID()+"/timing";
        mvc.perform(get(missingTiming).secure(true).cookie(employee))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        String staffRead=root+"/roles/"+staffRole+"/permissions/TASK_READ";
        mvc.perform(write(delete(staffRead),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(get(radarTarget).secure(true).cookie(employee)).andExpect(status().isForbidden());
        mvc.perform(get(radarTarget+"/history").secure(true).cookie(employee)).andExpect(status().isForbidden());
        for(String path:java.util.List.of(mine,taskPath+"/calendar",taskPath+"/"+firstTaskId+"/timing"))
            mvc.perform(get(path).secure(true).cookie(employee))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(write(put(staffRead),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(get(mine).secure(true).cookie(employee)).andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].taskId").value(firstTaskId.toString()));
        String managerList=taskPath+"/manager";
        var beforeManagedReads=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(get(managerList).secure(true).cookie(owner)
            .param("assigneeUserId",employeeId.toString()).param("state","IN_PROGRESS")
            .param("dueFrom",pastDue.toString()).param("dueBefore",pastDue.plusSeconds(1).toString())
            .param("limit","1").param("offset","0"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(firstTaskId.toString()))
            .andExpect(jsonPath("$[0].version").value(1));
        mvc.perform(get(managerList).secure(true).cookie(owner)
            .param("state","IN_PROGRESS").param("limit","1").param("offset","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(managerList).secure(true).cookie(owner)
            .param("assigneeUserId",UUID.randomUUID().toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(managerList).secure(true).cookie(owner)
            .param("dueFrom",pastDue.toString()).param("dueBefore",pastDue.toString()))
            .andExpect(status().isBadRequest());
        mvc.perform(get(managerList).secure(true).cookie(owner).param("limit","101"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(managerList).secure(true).cookie(employee))
            .andExpect(status().isForbidden());
        String managerDetail=taskPath+"/manager/"+firstTaskId;
        mvc.perform(get(managerDetail).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(get(managerDetail+"/history").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].action").value("STARTED"));
        mvc.perform(get(managerDetail).secure(true).cookie(employee)).andExpect(status().isForbidden());
        mvc.perform(get(managerDetail+"/history").secure(true).cookie(employee)).andExpect(status().isForbidden());
        mvc.perform(get(managerDetail+"/history").secure(true).cookie(owner).param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].newVersion").value(1));
        mvc.perform(get(managerDetail+"/history").secure(true).cookie(owner).param("limit","0"))
            .andExpect(status().isBadRequest());
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeManagedReads,"Tasks manager list/detail/history");
        // Positive archive and cancellation must not create an overdue signal.
        mvc.perform(write(post(secondTask+"/archive"),owner,ownerCsrf)
            .content("{\"expectedVersion\":6,\"requestKey\":\"radar_archive_done\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ARCHIVED"))
            .andExpect(jsonPath("$.version").value(7));
        assertTaskTransitionReplayAndRevocation(tenant,secondUuid,secondTask,"archive","ARCHIVED","ARCHIVED",
            6,"radar_archive_done",owner,ownerCsrf,owner,ownerCsrf,
            root+"/roles/"+managerRole+"/permissions/TASK_MANAGE");
        mvc.perform(get(secondTask+"/timing").secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.timing.state").value("ARCHIVED"));
        String radarCancelId=mapper.readTree(mvc.perform(write(post(taskPath),owner,ownerCsrf)
            .content(mapper.writeValueAsString(java.util.Map.of("title","General operations",
                "assigneeUserId",employeeId.toString(),"dueAt",pastDue.plusSeconds(2).toString(),
                "requestKey","radar_cancel_create"))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(write(post(taskPath+"/"+radarCancelId+"/cancel"),owner,ownerCsrf)
            .content("{\"expectedVersion\":0,\"requestKey\":\"radar_cancel_open\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("CANCELLED"));
        assertTaskTransitionReplayAndRevocation(tenant,UUID.fromString(radarCancelId),taskPath+"/"+radarCancelId,
            "cancel","CANCELLED","CANCELLED",0,"radar_cancel_open",owner,ownerCsrf,owner,ownerCsrf,
            root+"/roles/"+managerRole+"/permissions/TASK_MANAGE");
        mvc.perform(get(taskPath+"/"+radarCancelId+"/timing").secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.timing.timeliness").value("CANCELLED"));
        assertThat(jdbc.queryForObject("SELECT status FROM crm.task_item WHERE tenant_id=? AND id=?",
            String.class,tenant,UUID.fromString(radarCancelId))).isEqualTo("CANCELLED");
        for(String path:java.util.List.of(mine,overdue)){
            Cookie viewer=path.equals(mine)?employee:owner;
            mvc.perform(get(path).secure(true).cookie(viewer).param("dateFrom",from).param("dateTo",to))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].taskId").value(firstTaskId.toString()));
        }
        mvc.perform(write(delete(line),owner,ownerCsrf).param("expectedVersion","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(2));
        org.assertj.core.api.Assertions.assertThatThrownBy(()->nativeSessions.withActorAndAccounts(
            owner.getValue(),java.util.Set.of(employeeId),a->taskService.create(a,tenant,"General operations",
                employeeId,java.time.Instant.now().plusSeconds(3600),"denied_"+UUID.randomUUID())))
            .isInstanceOf(SecurityException.class);
        mvc.perform(write(put(line),owner,ownerCsrf)
            .content("{\"managerUserId\":\""+ownerId+"\",\"expectedVersion\":2}"))
            .andExpect(status().isOk());
        String item=queue+"/"+firstTaskId;
        mvc.perform(get(queue).secure(true).cookie(owner)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        String stop="{\"expectedAssigneeUserId\":\""+employeeId+"\",\"expectedVersion\":1,\"requestKey\":\"stop_recovery\"}";
        mvc.perform(write(post(item+"/stop"),owner,ownerCsrf).content(stop)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("TASK_ASSIGNEE_AVAILABLE"));
        mvc.perform(write(post(root+"/members/"+employeeId+"/suspend"),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(get(queue).secure(true).cookie(owner).param("assigneeUserId",employeeId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].id").value(firstTaskId.toString()));
        mvc.perform(get(queue).secure(true).cookie(employee)).andExpect(status().isForbidden());
        var recoveryDenialBefore=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(get(queue).secure(true).cookie(owner).param("limit","101")).andExpect(status().isBadRequest());
        mvc.perform(get(queue).secure(true).cookie(owner).param("assigneeUserId",ownerId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(queue).secure(true).cookie(owner).param("afterId",firstTaskId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(write(post(item+"/stop"),owner,ownerCsrf).content(stop.replace(employeeId.toString(),ownerId.toString())))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_STALE_VERSION"));
        mvc.perform(write(post(item+"/stop"),employee,employeeCsrf).content(stop))
            .andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,recoveryDenialBefore,"Tasks recovery discovery and wrong expected assignee");
        for(String path:java.util.List.of(mine,taskPath+"/calendar",taskPath+"/"+firstTaskId+"/timing"))
            mvc.perform(get(path).secure(true).cookie(employee)).andExpect(status().isForbidden());
        mvc.perform(write(post(item+"/stop"),owner,ownerCsrf).content(stop))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("BLOCKED")).andExpect(jsonPath("$.version").value(2));
        var stopCommitted=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(post(item+"/stop"),owner,ownerCsrf).content(stop))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        mvc.perform(write(post(item+"/stop"),owner,ownerCsrf).content(stop.replace(employeeId.toString(),ownerId.toString())))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_STALE_VERSION"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,stopCommitted,"Tasks stop replay and wrong assignee");
        assertRecoveryCommandGrantFence(tenant,firstTaskId,item+"/stop",false,stop,"BLOCKED","BLOCKED",2,
            "stop_recovery",owner,ownerCsrf,root+"/roles/"+managerRole+"/permissions/");
        assertManagementReadGrantFence(tenant,queue,managerList,taskPath+"/manager/queue",overdue,from,to,
            owner,ownerCsrf,root+"/roles/"+managerRole+"/permissions/");
        mvc.perform(write(post(item+"/requeue"),owner,ownerCsrf)
            .content("{\"expectedVersion\":1,\"requestKey\":\"stale_queue\"}")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("TASK_STALE_VERSION"));
        mvc.perform(write(post(item+"/requeue"),owner,ownerCsrf)
            .content("{\"expectedVersion\":2,\"requestKey\":\"requeue_recovery\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("QUEUED")).andExpect(jsonPath("$.version").value(3));
        var requeueCommitted=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(post(item+"/requeue"),owner,ownerCsrf)
            .content("{\"expectedVersion\":2,\"requestKey\":\"requeue_recovery\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        NativeBusinessInvariantEvidence.unchanged(jdbc,requeueCommitted,"Tasks recovery requeue replay");
        assertRecoveryCommandGrantFence(tenant,firstTaskId,item+"/requeue",false,
            "{\"expectedVersion\":2,\"requestKey\":\"requeue_recovery\"}","QUEUED","REQUEUED",3,
            "requeue_recovery",owner,ownerCsrf,root+"/roles/"+managerRole+"/permissions/");
        mvc.perform(get(overdue).secure(true).cookie(owner).param("dateFrom",from).param("dateTo",to))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        // FAS Tasks FINAL.2E: the ordinary management queue, not the recovery queue.
        var queuedReadsBefore=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(get(taskPath+"/manager/queue").secure(true).cookie(owner).param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].id").value(firstTaskId.toString()))
            .andExpect(jsonPath("$.items[0].state").value("QUEUED"));
        mvc.perform(get(taskPath+"/manager/queue").secure(true).cookie(owner)
            .param("afterId",firstTaskId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(taskPath+"/manager/queue").secure(true).cookie(owner).param("limit","101"))
            .andExpect(status().isBadRequest());
        NativeBusinessInvariantEvidence.unchanged(jdbc,queuedReadsBefore,"Tasks ordinary queue reads");
        mvc.perform(write(put(item+"/assignee"),owner,ownerCsrf)
            .content("{\"assigneeUserId\":\""+employeeId+"\",\"expectedVersion\":3,\"requestKey\":\"denied_assign\"}")).andExpect(status().isForbidden());
        mvc.perform(write(put(item+"/assignee"),owner,ownerCsrf)
            .content("{\"assigneeUserId\":\""+ownerId+"\",\"expectedVersion\":3,\"requestKey\":\"assign_recovery\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("OPEN")).andExpect(jsonPath("$.version").value(4));
        var recoveryAssigned=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(put(item+"/assignee"),owner,ownerCsrf)
            .content("{\"assigneeUserId\":\""+ownerId+"\",\"expectedVersion\":3,\"requestKey\":\"assign_recovery\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(4));
        mvc.perform(write(post(item+"/requeue"),owner,ownerCsrf)
            .content("{\"expectedVersion\":2,\"requestKey\":\"requeue_recovery\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_RECEIPT_SUPERSEDED"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,recoveryAssigned,"Tasks recovery assignment replay and superseded requeue");
        assertRecoveryCommandGrantFence(tenant,firstTaskId,item+"/assignee",true,
            "{\"assigneeUserId\":\""+ownerId+"\",\"expectedVersion\":3,\"requestKey\":\"assign_recovery\"}",
            "OPEN","ASSIGNED",4,"assign_recovery",owner,ownerCsrf,root+"/roles/"+managerRole+"/permissions/");
        mvc.perform(write(post(root+"/members/"+employeeId+"/restore"),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(get(taskPath+"/manager/queue").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        String recoveredTask=taskPath+"/"+firstTaskId;
        mvc.perform(get(recoveredTask+"/timing").secure(true).cookie(employee))
            .andExpect(status().isForbidden());
        mvc.perform(get(recoveredTask+"/timing").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.timing.sourceVersion").value(4))
            .andExpect(jsonPath("$.timing.timeliness").value("OVERDUE"));
        mvc.perform(get(overdue).secure(true).cookie(owner).param("dateFrom",from).param("dateTo",to))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].taskId").value(firstTaskId.toString()))
            .andExpect(jsonPath("$.items[0].sourceVersion").value(4));
        mvc.perform(write(post(recoveredTask+"/start"),employee,employeeCsrf)
            .content("{\"expectedVersion\":4,\"requestKey\":\"journey_old_actor_start\"}")).andExpect(status().isForbidden());
        mvc.perform(write(post(recoveredTask+"/start"),owner,ownerCsrf)
            .content("{\"expectedVersion\":4,\"requestKey\":\"journey_owner_start\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(5));
        mvc.perform(write(post(recoveredTask+"/complete"),owner,ownerCsrf)
            .content("{\"expectedVersion\":5,\"requestKey\":\"journey_owner_complete\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("COMPLETED"))
            .andExpect(jsonPath("$.assigneeUserId").value(ownerId.toString()));
        assertThat(jdbc.queryForObject("SELECT status FROM crm.task_item WHERE tenant_id=? AND id=?",
            String.class,tenant,firstTaskId)).isEqualTo("COMPLETED");

        mvc.perform(get(overdue).secure(true).cookie(owner).param("dateFrom",from).param("dateTo",to))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));

        // Restoration does not revive a previous reporting generation.
        String tasksRoot="/api/v1/tenants/"+tenant+"/tasks";
        String due=java.time.Instant.now().plusSeconds(7200).toString();
        String creation="{\"title\":\"Review order\",\"assigneeUserId\":\""+employeeId+"\",\"dueAt\":\""+due+"\",\"requestKey\":\"offboard_task_001\"}";
        mvc.perform(write(post(tasksRoot),owner,ownerCsrf).content(creation)).andExpect(status().isForbidden());
        mvc.perform(write(put(line),owner,ownerCsrf)
            .content("{\"managerUserId\":\""+ownerId+"\",\"expectedVersion\":3}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(4));
        UUID pending=UUID.fromString(mapper.readTree(mvc.perform(write(post(tasksRoot),owner,ownerCsrf).content(creation))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText());
        // Real CRM HTTP creation shares the employee lifecycle with Tasks.
        String crmRoot="/api/v1/tenants/"+tenant+"/crm";
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        String customerId=mapper.readTree(mvc.perform(write(post(crmRoot+"/customers/companies"),owner,ownerCsrf)
            .content("{\"name\":\"Recovery company\",\"katoCode\":\""+kato+"\"}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String interactions=crmRoot+"/interactions";
        String occurred=java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS).toString();
        String interactionBody="{\"customerId\":\""+customerId+"\",\"kind\":\"CALL\",\"responsibleUserId\":\""+employeeId+
            "\",\"occurredAt\":\""+occurred+"\",\"nextActionAt\":\""+due+"\",\"requestKey\":\"offboard_crm_001\"}";
        String interactionId=mapper.readTree(mvc.perform(write(post(interactions),owner,ownerCsrf).content(interactionBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(0))
            .andReturn().getResponse().getContentAsString()).get("id").asText();
        String interaction=interactions+"/"+interactionId;
        mvc.perform(write(post(interactions),owner,ownerCsrf).content(interactionBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(interactionId));
        mvc.perform(get(interaction).secure(true).cookie(employee)).andExpect(status().isOk())
            .andExpect(jsonPath("$.responsibleUserId").value(employeeId.toString()));
        String member=root+"/members/"+employeeId;
        long membershipVersion=jdbc.queryForObject("""
            SELECT m.row_version FROM public.iam_org_membership m JOIN public.iam_workspace w
                ON w.organization_id=m.organization_id WHERE w.id=? AND m.user_id=?
            """,Long.class,tenant,employeeId);
        String separationBody="{\"expectedVersion\":"+membershipVersion+"}";
        long leftVersion;
        if(NativeBusinessInvariantEvidence.postgres(jdbc)){
            var beforeSeparation=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
            var deniedStart=orderedNativeHttpRace(
                ()->mvc.perform(write(post(member+"/offboard"),owner,ownerCsrf)
                    .content(separationBody)).andReturn(),
                ()->mvc.perform(write(post(tasksRoot+"/"+pending+"/start"),employee,employeeCsrf)
                    .content("{\"expectedVersion\":0,\"requestKey\":\"xd_offboard_race_start\"}")).andReturn(),false);
            assertThat(deniedStart.getResponse().getStatus()).isEqualTo(403);
            leftVersion=jdbc.queryForObject("""
                SELECT m.row_version FROM public.iam_org_membership m JOIN public.iam_workspace w
                ON w.organization_id=m.organization_id WHERE w.id=? AND m.user_id=? AND m.status='LEFT'
                """,Long.class,tenant,employeeId);
            assertThat(leftVersion).isEqualTo(membershipVersion+1);
            var afterSeparation=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
            beforeSeparation.fingerprints().forEach((table,rows)->{
                if(table.startsWith("crm."))
                    assertThat(afterSeparation.fingerprints().get(table))
                        .as("Offboarding and rejected task start / "+table).containsExactlyElementsOf(rows);
            });
        }else{
            leftVersion=mapper.readTree(mvc.perform(write(post(member+"/offboard"),owner,ownerCsrf)
                .content(separationBody)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("rowVersion").asLong();
        }
        String rehire="{\"expectedVersion\":"+leftVersion+",\"requestId\":\""+UUID.randomUUID()+"\"}";
        mvc.perform(get(member+"/offboarding").secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.clear").value(false)).andExpect(jsonPath("$.pending.TASKS").value(1))
            .andExpect(jsonPath("$.pending.CRM").value(1)).andExpect(jsonPath("$.pending.QR").value(0));
        mvc.perform(write(post(interactions),owner,ownerCsrf).content(interactionBody)).andExpect(status().isForbidden());
        mvc.perform(write(post(interaction+"/complete"),employee,employeeCsrf)
            .content("{\"expectedVersion\":0}")).andExpect(status().isForbidden());
        mvc.perform(get(interaction).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OPEN")).andExpect(jsonPath("$.rowVersion").value(0))
            .andExpect(jsonPath("$.responsibleUserId").value(employeeId.toString()));
        var beforePrematureRehire=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(post(member+"/rehire"),owner,ownerCsrf).content(rehire))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IAM_RESPONSIBILITY_RECOVERY_REQUIRED"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforePrematureRehire,"rehire blocked by outstanding responsibility");
        mvc.perform(write(post(tasksRoot+"/"+pending+"/start"),employee,employeeCsrf)
            .content("{\"expectedVersion\":0,\"requestKey\":\"left_start_denied\"}")).andExpect(status().isForbidden());
        mvc.perform(write(post(queue+"/"+pending+"/requeue"),owner,ownerCsrf)
            .content("{\"expectedVersion\":0,\"requestKey\":\"left_requeue_001\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("QUEUED"));
        mvc.perform(write(put(queue+"/"+pending+"/assignee"),owner,ownerCsrf)
            .content("{\"assigneeUserId\":\""+ownerId+"\",\"expectedVersion\":1,\"requestKey\":\"left_assign_001\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("OPEN"));
        mvc.perform(get(member+"/offboarding").secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.clear").value(false)).andExpect(jsonPath("$.pending.TASKS").value(0))
            .andExpect(jsonPath("$.pending.CRM").value(1)).andExpect(jsonPath("$.pending.QR").value(0));
        mvc.perform(write(post(member+"/rehire"),owner,ownerCsrf).content(rehire))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IAM_RESPONSIBILITY_RECOVERY_REQUIRED"));
        mvc.perform(write(put(interaction+"/responsible"),owner,ownerCsrf)
            .content("{\"userId\":\""+ownerId+"\",\"expectedVersion\":1}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_INTERACTION_VERSION"));
        mvc.perform(write(put(interaction+"/responsible"),owner,ownerCsrf)
            .content("{\"userId\":\""+employeeId+"\",\"expectedVersion\":0}")).andExpect(status().isForbidden());
        String transferBody="{\"userId\":\""+ownerId+"\",\"expectedVersion\":0}";
        org.springframework.test.web.servlet.MvcResult concurrentCrmInvitation=null;
        if(NativeBusinessInvariantEvidence.postgres(jdbc)){
            var beforeCrmRecovery=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
            java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> transferCrm=()->mvc.perform(
                write(put(interaction+"/responsible"),owner,ownerCsrf).content(transferBody)).andReturn();
            java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> enrollCrm=()->mvc.perform(
                write(post(member+"/rehire"),owner,ownerCsrf).content(rehire)).andReturn();
            var deniedRehire=orderedNativeHttpRace(transferCrm,enrollCrm,true);
            assertThat(deniedRehire.getResponse().getStatus()).isEqualTo(409);
            assertThat(mapper.readTree(deniedRehire.getResponse().getContentAsString()).get("code").asText())
                .isEqualTo("IAM_RESPONSIBILITY_RECOVERY_REQUIRED");
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeCrmRecovery,"CRM recovery rollback and denied rehire");
            concurrentCrmInvitation=orderedNativeHttpRace(transferCrm,enrollCrm,false);
            assertThat(concurrentCrmInvitation.getResponse().getStatus()).isEqualTo(200);
            mvc.perform(get(interaction).secure(true).cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rowVersion").value(1))
                .andExpect(jsonPath("$.responsibleUserId").value(ownerId.toString()));
        }else{
            mvc.perform(write(put(interaction+"/responsible"),owner,ownerCsrf).content(transferBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(1))
                .andExpect(jsonPath("$.responsibleUserId").value(ownerId.toString()));
        }
        mvc.perform(get(interaction+"/history").secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get(member+"/offboarding").secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.clear").value(true));
        var invitation=mapper.readTree(mvc.perform(write(post(member+"/rehire"),owner,ownerCsrf).content(rehire))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        if(concurrentCrmInvitation!=null){
            var committedInvitation=mapper.readTree(concurrentCrmInvitation.getResponse().getContentAsString());
            assertThat(invitation.get("invitationId")).isEqualTo(committedInvitation.get("invitationId"));
            assertThat(invitation.get("generation")).isEqualTo(committedInvitation.get("generation"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_rehire_receipt WHERE tenant_id=? AND target_user_id=?",
            Integer.class,tenant,employeeId)).isEqualTo(1);
        String invitationId=invitation.get("invitationId").asText();
        long generation=invitation.get("generation").asLong();
        assertThat(generation).isGreaterThan(1L);
        mvc.perform(write(post(member+"/rehire"),owner,ownerCsrf).content(rehire))
            .andExpect(status().isOk()).andExpect(jsonPath("$.invitationId").value(invitationId))
            .andExpect(jsonPath("$.generation").value(generation));
        // Simulate historical source drift after issuance, not an authorized
        // domain command: public writers already deny assignment to INVITED.
        // Acceptance must still independently recheck each live source.
        String acceptance="{\"generation\":"+generation+",\"expectedVersion\":0}";
        var beforeStaleInvitation=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(post(root+"/invitations/"+invitationId+"/accept"),employee,employeeCsrf)
            .content("{\"generation\":"+(generation-1)+",\"expectedVersion\":0}"))
            .andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeStaleInvitation,"stale invitation generation");
        UUID interactionUuid=UUID.fromString(interactionId);
        assertThat(jdbc.update("UPDATE crm.customer_interaction SET responsible_user_id=? WHERE tenant_id=? AND id=?",
            employeeId,tenant,interactionUuid)).isEqualTo(1);
        try {
            mvc.perform(write(post(root+"/invitations/"+invitationId+"/accept"),employee,employeeCsrf)
                .content(acceptance)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IAM_RESPONSIBILITY_RECOVERY_REQUIRED"));
            assertThat(jdbc.queryForObject("SELECT status FROM public.iam_member_invitation WHERE invitation_id=?",String.class,
                UUID.fromString(invitationId))).isEqualTo("PENDING");
            assertThat(jdbc.queryForObject("SELECT row_version FROM public.iam_member_invitation WHERE invitation_id=?",Long.class,
                UUID.fromString(invitationId))).isZero();
            assertThat(jdbc.queryForObject("""
                SELECT m.status FROM public.iam_org_membership m JOIN public.iam_workspace w
                  ON w.organization_id=m.organization_id WHERE w.id=? AND m.user_id=?
                """,String.class,tenant,employeeId)).isEqualTo("INVITED");
        } finally {
            jdbc.update("UPDATE crm.customer_interaction SET responsible_user_id=? WHERE tenant_id=? AND id=?",
                ownerId,tenant,interactionUuid);
        }
        // F2.2C: committed synthetic TASKS drift, independent of CRM.
        if(NativeBusinessInvariantEvidence.postgres(jdbc)){
            var beforeTaskDrift=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
            assertThat(jdbc.update("UPDATE crm.task_item SET assignee_user_id=? WHERE tenant_id=? AND id=? AND assignee_user_id=? AND status='OPEN'",
                employeeId,tenant,pending,ownerId)).isEqualTo(1);
            try{
                var withTaskDrift=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
                mvc.perform(write(post(root+"/invitations/"+invitationId+"/accept"),employee,employeeCsrf)
                    .content(acceptance)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("IAM_RESPONSIBILITY_RECOVERY_REQUIRED"));
                NativeBusinessInvariantEvidence.unchanged(jdbc,withTaskDrift,"acceptance with committed task drift");
            }finally{
                assertThat(jdbc.update("UPDATE crm.task_item SET assignee_user_id=? WHERE tenant_id=? AND id=? AND assignee_user_id=?",
                    ownerId,tenant,pending,employeeId)).isEqualTo(1);
            }
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeTaskDrift,"task drift fixture restored");
        }
        mvc.perform(write(post(root+"/invitations/"+invitationId+"/accept"),employee,employeeCsrf)
            .content("{\"generation\":"+generation+",\"expectedVersion\":0}")).andExpect(status().isOk());
        mvc.perform(get(root+"/me/access").secure(true).cookie(employee)).andExpect(status().isOk())
            .andExpect(jsonPath("$.permissions.length()").value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_effective_reporting_line WHERE tenant_id=? AND employee_id=?",
            Integer.class,tenant,employeeId)).isZero();
        mvc.perform(get(interaction).secure(true).cookie(employee)).andExpect(status().isForbidden());
        mvc.perform(get(interaction).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.responsibleUserId").value(ownerId.toString())).andExpect(jsonPath("$.rowVersion").value(1));
        String newTask=creation.replace("offboard_task_001","rehired_task_001");
        mvc.perform(write(post(tasksRoot),owner,ownerCsrf).content(newTask)).andExpect(status().isForbidden());
        mvc.perform(write(put(root+"/roles/"+staffRole+"/members/"+employeeId),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(write(post(tasksRoot),owner,ownerCsrf).content(newTask)).andExpect(status().isForbidden());
        mvc.perform(write(put(line),owner,ownerCsrf)
            .content("{\"managerUserId\":\""+ownerId+"\",\"expectedVersion\":4}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(5));
        mvc.perform(write(post(tasksRoot),owner,ownerCsrf).content(newTask)).andExpect(status().isOk())
            .andExpect(jsonPath("$.assigneeUserId").value(employeeId.toString()));
        mvc.perform(write(post(tasksRoot+"/"+pending+"/start"),employee,employeeCsrf)
            .content("{\"expectedVersion\":2,\"requestKey\":\"rehired_old_task_denied\"}")).andExpect(status().isForbidden());
        // Fresh working grants and a new reporting line do not grant owner recovery authority.
        var afterRehireRecovery=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        String leftRecovery=queue+"/"+pending;
        mvc.perform(get(queue).secure(true).cookie(employee)).andExpect(status().isForbidden());
        mvc.perform(write(post(leftRecovery+"/stop"),employee,employeeCsrf)
            .content("{\"expectedAssigneeUserId\":\""+ownerId+"\",\"expectedVersion\":2,\"requestKey\":\"rehire_stop_denied\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(write(post(leftRecovery+"/requeue"),employee,employeeCsrf)
            .content("{\"expectedVersion\":0,\"requestKey\":\"left_requeue_001\"}"))
            .andExpect(status().isForbidden());
        String leftAssignBody="{\"assigneeUserId\":\""+ownerId+"\",\"expectedVersion\":1,\"requestKey\":\"left_assign_001\"}";
        mvc.perform(write(put(leftRecovery+"/assignee"),employee,employeeCsrf).content(leftAssignBody))
            .andExpect(status().isForbidden());
        mvc.perform(write(put(leftRecovery+"/assignee"),owner,ownerCsrf).content(leftAssignBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2))
            .andExpect(jsonPath("$.assigneeUserId").value(ownerId.toString()));
        mvc.perform(get(queue).secure(true).cookie(owner).param("assigneeUserId",employeeId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        NativeBusinessInvariantEvidence.unchanged(jdbc,afterRehireRecovery,"Tasks rehire does not revive recovery authority");

        // CRM -> linked task -> execution, using the recovered interaction and current reporting line.
        String followupBody=mapper.writeValueAsString(java.util.Map.of("title","Review order",
            "assigneeUserId",employeeId.toString(),"dueAt",due,"requestKey","journey_crm_followup_001"));
        if(Boolean.getBoolean("rm.radar.r5.native"))assertRadarProjectionVersions(tenant);
        var beforeFollowup=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        NativeBusinessInvariantEvidence.failCrmLinkInsert(jdbc,tenant,UUID.fromString(interactionId),
            ()->mvc.perform(write(post(interaction+"/tasks"),owner,ownerCsrf).content(followupBody)).andReturn());
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeFollowup,"CRM link insert rollback");
        var followup=mapper.readTree(mvc.perform(write(post(interaction+"/tasks"),owner,ownerCsrf)
            .content(followupBody)).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("OPEN"))
            .andReturn().getResponse().getContentAsString());
        String followupId=followup.get("id").asText();
        var committedFollowup=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(post(interaction+"/tasks"),owner,ownerCsrf).content(followupBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(followupId));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_crm_followup WHERE tenant_id=? AND task_id=? AND interaction_id=?",
            Integer.class,tenant,UUID.fromString(followupId),UUID.fromString(interactionId))).isEqualTo(1);
        NativeBusinessInvariantEvidence.unchanged(jdbc,committedFollowup,"committed CRM followup replay");
        mvc.perform(write(post(interaction+"/tasks"),owner,ownerCsrf)
            .content(followupBody.replace("Review order","General operations")))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_REQUEST_REPLAY_CONFLICT"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,committedFollowup,"changed followup replay");
        // The same committed request key must not expose its task under another source.
        String wrongFollowup=interactions+"/"+UUID.randomUUID()+"/tasks";
        mvc.perform(write(post(wrongFollowup),owner,ownerCsrf).content(followupBody))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_CRM_LINK_REPLAY_CONFLICT"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,committedFollowup,"CRM wrong-source replay");
        String followupGrant=root+"/roles/"+managerRole+"/permissions/CRM_READ";
        mvc.perform(write(delete(followupGrant),owner,ownerCsrf)).andExpect(status().isNoContent());
        try{
            var revoked=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
            mvc.perform(write(post(interaction+"/tasks"),owner,ownerCsrf).content(followupBody))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,revoked,"CRM followup revoked replay");
        }finally{
            mvc.perform(write(put(followupGrant),owner,ownerCsrf)).andExpect(status().isNoContent());
        }
        mvc.perform(get(tasksRoot+"/"+followupId+"/crm-link").secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.interactionId").value(interactionId));
        // FAS Radar: CRM linkage and timing have separate permission boundaries.
        String radarLink=tasksRoot+"/"+followupId+"/crm-link";
        String radarTiming=tasksRoot+"/"+followupId+"/timing";
        mvc.perform(get(radarTiming).secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.timing.taskId").value(followupId))
            .andExpect(jsonPath("$.timing.sourceVersion").value(0))
            .andExpect(jsonPath("$.timing.state").value("OPEN"));
        String radarCrmRead=root+"/roles/"+staffRole+"/permissions/CRM_READ";
        mvc.perform(write(delete(radarCrmRead),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(get(radarLink).secure(true).cookie(employee))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(get(radarTiming).secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.timing.sourceVersion").value(0));
        mvc.perform(write(put(radarCrmRead),owner,ownerCsrf)).andExpect(status().isNoContent());
        mvc.perform(get(radarLink).secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.interactionId").value(interactionId));
        mvc.perform(write(delete(staffRead),owner,ownerCsrf)).andExpect(status().isNoContent());
        try{
            var revoked=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
            mvc.perform(get(radarLink).secure(true).cookie(employee))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,revoked,"CRM link requires current TASK_READ too");
        }finally{
            mvc.perform(write(put(staffRead),owner,ownerCsrf)).andExpect(status().isNoContent());
        }
        // BSR-TASK-01: the SAME linked task traverses assignment, execution,
        // reschedule and completion; CRM is a source, never a second task owner.
        UUID linkedTaskId=UUID.fromString(followupId);
        UUID linkedInteractionId=UUID.fromString(interactionId);
        String linkedTaskPath=tasksRoot+"/"+followupId;
        var beforeLinkedLifecycle=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(post(interactions+"/"+UUID.randomUUID()+"/tasks"),owner,ownerCsrf)
            .content(followupBody.replace("journey_crm_followup_001","bsr_t01_invalid_source")))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_CRM_INTERACTION_NOT_ACTIVE"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeLinkedLifecycle,"BSR-TASK-01 invalid source no effects");
        long sourceVersionBefore=jdbc.queryForObject("SELECT row_version FROM crm.customer_interaction WHERE tenant_id=? AND id=?",
            Long.class,tenant,linkedInteractionId);
        long sourceEventsBefore=jdbc.queryForObject("SELECT count(*) FROM crm.customer_interaction_event WHERE tenant_id=? AND interaction_id=?",
            Long.class,tenant,linkedInteractionId);
        String linkedAssignOwner=mapper.writeValueAsString(java.util.Map.of("assigneeUserId",ownerId.toString(),
            "expectedVersion",0,"requestKey","bsr_t01_assign_owner"));
        mvc.perform(write(put(linkedTaskPath+"/assignee"),owner,ownerCsrf).content(linkedAssignOwner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
            .andExpect(jsonPath("$.assigneeUserId").value(ownerId.toString()));
        mvc.perform(get(radarLink).secure(true).cookie(employee)).andExpect(status().isForbidden());
        String linkedAssignStaff=mapper.writeValueAsString(java.util.Map.of("assigneeUserId",employeeId.toString(),
            "expectedVersion",1,"requestKey","bsr_t01_assign_staff"));
        mvc.perform(write(put(linkedTaskPath+"/assignee"),owner,ownerCsrf).content(linkedAssignStaff))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2))
            .andExpect(jsonPath("$.assigneeUserId").value(employeeId.toString()));
        mvc.perform(write(post(linkedTaskPath+"/start"),employee,employeeCsrf)
            .content("{\"expectedVersion\":2,\"requestKey\":\"journey_followup_start\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        var linkedDue=java.time.Instant.parse(due).plusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        String linkedReschedule=mapper.writeValueAsString(java.util.Map.of("dueAt",linkedDue.toString(),
            "expectedVersion",3,"requestKey","bsr_t01_reschedule"));
        mvc.perform(write(put(linkedTaskPath+"/due-at"),owner,ownerCsrf).content(linkedReschedule))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(4));
        String linkedComplete="{\"expectedVersion\":4,\"requestKey\":\"journey_followup_complete\"}";
        mvc.perform(write(post(linkedTaskPath+"/complete"),employee,employeeCsrf).content(linkedComplete))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("COMPLETED"))
            .andExpect(jsonPath("$.version").value(5));
        var linkedFinal=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(post(linkedTaskPath+"/complete"),employee,employeeCsrf).content(linkedComplete))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(5));
        mvc.perform(get(linkedTaskPath+"/history").secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(6));
        mvc.perform(get(radarLink).secure(true).cookie(employee)).andExpect(status().isOk())
            .andExpect(jsonPath("$.interactionId").value(interactionId));
        assertThat(jdbc.queryForObject("SELECT status FROM crm.task_item WHERE tenant_id=? AND id=?",
            String.class,tenant,linkedTaskId)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?",
            Long.class,tenant,linkedTaskId)).isEqualTo(5L);
        assertThat(jdbc.queryForObject("SELECT due_at FROM crm.task_item WHERE tenant_id=? AND id=?",
            java.sql.Timestamp.class,tenant,linkedTaskId).toInstant()).isEqualTo(linkedDue);
        assertThat(jdbc.queryForList("""
            SELECT action_code FROM crm.task_event WHERE tenant_id=? AND task_id=? ORDER BY new_version
            """,String.class,tenant,linkedTaskId)).containsExactly("CREATED","ASSIGNED","ASSIGNED","STARTED","DUE_DATE_CHANGED","COMPLETED");
        assertThat(jdbc.queryForList("""
            SELECT new_version FROM crm.task_event WHERE tenant_id=? AND task_id=? ORDER BY new_version
            """,Long.class,tenant,linkedTaskId)).containsExactly(0L,1L,2L,3L,4L,5L);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_crm_followup WHERE tenant_id=? AND task_id=? AND interaction_id=?
            """,Long.class,tenant,linkedTaskId,linkedInteractionId)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.customer_interaction WHERE tenant_id=? AND id=?",
            Long.class,tenant,linkedInteractionId)).isEqualTo(sourceVersionBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.customer_interaction_event WHERE tenant_id=? AND interaction_id=?",
            Long.class,tenant,linkedInteractionId)).isEqualTo(sourceEventsBefore);
        NativeBusinessInvariantEvidence.unchanged(jdbc,linkedFinal,"BSR-TASK-01 linked lifecycle replay and reads");
        System.out.println("BSR_TASK_01_LINKED_LIFECYCLE PASS");

        // A second, real tenant with the same owner and CRM permissions must not
        // resolve or mutate an interaction belonging to the first tenant.
        UUID secondTenant=UUID.randomUUID();
        mvc.perform(write(post("/api/v1/iam/me/tenants"),owner,ownerCsrf)
            .content("{\"tenantId\":\""+secondTenant+"\",\"legalName\":\"Isolation LLP\",\"displayName\":\"Isolation\",\"countryCode\":\"KZ\",\"additional\":true}"))
            .andExpect(status().isOk());
        String secondRoot="/api/v1/tenants/"+secondTenant;
        String secondRole=mapper.readTree(mvc.perform(write(post(secondRoot+"/iam/roles"),owner,ownerCsrf)
            .content("{\"code\":\"ISOLATION_CRM\",\"displayName\":\"Isolation CRM\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        for(String permission:java.util.List.of("CRM_READ","CRM_WRITE","TASK_READ","TASK_MANAGE","TASK_EXECUTE"))
            mvc.perform(write(put(secondRoot+"/iam/roles/"+secondRole+"/permissions/"+permission),owner,ownerCsrf))
                .andExpect(status().isNoContent());
        mvc.perform(write(put(secondRoot+"/iam/roles/"+secondRole+"/own-working-role"),owner,ownerCsrf))
            .andExpect(status().isNoContent());
        mvc.perform(get(secondRoot+"/crm/interactions").secure(true).cookie(owner))
            .andExpect(status().isOk());
        var sourceBeforeIsolation=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        var targetBeforeIsolation=NativeBusinessInvariantEvidence.capture(jdbc,secondTenant,false);
        String foreignInteraction=secondRoot+"/crm/interactions/"+interactionId;
        mvc.perform(get(foreignInteraction).secure(true).cookie(owner))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("INTERACTION_NOT_FOUND"));
        mvc.perform(write(post(foreignInteraction+"/complete"),owner,ownerCsrf)
            .content("{\"expectedVersion\":1}"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("INTERACTION_NOT_FOUND"));
        String foreignTask=secondRoot+"/tasks/"+firstTaskId;
        mvc.perform(get(secondRoot+"/tasks").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(secondRoot+"/tasks/manager/queue").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(secondRoot+"/iam/responsibility/tasks").secure(true).cookie(owner)
            .param("assigneeUserId",employeeId.toString())).andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(0));
        // A client cursor is only a position, never a transferable permission.
        mvc.perform(get(secondRoot+"/tasks/overdue").secure(true).cookie(owner).param("limit","1")
            .param("afterDueAt",pastDue.toString()).param("afterTaskId",firstTaskId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(secondRoot+"/tasks/manager/overdue").secure(true).cookie(owner)
            .param("dateFrom",from).param("dateTo",to).param("afterDueAt",pastDue.toString())
            .param("afterTaskId",firstTaskId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(secondRoot+"/tasks/manager").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        for(String foreignRead:java.util.List.of(foreignTask,foreignTask+"/history"))
            mvc.perform(get(foreignRead).secure(true).cookie(owner))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(write(post(foreignTask+"/start"),owner,ownerCsrf)
            .content("{\"expectedVersion\":0,\"requestKey\":\"fas_foreign_task_start\"}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,sourceBeforeIsolation,"foreign CRM and Tasks object source");
        NativeBusinessInvariantEvidence.unchanged(jdbc,targetBeforeIsolation,"foreign CRM object target");

        // Paired policy evidence: actual Native HTTP owner and a separate
        // cryptographically verified OIDC manager with identical working grants.
        // This is not an assertion that a Task OIDC HTTP route exists.
        var users=context.getBean(UserAccountRepository.class);
        var memberships=context.getBean(OrganizationMembershipRepository.class);
        String subject="paired-oidc-manager-"+UUID.randomUUID();
        UUID manager=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),subject,"Paired manager")).getId();
        UUID organization=jdbc.queryForObject("SELECT organization_id FROM public.iam_workspace WHERE id=?",UUID.class,tenant);
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),organization,manager,OrganizationMembershipEntity.Role.MANAGER));
        mvc.perform(write(put(root+"/roles/"+managerRole+"/members/"+manager),owner,ownerCsrf)).andExpect(status().isNoContent());
        try(var issuer=SignedJwtTestAuthority.start()){
            var oidc=new OidcActorResolver(issuer.decoder(),users).resolve(issuer.access(subject));
            assertThat(oidc.userId()).isEqualTo(manager);
            java.time.Instant deadline=java.time.Instant.parse(due);
            String oidcKey="paired_oidc_task_001";
            org.assertj.core.api.Assertions.assertThatThrownBy(()->taskService.create(oidc,tenant,"Review order",employeeId,deadline,oidcKey))
                .isInstanceOf(SecurityException.class);
            mvc.perform(write(put(line),owner,ownerCsrf)
                .content("{\"managerUserId\":\""+manager+"\",\"expectedVersion\":5}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(6));
            // A previously successful native request may not replay after scope transfer.
            mvc.perform(write(post(tasksRoot),owner,ownerCsrf).content(newTask)).andExpect(status().isForbidden());
            var oidcTask=taskService.create(oidc,tenant,"Review order",employeeId,deadline,oidcKey);
            assertThat(taskService.create(oidc,tenant,"Review order",employeeId,deadline,oidcKey)).isEqualTo(oidcTask);
            var peerQueueTask=taskService.create(oidc,tenant,"Review order",employeeId,deadline,"paired_oidc_queue_001");
            var peerQueued=taskService.requeue(oidc,tenant,peerQueueTask.id(),peerQueueTask.version(),"paired_oidc_requeue_001");
            assertThat(peerQueued.state()).isEqualTo(kz.rm.tasks.TaskState.QUEUED);
            assertThat(taskService.scopedManagerQueue(oidc,tenant,100,null).items()).contains(peerQueued);
            String transferredDetail=tasksRoot+"/manager/"+oidcTask.id();
            // Neither creator nor current supervisor: no managed point/history access.
            var beforeTransferRead=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
            for(String read:java.util.List.of(transferredDetail,transferredDetail+"/history"))
                mvc.perform(get(read).secure(true).cookie(owner))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            mvc.perform(get(tasksRoot+"/manager").secure(true).cookie(owner)
                .param("assigneeUserId",employeeId.toString()).param("limit","100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '"+oidcTask.id()+"')]").isEmpty());
            // Creator access is intentionally retained even without reporting scope.
            mvc.perform(get(tasksRoot+"/manager/"+pending).secure(true).cookie(owner))
                .andExpect(status().isOk());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeTransferRead,"Tasks current manager scope before hierarchy transfer");
            mvc.perform(get(tasksRoot+"/manager/queue").secure(true).cookie(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id == '"+peerQueued.id()+"')]").isEmpty());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeTransferRead,"Tasks peer-manager queue isolation");
            mvc.perform(write(put(line),owner,ownerCsrf)
                .content("{\"managerUserId\":\""+ownerId+"\",\"expectedVersion\":6}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(7));
            var afterTransferRead=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
            mvc.perform(get(transferredDetail).secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(oidcTask.id().toString()))
                .andExpect(jsonPath("$.version").value(0));
            mvc.perform(get(transferredDetail+"/history").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].action").value("CREATED"));
            mvc.perform(get(tasksRoot+"/manager").secure(true).cookie(owner)
                .param("assigneeUserId",employeeId.toString()).param("limit","100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '"+oidcTask.id()+"')]").isNotEmpty());
            NativeBusinessInvariantEvidence.unchanged(jdbc,afterTransferRead,"Tasks current manager scope after hierarchy transfer");
            mvc.perform(get(tasksRoot+"/manager/queue").secure(true).cookie(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id == '"+peerQueued.id()+"')]").isEmpty());
            NativeBusinessInvariantEvidence.unchanged(jdbc,afterTransferRead,"Tasks queued peer ownership does not transfer with former assignee");
            org.assertj.core.api.Assertions.assertThatThrownBy(()->taskService.create(oidc,tenant,"Review order",employeeId,deadline,oidcKey))
                .isInstanceOf(SecurityException.class);
            mvc.perform(write(post(tasksRoot),owner,ownerCsrf).content(newTask)).andExpect(status().isOk());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",
                Integer.class,tenant,oidcTask.id())).isEqualTo(1);
            org.assertj.core.api.Assertions.assertThatThrownBy(()->taskService.ownerRequeueForRecovery(oidc,tenant,oidcTask.id(),oidcTask.version(),"paired_recovery_denied"))
                .isInstanceOf(SecurityException.class);
        }

        // FAS Tasks FINAL.2B/F: ordinary assignment with live hierarchy and fresh replay admission.
        String ordinaryId=mapper.readTree(mvc.perform(write(post(tasksRoot),owner,ownerCsrf).content(newTask))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String ordinaryTask=tasksRoot+"/"+ordinaryId;
        String assignBody=mapper.writeValueAsString(java.util.Map.of("assigneeUserId",ownerId.toString(),
            "expectedVersion",0,"requestKey","fas_ordinary_assign"));
        var beforeOrdinaryAssign=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(put(ordinaryTask+"/assignee"),employee,employeeCsrf).content(assignBody))
            .andExpect(status().isForbidden());
        mvc.perform(write(put(ordinaryTask+"/assignee"),owner,ownerCsrf)
            .content(mapper.writeValueAsString(java.util.Map.of("assigneeUserId",employeeId.toString(),
                "expectedVersion",0,"requestKey","fas_ordinary_no_change"))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_NO_CHANGE"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeOrdinaryAssign,"Tasks ordinary assignment denials");
        mvc.perform(write(put(ordinaryTask+"/assignee"),owner,ownerCsrf).content(assignBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
            .andExpect(jsonPath("$.assigneeUserId").value(ownerId.toString()));
        var afterOrdinaryAssign=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(put(ordinaryTask+"/assignee"),owner,ownerCsrf).content(assignBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(write(put(ordinaryTask+"/assignee"),owner,ownerCsrf)
            .content(assignBody.replace(ownerId.toString(),employeeId.toString())))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_REQUEST_REPLAY_CONFLICT"));
        for(String deniedRead:java.util.List.of(ordinaryTask,ordinaryTask+"/history"))
            mvc.perform(get(deniedRead).secure(true).cookie(employee))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        for(int staleOrCurrent:java.util.List.of(0,1))
            mvc.perform(write(post(ordinaryTask+"/start"),employee,employeeCsrf)
                .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",staleOrCurrent,
                    "requestKey","fas_former_assignee_start"))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(get(ordinaryTask+"/history").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].action").value("ASSIGNED"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,afterOrdinaryAssign,"Tasks ordinary assignment replay and denied former assignee");

        // FAS Tasks FINAL.3: cancel the real CRM source, review, then reconcile explicitly.
        String linkedRoot=interaction+"/tasks";
        String pendingRoot=linkedRoot+"/pending-reconciliation";
        String pendingBody=followupBody.replace("journey_crm_followup_001","fas_reconcile_create_001");
        String workingBody=followupBody.replace("journey_crm_followup_001","fas_reconcile_create_002");
        String reconcileId=mapper.readTree(mvc.perform(write(post(linkedRoot),owner,ownerCsrf).content(pendingBody))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String workingId=mapper.readTree(mvc.perform(write(post(linkedRoot),owner,ownerCsrf).content(workingBody))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String reconcileRoute=linkedRoot+"/"+reconcileId+"/reconcile-cancelled";
        String reconcileBody="{\"expectedVersion\":0,\"requestKey\":\"fas_reconcile_cancel_001\"}";
        var beforeSourceCancel=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(get(pendingRoot).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(write(post(reconcileRoute),owner,ownerCsrf).content(reconcileBody))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_CRM_SOURCE_NOT_CANCELLED"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeSourceCancel,"Tasks reconciliation requires cancelled source");
        mvc.perform(write(post(interaction+"/cancel"),owner,ownerCsrf)
            .content("{\"expectedVersion\":1}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));
        var afterSourceCancel=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        if(NativeBusinessInvariantEvidence.postgres(jdbc)){
            assertThat(beforeSourceCancel).isNotNull();
            assertThat(afterSourceCancel).isNotNull();
            for(String table:java.util.List.of("crm.task_item","crm.task_event","crm.task_crm_followup"))
                assertThat(afterSourceCancel.fingerprints().get(table))
                    .containsExactlyElementsOf(beforeSourceCancel.fingerprints().get(table));
        }
        mvc.perform(write(post(linkedRoot),owner,ownerCsrf).content(pendingBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(reconcileId));
        mvc.perform(write(post(linkedRoot),owner,ownerCsrf)
            .content(pendingBody.replace("fas_reconcile_create_001","fas_closed_source_new")))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_CRM_INTERACTION_NOT_ACTIVE"));
        var pendingPage=mapper.readTree(mvc.perform(get(pendingRoot).secure(true).cookie(owner).param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
            .andReturn().getResponse().getContentAsString());
        String pendingFirst=pendingPage.get("items").get(0).get("taskId").asText();
        var pendingNext=mapper.readTree(mvc.perform(get(pendingRoot).secure(true).cookie(owner).param("limit","1")
            .param("afterTaskId",pendingPage.get("nextAfterTaskId").asText()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
            .andReturn().getResponse().getContentAsString());
        assertThat(java.util.List.of(pendingFirst,pendingNext.get("items").get(0).get("taskId").asText()))
            .containsExactlyInAnyOrder(reconcileId,workingId);
        mvc.perform(get(pendingRoot).secure(true).cookie(employee)).andExpect(status().isForbidden());
        mvc.perform(get(pendingRoot).secure(true).cookie(owner).param("limit","101")).andExpect(status().isBadRequest());
        mvc.perform(write(post(reconcileRoute),employee,employeeCsrf).content(reconcileBody))
            .andExpect(status().isForbidden());
        mvc.perform(write(post(linkedRoot+"/"+UUID.randomUUID()+"/reconcile-cancelled"),owner,ownerCsrf).content(reconcileBody))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_CRM_SOURCE_NOT_CANCELLED"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,afterSourceCancel,"Tasks cancelled source replay and rejected reconciliation");
        // An admitted owner in another real tenant sees no pending rows for the foreign source.
        var foreignBefore=NativeBusinessInvariantEvidence.capture(jdbc,secondTenant,false);
        String foreignLinked=secondRoot+"/crm/interactions/"+interactionId+"/tasks";
        mvc.perform(get(foreignLinked+"/pending-reconciliation").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(write(post(foreignLinked+"/"+reconcileId+"/reconcile-cancelled"),owner,ownerCsrf).content(reconcileBody))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_CRM_SOURCE_NOT_CANCELLED"));
        mvc.perform(get(secondRoot+"/tasks/"+reconcileId+"/crm-link").secure(true).cookie(owner))
            .andExpect(status().isForbidden());
        mvc.perform(write(post(linkedRoot+"/"+ordinaryId+"/reconcile-cancelled"),owner,ownerCsrf).content(reconcileBody))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_CRM_SOURCE_NOT_CANCELLED"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,foreignBefore,"CRM foreign admitted tenant");
        NativeBusinessInvariantEvidence.unchanged(jdbc,afterSourceCancel,"CRM foreign source and unrelated existing task");
        mvc.perform(write(post(tasksRoot+"/"+workingId+"/start"),employee,employeeCsrf)
            .content("{\"expectedVersion\":0,\"requestKey\":\"fas_closed_source_start\"}"))
            .andExpect(status().isOk());
        mvc.perform(write(post(tasksRoot+"/"+workingId+"/complete"),employee,employeeCsrf)
            .content("{\"expectedVersion\":1,\"requestKey\":\"fas_closed_source_complete\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("COMPLETED"));
        mvc.perform(write(post(reconcileRoute),owner,ownerCsrf).content(reconcileBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("CANCELLED"))
            .andExpect(jsonPath("$.version").value(1));
        var afterReconcile=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(post(reconcileRoute),owner,ownerCsrf).content(reconcileBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(get(pendingRoot).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(tasksRoot+"/"+reconcileId+"/history").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].reasonCode").value("SOURCE_CANCELLED"));
        mvc.perform(get(tasksRoot+"/"+followupId).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("COMPLETED"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,afterReconcile,"Tasks reconciliation replay and immutable history");
        for(String permission:java.util.List.of("TASK_MANAGE","CRM_READ")){
            String grant=root+"/roles/"+managerRole+"/permissions/"+permission;
            mvc.perform(write(delete(grant),owner,ownerCsrf)).andExpect(status().isNoContent());
            try{
                var revoked=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
                mvc.perform(get(pendingRoot).secure(true).cookie(owner))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
                mvc.perform(write(post(reconcileRoute),owner,ownerCsrf).content(reconcileBody))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
                NativeBusinessInvariantEvidence.unchanged(jdbc,revoked,"CRM reconciliation revoked "+permission);
            }finally{
                mvc.perform(write(put(grant),owner,ownerCsrf)).andExpect(status().isNoContent());
            }
        }
        mvc.perform(write(post(reconcileRoute),owner,ownerCsrf).content(reconcileBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        if(Boolean.getBoolean("rm.radar.r5.native")){
            assertRadarProjectionVersions(tenant);
            assertThat(jdbc.queryForObject("""
                SELECT completion_structural_code FROM crm.task_timing_projection
                WHERE tenant_id=? AND task_id=? AND generation=1
                """,String.class,tenant,UUID.fromString(followupId))).isEqualTo("VALID");
            assertThat(jdbc.queryForObject("""
                SELECT completion_structural_code FROM crm.task_timing_projection
                WHERE tenant_id=? AND task_id=? AND generation=1
                """,String.class,tenant,UUID.fromString(reconcileId))).isEqualTo("NOT_APPLICABLE");
        }
        // BSR-TASK-02: real CRM source cancellation and linked task commands,
        // with both committed orders on PostgreSQL. Use the same admitted owner
        // to exercise the shared authorization fence, not an artificial SQL lock.
        if(NativeBusinessInvariantEvidence.postgres(jdbc)){
            for(boolean assignCommand:java.util.List.of(false,true)){
                for(boolean crmFirst:java.util.List.of(false,true)){
                    String variant="bsr_t02_"+(assignCommand?"assign":"complete")+"_"+(crmFirst?"crm_first":"task_first");
                    UUID source=UUID.fromString(mapper.readTree(mvc.perform(write(post(interactions),owner,ownerCsrf)
                        .content(interactionBody.replace("offboard_crm_001",variant+"_crm")))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(0))
                        .andReturn().getResponse().getContentAsString()).get("id").asText());
                    String sourcePath=interactions+"/"+source;
                    String assignee=assignCommand?employeeId.toString():ownerId.toString();
                    String linkedBody=mapper.writeValueAsString(java.util.Map.of("title","Review order",
                        "assigneeUserId",assignee,"dueAt",due,"requestKey",variant+"_create"));
                    UUID task=UUID.fromString(mapper.readTree(mvc.perform(write(post(sourcePath+"/tasks"),owner,ownerCsrf)
                        .content(linkedBody)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0))
                        .andReturn().getResponse().getContentAsString()).get("id").asText());
                    String target=tasksRoot+"/"+task;
                    if(!assignCommand)
                        mvc.perform(write(post(target+"/start"),owner,ownerCsrf)
                            .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",0,"requestKey",variant+"_start"))))
                            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
                    long expected=assignCommand?0L:1L;
                    String state=assignCommand?"OPEN":"COMPLETED";
                    String action=assignCommand?"ASSIGNED":"COMPLETED";
                    String body=assignCommand
                        ?mapper.writeValueAsString(java.util.Map.of("expectedVersion",expected,"requestKey",variant+"_command",
                            "assigneeUserId",ownerId.toString()))
                        :mapper.writeValueAsString(java.util.Map.of("expectedVersion",expected,"requestKey",variant+"_command"));
                    java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> cancelSource=()->
                        mvc.perform(write(post(sourcePath+"/cancel"),owner,ownerCsrf)
                            .content("{\"expectedVersion\":0}")).andExpect(status().isOk())
                            .andExpect(jsonPath("$.status").value("CANCELLED")).andReturn();
                    java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> taskCommand=()->
                        mvc.perform(write(assignCommand?put(target+"/assignee"):post(target+"/complete"),owner,ownerCsrf)
                            .content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.state").value(state))
                            .andExpect(jsonPath("$.version").value((int)(expected+1))).andReturn();
                    var raceResult=crmFirst?orderedNativeHttpRace(cancelSource,taskCommand,false)
                        :orderedNativeHttpRace(taskCommand,cancelSource,false);
                    assertThat(raceResult.getResponse().getStatus()).isEqualTo(200);
                    assertThat(jdbc.queryForObject("SELECT status FROM crm.customer_interaction WHERE tenant_id=? AND id=?",
                        String.class,tenant,source)).isEqualTo("CANCELLED");
                    assertThat(jdbc.queryForObject("SELECT row_version FROM crm.customer_interaction WHERE tenant_id=? AND id=?",
                        Long.class,tenant,source)).isEqualTo(1L);
                    UUID cancellationEvent=jdbc.queryForObject("""
                        SELECT id FROM crm.customer_interaction_event WHERE tenant_id=? AND interaction_id=?
                          AND action_code='CANCELLED' AND previous_version=0 AND new_version=1
                        """,UUID.class,tenant,source);
                    assertThat(cancellationEvent).isNotNull();
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.customer_interaction_event WHERE tenant_id=? AND interaction_id=?",
                        Long.class,tenant,source)).isEqualTo(2L);
                    assertThat(jdbc.queryForObject("SELECT status FROM crm.task_item WHERE tenant_id=? AND id=?",
                        String.class,tenant,task)).isEqualTo(state);
                    assertThat(jdbc.queryForObject("SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?",
                        Long.class,tenant,task)).isEqualTo(expected+1);
                    assertThat(jdbc.queryForObject("SELECT assignee_user_id FROM crm.task_item WHERE tenant_id=? AND id=?",
                        UUID.class,tenant,task)).isEqualTo(ownerId);
                    assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=? AND action_code=?
                          AND request_key=? AND new_version=?
                        """,Long.class,tenant,task,action,variant+"_command",expected+1)).isEqualTo(1L);
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?",
                        Long.class,tenant,task)).isEqualTo(expected+2);
                    assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM crm.task_crm_followup WHERE tenant_id=? AND task_id=? AND interaction_id=?
                        """,Long.class,tenant,task,source)).isEqualTo(1L);
                    var stable=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
                    taskCommand.call();
                    mvc.perform(write(post(sourcePath+"/cancel"),owner,ownerCsrf)
                        .content("{\"expectedVersion\":0}")).andExpect(status().isConflict());
                    mvc.perform(get(target+"/crm-link").secure(true).cookie(owner)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.interactionId").value(source.toString()));
                    NativeBusinessInvariantEvidence.unchanged(jdbc,stable,"BSR-TASK-02 committed replay "+variant);
                    assertThat(jdbc.queryForObject("""
                        SELECT id FROM crm.customer_interaction_event WHERE tenant_id=? AND interaction_id=?
                          AND action_code='CANCELLED'
                        """,UUID.class,tenant,source)).isEqualTo(cancellationEvent);
                    System.out.println("BSR_TASK_02_COMMIT_ORDER "+variant+" PASS");
                }
            }
        }
        // F2.2A/B: actual employee commands commit before waiting offboard.
        if(NativeBusinessInvariantEvidence.postgres(jdbc)){
            UUID xdRaceTask=UUID.fromString(mapper.readTree(mvc.perform(write(post(tasksRoot),owner,ownerCsrf)
                .content(creation.replace("offboard_task_001","xd_second_offboard_task")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText());
            UUID xdRaceCrm=UUID.fromString(mapper.readTree(mvc.perform(write(post(interactions),owner,ownerCsrf)
                .content(interactionBody.replace("offboard_crm_001","xd_second_offboard_crm")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText());
            long xdMemberVersion=jdbc.queryForObject("""
                SELECT m.row_version FROM public.iam_org_membership m JOIN public.iam_workspace w
                ON w.organization_id=m.organization_id WHERE w.id=? AND m.user_id=? AND m.status='ACTIVE'
                """,Long.class,tenant,employeeId);
            String xdTaskStart="{\"expectedVersion\":0,\"requestKey\":\"xd_business_first_start\"}";
            String xdCrmComplete="{\"expectedVersion\":0}";
            String xdOffboard="{\"expectedVersion\":"+xdMemberVersion+"}";
            var xdSeparated=orderedNativeHttpRace(()->{
                mvc.perform(write(post(tasksRoot+"/"+xdRaceTask+"/start"),employee,employeeCsrf)
                    .content(xdTaskStart)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
                return mvc.perform(write(post(interactions+"/"+xdRaceCrm+"/complete"),employee,employeeCsrf)
                    .content(xdCrmComplete)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED")).andReturn();
            },()->mvc.perform(write(post(member+"/offboard"),owner,ownerCsrf)
                .content(xdOffboard)).andReturn(),false);
            assertThat(xdSeparated.getResponse().getStatus()).isEqualTo(200);
            assertThat(jdbc.queryForObject("""
                SELECT m.row_version FROM public.iam_org_membership m JOIN public.iam_workspace w
                ON w.organization_id=m.organization_id WHERE w.id=? AND m.user_id=? AND m.status='LEFT'
                """,Long.class,tenant,employeeId)).isEqualTo(xdMemberVersion+1);
            assertThat(jdbc.queryForObject("SELECT status FROM crm.task_item WHERE tenant_id=? AND id=?",
                String.class,tenant,xdRaceTask)).isEqualTo("IN_PROGRESS");
            assertThat(jdbc.queryForObject("SELECT status FROM crm.customer_interaction WHERE tenant_id=? AND id=?",
                String.class,tenant,xdRaceCrm)).isEqualTo("COMPLETED");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=? AND action_code='STARTED'",
                Integer.class,tenant,xdRaceTask)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.customer_interaction_event WHERE tenant_id=? AND interaction_id=? AND action_code='COMPLETED'",
                Integer.class,tenant,xdRaceCrm)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",
                Integer.class,tenant,employeeId)).isZero();
            var xdAfterOffboard=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
            mvc.perform(write(post(tasksRoot+"/"+xdRaceTask+"/start"),employee,employeeCsrf)
                .content(xdTaskStart)).andExpect(status().isForbidden());
            mvc.perform(write(post(interactions+"/"+xdRaceCrm+"/complete"),employee,employeeCsrf)
                .content(xdCrmComplete)).andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,xdAfterOffboard,"business-first commits survive offboard; stale commands denied");
        }
        if(Boolean.getBoolean("rm.radar.r5.native")){
            assertRadarProjectionVersions(tenant);
            System.out.println("RADAR_R5_NATIVE_LIFECYCLE projection-enabled PASS");
        }
    }

    private void assertRecoveryCommandGrantFence(UUID tenant,UUID taskId,String route,boolean assignment,
            String body,String state,String action,long version,String key,Cookie owner,Cookie csrf,String grantRoot) throws Exception {
        assertThat(jdbc.queryForObject("SELECT status FROM crm.task_item WHERE tenant_id=? AND id=?",
            String.class,tenant,taskId)).isEqualTo(state);
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?",
            Long.class,tenant,taskId)).isEqualTo(version);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
                AND request_key=? AND action_code=? AND new_version=?
            """,Long.class,tenant,taskId,key,action,version)).isEqualTo(1L);
        for(String permission:java.util.List.of("TASK_MANAGE","TASK_READ")){
            String grant=grantRoot+permission;
            mvc.perform(write(delete(grant),owner,csrf)).andExpect(status().isNoContent());
            try{
                var revoked=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
                mvc.perform(write(assignment?put(route):post(route),owner,csrf).content(body))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
                NativeBusinessInvariantEvidence.unchanged(jdbc,revoked,"Tasks recovery revoked "+permission+" "+route);
            }finally{
                mvc.perform(write(put(grant),owner,csrf)).andExpect(status().isNoContent());
            }
        }
        var restored=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(assignment?put(route):post(route),owner,csrf).content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value(state))
            .andExpect(jsonPath("$.version").value(version));
        NativeBusinessInvariantEvidence.unchanged(jdbc,restored,"Tasks recovery restored exact replay");
    }

    private void assertManagementReadGrantFence(UUID tenant,String recovery,String managerList,String queue,
            String overdue,String from,String to,Cookie owner,Cookie csrf,String grantRoot) throws Exception {
        for(String permission:java.util.List.of("TASK_MANAGE","TASK_READ")){
            String grant=grantRoot+permission;
            mvc.perform(write(delete(grant),owner,csrf)).andExpect(status().isNoContent());
            try{
                var revoked=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
                for(String path:java.util.List.of(recovery,managerList,queue))
                    mvc.perform(get(path).secure(true).cookie(owner))
                        .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
                mvc.perform(get(overdue).secure(true).cookie(owner).param("dateFrom",from).param("dateTo",to))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
                NativeBusinessInvariantEvidence.unchanged(jdbc,revoked,"Tasks managed reads revoked "+permission);
            }finally{
                mvc.perform(write(put(grant),owner,csrf)).andExpect(status().isNoContent());
            }
        }
    }

    // Called immediately after each committed transition, before its receipt is superseded.
    private void assertTaskTransitionReplayAndRevocation(UUID tenant,UUID id,String taskPath,
            String operation,String action,String state,long previous,String key,Cookie actor,Cookie actorCsrf,
            Cookie owner,Cookie ownerCsrf,String grant) throws Exception {
        var mapper=new tools.jackson.databind.ObjectMapper();
        String route=taskPath+"/"+operation;
        String body=mapper.writeValueAsString(java.util.Map.of("expectedVersion",previous,"requestKey",key));
        String changed=mapper.writeValueAsString(java.util.Map.of("expectedVersion",previous+1,"requestKey",key));
        String stale=mapper.writeValueAsString(java.util.Map.of("expectedVersion",previous,"requestKey",key+"_stale"));
        var committed=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(post(route),actor,actorCsrf).content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value(state))
            .andExpect(jsonPath("$.version").value(previous+1));
        mvc.perform(write(post(route),actor,actorCsrf).content(changed))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_REQUEST_REPLAY_CONFLICT"));
        mvc.perform(write(post(route),actor,actorCsrf).content(stale))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TASK_STALE_VERSION"));
        assertThat(jdbc.queryForObject("SELECT status FROM crm.task_item WHERE tenant_id=? AND id=?",
            String.class,tenant,id)).isEqualTo(state);
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.task_item WHERE tenant_id=? AND id=?",
            Long.class,tenant,id)).isEqualTo(previous+1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_event WHERE tenant_id=? AND task_id=?
              AND action_code=? AND request_key=? AND previous_version=? AND new_version=?
            """,Long.class,tenant,id,action,key,previous,previous+1)).isEqualTo(1L);
        NativeBusinessInvariantEvidence.unchanged(jdbc,committed,"Tasks "+operation+" replay/conflict");
        mvc.perform(write(delete(grant),owner,ownerCsrf)).andExpect(status().isNoContent());
        try{
            var revoked=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
            for(String denied:java.util.List.of(body,changed,stale))
                mvc.perform(write(post(route),actor,actorCsrf).content(denied))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,revoked,"Tasks "+operation+" revoked authority");
        }finally{
            mvc.perform(write(put(grant),owner,ownerCsrf)).andExpect(status().isNoContent());
        }
        var restored=NativeBusinessInvariantEvidence.capture(jdbc,tenant,false);
        mvc.perform(write(post(route),actor,actorCsrf).content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value(state))
            .andExpect(jsonPath("$.version").value(previous+1));
        NativeBusinessInvariantEvidence.unchanged(jdbc,restored,"Tasks "+operation+" restored replay");
    }

    private void assertRadarProjectionVersions(UUID tenant) throws Exception {
        assertThat(NativeBusinessInvariantEvidence.postgres(jdbc)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.task_item WHERE tenant_id=?",Long.class,tenant)).isPositive();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.task_item t LEFT JOIN crm.task_timing_projection p
              ON p.tenant_id=t.tenant_id AND p.task_id=t.id AND p.generation=1
            WHERE t.tenant_id=? AND (p.task_id IS NULL OR p.source_version<>t.row_version
                OR p.policy_version<>'TASK_TIMELINESS_V1')
            """,Long.class,tenant)).isZero();
    }

    @Test void readyPickerOffboardingAndRehireUseNativeHttp() throws Exception {
        assertPickerOffboardingAndRehire(false,false);
    }

    @Test void reversePickerOffboardingAndRehireUseNativeHttp() throws Exception {
        assertPickerOffboardingAndRehire(true,false);
    }

    @Test void buyerChangeReversePickerOffboardingAndRehireUseNativeHttp() throws Exception {
        assertPickerOffboardingAndRehire(true,true);
    }

    private long fasPickingRecoveryHttp(UUID tenant,UUID warehouse,UUID order,UUID line,UUID item,UUID ownerId,
            Cookie owner,Cookie oc,Cookie employee,Cookie ec,Cookie buyer,Cookie bc,String kato,String picking,String ref,long v) throws Exception {
        var mapper=new tools.jackson.databind.ObjectMapper();
        String prefix="/api/v1/tenants/"+tenant, ex=picking+"/exceptions", current=ex+"/current";
        UUID other=UUID.fromString(mapper.readTree(mvc.perform(write(post(prefix+"/organization/locations"),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("type","WAREHOUSE","name","Picking audit secondary","katoCode",kato,"addressLine","Secondary warehouse"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());
        mvc.perform(write(put(prefix+"/iam/warehouses/"+other+"/staff/"+ownerId),owner,oc)).andExpect(status().isNoContent());
        String foreign=current.replace(warehouse.toString(),other.toString());
        var before=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(get(current).secure(true).cookie(owner)).andExpect(status().isNotFound());
        mvc.perform(get(foreign).secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(get(foreign.replace(order.toString(),UUID.randomUUID().toString())).secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(get(current).secure(true).cookie(buyer)).andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,before,"FE-PICK-001 incident read isolation");
        var balances=jdbc.queryForList("SELECT on_hand,reserved,row_version FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",tenant,warehouse,item);
        var reserves=jdbc.queryForList("SELECT * FROM crm.inv_stock_reservation WHERE tenant_id=? AND order_id=? ORDER BY order_line_id",tenant,order);
        int gen=jdbc.queryForObject("SELECT picking_generation FROM crm.sales_order WHERE tenant_id=? AND id=?",Integer.class,tenant,order);
        int moves=jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=?",Integer.class,tenant);
        String damage=mapper.writeValueAsString(java.util.Map.of("reason","DAMAGED_ITEM","lineId",line,"expectedVersion",v,"requestKey","fas_pick_damage"));
        mvc.perform(write(post(ex),employee,ec).content(damage)).andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(++v));
        String incident=mapper.readTree(mvc.perform(get(current).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.reason").value("DAMAGED_ITEM")).andReturn().getResponse().getContentAsString()).get("id").asText();
        var held=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(write(post(ex),employee,ec).content(damage)).andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(v));
        mvc.perform(get(foreign).secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(write(post(ex+"/"+incident+"/resolve-physical"),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("verifiedQuantity",1,"expectedVersion",v,"requestKey","fas_pick_bad_qty")))).andExpect(status().isBadRequest());
        mvc.perform(write(post("/api/v1/buyer/orders/by-qr/"+ref+"/pickup-proof"),buyer,bc)
            .content("{\"requestKey\":\"fas_pick_held_proof\"}")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PREPARATION_EXCEPTION_OPEN"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,held,"held picking denials and replay");
        String resolve=mapper.writeValueAsString(java.util.Map.of("verifiedQuantity",2,"expectedVersion",v,"requestKey","fas_pick_resolve"));
        mvc.perform(write(post(ex+"/"+incident+"/resolve-physical"),owner,oc).content(resolve)).andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(++v));
        mvc.perform(write(post(ex+"/"+incident+"/resolve-physical"),owner,oc).content(resolve)).andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(v));
        mvc.perform(write(post(ex),employee,ec).content(mapper.writeValueAsString(java.util.Map.of("reason","INTERRUPTED","expectedVersion",v,"requestKey","fas_pick_interrupt"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(++v));
        String hold=mapper.readTree(mvc.perform(get(current).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.reason").value("INTERRUPTED")).andReturn().getResponse().getContentAsString()).get("id").asText();
        var beforeRepack=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(write(post(ex+"/"+hold+"/restart"),owner,oc).content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",v,"requestKey","fas_pick_incomplete"))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REPACK_RETURN_INCOMPLETE"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeRepack,"restart before physical return");
        String repack=mapper.writeValueAsString(java.util.Map.of("itemId",item,"quantity",2,"expectedVersion",v,"requestKey","fas_pick_repack"));
        mvc.perform(write(post(ex+"/"+hold+"/repack/"+line),owner,oc).content(repack)).andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(++v));
        mvc.perform(write(post(ex+"/"+hold+"/repack/"+line),owner,oc).content(repack)).andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(v));
        String restart=mapper.writeValueAsString(java.util.Map.of("expectedVersion",v,"requestKey","fas_pick_restart"));
        mvc.perform(write(post(ex+"/"+hold+"/restart"),owner,oc).content(restart)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PREPARING")).andExpect(jsonPath("$.rowVersion").value(++v));
        mvc.perform(write(post(ex+"/"+hold+"/restart"),owner,oc).content(restart)).andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(v));
        mvc.perform(get(picking).secure(true).cookie(employee)).andExpect(status().isOk()).andExpect(jsonPath("$.work.generation").value(gen+1))
            .andExpect(jsonPath("$.lines[0].picked").value(false)).andExpect(jsonPath("$.lines[0].reversePicked").value(false));
        mvc.perform(write(post(picking+"/ready"),employee,ec).content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",v,"requestKey","fas_pick_old_gen"))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PICKING_INCOMPLETE"));
        mvc.perform(write(post(picking+"/lines/"+line+"/confirm"),employee,ec).content(mapper.writeValueAsString(java.util.Map.of("quantity",2,"expectedVersion",v,"requestKey","fas_pick_new_gen"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(++v));
        mvc.perform(write(post(picking+"/ready"),employee,ec).content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",v,"requestKey","fas_pick_new_ready"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("READY_FOR_PICKUP")).andExpect(jsonPath("$.rowVersion").value(++v));
        mvc.perform(write(post("/api/v1/buyer/orders/by-qr/"+ref+"/request-change"),buyer,bc).content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",v,"requestKey","fas_pick_change"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(++v));
        String change=mapper.readTree(mvc.perform(get(current).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.reason").value("BUYER_CHANGE")).andReturn().getResponse().getContentAsString()).get("id").asText();
        String decline=mapper.writeValueAsString(java.util.Map.of("expectedVersion",v,"requestKey","fas_pick_decline"));
        mvc.perform(write(post(ex+"/"+change+"/decline-buyer-change"),owner,oc).content(decline)).andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(++v));
        mvc.perform(write(post(ex+"/"+change+"/decline-buyer-change"),owner,oc).content(decline)).andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(v));
        mvc.perform(get(current).secure(true).cookie(owner)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT picking_generation FROM crm.sales_order WHERE tenant_id=? AND id=?",Integer.class,tenant,order)).isEqualTo(gen+1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_order_pick_confirmation WHERE tenant_id=? AND order_id=?",Integer.class,tenant,order)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_reverse_pick_line WHERE tenant_id=? AND order_id=?",Integer.class,tenant,order)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_preparation_exception WHERE tenant_id=? AND order_id=? AND active_order_id IS NOT NULL",Integer.class,tenant,order)).isZero();
        assertThat(jdbc.queryForList("SELECT on_hand,reserved,row_version FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",tenant,warehouse,item)).isEqualTo(balances);
        assertThat(jdbc.queryForList("SELECT * FROM crm.inv_stock_reservation WHERE tenant_id=? AND order_id=? ORDER BY order_line_id",tenant,order)).isEqualTo(reserves);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(moves);
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.sales_order WHERE tenant_id=? AND id=?",Long.class,tenant,order)).isEqualTo(v);
        return v;
    }

    @Test void returnQuarantineRestockUsesNativeHttp() throws Exception {
        assertPickerOffboardingAndRehire(false,false,true);
    }

    private void assertPickerOffboardingAndRehire(boolean reverse,boolean buyerChange) throws Exception {
        assertPickerOffboardingAndRehire(reverse,buyerChange,false);
    }

    @Test void xdCommittedPickingDriftBlocksActivationPg() throws Exception {
        w3Postgres17();
        assertPickerOffboardingAndRehire(false,false,false,true);
    }

    private void assertPickerOffboardingAndRehire(boolean reverse,boolean buyerChange,boolean quarantineRestock) throws Exception {
        assertPickerOffboardingAndRehire(reverse,buyerChange,quarantineRestock,false);
    }

    private void assertPickerOffboardingAndRehire(boolean reverse,boolean buyerChange,boolean quarantineRestock,boolean committedDrift) throws Exception {
        Cookie owner=registeredSession(committedDrift?"198.51.100.60":quarantineRestock?"192.0.2.151":buyerChange?"192.0.2.77":reverse?"192.0.2.74":"192.0.2.71"),
            employee=registeredSession(committedDrift?"198.51.100.61":quarantineRestock?"192.0.2.152":buyerChange?"192.0.2.78":reverse?"192.0.2.75":"192.0.2.72"),
            buyer=registeredSession(committedDrift?"198.51.100.62":quarantineRestock?"192.0.2.153":buyerChange?"192.0.2.79":reverse?"192.0.2.76":"192.0.2.73");
        Cookie oc=csrfCookie(),ec=csrfCookie(),bc=csrfCookie();
        var mapper=new tools.jackson.databind.ObjectMapper();
        UUID tenant=UUID.randomUUID();
        String prefix="/api/v1/tenants/"+tenant, root=prefix+"/iam";
        UUID ownerId=UUID.fromString(mapper.readTree(mvc.perform(write(post("/api/v1/iam/me/tenants"),owner,oc)
            .content("{\"tenantId\":\""+tenant+"\",\"legalName\":\"QR Recovery LLP\",\"displayName\":\"QR Recovery\",\"countryCode\":\"KZ\",\"additional\":false}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("ownerUserId").asText());
        String code=mapper.readTree(mvc.perform(write(post("/api/v1/iam/me/invitation-code"),employee,ec)
            .content("{\"tenantId\":\""+tenant+"\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("token").asText();
        UUID employeeId=UUID.fromString(mapper.readTree(mvc.perform(write(post(root+"/invitations/redeem-code"),owner,oc)
            .content("{\"token\":\""+code+"\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("userId").asText());
        mvc.perform(write(post(root+"/invitations/accept"),employee,ec)).andExpect(status().isOk());
        String role=mapper.readTree(mvc.perform(write(post(root+"/roles"),owner,oc)
            .content("{\"code\":\"QR_RECOVERY\",\"displayName\":\"QR recovery\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("id").asText();
        for(String permission:java.util.List.of("ORGANIZATION_LOCATION_READ","ORGANIZATION_LOCATION_WRITE","CATALOG_READ","CATALOG_WRITE","CATALOG_PRICE_MANAGE",
                "CATALOG_PUBLISH","STOREFRONT_OFFER_MANAGE","STOREFRONT_OFFER_PUBLISH","INVENTORY_RECEIVE",
                "SALES_ORDER_READ","SALES_ORDER_CONFIRM","INVENTORY_RESERVE","INVENTORY_STOCK_READ","INVENTORY_ADJUST",
                "SALES_ORDER_CANCEL","INVENTORY_RELEASE","SALES_ORDER_FULFILL","INVENTORY_FULFILL","SALES_PROPOSAL_RESPOND",
                "SALES_ORDER_CREATE","CRM_WRITE","CRM_PII_READ","SALES_PACKAGING_MANAGE",
                "SALES_RETURN_REVIEW","SALES_RETURN_RECEIVE","SALES_RETURN_INSPECT","SALES_RETURN_POST"))
            mvc.perform(write(put(root+"/roles/"+role+"/permissions/"+permission),owner,oc)).andExpect(status().isNoContent());
        mvc.perform(write(put(root+"/roles/"+role+"/own-working-role"),owner,oc)).andExpect(status().isNoContent());
        mvc.perform(write(put(root+"/roles/"+role+"/members/"+employeeId),owner,oc)).andExpect(status().isNoContent());

        // Build commercial state through Native REST; the public projection query remains a service read fixture.
        mvc.perform(write(post(prefix+"/organization/currency-policy/initialize"),owner,oc))
            .andExpect(status().isOk());
        mvc.perform(write(post(root+"/readiness/prepare"),owner,oc))
            .andExpect(status().isOk()).andExpect(jsonPath("$.kmsReady").value(true));
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        var warehouseJson=mapper.readTree(mvc.perform(write(post(prefix+"/organization/locations"),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("type","WAREHOUSE","name","QR stock",
                "katoCode",kato,"addressLine","QR stock address"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        UUID warehouse=UUID.fromString(warehouseJson.get("id").asText());
        String scope=root+"/warehouses/"+warehouse+"/staff/";
        mvc.perform(write(put(scope+ownerId),owner,oc)).andExpect(status().isNoContent());
        mvc.perform(write(put(scope+employeeId),owner,oc)).andExpect(status().isNoContent());
        String catalogRoot=prefix+"/catalog/items";
        var draft=mapper.readTree(mvc.perform(write(post(catalogRoot),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("sku","QR-"+UUID.randomUUID(),"kind","PRODUCT","locale","ru","sourceName","QR item"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        UUID itemId=UUID.fromString(draft.get("id").asText());
        String itemPath=catalogRoot+"/"+itemId;
        // Existing Catalog lifecycle: frontend can recover from expected state conflicts.
        mvc.perform(write(post(itemPath+"/publish"),owner,oc).content("{\"expectedVersion\":0}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATALOG_PUBLICATION_PREREQUISITE"));
        mvc.perform(write(put(itemPath+"/model"),owner,oc).content("{\"modelCode\":\"QR-MODEL\",\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(1));
        mvc.perform(write(put(itemPath+"/translation"),owner,oc)
            .content("{\"locale\":\"ru\",\"name\":\"Stale name\",\"expectedVersion\":0}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATALOG_STALE_VERSION"));
        mvc.perform(write(put(itemPath+"/translation"),owner,oc)
            .content("{\"locale\":\"ru\",\"name\":\"QR item\",\"expectedVersion\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(2));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item_event WHERE tenant_id=? AND item_id=?",
            Integer.class,tenant,itemId)).isEqualTo(3);
        var priced=mapper.readTree(mvc.perform(write(post(itemPath+"/prices"),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("amount",new java.math.BigDecimal("100.0000"),"currency","KZT",
                "validFrom",java.time.Instant.now().minusSeconds(100).toString(),"expectedVersion",2))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        mvc.perform(write(post(itemPath+"/publish"),owner,oc)
            .content("{\"expectedVersion\":"+priced.get("rowVersion").asLong()+"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PUBLISHED"));
        long publishedCatalogVersion=priced.get("rowVersion").asLong()+1;
        mvc.perform(write(put(itemPath+"/model"),owner,oc)
            .content("{\"modelCode\":\"DENIED\",\"expectedVersion\":"+publishedCatalogVersion+"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATALOG_ITEM_NOT_DRAFT"));
        mvc.perform(get(itemPath+"/history").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(5));
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.cat_item WHERE tenant_id=? AND id=?",
            Long.class,tenant,itemId)).isEqualTo(publishedCatalogVersion);
        // A fresh UI must rediscover the published item, not retain a create response.
        mvc.perform(get(catalogRoot).secure(true).cookie(owner)
                .param("sku",draft.get("sku").asText()).param("state","PUBLISHED").param("size","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.items[0].id").value(itemId.toString()));
        mvc.perform(get(itemPath).secure(true).cookie(owner).param("asOf",java.time.Instant.now().toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.item.id").value(itemId.toString()))
            .andExpect(jsonPath("$.effectivePrice.currency").value("KZT"))
            .andExpect(jsonPath("$.effectivePrice.amount").value(100.0));
        mvc.perform(get(itemPath+"/prices").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(catalogRoot).secure(true).cookie(buyer)).andExpect(status().isForbidden());
        mvc.perform(get(itemPath).secure(true).cookie(buyer).param("asOf",java.time.Instant.now().toString()))
            .andExpect(status().isForbidden());
        String groupRoot=prefix+"/catalog/groups";
        String assignmentPath=groupRoot+"/items/"+itemId+"/assignment";
        mvc.perform(get(groupRoot).secure(true).cookie(owner).param("kind","PRODUCT"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(assignmentPath).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(0));
        var group=mapper.readTree(mvc.perform(write(post(groupRoot),owner,oc)
            .content("{\"kind\":\"PRODUCT\",\"code\":\"QR_GROUP\",\"label\":\"QR group\",\"expectedRevision\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
            .andReturn().getResponse().getContentAsString());
        UUID groupId=UUID.fromString(group.get("id").asText());
        mvc.perform(write(put(groupRoot+"/items/"+itemId+"/assignment"),owner,oc)
            .content("{\"groupId\":\""+groupId+"\",\"expectedRevision\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.groupId").value(groupId.toString()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_group_assignment WHERE tenant_id=? AND item_id=? AND group_id=? AND revision=1",
            Integer.class,tenant,itemId,groupId)).isEqualTo(1);
        var child=mapper.readTree(mvc.perform(write(post(groupRoot),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("kind","PRODUCT","code","QR_CHILD",
                "label","QR child","parentId",groupId,"expectedRevision",0))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var newer=mapper.readTree(mvc.perform(write(post(groupRoot),owner,oc)
            .content("{\"kind\":\"PRODUCT\",\"code\":\"QR_GROUP\",\"label\":\"Updated group\",\"expectedRevision\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2))
            .andReturn().getResponse().getContentAsString());
        UUID newerId=UUID.fromString(newer.get("id").asText());
        mvc.perform(write(post(groupRoot),owner,oc)
            .content("{\"kind\":\"PRODUCT\",\"code\":\"QR_GROUP\",\"label\":\"Stale\",\"expectedRevision\":1}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CAT_GROUP_STALE_REVISION"));
        mvc.perform(get(groupRoot).secure(true).cookie(owner).param("kind","PRODUCT").param("size","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
            .andExpect(jsonPath("$.items[0].id").value(child.get("id").asText()))
            .andExpect(jsonPath("$.items[0].parentId").value(groupId.toString()));
        mvc.perform(get(groupRoot).secure(true).cookie(owner).param("kind","PRODUCT").param("currentOnly","false"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get(groupRoot).secure(true).cookie(owner).param("kind","PRODUCT").param("page","99"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
            .andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(groupRoot+"/"+groupId).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
        mvc.perform(write(put(assignmentPath),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("groupId",newerId,"expectedRevision",1))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2));
        mvc.perform(write(put(assignmentPath),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("groupId",groupId,"expectedRevision",1))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CAT_ASSIGNMENT_STALE_REVISION"));
        mvc.perform(get(assignmentPath).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.groupId").value(newerId.toString()));
        mvc.perform(get(assignmentPath).secure(true).cookie(owner).param("revision","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.groupId").value(groupId.toString()));
        mvc.perform(get(itemPath).secure(true).cookie(owner).param("asOf",java.time.Instant.now().toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.groupAssignment.revision").value(2))
            .andExpect(jsonPath("$.groupAssignment.groupId").value(newerId.toString()));
        mvc.perform(get(groupRoot).secure(true).cookie(owner).param("kind","PRODUCT").param("size","0"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(assignmentPath).secure(true).cookie(owner).param("revision","99"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(groupRoot).secure(true).cookie(buyer).param("kind","PRODUCT"))
            .andExpect(status().isForbidden());
        mvc.perform(get(groupRoot+"/"+groupId).secure(true).cookie(buyer)).andExpect(status().isForbidden());
        mvc.perform(get(assignmentPath).secure(true).cookie(buyer)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_group_node WHERE tenant_id=? AND kind='PRODUCT'",
            Integer.class,tenant)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_group_assignment WHERE tenant_id=? AND item_id=?",
            Integer.class,tenant,itemId)).isEqualTo(2);
        String storeRoot=prefix+"/storefront";
        mvc.perform(get(storeRoot).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(content().json("[]"));
        mvc.perform(get(storeRoot+"/offers").secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(storeRoot).secure(true).cookie(buyer)).andExpect(status().isForbidden());
        mvc.perform(get(storeRoot+"/offers").secure(true).cookie(buyer)).andExpect(status().isForbidden());
        var store=mapper.readTree(mvc.perform(write(post(storeRoot),owner,oc)
            .content("{\"slug\":\"qr-http-"+UUID.randomUUID()+"\"}")).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString());
        // A DRAFT cannot be paused; prove typed denial and independent persisted no-effect.
        UUID draftStoreId=UUID.fromString(store.get("id").asText());
        mvc.perform(write(post(storeRoot+"/"+draftStoreId+"/pause"),owner,oc)
            .content("{\"expectedVersion\":0}")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("STOREFRONT_INVALID_STATE"));
        assertThat(jdbc.queryForObject("SELECT state FROM crm.store_front WHERE tenant_id=? AND id=?",
            String.class,tenant,draftStoreId)).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.store_front WHERE tenant_id=? AND id=?",
            Long.class,tenant,draftStoreId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.audit_event WHERE tenant_id=? AND entity_id=? AND action_code IN ('STOREFRONT_CREATED','STOREFRONT_PUBLISHED','STOREFRONT_PAUSED')",
            Integer.class,tenant,draftStoreId)).isEqualTo(1);
        mvc.perform(write(post(storeRoot+"/"+store.get("id").asText()+"/publish"),owner,oc)
            .content("{\"expectedVersion\":"+store.get("rowVersion").asLong()+"}")).andExpect(status().isOk());
        var offerDraft=mapper.readTree(mvc.perform(write(post(storeRoot+"/offers"),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("catalogItemId",itemId.toString(),"title","QR item",
                "amount",new java.math.BigDecimal("100.0000"),"currency","KZT"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String offerPath=storeRoot+"/offers/"+offerDraft.get("id").asText();
        var offer=mapper.readTree(mvc.perform(write(post(offerPath+"/publish"),owner,oc)
            .content("{\"expectedVersion\":"+offerDraft.get("rowVersion").asLong()+"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        mvc.perform(write(post(itemPath+"/archive"),owner,oc)
            .content("{\"expectedVersion\":"+publishedCatalogVersion+"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATALOG_ARCHIVE_BLOCKED_BY_PUBLISHED_OFFER"));
        assertThat(jdbc.queryForObject("SELECT state FROM crm.cat_item WHERE tenant_id=? AND id=?",
            String.class,tenant,itemId)).isEqualTo("PUBLISHED");
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.cat_item WHERE tenant_id=? AND id=?",
            Long.class,tenant,itemId)).isEqualTo(publishedCatalogVersion);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item_event WHERE tenant_id=? AND item_id=?",
            Integer.class,tenant,itemId)).isEqualTo(5);
        // Fresh UI discovers identifiers without retaining the create responses.
        mvc.perform(get(storeRoot).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(store.get("id").asText()))
            .andExpect(jsonPath("$[0].state").value("PUBLISHED"));
        mvc.perform(get(storeRoot+"/offers").secure(true).cookie(owner)
                .param("state","PUBLISHED").param("catalogItemId",itemId.toString()).param("size","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.items[0].id").value(offer.get("id").asText()));
        mvc.perform(get(storeRoot+"/offers").secure(true).cookie(owner).param("state","HIDDEN"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(storeRoot+"/offers").secure(true).cookie(owner).param("page","1").param("size","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty())
            .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(storeRoot+"/offers").secure(true).cookie(owner).param("size","101"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(storeRoot+"/offers").secure(true).cookie(owner).param("page","-1"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(storeRoot+"/offers").secure(true).cookie(owner).param("state","NOT_A_STATE"))
            .andExpect(status().isBadRequest());
        String storePath=storeRoot+"/"+store.get("id").asText();
        mvc.perform(get(storePath).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(store.get("id").asText()))
            .andExpect(jsonPath("$.state").value("PUBLISHED"));
        mvc.perform(get(offerPath).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(offer.get("id").asText()))
            .andExpect(jsonPath("$.catalogItemId").value(itemId.toString()))
            .andExpect(jsonPath("$.state").value("PUBLISHED"));
        mvc.perform(get(storePath).secure(true).cookie(buyer)).andExpect(status().isForbidden());
        mvc.perform(get(offerPath).secure(true).cookie(buyer)).andExpect(status().isForbidden());
        UUID fxIsolationTenant=null;
        if(!reverse){
            // Exercise discovery with a real second offer and a fresh role revocation.
            // THIRD-Q.1: failed creation must not create an offer, history or audit.
            var beforeRejectedCreate=jdbc.queryForList("SELECT * FROM crm.store_offer WHERE tenant_id=? ORDER BY id",tenant);
            var beforeRejectedCreateHistory=jdbc.queryForList("SELECT * FROM crm.store_offer_price_revision WHERE tenant_id=? ORDER BY id",tenant);
            var beforeRejectedCreateAudit=jdbc.queryForList("SELECT * FROM crm.audit_event WHERE tenant_id=? AND action_code='STOREFRONT_OFFER_CREATED' ORDER BY id",tenant);
            String badOffer=mapper.writeValueAsString(java.util.Map.of("catalogItemId",UUID.randomUUID().toString(),
                "title","Missing item","amount",100,"currency","KZT"));
            mvc.perform(write(post(storeRoot+"/offers"),owner,oc).content(badOffer))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATALOG_ITEM_NOT_ELIGIBLE"));
            mvc.perform(write(post(storeRoot+"/offers"),buyer,bc).content(badOffer))
                .andExpect(status().isForbidden());
            assertThat(jdbc.queryForList("SELECT * FROM crm.store_offer WHERE tenant_id=? ORDER BY id",tenant)).isEqualTo(beforeRejectedCreate);
            assertThat(jdbc.queryForList("SELECT * FROM crm.store_offer_price_revision WHERE tenant_id=? ORDER BY id",tenant)).isEqualTo(beforeRejectedCreateHistory);
            assertThat(jdbc.queryForList("SELECT * FROM crm.audit_event WHERE tenant_id=? AND action_code='STOREFRONT_OFFER_CREATED' ORDER BY id",tenant)).isEqualTo(beforeRejectedCreateAudit);
            String another=mapper.readTree(mvc.perform(write(post(storeRoot+"/offers"),owner,oc)
                .content(mapper.writeValueAsString(java.util.Map.of("catalogItemId",itemId.toString(),
                    "title","Second draft","amount",110,"currency","KZT"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
            var discovered=new java.util.HashSet<String>();
            for(int page=0;page<2;page++){
                var result=mapper.readTree(mvc.perform(get(storeRoot+"/offers").secure(true).cookie(employee)
                    .param("page",Integer.toString(page)).param("size","1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                    .andExpect(jsonPath("$.totalPages").value(2))
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andReturn().getResponse().getContentAsString());
                assertThat(discovered.add(result.get("items").get(0).get("id").asText())).isTrue();
            }
            assertThat(discovered).containsExactlyInAnyOrder(another,offer.get("id").asText());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(2);
            mvc.perform(get(storeRoot+"/offers").secure(true).cookie(owner).param("state","DRAFT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(another));
            // Full seller state transitions and price revisions on a separate offer:
            // preserve the first published offer and its checkout price.
            mvc.perform(write(post(storePath+"/pause"),owner,oc).content("{\"expectedVersion\":0}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_STOREFRONT_VERSION"));
            mvc.perform(write(post(storePath+"/pause"),owner,oc).content("{\"expectedVersion\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PAUSED"))
                .andExpect(jsonPath("$.rowVersion").value(2));
            // Same-state pause with the fresh version is a no-op; later audit count remains four.
            mvc.perform(write(post(storePath+"/pause"),owner,oc).content("{\"expectedVersion\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PAUSED"))
                .andExpect(jsonPath("$.rowVersion").value(2));
            String secondPath=storeRoot+"/offers/"+another;
            mvc.perform(write(post(secondPath+"/publish"),owner,oc).content("{\"expectedVersion\":0}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STOREFRONT_UNAVAILABLE"));
            mvc.perform(write(post(storePath+"/publish"),owner,oc).content("{\"expectedVersion\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(3));
            mvc.perform(write(post(storePath+"/publish"),owner,oc).content("{\"expectedVersion\":3}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(3));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.audit_event WHERE tenant_id=? AND entity_id=? AND action_code IN ('STOREFRONT_CREATED','STOREFRONT_PUBLISHED','STOREFRONT_PAUSED')",
                Integer.class,tenant,UUID.fromString(store.get("id").asText()))).isEqualTo(4);
            UUID secondId=UUID.fromString(another);
            var beforeDraftDenials=jdbc.queryForList("SELECT * FROM crm.store_offer WHERE tenant_id=? AND id=?",tenant,secondId);
            var beforeDraftAudit=jdbc.queryForList("SELECT * FROM crm.audit_event WHERE tenant_id=? AND entity_id=? ORDER BY id",tenant,secondId);
            for(String action:java.util.List.of("pause","hide"))
                mvc.perform(write(post(secondPath+"/"+action),owner,oc).content("{\"expectedVersion\":0}"))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFER_INVALID_STATE"));
            mvc.perform(write(post(secondPath+"/publish"),owner,oc).content("{\"expectedVersion\":99}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_OFFER_VERSION"));
            for(String action:java.util.List.of("publish","pause","hide"))
                mvc.perform(write(post(secondPath+"/"+action),buyer,bc).content("{\"expectedVersion\":0}"))
                    .andExpect(status().isForbidden());
            mvc.perform(write(post(secondPath+"/approve-kzt"),owner,oc).content("{\"amount\":125,\"expectedVersion\":0}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FX_SELLER_APPROVAL_PUBLISHED_ONLY"));
            mvc.perform(get(secondPath+"/qr").secure(true).cookie(owner))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QR_NOT_ISSUED"));
            mvc.perform(write(post(secondPath+"/qr"),owner,oc).content("{\"expectedVersion\":0,\"requestKey\":\"fas_draft_issue_001\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QR_OFFER_NOT_PUBLISHED"));
            assertThat(jdbc.queryForList("SELECT * FROM crm.store_offer WHERE tenant_id=? AND id=?",tenant,secondId)).isEqualTo(beforeDraftDenials);
            assertThat(jdbc.queryForList("SELECT * FROM crm.audit_event WHERE tenant_id=? AND entity_id=? ORDER BY id",tenant,secondId)).isEqualTo(beforeDraftAudit);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_receipt WHERE tenant_id=? AND offer_id=?",Integer.class,tenant,secondId)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=?",Integer.class,tenant,secondId)).isZero();
            mvc.perform(write(post(secondPath+"/publish"),owner,oc).content("{\"expectedVersion\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(1));
            String priceBody="{\"title\":\"Second updated\",\"amount\":120,\"currency\":\"KZT\",\"expectedVersion\":1}";
            mvc.perform(write(put(secondPath+"/price"),owner,oc).content(priceBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(2))
                .andExpect(jsonPath("$.unitPrice").value(120));
            mvc.perform(write(put(secondPath+"/price"),owner,oc).content(priceBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_OFFER_VERSION"))
                .andExpect(header().string("Cache-Control","no-store"));
            mvc.perform(get(secondPath+"/price-history").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].oldPrice").value(110))
                .andExpect(jsonPath("$[0].newPrice").value(120))
                .andExpect(jsonPath("$[0].offerRowVersion").value(2));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_price_revision WHERE tenant_id=? AND offer_id=?",
                Integer.class,tenant,UUID.fromString(another))).isEqualTo(2);
            mvc.perform(write(post(secondPath+"/pause"),owner,oc).content("{\"expectedVersion\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PAUSED"))
                .andExpect(jsonPath("$.rowVersion").value(3));
            mvc.perform(write(post(secondPath+"/hide"),owner,oc).content("{\"expectedVersion\":3}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("HIDDEN"))
                .andExpect(jsonPath("$.rowVersion").value(4));
            mvc.perform(write(post(secondPath+"/hide"),owner,oc).content("{\"expectedVersion\":4}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFER_INVALID_STATE"));
            mvc.perform(write(post(secondPath+"/publish"),owner,oc).content("{\"expectedVersion\":4}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PUBLISHED"))
                .andExpect(jsonPath("$.rowVersion").value(5));
            assertThat(jdbc.queryForObject("SELECT row_version FROM crm.store_offer WHERE tenant_id=? AND id=?",
                Long.class,tenant,UUID.fromString(another))).isEqualTo(5L);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_price_revision WHERE tenant_id=? AND offer_id=?",
                Integer.class,tenant,UUID.fromString(another))).isEqualTo(2);
            // All successful transitions and rejected repeats must leave exact persisted lifecycle evidence.
            assertThat(jdbc.queryForObject("SELECT state FROM crm.store_offer WHERE tenant_id=? AND id=?",String.class,tenant,secondId)).isEqualTo("PUBLISHED");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.audit_event WHERE tenant_id=? AND entity_id=? AND action_code IN ('STOREFRONT_OFFER_CREATED','STOREFRONT_OFFER_PUBLISHED','STOREFRONT_OFFER_PAUSED','STOREFRONT_OFFER_HIDDEN')",
                Integer.class,tenant,secondId)).isEqualTo(5);
            String publishGrant=root+"/roles/"+role+"/permissions/STOREFRONT_OFFER_PUBLISH";
            mvc.perform(write(delete(publishGrant),owner,oc)).andExpect(status().isNoContent());
            mvc.perform(write(post(secondPath+"/publish"),employee,ec).content("{\"expectedVersion\":5}")).andExpect(status().isForbidden());
            mvc.perform(write(put(publishGrant),owner,oc)).andExpect(status().isNoContent());
            mvc.perform(write(post(secondPath+"/publish"),owner,oc).content("{\"expectedVersion\":5}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFER_INVALID_STATE"));
            assertThat(jdbc.queryForObject("SELECT row_version FROM crm.store_offer WHERE tenant_id=? AND id=?",Long.class,tenant,secondId)).isEqualTo(5L);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.audit_event WHERE tenant_id=? AND entity_id=? AND action_code IN ('STOREFRONT_OFFER_CREATED','STOREFRONT_OFFER_PUBLISHED','STOREFRONT_OFFER_PAUSED','STOREFRONT_OFFER_HIDDEN')",
                Integer.class,tenant,secondId)).isEqualTo(5);
            // QR versions reset on a new generation. A distinct delayed command
            // must not revoke the replacement; exact old receipt replay is read-only.
            mvc.perform(get(secondPath+"/qr/status").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
            String issue="{\"expectedVersion\":5,\"requestKey\":\"fas_qr_issue_001\"}";
            var firstQr=mapper.readTree(mvc.perform(write(post(secondPath+"/qr"),owner,oc).content(issue))
                .andExpect(status().isOk()).andExpect(jsonPath("$.generation").value(1))
                .andExpect(jsonPath("$.rowVersion").value(0)).andReturn().getResponse().getContentAsString());
            String firstRef=firstQr.get("publicRef").asText();
            // THIRD-Q.3: exact HTTP receipt replay and stale distinct command.
            mvc.perform(write(post(secondPath+"/qr"),owner,oc).content(issue))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicRef").value(firstRef))
                .andExpect(jsonPath("$.generation").value(1));
            mvc.perform(write(post(secondPath+"/qr"),owner,oc)
                .content("{\"expectedVersion\":4,\"requestKey\":\"fas_stale_issue_001\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_OFFER_VERSION"));
            mvc.perform(get(secondPath+"/qr/status").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].publicRef").value(firstRef)).andExpect(jsonPath("$[0].state").value("ACTIVE"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_receipt WHERE tenant_id=? AND offer_id=?",Integer.class,tenant,secondId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=?",Integer.class,tenant,secondId)).isEqualTo(1);
            String firstPublic="/api/v1/public/storefront/offers/"+firstRef;
            mvc.perform(get(firstPublic).secure(true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.unitPrice").value(120))
                .andExpect(jsonPath("$.offerRowVersion").value(5));
            mvc.perform(get(secondPath+"/qr").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicRef").value(firstRef));
            mvc.perform(write(post(secondPath+"/qr/revoke"),owner,oc)
                .content("{\"expectedVersion\":0,\"requestKey\":\"fas_qr_missing_generation\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
            String revoke="{\"expectedGeneration\":1,\"expectedVersion\":0,\"requestKey\":\"fas_qr_revoke_001\"}";
            mvc.perform(write(post(secondPath+"/qr/revoke"),owner,oc).content(revoke))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("REVOKED"))
                .andExpect(jsonPath("$.publicRef").value(firstRef));
            mvc.perform(get(secondPath+"/qr/status").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].generation").value(1))
                .andExpect(jsonPath("$[0].state").value("REVOKED"));
            mvc.perform(write(post(secondPath+"/qr"),owner,oc)
                .content(issue.replace("fas_qr_issue_001","fas_qr_bypass_001")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QR_REISSUE_REQUIRED"));
            mvc.perform(write(post(secondPath+"/qr/reissue"),owner,oc)
                .content("{\"expectedVersion\":5,\"requestKey\":\"fas_qr_no_generation\"}"))
                .andExpect(status().isBadRequest());
            String reissue="{\"expectedGeneration\":1,\"expectedVersion\":5,\"requestKey\":\"fas_qr_reissue_001\"}";
            var nextQr=mapper.readTree(mvc.perform(write(post(secondPath+"/qr/reissue"),owner,oc).content(reissue))
                .andExpect(status().isOk()).andExpect(jsonPath("$.generation").value(2))
                .andExpect(jsonPath("$.rowVersion").value(0)).andReturn().getResponse().getContentAsString());
            String nextRef=nextQr.get("publicRef").asText();
            assertThat(nextRef).isNotEqualTo(firstRef);
            String nextPublic="/api/v1/public/storefront/offers/"+nextRef;
            mvc.perform(get(firstPublic).secure(true)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PUBLIC_PUBLICATION_UNAVAILABLE"));
            mvc.perform(get(nextPublic).secure(true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.publicRef").value(nextRef))
                .andExpect(header().string("Cache-Control","no-store"));
            mvc.perform(write(post(secondPath+"/qr/revoke"),owner,oc).content(revoke))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicRef").value(firstRef))
                .andExpect(jsonPath("$.state").value("REVOKED"));
            mvc.perform(write(post(secondPath+"/qr/revoke"),owner,oc)
                .content(revoke.replace("fas_qr_revoke_001","fas_qr_delayed_001")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_QR_GENERATION"));
            mvc.perform(write(post(secondPath+"/qr/revoke"),owner,oc)
                .content(revoke.replace("expectedGeneration\":1","expectedGeneration\":2")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QR_IDEMPOTENCY_CONFLICT"));
            mvc.perform(get(secondPath+"/qr").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicRef").value(nextRef))
                .andExpect(jsonPath("$.state").value("ACTIVE"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_receipt WHERE tenant_id=? AND offer_id=?",
                Integer.class,tenant,UUID.fromString(another))).isEqualTo(3);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=? AND generation=2 AND state='ACTIVE' AND row_version=0",
                Integer.class,tenant,UUID.fromString(another))).isEqualTo(1);
            String revoke2="{\"expectedGeneration\":2,\"expectedVersion\":0,\"requestKey\":\"fas_qr_revoke_002\"}";
            mvc.perform(write(post(secondPath+"/qr/revoke"),owner,oc).content(revoke2))
                .andExpect(status().isOk()).andExpect(jsonPath("$.generation").value(2));
            mvc.perform(get(nextPublic).secure(true)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PUBLIC_PUBLICATION_UNAVAILABLE"));
            mvc.perform(write(post(secondPath+"/qr/reissue"),owner,oc).content(reissue))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicRef").value(nextRef));
            mvc.perform(write(post(secondPath+"/qr/reissue"),owner,oc)
                .content(reissue.replace("fas_qr_reissue_001","fas_qr_stale_reissue")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_QR_GENERATION"));
            mvc.perform(get(nextPublic).secure(true)).andExpect(status().isNotFound());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=?",
                Integer.class,tenant,UUID.fromString(another))).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_receipt WHERE tenant_id=? AND offer_id=?",
                Integer.class,tenant,UUID.fromString(another))).isEqualTo(4);
            mvc.perform(get(secondPath+"/qr/status").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].generation").value(2))
                .andExpect(jsonPath("$[0].state").value("REVOKED"));
            mvc.perform(get(secondPath+"/qr").secure(true).cookie(owner))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QR_NOT_ISSUED"));
            mvc.perform(write(post(secondPath+"/qr"),owner,oc).content(issue))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicRef").value(firstRef))
                .andExpect(jsonPath("$.state").value("ACTIVE"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=? AND state='ACTIVE'",Integer.class,tenant,secondId)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_receipt WHERE tenant_id=? AND offer_id=?",Integer.class,tenant,secondId)).isEqualTo(4);
            // Existing offer, missing context: distinguish onboarding from a missing object.
            mvc.perform(get(secondPath+"/commercial-context").secure(true).cookie(owner))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COMMERCIAL_CONTEXT_NOT_CONFIGURED"));
            String contextBody="{\"expectedOfferVersion\":5,\"expectedContextRevision\":0,\"unitCode\":\"PIECE\",\"taxBasis\":\"NONE\"}";
            mvc.perform(write(put(secondPath+"/commercial-context"),employee,ec).content(contextBody))
                .andExpect(status().isForbidden());
            var confirmed=mapper.readTree(mvc.perform(write(put(secondPath+"/commercial-context"),owner,oc).content(contextBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
                .andReturn().getResponse().getContentAsString());
            mvc.perform(get(secondPath+"/commercial-context").secure(true).cookie(employee))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(confirmed.get("id").asText()));
            mvc.perform(write(put(secondPath+"/commercial-context"),owner,oc).content(contextBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_COMMERCIAL_CONTEXT"));
            mvc.perform(write(put(secondPath+"/commercial-context"),owner,oc)
                .content(contextBody.replace("expectedContextRevision\":0","expectedContextRevision\":1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(confirmed.get("id").asText()));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_commercial_context WHERE tenant_id=? AND offer_id=?",
                Integer.class,tenant,UUID.fromString(another))).isEqualTo(1);
            // THIRD-Q.2: change context without changing commercial price revision.
            var contextPriceBefore=jdbc.queryForList("SELECT * FROM crm.store_offer_price_revision WHERE tenant_id=? AND offer_id=? ORDER BY id",tenant,secondId);
            String changedContext=contextBody.replace("expectedContextRevision\":0","expectedContextRevision\":1").replace("PIECE","BOX");
            mvc.perform(write(put(secondPath+"/commercial-context"),owner,oc).content(changedContext))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2)).andExpect(jsonPath("$.unitCode").value("BOX"));
            mvc.perform(write(put(secondPath+"/commercial-context"),owner,oc).content(changedContext))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_COMMERCIAL_CONTEXT"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_commercial_context WHERE tenant_id=? AND offer_id=?",Integer.class,tenant,secondId)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT row_version FROM crm.store_offer WHERE tenant_id=? AND id=?",Long.class,tenant,secondId)).isEqualTo(5L);
            assertThat(jdbc.queryForList("SELECT * FROM crm.store_offer_price_revision WHERE tenant_id=? AND offer_id=? ORDER BY id",tenant,secondId)).isEqualTo(contextPriceBefore);
            String approved="{\"amount\":125,\"expectedVersion\":5}";
            mvc.perform(write(post(secondPath+"/approve-kzt"),owner,oc).content(approved))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unitPrice").value(125))
                .andExpect(jsonPath("$.rowVersion").value(6));
            mvc.perform(write(post(secondPath+"/approve-kzt"),owner,oc).content(approved))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_OFFER_VERSION"));
            mvc.perform(get(secondPath+"/price-history").secure(true).cookie(owner).param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].newPrice").value(125))
                .andExpect(jsonPath("$[0].provenance").value("USER"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_price_revision WHERE tenant_id=? AND offer_id=?",
                Integer.class,tenant,UUID.fromString(another))).isEqualTo(3);
            mvc.perform(write(post(storeRoot),owner,oc).content("{\"slug\":\"duplicate-"+UUID.randomUUID()+"\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STOREFRONT_CREATE_CONFLICT"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_front WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(1);
            String missing=storeRoot+"/offers/"+UUID.randomUUID();
            for(String endpoint:java.util.List.of(missing,missing+"/commercial-context",missing+"/qr/status"))
                mvc.perform(get(endpoint).secure(true).cookie(owner)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            mvc.perform(get(secondPath+"/commercial-context").secure(true).cookie(buyer)).andExpect(status().isForbidden());
            mvc.perform(get(secondPath+"/price-history").secure(true).cookie(owner).param("page","1").param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].newPrice").value(120));
            mvc.perform(get(secondPath+"/price-history").secure(true).cookie(owner).param("page","3").param("size","1"))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
            mvc.perform(get(secondPath+"/price-history").secure(true).cookie(owner).param("size","101")).andExpect(status().isBadRequest());
            mvc.perform(get(secondPath+"/price-history").secure(true).cookie(owner).param("page","-1")).andExpect(status().isBadRequest());
            mvc.perform(get(secondPath+"/price-history").secure(true).cookie(buyer)).andExpect(status().isForbidden());
            String manageGrant=root+"/roles/"+role+"/permissions/STOREFRONT_OFFER_MANAGE";
            mvc.perform(write(delete(manageGrant),owner,oc)).andExpect(status().isNoContent());
            for(String endpoint:java.util.List.of(storeRoot,storeRoot+"/offers",storePath,offerPath,secondPath+"/qr/status"))
                mvc.perform(get(endpoint).secure(true).cookie(employee)).andExpect(status().isForbidden());
            for(String endpoint:java.util.List.of(secondPath+"/price-history",secondPath+"/qr"))
                mvc.perform(get(endpoint).secure(true).cookie(employee)).andExpect(status().isForbidden());
            var revokedOfferBefore=jdbc.queryForList("SELECT * FROM crm.store_offer WHERE tenant_id=? AND id=?",tenant,secondId);
            var revokedAuditBefore=jdbc.queryForList("SELECT * FROM crm.audit_event WHERE tenant_id=? AND entity_id=? ORDER BY id",tenant,secondId);
            for(String action:java.util.List.of("pause","hide"))
                mvc.perform(write(post(secondPath+"/"+action),employee,ec).content("{\"expectedVersion\":6}"))
                    .andExpect(status().isForbidden());
            mvc.perform(write(post(secondPath+"/approve-kzt"),employee,ec).content("{\"amount\":130,\"expectedVersion\":6}"))
                .andExpect(status().isForbidden());
            mvc.perform(write(post(secondPath+"/qr"),employee,ec).content(issue)).andExpect(status().isForbidden());
            assertThat(jdbc.queryForList("SELECT * FROM crm.store_offer WHERE tenant_id=? AND id=?",tenant,secondId)).isEqualTo(revokedOfferBefore);
            assertThat(jdbc.queryForList("SELECT * FROM crm.audit_event WHERE tenant_id=? AND entity_id=? ORDER BY id",tenant,secondId)).isEqualTo(revokedAuditBefore);
            mvc.perform(write(put(manageGrant),owner,oc)).andExpect(status().isNoContent());
            mvc.perform(get(storeRoot+"/offers").secure(true).cookie(employee))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));

            // Same actor with legitimate grants in two tenants cannot address
            // first-tenant object IDs by substituting a second tenant path.
            UUID isolated=UUID.randomUUID();
            fxIsolationTenant=isolated;
            String isolation="/api/v1/tenants/"+isolated;
            mvc.perform(write(post("/api/v1/iam/me/tenants"),owner,oc)
                .content("{\"tenantId\":\""+isolated+"\",\"legalName\":\"Store isolation LLP\",\"displayName\":\"Store isolation\",\"countryCode\":\"KZ\",\"additional\":true}"))
                .andExpect(status().isOk());
            String isolationRole=mapper.readTree(mvc.perform(write(post(isolation+"/iam/roles"),owner,oc)
                .content("{\"code\":\"STORE_ISOLATION\",\"displayName\":\"Store isolation\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
            for(String permission:java.util.List.of("STOREFRONT_OFFER_MANAGE","STOREFRONT_OFFER_PUBLISH"))
                mvc.perform(write(put(isolation+"/iam/roles/"+isolationRole+"/permissions/"+permission),owner,oc))
                    .andExpect(status().isNoContent());
            mvc.perform(write(put(isolation+"/iam/roles/"+isolationRole+"/own-working-role"),owner,oc))
                .andExpect(status().isNoContent());
            mvc.perform(write(post(isolation+"/organization/currency-policy/initialize"),owner,oc)).andExpect(status().isOk());
            String isolatedStore=isolation+"/storefront";
            // THIRD-Q-D: authorized tenant without a storefront cannot create an offer.
            mvc.perform(write(post(isolatedStore+"/offers"),owner,oc).content(badOffer))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STOREFRONT_UNAVAILABLE"));
            mvc.perform(write(post(isolatedStore),owner,oc)
                .content("{\"slug\":\"isolation-"+UUID.randomUUID()+"\"}")).andExpect(status().isCreated());
            mvc.perform(get(isolatedStore+"/offers").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
            mvc.perform(write(post(isolatedStore+"/offers"),owner,oc)
                .content(mapper.writeValueAsString(java.util.Map.of("catalogItemId",itemId.toString(),
                    "title","Foreign item","amount",100,"currency","KZT"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATALOG_ITEM_NOT_ELIGIBLE"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_price_revision WHERE tenant_id=?",Integer.class,isolated)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.audit_event WHERE tenant_id=? AND action_code='STOREFRONT_OFFER_CREATED'",Integer.class,isolated)).isZero();
            String foreignStore=isolatedStore+"/"+store.get("id").asText();
            String foreignOffer=isolatedStore+"/offers/"+another;
            for(String endpoint:java.util.List.of(foreignStore,foreignOffer,foreignOffer+"/price-history",
                    foreignOffer+"/commercial-context",foreignOffer+"/qr/status"))
                mvc.perform(get(endpoint).secure(true).cookie(owner)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            mvc.perform(write(post(foreignStore+"/pause"),owner,oc).content("{\"expectedVersion\":3}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            mvc.perform(write(put(foreignOffer+"/price"),owner,oc)
                .content("{\"title\":\"Foreign\",\"amount\":1,\"currency\":\"KZT\",\"expectedVersion\":6}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            mvc.perform(write(post(foreignOffer+"/qr/reissue"),owner,oc)
                .content("{\"expectedGeneration\":2,\"expectedVersion\":6,\"requestKey\":\"fas_foreign_qr_001\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            assertThat(jdbc.queryForObject("SELECT row_version FROM crm.store_offer WHERE tenant_id=? AND id=?",
                Long.class,tenant,UUID.fromString(another))).isEqualTo(6L);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_ref WHERE tenant_id=? AND offer_id=?",
                Integer.class,tenant,UUID.fromString(another))).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_receipt WHERE tenant_id=? AND offer_id=?",
                Integer.class,tenant,UUID.fromString(another))).isEqualTo(4);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer WHERE tenant_id=?",Integer.class,isolated)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_qr_receipt WHERE tenant_id=?",Integer.class,isolated)).isZero();
        }
        String receiptBody=mapper.writeValueAsString(java.util.Map.of("locationId",warehouse.toString(),
            "itemId",itemId.toString(),"quantity",10,"requestKey","qr_stock_"+UUID.randomUUID()));
        String receiptDiscoveryId=mapper.readTree(mvc.perform(write(post(prefix+"/inventory/receipts"),owner,oc).content(receiptBody))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(get(prefix+"/inventory/receipts").secure(true).cookie(owner).param("itemId",itemId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(receiptDiscoveryId));
        mvc.perform(get(prefix+"/inventory/receipts/"+receiptDiscoveryId).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.reasonCode").value("RECEIPT"));
        mvc.perform(get(prefix+"/inventory/receipts/"+UUID.randomUUID()).secure(true).cookie(owner))
            .andExpect(status().isBadRequest());
        mvc.perform(get(prefix+"/inventory/transfers").secure(true).cookie(owner).param("itemId",itemId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isArray());
        mvc.perform(get(prefix+"/inventory/transfers/"+UUID.randomUUID()).secure(true).cookie(owner))
            .andExpect(status().isBadRequest());
        mvc.perform(write(post(prefix+"/inventory/receipts"),owner,oc).content(receiptBody)).andExpect(status().isOk());
        for(String discovery:java.util.List.of("/inventory/receipts","/inventory/receipts/"+receiptDiscoveryId,
                "/inventory/transfers","/inventory/transfers/"+UUID.randomUUID(),
                "/inventory/reservations","/inventory/reservations/"+UUID.randomUUID())){
            mvc.perform(get(prefix+discovery).secure(true).cookie(buyer)).andExpect(status().isForbidden());
        }
        if(!reverse){
            String stocktakes=prefix+"/inventory/stocktakes";
            mvc.perform(get(stocktakes).secure(true).cookie(owner)).andExpect(status().isOk()).andExpect(content().json("[]"));
            String takeBody=mapper.writeValueAsString(java.util.Map.of("locationId",warehouse,"itemIds",java.util.List.of(itemId),
                "requestKey","fas_take_"+UUID.randomUUID()));
            var take=mapper.readTree(mvc.perform(write(post(stocktakes),owner,oc).content(takeBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"))
                .andReturn().getResponse().getContentAsString());
            String takeId=take.get("id").asText(),takePath=stocktakes+"/"+takeId;
            mvc.perform(get(stocktakes).secure(true).cookie(employee).param("status","OPEN").param("locationId",warehouse.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(takeId));
            mvc.perform(get(takePath).secure(true).cookie(employee)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].bookOnHand").value(10));
            String postBody=mapper.writeValueAsString(java.util.Map.of("requestKey","fas_post_"+UUID.randomUUID()));
            mvc.perform(write(post(takePath+"/post"),owner,oc).content(postBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STOCKTAKE_INCOMPLETE"));
            String count="{\"counted\":10,\"expectedLineVersion\":0}";
            mvc.perform(write(put(takePath+"/lines/"+itemId),owner,oc).content(count))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].countedOnHand").value(10));
            mvc.perform(write(put(takePath+"/lines/"+itemId),owner,oc).content(count))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_COUNT_REVISION"));
            mvc.perform(write(post(takePath+"/post"),owner,oc).content(postBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
            mvc.perform(write(post(takePath+"/post"),owner,oc).content(postBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
            mvc.perform(write(post(takePath+"/cancel"),owner,oc))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STOCKTAKE_POSTED"));
            mvc.perform(get(stocktakes).secure(true).cookie(owner).param("status","POSTED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(takeId));
            mvc.perform(get(stocktakes).secure(true).cookie(owner).param("status","OPEN"))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
            mvc.perform(get(stocktakes+"/"+UUID.randomUUID()).secure(true).cookie(owner))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("STOCKTAKE_NOT_FOUND"));
            mvc.perform(get(stocktakes).secure(true).cookie(buyer)).andExpect(status().isForbidden());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND source_type='STOCKTAKE'",
                Integer.class,tenant)).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM crm.inv_stocktake WHERE tenant_id=? AND id=?",
                String.class,tenant,UUID.fromString(takeId))).isEqualTo("POSTED");
            String position=prefix+"/intelligence/warehouses/"+warehouse+"/items/"+itemId;
            var now=java.time.Instant.now();
            mvc.perform(get(position).secure(true).cookie(owner)
                .param("from",now.minusSeconds(120).toString()).param("before",now.plusSeconds(120).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.movements.totalElements").value(1));
            mvc.perform(get(position).secure(true).cookie(owner).param("before",now.minusSeconds(120).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.movements.totalElements").value(0));
            mvc.perform(get(position).secure(true).cookie(owner).param("from",now.toString()).param("before",now.toString()))
                .andExpect(status().isBadRequest());
        }

        assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
            java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("10");
        String qrBody="{\"expectedVersion\":"+offer.get("rowVersion").asLong()+",\"requestKey\":\"qr_offer_"+UUID.randomUUID()+"\"}";
        String publicOfferRef=mapper.readTree(mvc.perform(write(post(offerPath+"/qr"),owner,oc)
            .content(qrBody)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("publicRef").asText();
        mvc.perform(write(post(offerPath+"/qr"),owner,oc).content(qrBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.publicRef").value(publicOfferRef));
        // Buyer obtains accepted version through anonymous HTTP, not an owner query bean.
        String publicPath="/api/v1/public/storefront/offers/"+publicOfferRef;
        var publicResponse=mvc.perform(get(publicPath).secure(true).param("locale","ru"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.publicRef").value(publicOfferRef))
            .andExpect(jsonPath("$.unitPrice").value(100))
            .andExpect(jsonPath("$.currency").value("KZT"))
            .andExpect(jsonPath("$.checkoutAllowed").value(true))
            .andReturn().getResponse().getContentAsString();
        assertThat(publicResponse).doesNotContain(tenant.toString(),itemId.toString(),offer.get("id").asText(),"storageKey");
        var card=mapper.readTree(publicResponse);
        mvc.perform(get(publicPath).secure(true).param("quantity","1"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        UUID buyerId=nativeSessions.withActor(buyer.getValue(),VerifiedActor::userId);
        assertThat(jdbc.queryForObject("SELECT external_subject FROM public.iam_user_account WHERE id=?",String.class,buyerId)).isNull();
        String checkout="/api/v1/buyer/checkout/qr";
        String checkoutBody="{\"publicRef\":\""+card.get("publicRef").asText()+"\",\"quantity\":2,\"acceptedOfferVersion\":"+card.get("offerRowVersion").asLong()+
            ",\"acceptedUnitPrice\":100.0000,\"currency\":\"KZT\",\"requestKey\":\"qr_http_checkout_001\"}";
        var beforeCheckout=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(post(checkout).secure(true).header("Origin",ORIGIN).cookie(buyer)
            .contentType("application/json").content(checkoutBody)).andExpect(status().isForbidden());
        mvc.perform(write(post(checkout),buyer,bc).content(checkoutBody.replace("100.0000","99.0000")))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_RECONFIRM_REQUIRED"))
            .andExpect(header().string("Cache-Control","no-store"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=?",Integer.class,tenant)).isZero();
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeCheckout,"checkout missing CSRF or stale price");
        UUID order=UUID.fromString(mapper.readTree(mvc.perform(write(post(checkout),buyer,bc).content(checkoutBody))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("order").get("orderId").asText());
        var xdFinancial=NativeBusinessInvariantEvidence.financial(jdbc,tenant,order);
        NativeBusinessInvariantEvidence.stockConservation(jdbc,tenant,warehouse,itemId,10,0,0,"checkout");
        var committedCheckout=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(write(post(checkout),buyer,bc).content(checkoutBody)).andExpect(status().isOk())
            .andExpect(jsonPath("$.order.orderId").value(order.toString()));
        NativeBusinessInvariantEvidence.unchanged(jdbc,committedCheckout,"committed checkout replay");
        if(!reverse && NativeBusinessInvariantEvidence.postgres(jdbc)){
            // R04.1: the accepted order must survive changes to its own offer.
            var acceptedOrder=jdbc.queryForList("SELECT md5(to_jsonb(o)::text) FROM crm.sales_order o WHERE tenant_id=? AND id=?",
                String.class,tenant,order);
            var acceptedLines=jdbc.queryForList("SELECT md5(to_jsonb(l)::text) AS fingerprint FROM crm.sales_order_line l WHERE tenant_id=? AND order_id=? ORDER BY fingerprint",
                String.class,tenant,order);
            assertThat(acceptedOrder).hasSize(1);
            assertThat(acceptedLines).hasSize(1);
            UUID acceptedOffer=UUID.fromString(offer.get("id").asText());
            String configPath=prefix+"/fx/offers/"+acceptedOffer+"/configuration";
            String historyPath=prefix+"/fx/offers/"+acceptedOffer+"/calculations";
            mvc.perform(get(configPath).secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.offerId").value(acceptedOffer.toString()))
                .andExpect(jsonPath("$.policyRevision").value(0)).andExpect(jsonPath("$.guardrailRevision").value(0))
                .andExpect(jsonPath("$.policy").doesNotExist()).andExpect(jsonPath("$.guardrail").doesNotExist());
            mvc.perform(get(historyPath).secure(true).cookie(owner)).andExpect(status().isOk()).andExpect(content().json("[]"));
            String guardrail=prefix+"/fx/offers/"+acceptedOffer+"/guardrails";
            String limits="{\"maxIncrease\":20,\"maxDecrease\":20,\"minPrice\":1,\"maxPrice\":1000,\"rateCalendarDays\":3,\"ttlSeconds\":60,\"expectedRevision\":0}";
            mvc.perform(write(put(guardrail),buyer,bc).content(limits)).andExpect(status().isForbidden());
            mvc.perform(write(put(guardrail),owner,oc).content(limits))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
            mvc.perform(write(put(guardrail),owner,oc).content(limits.replace("\"expectedRevision\":0","\"expectedRevision\":1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sku_fx_guardrail_version WHERE tenant_id=? AND offer_id=?",
                Integer.class,tenant,acceptedOffer)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT unit_price FROM crm.store_offer WHERE tenant_id=? AND id=?",
                java.math.BigDecimal.class,tenant,acceptedOffer)).isEqualByComparingTo("100");

            // R04.1B-E: exercise existing FX lifecycle without enabling automatic execution.
            String currencyPolicy=prefix+"/organization/currency-policy";
            long currencyVersion=mapper.readTree(mvc.perform(get(currencyPolicy).secure(true).cookie(owner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("rowVersion").asLong();
            mvc.perform(write(put(currencyPolicy+"/allowed/USD/SALES_INTERNAL"),owner,oc)
                .content("{\"enabled\":true,\"expectedVersion\":"+currencyVersion+"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(currencyVersion+1));
            mvc.perform(write(put(currencyPolicy+"/pricing-anchors/USD"),owner,oc)
                .content("{\"enabled\":true,\"expectedVersion\":"+(currencyVersion+1)+"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(currencyVersion+2));
            String anchorPath=prefix+"/fx/offers/"+acceptedOffer+"/policy";
            String anchorBody="{\"anchorCurrency\":\"USD\",\"anchor\":1,\"buffer\":0,\"markup\":0,\"roundingStep\":1,\"expectedPolicyRevision\":0}";
            var anchor=mapper.readTree(mvc.perform(write(put(anchorPath),owner,oc).content(anchorBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
                .andReturn().getResponse().getContentAsString());
            mvc.perform(write(put(anchorPath),buyer,bc).content(anchorBody)).andExpect(status().isForbidden());
            mvc.perform(write(put(anchorPath),owner,oc).content(anchorBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2A_POLICY_STALE"));
            mvc.perform(write(put(guardrail),owner,oc).content(limits))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2B_GUARDRAIL_STALE"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sku_fx_policy_version WHERE tenant_id=? AND offer_id=?",Integer.class,tenant,acceptedOffer)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sku_fx_guardrail_version WHERE tenant_id=? AND offer_id=?",Integer.class,tenant,acceptedOffer)).isEqualTo(2);
            UUID guardrailId=jdbc.queryForObject("SELECT id FROM crm.sku_fx_guardrail_version WHERE tenant_id=? AND offer_id=? AND revision=2",
                UUID.class,tenant,acceptedOffer);
            // Controlled input into the existing writer; not evidence of a live external NBRK connection.
            var fxDate=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Almaty"));
            var rateWriter=context.getBean(kz.rm.fx.NbrkRateRevisionWriter.class);
            String ratePath="/api/v1/reference/fx/nbrk/USD";
            rateWriter.persist(fxDate,java.util.List.of(new kz.rm.fx.FxRateProvider.Rate("USD","KZT",
                new java.math.BigDecimal("480"),java.math.BigDecimal.ONE,fxDate,"NBRK")),"a".repeat(64));
            var oldRate=mapper.readTree(mvc.perform(get(ratePath).secure(true).cookie(owner).param("date",fxDate.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rateKzt").value(480))
                .andReturn().getResponse().getContentAsString());

            String calculations=prefix+"/fx/calculations";
            String oldCalculationBody=mapper.writeValueAsString(java.util.Map.of("policyId",anchor.get("id").asText(),"rateId",oldRate.get("snapshotId").asText()));
            var oldCalculation=mapper.readTree(mvc.perform(write(post(calculations),owner,oc).content(oldCalculationBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.suggestedKzt").value(480))
                .andReturn().getResponse().getContentAsString());
            rateWriter.persist(fxDate,java.util.List.of(new kz.rm.fx.FxRateProvider.Rate("USD","KZT",
                new java.math.BigDecimal("510"),java.math.BigDecimal.ONE,fxDate,"NBRK")),"b".repeat(64));
            var correctedRate=mapper.readTree(mvc.perform(get(ratePath).secure(true).cookie(owner).param("date",fxDate.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rateKzt").value(510))
                .andExpect(jsonPath("$.revision").value(oldRate.get("revision").asInt()+1))
                .andReturn().getResponse().getContentAsString());
            var rateHistory=mapper.readTree(mvc.perform(get(ratePath+"/revisions").secure(true).cookie(owner).param("date",fxDate.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].currency").value("USD"))
                .andReturn().getResponse().getContentAsString());
            assertThat(rateHistory.size()).isGreaterThanOrEqualTo(2);
            assertThat(rateHistory.get(rateHistory.size()-2)).isEqualTo(oldRate);
            assertThat(rateHistory.get(rateHistory.size()-1)).isEqualTo(correctedRate);
            // No implicit previous-day fallback. Prove the exact date absent first.
            var absentDate=java.time.LocalDate.of(1900,1,1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.fx_official_rate_snapshot WHERE base_currency='USD' AND valid_date=?",Integer.class,java.sql.Date.valueOf(absentDate))).isZero();
            mvc.perform(get(ratePath).secure(true).cookie(owner).param("date",absentDate.toString()))
                .andExpect(status().isNotFound());
            mvc.perform(get(ratePath+"/revisions").secure(true).cookie(owner).param("date",absentDate.toString()))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
            assertThat(jdbc.queryForObject("SELECT rate FROM crm.fx_official_rate_snapshot WHERE id=?",
                java.math.BigDecimal.class,UUID.fromString(oldRate.get("snapshotId").asText()))).isEqualByComparingTo("480");
            String auto=prefix+"/fx/auto";
            UUID fxPolicy=UUID.randomUUID();
            String draftBody=mapper.writeValueAsString(java.util.Map.of("policyId",fxPolicy,"expectedRevision",0,"requestKey","r04_draft",
                "limits",java.util.Map.ofEntries(java.util.Map.entry("rollingSeconds",86400),java.util.Map.entry("increasePct",10),
                    java.util.Map.entry("decreasePct",10),java.util.Map.entry("variationKzt",10),java.util.Map.entry("publications",10),
                    java.util.Map.entry("tenantWindowSeconds",86400),java.util.Map.entry("tenantDeltaKzt",10),java.util.Map.entry("tenantCount",10),
                    java.util.Map.entry("runDeltaKzt",10),java.util.Map.entry("runCount",10),java.util.Map.entry("maxTargets",100)),
                "targets",java.util.List.of(java.util.Map.of("offerId",acceptedOffer,"anchorId",anchor.get("id").asText(),
                    "guardrailId",guardrailId,"reviewDueAt",java.time.Instant.now().plusSeconds(86400).truncatedTo(java.time.temporal.ChronoUnit.MICROS).toString(),
                    "unitCode","PIECE","taxBasis","NONE"))));
            mvc.perform(write(post(auto+"/policy-revisions"),employee,ec).content(draftBody)).andExpect(status().isForbidden());
            var fxDraft=mapper.readTree(mvc.perform(write(post(auto+"/policy-revisions"),owner,oc).content(draftBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
                .andReturn().getResponse().getContentAsString());
            String revisionId=fxDraft.get("revisionId").asText();
            mvc.perform(write(post(auto+"/policy-revisions"),owner,oc).content(draftBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revisionId").value(revisionId));
            mvc.perform(write(post(auto+"/policy-revisions"),owner,oc).content(draftBody.replace("r04_draft","r04_stale_draft")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FX_AUTO_STALE_POLICY_REVISION"));
            mvc.perform(get(auto+"/policy-revisions").secure(true).cookie(employee)).andExpect(status().isForbidden());
            var recoveredDraft=mapper.readTree(mvc.perform(get(auto+"/policy-revisions").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].revisionId").value(revisionId))
                .andReturn().getResponse().getContentAsString()).get(0);
            assertThat(recoveredDraft.get("payloadSha256").asText()).isEqualTo(fxDraft.get("payloadSha256").asText());
            assertThat(recoveredDraft.get("scopeSha256").asText()).isEqualTo(jdbc.queryForObject(
                "SELECT crm.fx_auto_scope_sha_v1(?,?)",String.class,tenant,UUID.fromString(revisionId)));
            mvc.perform(get(auto+"/activations").secure(true).cookie(owner)).andExpect(status().isOk()).andExpect(content().json("[]"));
            String consentBody=mapper.writeValueAsString(java.util.Map.of("revisionId",revisionId,"requestKey","r04_consent",
                "payloadSha256",recoveredDraft.get("payloadSha256").asText(),"scopeSha256",recoveredDraft.get("scopeSha256").asText(),
                "expiresAt",java.time.Instant.now().plusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.MICROS).toString()));
            mvc.perform(write(post(auto+"/approvals"),employee,ec).content(consentBody)).andExpect(status().isForbidden());
            var consentReceipt=mapper.readTree(mvc.perform(write(post(auto+"/approvals"),owner,oc).content(consentBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            String approvalId=consentReceipt.get("approvalId").asText();
            mvc.perform(write(post(auto+"/approvals"),owner,oc).content(consentBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.approvalId").value(approvalId));
            mvc.perform(get(auto+"/activations").secure(true).cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].approvalId").value(approvalId)).andExpect(jsonPath("$[0].state").value("PAUSED"))
                .andExpect(jsonPath("$[0].executionEpoch").value(0));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.fx_auto_approval_evidence WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(1);
            String simulationBody=mapper.writeValueAsString(java.util.Map.of("policyId",fxPolicy,"approvalId",approvalId,
                "expectedEpoch",0,"currency","USD","validDate",fxDate.toString(),"sourceSnapshotId",correctedRate.get("snapshotId").asText(),
                "requestKey","r04_simulation"));
            var simulation=mapper.readTree(mvc.perform(write(post(auto+"/simulations"),owner,oc).content(simulationBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.itemCount").value(1))
                .andReturn().getResponse().getContentAsString());
            String simulationId=simulation.get("simulationId").asText();
            mvc.perform(write(post(auto+"/simulations"),owner,oc).content(simulationBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.simulationId").value(simulationId));
            assertThat(jdbc.queryForObject("SELECT trim(result_sha256)=crm.fx_auto_sim_sha_v1(tenant_id,simulation_id) FROM crm.fx_auto_simulation_seal WHERE tenant_id=? AND simulation_id=?",
                Boolean.class,tenant,UUID.fromString(simulationId))).isTrue();
            String stop=mapper.writeValueAsString(java.util.Map.of("policyId",fxPolicy,"approvalId",approvalId,"expectedEpoch",0));
            mvc.perform(write(post(auto+"/revocations"),employee,ec).content(stop)).andExpect(status().isForbidden());
            mvc.perform(write(post(auto+"/revocations"),owner,oc).content(stop))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("REVOKED")).andExpect(jsonPath("$.executionEpoch").value(1));
            mvc.perform(write(post(auto+"/revocations"),owner,oc).content(stop))
                .andExpect(status().isOk()).andExpect(jsonPath("$.executionEpoch").value(1));
            String staleStop=mapper.writeValueAsString(java.util.Map.of("policyId",fxPolicy,"approvalId",approvalId,"expectedEpoch",1));
            mvc.perform(write(post(auto+"/revocations"),owner,oc).content(staleStop))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FX_AUTO_STALE_EXECUTION_EPOCH"));
            mvc.perform(write(post(auto+"/simulations"),owner,oc).content(simulationBody)).andExpect(status().isForbidden());
            mvc.perform(get(auto+"/activations").secure(true).cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].state").value("REVOKED")).andExpect(jsonPath("$[0].executionEpoch").value(1));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.fx_auto_revocation_evidence WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.fx_auto_simulation WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT unit_price FROM crm.store_offer WHERE tenant_id=? AND id=?",
                java.math.BigDecimal.class,tenant,acceptedOffer)).isEqualByComparingTo("100");
            assertThat(jdbc.queryForList("SELECT md5(to_jsonb(o)::text) FROM crm.sales_order o WHERE tenant_id=? AND id=?",
                String.class,tenant,order)).isEqualTo(acceptedOrder);
            assertThat(jdbc.queryForList("SELECT md5(to_jsonb(l)::text) AS fingerprint FROM crm.sales_order_line l WHERE tenant_id=? AND order_id=? ORDER BY fingerprint",
                String.class,tenant,order)).isEqualTo(acceptedLines);

            // R04.2: negative decisions must roll back the tentative commercial revision.
            long revisionsBefore=jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_price_revision WHERE tenant_id=? AND offer_id=?",Long.class,tenant,acceptedOffer);
            var offerBefore=jdbc.queryForObject("SELECT md5(to_jsonb(o)::text) FROM crm.store_offer o WHERE tenant_id=? AND id=?",String.class,tenant,acceptedOffer);
            String oldDecision=calculations+"/"+oldCalculation.get("id").asText()+"/decision";
            mvc.perform(write(post(calculations),owner,oc).content(oldCalculationBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2A_RATE_SUPERSEDED"));
            mvc.perform(write(post(oldDecision),owner,oc).content("{\"approve\":true,\"requestKey\":\"r04_old_rate\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2A_RATE_SUPERSEDED"));
            String currentCalculationBody=mapper.writeValueAsString(java.util.Map.of("policyId",anchor.get("id").asText(),"rateId",correctedRate.get("snapshotId").asText()));
            mvc.perform(write(post(calculations),buyer,bc).content(currentCalculationBody)).andExpect(status().isForbidden());
            var currentCalculation=mapper.readTree(mvc.perform(write(post(calculations),owner,oc).content(currentCalculationBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.suggestedKzt").value(510))
                .andReturn().getResponse().getContentAsString());
            String currentId=currentCalculation.get("id").asText();
            mvc.perform(write(post(calculations),owner,oc).content(currentCalculationBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(currentId));
            String currentDecision=calculations+"/"+currentId+"/decision";
            mvc.perform(write(post(currentDecision),buyer,bc).content("{\"approve\":true,\"requestKey\":\"r04_denied\"}")).andExpect(status().isForbidden());
            mvc.perform(write(post(currentDecision),owner,oc).content("{\"approve\":true,\"requestKey\":\"r04_guardrail\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2B_PRICE_DELTA_EXCEEDED"));
            var revisedAnchor=mapper.readTree(mvc.perform(write(put(anchorPath),owner,oc)
                .content("{\"anchorCurrency\":\"USD\",\"anchor\":0.22,\"buffer\":0,\"markup\":0,\"roundingStep\":1,\"expectedPolicyRevision\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2))
                .andReturn().getResponse().getContentAsString());
            mvc.perform(write(post(calculations),owner,oc).content(currentCalculationBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2A_POLICY_STALE"));
            mvc.perform(write(post(currentDecision),owner,oc).content("{\"approve\":true,\"requestKey\":\"r04_stale_policy\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2A_POLICY_STALE"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sku_fx_seller_decision WHERE tenant_id=?",Integer.class,tenant)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_price_revision WHERE tenant_id=? AND offer_id=?",Long.class,tenant,acceptedOffer)).isEqualTo(revisionsBefore);
            assertThat(jdbc.queryForObject("SELECT md5(to_jsonb(o)::text) FROM crm.store_offer o WHERE tenant_id=? AND id=?",String.class,tenant,acceptedOffer)).isEqualTo(offerBefore);
            // A stale candidate may be rejected, but never published. The
            // immutable rejection receipt is recoverable only by exact replay.
            String rejectCalculation="{\"approve\":false,\"requestKey\":\"r04_reject_calc\"}";
            var rejectedReceipt=mapper.readTree(mvc.perform(write(post(oldDecision),owner,oc).content(rejectCalculation))
                .andExpect(status().isOk()).andExpect(jsonPath("$.action").value("REJECTED"))
                .andReturn().getResponse().getContentAsString());
            mvc.perform(write(post(oldDecision),owner,oc).content(rejectCalculation))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(rejectedReceipt.get("id").asText()));
            mvc.perform(write(post(oldDecision),owner,oc).content("{\"approve\":true,\"requestKey\":\"r04_reject_calc\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2A_DECISION_CONFLICT"));
            mvc.perform(write(post(oldDecision),buyer,bc).content(rejectCalculation)).andExpect(status().isForbidden());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sku_fx_seller_decision WHERE tenant_id=? AND calculation_id=? AND action='REJECTED' AND price_revision_id IS NULL",Integer.class,tenant,UUID.fromString(oldCalculation.get("id").asText()))).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_price_revision WHERE tenant_id=? AND offer_id=?",Long.class,tenant,acceptedOffer)).isEqualTo(revisionsBefore);
            assertThat(jdbc.queryForObject("SELECT md5(to_jsonb(o)::text) FROM crm.store_offer o WHERE tenant_id=? AND id=?",String.class,tenant,acceptedOffer)).isEqualTo(offerBefore);
            assertThat(jdbc.queryForList("SELECT md5(to_jsonb(o)::text) FROM crm.sales_order o WHERE tenant_id=? AND id=?",String.class,tenant,order)).isEqualTo(acceptedOrder);
            assertThat(jdbc.queryForList("SELECT md5(to_jsonb(l)::text) AS fingerprint FROM crm.sales_order_line l WHERE tenant_id=? AND order_id=? ORDER BY fingerprint",String.class,tenant,order)).isEqualTo(acceptedLines);
            String approvePrice="{\"amount\":125,\"expectedVersion\":"+card.get("offerRowVersion").asLong()+"}";
            mvc.perform(write(post(offerPath+"/approve-kzt"),owner,oc).content(approvePrice))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unitPrice").value(125));
            mvc.perform(write(post(offerPath+"/approve-kzt"),owner,oc).content(approvePrice))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_OFFER_VERSION"));
            assertThat(jdbc.queryForObject("SELECT unit_price FROM crm.store_offer WHERE tenant_id=? AND id=?",
                java.math.BigDecimal.class,tenant,acceptedOffer)).isEqualByComparingTo("125");
            mvc.perform(get(offerPath+"/price-history").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].oldPrice").value(100))
                .andExpect(jsonPath("$[0].newPrice").value(125));
            assertThat(jdbc.queryForList("SELECT md5(to_jsonb(o)::text) FROM crm.sales_order o WHERE tenant_id=? AND id=?",
                String.class,tenant,order)).isEqualTo(acceptedOrder);
            assertThat(jdbc.queryForList("SELECT md5(to_jsonb(l)::text) AS fingerprint FROM crm.sales_order_line l WHERE tenant_id=? AND order_id=? ORDER BY fingerprint",
                String.class,tenant,order)).isEqualTo(acceptedLines);
            // Approve a bounded candidate on the same accepted offer after the manual change.
            String finalCalculationBody=mapper.writeValueAsString(java.util.Map.of("policyId",revisedAnchor.get("id").asText(),"rateId",correctedRate.get("snapshotId").asText()));
            var finalCalculation=mapper.readTree(mvc.perform(write(post(calculations),owner,oc).content(finalCalculationBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            String finalId=finalCalculation.get("id").asText();
            String finalDecision=calculations+"/"+finalId+"/decision";
            String approveCalculation="{\"approve\":true,\"requestKey\":\"r04_approve_calc\"}";
            var decisionReceipt=mapper.readTree(mvc.perform(write(post(finalDecision),owner,oc).content(approveCalculation))
                .andExpect(status().isOk()).andExpect(jsonPath("$.action").value("APPROVED"))
                .andReturn().getResponse().getContentAsString());
            mvc.perform(write(post(finalDecision),owner,oc).content(approveCalculation))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(decisionReceipt.get("id").asText()));
            mvc.perform(write(post(finalDecision),owner,oc).content("{\"approve\":false,\"requestKey\":\"r04_approve_calc\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2A_DECISION_CONFLICT"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sku_fx_seller_decision WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.store_offer_price_revision WHERE tenant_id=? AND offer_id=?",Long.class,tenant,acceptedOffer)).isEqualTo(revisionsBefore+2);
            assertThat(jdbc.queryForObject("SELECT unit_price FROM crm.store_offer WHERE tenant_id=? AND id=?",java.math.BigDecimal.class,tenant,acceptedOffer)).isEqualByComparingTo(finalCalculation.get("suggestedKzt").asText());
            assertThat(jdbc.queryForObject("SELECT price_revision_id FROM crm.sku_fx_seller_decision WHERE tenant_id=? AND calculation_id=?",UUID.class,tenant,UUID.fromString(finalId))).isEqualTo(UUID.fromString(decisionReceipt.get("priceRevisionId").asText()));
            // FE-FX-003/004: reopen without repeating a write or recalculating.
            var beforeFxRecovery=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            var fxEvidence=new java.util.LinkedHashMap<String,java.util.List<String>>();
            for(String table:java.util.List.of("sku_fx_policy_version","sku_fx_guardrail_version","sku_fx_calculation","sku_fx_seller_decision"))
                fxEvidence.put(table,jdbc.queryForList("SELECT md5(to_jsonb(t)::text) FROM crm."+table+" t WHERE tenant_id=? AND offer_id=? ORDER BY id",String.class,tenant,acceptedOffer));
            mvc.perform(get(configPath).secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.policyRevision").value(2))
                .andExpect(jsonPath("$.guardrailRevision").value(2))
                .andExpect(jsonPath("$.policy.id").value(revisedAnchor.get("id").asText()))
                .andExpect(jsonPath("$.guardrail.id").value(guardrailId.toString()));
            mvc.perform(get(historyPath).secure(true).cookie(owner).param("calculationId",oldCalculation.get("id").asText()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].rateId").value(oldRate.get("snapshotId").asText()))
                .andExpect(jsonPath("$[0].decision.id").value(rejectedReceipt.get("id").asText()))
                .andExpect(jsonPath("$[0].decision.action").value("REJECTED"))
                .andExpect(jsonPath("$[0].decision.priceRevisionId").doesNotExist());
            mvc.perform(get(historyPath).secure(true).cookie(owner).param("calculationId",currentId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].decision").doesNotExist());
            mvc.perform(get(historyPath).secure(true).cookie(owner).param("calculationId",finalId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].decision.id").value(decisionReceipt.get("id").asText()))
                .andExpect(jsonPath("$[0].decision.action").value("APPROVED"))
                .andExpect(jsonPath("$[0].decision.priceRevisionId").value(decisionReceipt.get("priceRevisionId").asText()))
                .andExpect(jsonPath("$[0].calculatedAt").exists()).andExpect(jsonPath("$[0].decidedAt").exists())
                .andExpect(jsonPath("$[0].requestKey").doesNotExist());
            var expectedFxIds=jdbc.queryForList("SELECT id FROM crm.sku_fx_calculation WHERE tenant_id=? AND offer_id=? ORDER BY calculated_at DESC,id DESC",UUID.class,tenant,acceptedOffer);
            assertThat(expectedFxIds).hasSize(3);
            for(int page=0;page<3;page++)
                mvc.perform(get(historyPath).secure(true).cookie(owner).param("page",Integer.toString(page)).param("size","1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].calculationId").value(expectedFxIds.get(page).toString()));
            mvc.perform(get(historyPath).secure(true).cookie(owner).param("page","3").param("size","1"))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
            mvc.perform(get(historyPath).secure(true).cookie(owner).param("calculationId",UUID.randomUUID().toString()))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
            for(String path:java.util.List.of(configPath,historyPath)){
                mvc.perform(get(path).secure(true).cookie(buyer)).andExpect(status().isForbidden());
                mvc.perform(get(path.replace(tenant.toString(),UUID.randomUUID().toString())).secure(true).cookie(owner))
                    .andExpect(status().isForbidden());
                mvc.perform(get(path.replace(acceptedOffer.toString(),UUID.randomUUID().toString())).secure(true).cookie(owner))
                    .andExpect(status().isNotFound());
            }
            mvc.perform(get(historyPath).secure(true).cookie(owner).param("page","-1")).andExpect(status().isBadRequest());
            mvc.perform(get(historyPath).secure(true).cookie(owner).param("page","10001")).andExpect(status().isBadRequest());
            mvc.perform(get(historyPath).secure(true).cookie(owner).param("size","101")).andExpect(status().isBadRequest());
            for(var entry:fxEvidence.entrySet())
                assertThat(jdbc.queryForList("SELECT md5(to_jsonb(t)::text) FROM crm."+entry.getKey()+" t WHERE tenant_id=? AND offer_id=? ORDER BY id",String.class,tenant,acceptedOffer))
                    .isEqualTo(entry.getValue());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeFxRecovery,"FX recovery is read-only for commercial state");

            // Same tenant, a different real offer: a known calculation ID is
            // not authority to cross the offer fence. Both lists stay scoped.
            UUID fxOtherOffer=jdbc.queryForObject("SELECT id FROM crm.store_offer WHERE tenant_id=? AND id<>?",UUID.class,tenant,acceptedOffer);
            assertThat(fxOtherOffer).isNotNull();
            String otherFxRoot=prefix+"/fx/offers/"+fxOtherOffer;
            mvc.perform(get(otherFxRoot+"/configuration").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.offerId").value(fxOtherOffer.toString()))
                .andExpect(jsonPath("$.policyRevision").value(0)).andExpect(jsonPath("$.guardrailRevision").value(0));
            mvc.perform(get(otherFxRoot+"/calculations").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
            mvc.perform(get(otherFxRoot+"/calculations").secure(true).cookie(owner).param("calculationId",finalId))
                .andExpect(status().isOk()).andExpect(content().json("[]"));

            // Owner has an independent working role in the second real tenant.
            // An existing foreign offer ID must still be scoped out as 404.
            assertThat(fxIsolationTenant).isNotNull();
            String otherTenantRoot="/api/v1/tenants/"+fxIsolationTenant;
            mvc.perform(get(otherTenantRoot+"/storefront/offers").secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
            String foreignFxRoot=otherTenantRoot+"/fx/offers/"+acceptedOffer;
            mvc.perform(get(foreignFxRoot+"/configuration").secure(true).cookie(owner))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            mvc.perform(get(foreignFxRoot+"/calculations").secure(true).cookie(owner).param("calculationId",finalId))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeFxRecovery,"FX cross-object recovery has no effect");

            // Real revoke/regrant through IAM. Same still-valid employee cookie
            // must not recover evidence once the current grant is removed.
            mvc.perform(get(configPath).secure(true).cookie(employee))
                .andExpect(status().isOk()).andExpect(jsonPath("$.policyRevision").value(2));
            mvc.perform(get(historyPath).secure(true).cookie(employee).param("calculationId",finalId))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].decision.id").value(decisionReceipt.get("id").asText()));
            String fxManageGrant=root+"/roles/"+role+"/permissions/STOREFRONT_OFFER_MANAGE";
            mvc.perform(write(delete(fxManageGrant),owner,oc)).andExpect(status().isNoContent());
            var revokedFxReadSnapshot=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(get(configPath).secure(true).cookie(employee))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            mvc.perform(get(historyPath).secure(true).cookie(employee))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            mvc.perform(get(historyPath).secure(true).cookie(employee).param("calculationId",finalId))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,revokedFxReadSnapshot,"revoked FX reads have no effect");

            // Seller command admission uses the same current grant as recovery reads.
            mvc.perform(write(put(anchorPath),employee,ec).content(anchorBody))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            mvc.perform(write(put(guardrail),employee,ec).content(limits))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            mvc.perform(write(post(calculations),employee,ec).content(currentCalculationBody))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            mvc.perform(write(post(finalDecision),employee,ec).content(approveCalculation))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,revokedFxReadSnapshot,"revoked FX commands have no effect");

            mvc.perform(write(put(fxManageGrant),owner,oc)).andExpect(status().isNoContent());
            var restoredFxReadSnapshot=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(get(configPath).secure(true).cookie(employee))
                .andExpect(status().isOk()).andExpect(jsonPath("$.policy.id").value(revisedAnchor.get("id").asText()));
            mvc.perform(get(historyPath).secure(true).cookie(employee).param("calculationId",finalId))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].decision.id").value(decisionReceipt.get("id").asText()));
            NativeBusinessInvariantEvidence.unchanged(jdbc,restoredFxReadSnapshot,"restored FX reads have no effect");

            // After regrant the same session reaches domain CAS/receipt guards.
            // Deliberately stale inputs cannot create a new commercial revision.
            mvc.perform(write(put(anchorPath),employee,ec).content(anchorBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2A_POLICY_STALE"));
            mvc.perform(write(put(guardrail),employee,ec).content(limits))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2B_GUARDRAIL_STALE"));
            mvc.perform(write(post(calculations),employee,ec).content(currentCalculationBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2A_POLICY_STALE"));
            mvc.perform(write(post(finalDecision),employee,ec).content(approveCalculation))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUR_R2A_DECISION_CONFLICT"));
            // The independently admitted second tenant cannot mutate first-tenant evidence.
            mvc.perform(write(put(foreignFxRoot+"/policy"),owner,oc).content(anchorBody))
                .andExpect(status().isNotFound());
            mvc.perform(write(put(foreignFxRoot+"/guardrails"),owner,oc).content(limits))
                .andExpect(status().isNotFound());
            mvc.perform(write(post(otherTenantRoot+"/fx/calculations"),owner,oc).content(finalCalculationBody))
                .andExpect(status().isForbidden());
            mvc.perform(write(post(otherTenantRoot+"/fx/calculations/"+finalId+"/decision"),owner,oc).content(approveCalculation))
                .andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,restoredFxReadSnapshot,"FX command admission failures have no effect");

            for(var entry:fxEvidence.entrySet())
                assertThat(jdbc.queryForList("SELECT md5(to_jsonb(t)::text) FROM crm."+entry.getKey()+" t WHERE tenant_id=? AND offer_id=? ORDER BY id",String.class,tenant,acceptedOffer))
                    .isEqualTo(entry.getValue());
            // F4: stale acknowledgement cannot create a second order after a
            // real seller FX decision; exact accepted checkout replay survives.
            mvc.perform(get(publicPath).secure(true).param("locale","ru"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.checkoutAllowed").value(true));
            var xdAfterFxApproval=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(checkout),buyer,bc)
                .content(checkoutBody.replace("qr_http_checkout_001","xd_stale_fx_checkout")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_RECONFIRM_REQUIRED"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,xdAfterFxApproval,"stale FX acknowledgement with new checkout key");
            mvc.perform(write(post(checkout),buyer,bc).content(checkoutBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.order.orderId").value(order.toString()));
            NativeBusinessInvariantEvidence.unchanged(jdbc,xdAfterFxApproval,"exact accepted checkout replay after FX approval");


            assertThat(jdbc.queryForList("SELECT md5(to_jsonb(o)::text) FROM crm.sales_order o WHERE tenant_id=? AND id=?",String.class,tenant,order)).isEqualTo(acceptedOrder);
            assertThat(jdbc.queryForList("SELECT md5(to_jsonb(l)::text) AS fingerprint FROM crm.sales_order_line l WHERE tenant_id=? AND order_id=? ORDER BY fingerprint",String.class,tenant,order)).isEqualTo(acceptedLines);

        }
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.sales_order o JOIN public.iam_email_identity e
              ON e.id=o.pending_email_identity_id AND e.current_owner_id=o.buyer_user_id
            WHERE o.tenant_id=? AND o.id=? AND o.buyer_user_id=?
              AND e.lifecycle_state='CURRENT' AND e.verified_at IS NOT NULL
            """,Integer.class,tenant,order,buyerId)).isEqualTo(1);
        if(!reverse&&!buyerChange&&!quarantineRestock&&!committedDrift){
            String catalogPath=prefix+"/sales/packaging-catalog";
            String sellerPackaging=prefix+"/sales/orders/"+order+"/packaging";
            String orderRef=jdbc.queryForObject("SELECT public_ref FROM crm.sales_order_qr_reference WHERE tenant_id=? AND order_id=? AND state='ACTIVE'",
                String.class,tenant,order);
            String buyerPackaging="/api/v1/buyer/orders/"+orderRef+"/packaging";
            mvc.perform(get(catalogPath).secure(true).cookie(owner)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(write(put(catalogPath+"/GIFT_WRAP"),owner,oc)
                .content("{\"name\":\"Gift wrap\",\"price\":500,\"currency\":\"KZT\",\"tax\":0.12,\"policyVersion\":\"UAT_1\",\"expectedVersion\":0}"))
                .andExpect(status().isOk());
            mvc.perform(get(catalogPath).secure(true).cookie(owner).param("active","true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].version.serviceCode").value("GIFT_WRAP"));
            mvc.perform(get(catalogPath).secure(true).cookie(buyer)).andExpect(status().isForbidden());
            mvc.perform(get(catalogPath).secure(true).cookie(owner).param("size","101")).andExpect(status().isBadRequest());
            mvc.perform(get(buyerPackaging).secure(true).cookie(buyer)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(write(post(sellerPackaging),owner,oc).content("{\"serviceCode\":\"GIFT_WRAP\",\"requestKey\":\"gaz_packaging_offer\"}"))
                .andExpect(status().isOk());
            var discovered=mapper.readTree(mvc.perform(get(buyerPackaging).secure(true).cookie(buyer))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].decisionAllowed").value(true))
                .andExpect(jsonPath("$[0].name").value("Gift wrap")).andReturn().getResponse().getContentAsString()).get(0);
            String serviceLine=discovered.path("serviceLineId").asText();
            mvc.perform(get(sellerPackaging).secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].serviceLineId").value(serviceLine))
                .andExpect(jsonPath("$[0].decisionAllowed").value(false));
            mvc.perform(get(sellerPackaging).secure(true).cookie(buyer)).andExpect(status().isForbidden());
            mvc.perform(get(buyerPackaging).secure(true).cookie(employee)).andExpect(status().isForbidden());
            mvc.perform(get(buyerPackaging).secure(true).cookie(buyer).param("size","1").param("page","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(write(post(buyerPackaging+"/"+serviceLine+"/decision"),buyer,bc)
                .content("{\"expectedRevision\":"+discovered.path("revision").asLong()+",\"choice\":\"ACCEPT\",\"requestKey\":\"gaz_packaging_accept\"}"))
                .andExpect(status().isOk());
            mvc.perform(write(put(catalogPath+"/GIFT_WRAP"),owner,oc)
                .content("{\"name\":\"New wrap\",\"price\":900,\"currency\":\"KZT\",\"tax\":0.12,\"policyVersion\":\"UAT_2\",\"expectedVersion\":1}"))
                .andExpect(status().isOk());
            var readOnly=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(get(buyerPackaging).secure(true).cookie(buyer))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].state").value("ACCEPTED"))
                .andExpect(jsonPath("$[0].price").value(500)).andExpect(jsonPath("$[0].name").value("Gift wrap"))
                .andExpect(jsonPath("$[0].decisionAllowed").value(false));
            NativeBusinessInvariantEvidence.unchanged(jdbc,readOnly,"FC08 historical packaging discovery");
        }
        mvc.perform(write(post(prefix+"/sales/orders/"+order+"/confirm"),employee,ec)
            .content("{\"warehouseId\":\""+warehouse+"\"}")).andExpect(status().isOk());
        NativeBusinessInvariantEvidence.stockConservation(jdbc,tenant,warehouse,itemId,10,2,0,"confirmed reservation");
        NativeBusinessInvariantEvidence.financialUnchanged(jdbc,tenant,order,xdFinancial,"confirmation");
        String warehouseRoot=prefix+"/sales/warehouses/"+warehouse;
        String picking=warehouseRoot+"/orders/"+order+"/picking";
        String responsibility=warehouseRoot+"/picking/responsibility";
        String pickingQueue=warehouseRoot+"/picking/queue";
        var beforeQueue=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(get(pickingQueue).secure(true).cookie(employee).param("size","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].orderId").value(order.toString())).andExpect(jsonPath("$[0].status").value("CONFIRMED"));
        mvc.perform(get(pickingQueue).secure(true).cookie(owner).param("page","1").param("size","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(pickingQueue).secure(true).cookie(owner).param("size","101")).andExpect(status().isBadRequest());
        mvc.perform(get(pickingQueue).secure(true).cookie(owner).param("page","-1")).andExpect(status().isBadRequest());
        mvc.perform(get(pickingQueue).secure(true).cookie(buyer)).andExpect(status().isForbidden());
        mvc.perform(get(pickingQueue.replace(warehouse.toString(),UUID.randomUUID().toString())).secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(get(pickingQueue.replace(tenant.toString(),UUID.randomUUID().toString())).secure(true).cookie(owner)).andExpect(status().isForbidden());
        String bookedSku=jdbc.queryForObject("SELECT sku FROM crm.cat_item WHERE tenant_id=? AND id=?",
            String.class,tenant,itemId);
        mvc.perform(get(picking).secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].itemId").value(itemId.toString()))
            .andExpect(jsonPath("$.lines[0].sku").value(bookedSku));
        mvc.perform(get(picking).secure(true).cookie(buyer)).andExpect(status().isForbidden());
        mvc.perform(get(picking.replace(warehouse.toString(),UUID.randomUUID().toString())).secure(true).cookie(owner))
            .andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeQueue,"Picking queue page, filters and SKU scope denials");

        long version=jdbc.queryForObject("SELECT row_version FROM crm.sales_order WHERE tenant_id=? AND id=?",Long.class,tenant,order);
        mvc.perform(write(put(picking+"/assignee"),owner,oc)
            .content("{\"recipientId\":\""+employeeId+"\",\"expectedVersion\":"+version+",\"requestKey\":\"qr_http_assign_001\"}"))
            .andExpect(status().isOk());
        boolean postgres;
        try(var connection=context.getBean(javax.sql.DataSource.class).getConnection()){
            postgres=connection.getMetaData().getDatabaseProductName().toLowerCase(java.util.Locale.ROOT).contains("postgresql");
        }
        String startBody="{\"expectedVersion\":"+(version+1)+",\"requestKey\":\"qr_http_start_001\"}";
        if(postgres){
            java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> revoke=()->mvc.perform(
                write(delete(scope+employeeId),owner,oc)).andReturn();
            java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> startPicking=()->mvc.perform(
                write(post(picking+"/start"),employee,ec).content(startBody)).andReturn();
            var denied=orderedNativeHttpRace(revoke,startPicking,false);
            assertThat(denied.getResponse().getStatus()).isEqualTo(403);
            assertThat(jdbc.queryForObject("SELECT row_version FROM crm.sales_order WHERE tenant_id=? AND id=?",Long.class,tenant,order)).isEqualTo(version+1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_preparation_receipt WHERE tenant_id=? AND request_key=?",Integer.class,tenant,"qr_http_start_001")).isZero();
            mvc.perform(write(put(scope+employeeId),owner,oc)).andExpect(status().isNoContent());
            var allowed=orderedNativeHttpRace(revoke,startPicking,true);
            assertThat(allowed.getResponse().getStatus()).isEqualTo(200);
        }
        mvc.perform(write(post(picking+"/start"),employee,ec).content(startBody)).andExpect(status().isOk())
            .andExpect(jsonPath("$.rowVersion").value(version+2));
        UUID line=jdbc.queryForObject("SELECT id FROM crm.sales_order_line WHERE tenant_id=? AND order_id=?",UUID.class,tenant,order);
        mvc.perform(write(post(picking+"/lines/"+line+"/confirm"),employee,ec)
            .content("{\"quantity\":2,\"expectedVersion\":"+(version+2)+",\"requestKey\":\"qr_http_pick_001\"}")).andExpect(status().isOk());
        long readyVersion=mapper.readTree(mvc.perform(write(post(picking+"/ready"),employee,ec)
            .content("{\"expectedVersion\":"+(version+3)+",\"requestKey\":\"qr_http_ready_001\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("READY_FOR_PICKUP"))
            .andReturn().getResponse().getContentAsString()).get("rowVersion").asLong();
        NativeBusinessInvariantEvidence.stockConservation(jdbc,tenant,warehouse,itemId,10,2,0,"ready for pickup");
        NativeBusinessInvariantEvidence.financialUnchanged(jdbc,tenant,order,xdFinancial,"picking");
        String sellerOrderPath=prefix+"/sales/orders/"+order;
        var readyBeforeConflict=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(write(post(sellerOrderPath+"/confirm"),owner,oc)
            .content("{\"warehouseId\":\""+warehouse+"\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_CONFIRM_STATE_INVALID"));
        mvc.perform(write(post(sellerOrderPath+"/cancel"),owner,oc))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_CANCEL_STATE_INVALID"));
        mvc.perform(write(post(sellerOrderPath+"/fulfill"),owner,oc))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_FULFILL_REQUIRES_PICKUP_PROOF"))
            .andExpect(header().string("Cache-Control","no-store"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,readyBeforeConflict,"ready order rejects ordinary confirm/cancel/fulfill");
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.sales_order WHERE tenant_id=? AND id=?",
            Long.class,tenant,order)).isEqualTo(readyVersion);
        var qrResponse=mvc.perform(get("/api/v1/buyer/tenants/"+tenant+"/orders/"+order+"/qr").secure(true).cookie(buyer))
            .andExpect(status().isOk()).andReturn().getResponse();
        var currentOrderQr=mapper.readTree(qrResponse.getContentAsString());
        String ref=currentOrderQr.get("publicRef").asText();
        var buyerQrUri=requiredCanonicalLink(qrResponse,"related","/api/v1/buyer/orders/by-qr/"+ref);
        mvc.perform(get(buyerQrUri).secure(true).cookie(buyer)).andExpect(status().isOk())
            .andExpect(jsonPath("$.orderId").value(order.toString()));
        mvc.perform(get(buyerQrUri).secure(true).cookie(owner)).andExpect(status().isForbidden())
            .andExpect(header().doesNotExist("Link"));
        var sellerQrResponse=mvc.perform(get(sellerOrderPath+"/qr").secure(true).cookie(owner))
            .andExpect(status().isOk()).andReturn().getResponse();
        var sellerQrUri=requiredCanonicalLink(sellerQrResponse,"related",prefix+"/sales/orders/by-qr/"+ref);
        mvc.perform(get(sellerQrUri).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.orderId").value(order.toString()));
        String qrRotate="/api/v1/buyer/tenants/"+tenant+"/orders/"+order+"/qr/rotate";
        String staleQrRotation=mapper.writeValueAsString(java.util.Map.of(
            "expectedPublicRef",ref,"expectedVersion",999L));
        var beforeStaleQr=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(write(post(qrRotate),buyer,bc).content(staleQrRotation))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_QR_VERSION_CONFLICT"))
            .andExpect(header().string("Cache-Control","no-store"));
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeStaleQr,"stale QR rotation rejects without effects");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.sales_order_qr_reference
            WHERE tenant_id=? AND order_id=? AND public_ref=? AND state='ACTIVE'
            """,Integer.class,tenant,order,ref)).isEqualTo(1);
        if(reverse){
            String retiredRef=ref;
            var rotatedResponse=mvc.perform(write(post(qrRotate),buyer,bc)
                .content(mapper.writeValueAsString(java.util.Map.of("expectedPublicRef",retiredRef,
                    "expectedVersion",currentOrderQr.get("rowVersion").asLong()))))
                .andExpect(status().isOk()).andReturn().getResponse();
            ref=mapper.readTree(rotatedResponse.getContentAsString()).get("publicRef").asText();
            assertThat(ref).isNotEqualTo(retiredRef);
            var rotatedUri=requiredCanonicalLink(rotatedResponse,"related","/api/v1/buyer/orders/by-qr/"+ref);
            mvc.perform(get(rotatedUri).secure(true).cookie(buyer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(order.toString()));
            mvc.perform(get(buyerQrUri).secure(true).cookie(buyer)).andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Link"));
            mvc.perform(get(sellerQrUri).secure(true).cookie(owner)).andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Link"));
            var retiredEvidence=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post("/api/v1/buyer/orders/by-qr/"+retiredRef+"/pickup-proof"),buyer,bc)
                .content("{\"requestKey\":\"hq_retired_proof\"}")).andExpect(status().isForbidden());
            mvc.perform(write(post("/api/v1/buyer/orders/by-qr/"+retiredRef+"/request-change"),buyer,bc)
                .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",readyVersion,"requestKey","hq_retired_change"))))
                .andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,retiredEvidence,"revoked order QR cannot issue proof or request change");
        }
        if(!reverse)readyVersion=fasPickingRecoveryHttp(tenant,warehouse,order,line,itemId,ownerId,owner,oc,employee,ec,buyer,bc,kato,picking,ref,readyVersion);
        String proofPath="/api/v1/buyer/orders/by-qr/"+ref+"/pickup-proof";
        String issueBody="{\"requestKey\":\"qr_http_proof_001\"}";
        var beforeIssue=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(write(post(proofPath),owner,oc).content(issueBody)).andExpect(status().isForbidden());
        mvc.perform(write(post(proofPath),employee,ec).content(issueBody)).andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeIssue,"non-buyer proof issue denied");
        String firstProof=mapper.readTree(mvc.perform(write(post(proofPath),buyer,bc).content(issueBody))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.generation").value(1)).andExpect(jsonPath("$.expiresAt").exists())
            .andReturn().getResponse().getContentAsString()).get("rawProof").asText();
        assertThat(firstProof).hasSize(43);
        var issuedEvidence=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(write(post(proofPath),buyer,bc).content(issueBody)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PICKUP_PROOF_RECOVERY_REQUIRED"))
            .andExpect(jsonPath("$.rawProof").doesNotExist());
        NativeBusinessInvariantEvidence.unchanged(jdbc,issuedEvidence,"same key cannot disclose or rotate proof");
        if(buyerChange)
            assertBuyerPickupStateFences(tenant,order,buyerId,buyer,bc,proofPath,
                "/api/v1/buyer/orders/by-qr/"+ref+"/request-change",readyVersion);
        // Controlled fixture aging: use the real HTTP admission after a DB-persisted expiry.
        assertThat(jdbc.update("""
            UPDATE crm.sales_pickup_credential SET issued_at=?,expires_at=?
            WHERE tenant_id=? AND order_id=? AND state='ISSUED'
            """,java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(3600)),
            java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(60)),tenant,order)).isEqualTo(1);
        var expiredEvidence=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(write(post(warehouseRoot+"/handover/preview"),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("rawProof",firstProof))))
            .andExpect(status().isForbidden());
        mvc.perform(write(post(warehouseRoot+"/handover/complete"),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("rawProof",firstProof,"explicitConfirm",true,
                "expectedVersion",readyVersion,"requestKey","qr_http_expired_handover"))))
            .andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,expiredEvidence,"expired proof cannot preview or complete");
        String proof=mapper.readTree(mvc.perform(write(post(proofPath),buyer,bc)
            .content("{\"requestKey\":\"qr_http_proof_002\"}")).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.generation").value(2))
            .andReturn().getResponse().getContentAsString()).get("rawProof").asText();
        assertThat(proof).hasSize(43).isNotEqualTo(firstProof);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_pickup_credential WHERE tenant_id=? AND order_id=? AND state='REVOKED'",Integer.class,tenant,order)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_pickup_credential WHERE tenant_id=? AND order_id=? AND state='ISSUED'",Integer.class,tenant,order)).isEqualTo(1);
        var afterRotation=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(write(post(warehouseRoot+"/handover/preview"),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("rawProof",firstProof))))
            .andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,afterRotation,"revoked proof cannot preview");
        // Cross-tenant, cross-warehouse and wrong buyer are denied before any recovery.
        mvc.perform(get(picking.replace(tenant.toString(),UUID.randomUUID().toString())).secure(true).cookie(owner))
            .andExpect(status().isForbidden());
        mvc.perform(get(picking.replace(warehouse.toString(),UUID.randomUUID().toString())).secure(true).cookie(owner))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/buyer/orders/by-qr/"+ref).secure(true).cookie(owner)).andExpect(status().isForbidden());
        String reverseRoot=warehouseRoot+"/orders/"+order+"/pickup-recovery";
        long recoveryVersion=readyVersion;
        if(reverse){
            long startVersion=readyVersion;
            String startPath=reverseRoot+"/no-show";
            if(buyerChange){
                String changePath="/api/v1/buyer/orders/by-qr/"+ref+"/request-change";
                String changeBody="{\"expectedVersion\":"+readyVersion+",\"requestKey\":\"qr_http_buyer_change\"}";
                var beforeChange=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                mvc.perform(write(post(reverseRoot+"/buyer-change"),owner,oc)
                    .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",readyVersion,"requestKey","hq_no_incident"))))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUYER_CHANGE_REQUEST_REQUIRED"));
                mvc.perform(write(post(changePath),owner,oc).content(changeBody)).andExpect(status().isForbidden());
                mvc.perform(write(post(changePath),employee,ec).content(changeBody)).andExpect(status().isForbidden());
                mvc.perform(write(post(changePath),buyer,bc)
                    .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",readyVersion+100,"requestKey","hq_stale_change"))))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_VERSION_CONFLICT"));
                NativeBusinessInvariantEvidence.unchanged(jdbc,beforeChange,"non-buyer change denied");
                mvc.perform(write(post(changePath),buyer,bc).content(changeBody)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("READY_FOR_PICKUP")).andExpect(jsonPath("$.rowVersion").value(readyVersion+1));
                var afterChange=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                mvc.perform(write(post(changePath),buyer,bc).content(changeBody)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.rowVersion").value(readyVersion+1));
                mvc.perform(write(post(changePath),buyer,bc)
                    .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",readyVersion+1,"requestKey","qr_http_buyer_change"))))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PREPARATION_IDEMPOTENCY_CONFLICT"));
                mvc.perform(write(post(proofPath),buyer,bc).content("{\"requestKey\":\"qr_http_blocked_proof\"}"))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PREPARATION_EXCEPTION_OPEN"));
                NativeBusinessInvariantEvidence.unchanged(jdbc,afterChange,"buyer change replay and blocked proof");
                assertBuyerPickupStateFences(tenant,order,buyerId,buyer,bc,proofPath,changePath,readyVersion);
                startVersion=readyVersion+1;
                startPath=reverseRoot+"/buyer-change";
            }
            String start="{\"expectedVersion\":"+startVersion+",\"requestKey\":\"qr_http_reverse_start\"}";
            var beforeStartRecovery=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(startPath),buyer,bc).content(start)).andExpect(status().isForbidden());
            mvc.perform(write(post(startPath.replace(tenant.toString(),UUID.randomUUID().toString())),owner,oc).content(start))
                .andExpect(status().isForbidden());
            mvc.perform(write(post(startPath.replace(warehouse.toString(),UUID.randomUUID().toString())),owner,oc).content(start))
                .andExpect(status().isForbidden());
            mvc.perform(write(post(startPath),owner,oc)
                .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",startVersion+100,"requestKey","hq_stale_start"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_VERSION_CONFLICT"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeStartRecovery,"recovery start denies wrong scope and stale version");
            mvc.perform(write(post(startPath),owner,oc).content(start)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVERSE_PICK_PENDING")).andExpect(jsonPath("$.rowVersion").value(startVersion+1));
            var afterStartRecovery=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(startPath),owner,oc).content(start)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rowVersion").value(startVersion+1));
            mvc.perform(write(post(startPath),owner,oc)
                .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",startVersion+1,"requestKey","qr_http_reverse_start"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVERSE_PICK_IDEMPOTENCY_CONFLICT"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,afterStartRecovery,"recovery start exact replay and changed fingerprint");
            mvc.perform(write(post(reverseRoot+"/complete"),owner,oc)
                .content("{\"expectedVersion\":"+(startVersion+1)+",\"requestKey\":\"qr_http_incomplete\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVERSE_PICK_INCOMPLETE"));
            mvc.perform(write(post(warehouseRoot+"/handover/preview"),owner,oc)
                .content("{\"rawProof\":\""+proof+"\"}")).andExpect(status().isForbidden());
            recoveryVersion=startVersion+1;
        }
        final long beforeRecovery=recoveryVersion;
        String recoveryState=reverse?"REVERSE_PICK_PENDING":"READY_FOR_PICKUP";
        String recovery="{\"recipientId\":\""+ownerId+"\",\"expectedVersion\":"+beforeRecovery+",\"requestKey\":\"qr_http_recovery_001\"}";
        mvc.perform(write(put(picking+"/assignee"),owner,oc).content(recovery))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PICK_ASSIGN_STATE_INVALID"));
        String member=root+"/members/"+employeeId;
        long membershipVersion=jdbc.queryForObject("""
            SELECT m.row_version FROM public.iam_org_membership m JOIN public.iam_workspace w
                ON w.organization_id=m.organization_id WHERE w.id=? AND m.user_id=?
            """,Long.class,tenant,employeeId);
        String offboardBody="{\"expectedVersion\":"+membershipVersion+"}";
        long left;
        if(postgres){
            java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> separate=()->mvc.perform(
                write(post(member+"/offboard"),owner,oc).content(offboardBody)).andReturn();
            var afterRollback=orderedNativeHttpRace(separate,()->mvc.perform(
                write(put(picking+"/assignee"),owner,oc).content(recovery)).andReturn(),true);
            assertThat(afterRollback.getResponse().getStatus()).isEqualTo(409);
            assertThat(mapper.readTree(afterRollback.getResponse().getContentAsString()).get("code").asText())
                .isEqualTo("PICK_ASSIGN_STATE_INVALID");
            assertThat(jdbc.queryForObject("SELECT row_version FROM crm.sales_order WHERE tenant_id=? AND id=?",Long.class,tenant,order)).isEqualTo(beforeRecovery);
            // The departed employee must not be restored by a concurrent assignment.
            String assignDeparted=recovery.replace(ownerId.toString(),employeeId.toString());
            var afterCommit=orderedNativeHttpRace(separate,()->mvc.perform(
                write(put(picking+"/assignee"),owner,oc).content(assignDeparted)).andReturn(),false);
            assertThat(afterCommit.getResponse().getStatus()).isEqualTo(403);
            left=jdbc.queryForObject("""
                SELECT m.row_version FROM public.iam_org_membership m JOIN public.iam_workspace w
                    ON w.organization_id=m.organization_id WHERE w.id=? AND m.user_id=? AND m.status='LEFT'
                """,Long.class,tenant,employeeId);
            assertThat(left).isEqualTo(membershipVersion+1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_picking_assignment WHERE tenant_id=? AND order_id=?",Integer.class,tenant,order)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_preparation_receipt WHERE tenant_id=? AND request_key=?",Integer.class,tenant,"qr_http_recovery_001")).isZero();
        }else{
            left=mapper.readTree(mvc.perform(write(post(member+"/offboard"),owner,oc).content(offboardBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("rowVersion").asLong();
        }
        String rehire="{\"expectedVersion\":"+left+",\"requestId\":\""+UUID.randomUUID()+"\"}";
        mvc.perform(get(member+"/offboarding").secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.pending.QR").value(1)).andExpect(jsonPath("$.clear").value(false));
        mvc.perform(write(post(member+"/rehire"),owner,oc).content(rehire)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("IAM_RESPONSIBILITY_RECOVERY_REQUIRED"));
        mvc.perform(get(responsibility).secure(true).cookie(owner).param("assigneeUserId",employeeId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].orderId").value(order.toString()));
        var beforeResponsibilityReads=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(get(responsibility).secure(true).cookie(owner).param("assigneeUserId",employeeId.toString()).param("limit","1").param("offset","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(responsibility).secure(true).cookie(owner).param("assigneeUserId",employeeId.toString()).param("limit","101"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(responsibility).secure(true).cookie(owner).param("assigneeUserId",employeeId.toString()).param("offset","-1"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(responsibility).secure(true).cookie(owner)).andExpect(status().isBadRequest());
        mvc.perform(get(responsibility).secure(true).cookie(employee).param("assigneeUserId",employeeId.toString())).andExpect(status().isForbidden());
        mvc.perform(get(responsibility).secure(true).cookie(buyer).param("assigneeUserId",employeeId.toString())).andExpect(status().isForbidden());
        mvc.perform(get(responsibility.replace(warehouse.toString(),UUID.randomUUID().toString())).secure(true).cookie(owner).param("assigneeUserId",employeeId.toString())).andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeResponsibilityReads,"Picking responsibility page and denials");

        mvc.perform(get(picking).secure(true).cookie(employee)).andExpect(status().isForbidden());
        var stockBefore=jdbc.queryForList("SELECT on_hand,reserved,row_version FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",tenant,warehouse,itemId);
        var proofBefore=jdbc.queryForList("SELECT id,state,generation,row_version FROM crm.sales_pickup_credential WHERE tenant_id=? AND order_id=?",tenant,order);
        mvc.perform(write(put(picking+"/assignee"),owner,oc).content(recovery.replace("\"expectedVersion\":"+beforeRecovery,"\"expectedVersion\":"+(beforeRecovery-1))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_VERSION_CONFLICT"));
        // Actual PostgreSQL account/workspace fences across different HTTP commands.
        // On H2 retain the existing same-key concurrent HTTP test.
        java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> transfer=()->mvc.perform(
            write(put(picking+"/assignee"),owner,oc).content(recovery)).andReturn();
        java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> enroll=()->mvc.perform(
            write(post(member+"/rehire"),owner,oc).content(rehire)).andReturn();
        org.springframework.test.web.servlet.MvcResult concurrentInvitation=null;
        if(postgres){
            var denied=orderedNativeHttpRace(transfer,enroll,true);
            assertThat(denied.getResponse().getStatus()).isEqualTo(409);
            assertThat(mapper.readTree(denied.getResponse().getContentAsString()).get("code").asText())
                .isEqualTo("IAM_RESPONSIBILITY_RECOVERY_REQUIRED");
            assertThat(jdbc.queryForObject("SELECT row_version FROM crm.sales_order WHERE tenant_id=? AND id=?",Long.class,tenant,order))
                .isEqualTo(beforeRecovery);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_rehire_receipt WHERE tenant_id=? AND target_user_id=?",
                Integer.class,tenant,employeeId)).isZero();
            assertThat(jdbc.queryForList("SELECT id,state,generation,row_version FROM crm.sales_pickup_credential WHERE tenant_id=? AND order_id=?",tenant,order)).isEqualTo(proofBefore);
            assertThat(jdbc.queryForList("SELECT on_hand,reserved,row_version FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",tenant,warehouse,itemId)).isEqualTo(stockBefore);
            concurrentInvitation=orderedNativeHttpRace(transfer,enroll,false);
            assertThat(concurrentInvitation.getResponse().getStatus()).isEqualTo(200);
        }
        assertThat(raceRequests(()->mvc.perform(write(put(picking+"/assignee"),owner,oc).content(recovery))
            .andReturn().getResponse().getStatus())).containsExactly(200,200);
        mvc.perform(write(put(picking+"/assignee"),owner,oc).content(recovery)).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value(recoveryState)).andExpect(jsonPath("$.rowVersion").value(beforeRecovery+1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_picking_assignment WHERE tenant_id=? AND order_id=?",
            Integer.class,tenant,order)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_preparation_receipt WHERE tenant_id=? AND request_key=?",
            Integer.class,tenant,"qr_http_recovery_001")).isEqualTo(1);
        mvc.perform(get(picking).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.work.assignee").value(ownerId.toString())).andExpect(jsonPath("$.lines[0].picked").value(true));
        assertThat(jdbc.queryForList("SELECT on_hand,reserved,row_version FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",tenant,warehouse,itemId)).isEqualTo(stockBefore);
        assertThat(jdbc.queryForList("SELECT id,state,generation,row_version FROM crm.sales_pickup_credential WHERE tenant_id=? AND order_id=?",tenant,order)).isEqualTo(proofBefore);
        mvc.perform(get(prefix+"/sales/orders").secure(true).cookie(owner).param("status","REVERSE_PICK_PENDING")).andExpect(status().isOk());
        mvc.perform(get(responsibility).secure(true).cookie(owner).param("assigneeUserId",employeeId.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(member+"/offboarding").secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.clear").value(true));
        var invitation=mapper.readTree(mvc.perform(write(post(member+"/rehire"),owner,oc).content(rehire))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        if(concurrentInvitation!=null){
            var committed=mapper.readTree(concurrentInvitation.getResponse().getContentAsString());
            assertThat(invitation.get("invitationId")).isEqualTo(committed.get("invitationId"));
            assertThat(invitation.get("generation")).isEqualTo(committed.get("generation"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_rehire_receipt WHERE tenant_id=? AND target_user_id=?",
            Integer.class,tenant,employeeId)).isEqualTo(1);
        if(committedDrift){
            // This tenant belongs solely to this test. Commit the synthetic
            // inconsistent assignment and leave append-only history intact.
            var xdTx=new org.springframework.transaction.support.TransactionTemplate(
                context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
            xdTx.executeWithoutResult(status->{
                assertThat(jdbc.update("""
                    INSERT INTO crm.sales_picking_assignment
                        (tenant_id,order_id,assigned_version,warehouse_id,assigned_by,previous_picker,assigned_to,assigned_at)
                    SELECT a.tenant_id,a.order_id,a.assigned_version+1,a.warehouse_id,?,a.assigned_to,?,CURRENT_TIMESTAMP
                    FROM crm.sales_picking_assignment a WHERE a.tenant_id=? AND a.order_id=? AND a.assigned_to=?
                      AND NOT EXISTS(SELECT 1 FROM crm.sales_picking_assignment newer
                        WHERE newer.tenant_id=a.tenant_id AND newer.order_id=a.order_id AND newer.assigned_version>a.assigned_version)
                    """,ownerId,employeeId,tenant,order,ownerId)).isEqualTo(1);
            });
            assertThat(jdbc.queryForObject("SELECT assigned_to FROM crm.sales_picking_assignment WHERE tenant_id=? AND order_id=? ORDER BY assigned_version DESC LIMIT 1",
                UUID.class,tenant,order)).isEqualTo(employeeId);
            var xdCommitted=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(root+"/invitations/"+invitation.get("invitationId").asText()+"/accept"),employee,ec)
                .content("{\"generation\":"+invitation.get("generation").asLong()+",\"expectedVersion\":0}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IAM_RESPONSIBILITY_RECOVERY_REQUIRED"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,xdCommitted,"committed isolated picking drift blocks activation");
            mvc.perform(get(member+"/offboarding").secure(true).cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.pending.QR").value(1)).andExpect(jsonPath("$.clear").value(false));
            return;
        }
        // F2.2D: immutable history; append a later assignment only inside
        // a rollback-only fixture. This is not committed-drift proof.
        if(postgres){
            var xdBeforePickingDrift=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            String xdAcceptPath=root+"/invitations/"+invitation.get("invitationId").asText()+"/accept";
            String xdAcceptBody="{\"generation\":"+invitation.get("generation").asLong()+",\"expectedVersion\":0}";
            UUID xdInvitation=UUID.fromString(invitation.get("invitationId").asText());
            var xdTx=new org.springframework.transaction.support.TransactionTemplate(
                context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
            xdTx.executeWithoutResult(status->{
                try{
                    assertThat(jdbc.update("""
                        INSERT INTO crm.sales_picking_assignment
                          (tenant_id,order_id,assigned_version,warehouse_id,assigned_by,previous_picker,assigned_to,assigned_at)
                        SELECT a.tenant_id,a.order_id,a.assigned_version+1,a.warehouse_id,?,a.assigned_to,?,CURRENT_TIMESTAMP
                        FROM crm.sales_picking_assignment a
                        WHERE a.tenant_id=? AND a.order_id=? AND a.assigned_to=?
                          AND NOT EXISTS (SELECT 1 FROM crm.sales_picking_assignment newer
                            WHERE newer.tenant_id=a.tenant_id AND newer.order_id=a.order_id
                              AND newer.assigned_version>a.assigned_version)
                        """,ownerId,employeeId,tenant,order,ownerId)).isEqualTo(1);
                    performRaceRequest(()->mvc.perform(write(post(xdAcceptPath),employee,ec).content(xdAcceptBody))
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.code").value("IAM_RESPONSIBILITY_RECOVERY_REQUIRED")).andReturn());
                    assertThat(jdbc.queryForObject("SELECT status FROM public.iam_member_invitation WHERE invitation_id=?",
                        String.class,xdInvitation)).isEqualTo("PENDING");
                    assertThat(jdbc.queryForObject("SELECT row_version FROM public.iam_member_invitation WHERE invitation_id=?",
                        Long.class,xdInvitation)).isZero();
                }finally{status.setRollbackOnly();}
            });
            NativeBusinessInvariantEvidence.unchanged(jdbc,xdBeforePickingDrift,"rollback-only picking drift fixture");
        }
        mvc.perform(write(post(root+"/invitations/"+invitation.get("invitationId").asText()+"/accept"),employee,ec)
            .content("{\"generation\":"+invitation.get("generation").asLong()+",\"expectedVersion\":0}")).andExpect(status().isOk());
        mvc.perform(get(picking).secure(true).cookie(employee)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_warehouse_staff_scope WHERE tenant_id=? AND actor_user_id=? AND state='ACTIVE'",Integer.class,tenant,employeeId)).isZero();
        var beforeHandover=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        String handover="{\"rawProof\":\""+proof+"\",\"explicitConfirm\":true,\"expectedVersion\":"+(beforeRecovery+1)+",\"requestKey\":\"qr_http_handover_001\"}";
        mvc.perform(write(post(warehouseRoot+"/handover/complete"),employee,ec).content(handover)).andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeHandover,"rehired picker handover denied");
        if(reverse){
            mvc.perform(write(post(warehouseRoot+"/handover/complete"),owner,oc).content(handover)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_READY_OR_VERSION_CHANGED"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeHandover,"handover while reverse picking");
            String reverseLine="{\"itemId\":\""+itemId+"\",\"quantity\":2,\"expectedVersion\":"+(beforeRecovery+1)+
                ",\"requestKey\":\"qr_http_reverse_line\"}";
            String reverseLinePath=reverseRoot+"/lines/"+line+"/reverse";
            mvc.perform(write(post(reverseLinePath),employee,ec).content(reverseLine)).andExpect(status().isForbidden());
            mvc.perform(write(post(reverseLinePath.replace(tenant.toString(),UUID.randomUUID().toString())),owner,oc).content(reverseLine))
                .andExpect(status().isForbidden());
            mvc.perform(write(post(reverseLinePath.replace(warehouse.toString(),UUID.randomUUID().toString())),owner,oc).content(reverseLine))
                .andExpect(status().isForbidden());
            mvc.perform(get(picking).secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.work.status").value("REVERSE_PICK_PENDING"))
                .andExpect(jsonPath("$.work.rowVersion").value(beforeRecovery+1))
                .andExpect(jsonPath("$.lines[0].orderLineId").value(line.toString()))
                .andExpect(jsonPath("$.lines[0].reversePicked").value(false));
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeHandover,"rehired picker reverse denied");
            mvc.perform(write(post(reverseRoot+"/lines/"+line+"/reverse"),owner,oc)
                .content(reverseLine.replace("\"quantity\":2","\"quantity\":1")))
                .andExpect(status().isBadRequest());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeHandover,"incorrect physical return quantity denied");
            mvc.perform(write(post(reverseLinePath),owner,oc).content(reverseLine))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(beforeRecovery+2));
            var afterReverseLine=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(reverseLinePath),owner,oc).content(reverseLine))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(beforeRecovery+2));
            mvc.perform(write(post(reverseLinePath),owner,oc).content(reverseLine.replace("\"quantity\":2","\"quantity\":1")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVERSE_PICK_IDEMPOTENCY_CONFLICT"));
            mvc.perform(get(picking).secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.work.status").value("REVERSE_PICK_PENDING"))
                .andExpect(jsonPath("$.work.rowVersion").value(beforeRecovery+2))
                .andExpect(jsonPath("$.lines[0].orderLineId").value(line.toString()))
                .andExpect(jsonPath("$.lines[0].reversePicked").value(true));
            NativeBusinessInvariantEvidence.unchanged(jdbc,afterReverseLine,"reopened reverse progress and changed fingerprint have no effects");
            assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("10");
            assertThat(jdbc.queryForObject("SELECT reserved FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("2");
            String finish="{\"expectedVersion\":"+(beforeRecovery+2)+",\"requestKey\":\"qr_http_reverse_finish\"}";
            String finishPath=reverseRoot+"/complete";
            var beforeFinishRecovery=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(finishPath),employee,ec).content(finish)).andExpect(status().isForbidden());
            mvc.perform(write(post(finishPath.replace(tenant.toString(),UUID.randomUUID().toString())),owner,oc).content(finish))
                .andExpect(status().isForbidden());
            mvc.perform(write(post(finishPath.replace(warehouse.toString(),UUID.randomUUID().toString())),owner,oc).content(finish))
                .andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeFinishRecovery,"recovery complete rejects wrong scope");
            mvc.perform(write(post(finishPath),owner,oc).content(finish)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
            var afterFinishRecovery=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(finishPath),owner,oc).content(finish)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
            mvc.perform(write(post(finishPath),employee,ec).content(finish)).andExpect(status().isForbidden());
            mvc.perform(write(post(finishPath),owner,oc)
                .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",beforeRecovery+3,"requestKey","qr_http_reverse_finish"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVERSE_PICK_IDEMPOTENCY_CONFLICT"));
            mvc.perform(get("/api/v1/buyer/orders/by-qr/"+ref).secure(true).cookie(buyer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.rowVersion").value(beforeRecovery+3));
            NativeBusinessInvariantEvidence.unchanged(jdbc,afterFinishRecovery,"terminal recovery replay, denied commands and buyer reopen");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_pickup_handover WHERE tenant_id=? AND order_id=?",Integer.class,tenant,order)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_reverse_pick_line WHERE tenant_id=? AND order_id=?",Integer.class,tenant,order)).isEqualTo(1);
        }else{
            // FAS Handover: qualify the actual preview and complete routes on the same ready order.
            String previewBody=mapper.writeValueAsString(java.util.Map.of("rawProof",proof));
            String previewPath=warehouseRoot+"/handover/preview";
            String completePath=warehouseRoot+"/handover/complete";
            String previewResponse=mvc.perform(write(post(previewPath),owner,oc).content(previewBody))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.orderId").value(order.toString()))
                .andExpect(jsonPath("$.warehouseId").value(warehouse.toString()))
                .andExpect(jsonPath("$.status").value("READY_FOR_PICKUP"))
                .andExpect(jsonPath("$.lines").value(1))
                .andExpect(jsonPath("$.rowVersion").value(beforeRecovery+1))
                .andExpect(jsonPath("$.expiresAt").exists())
                .andExpect(jsonPath("$.rawProof").doesNotExist())
                .andReturn().getResponse().getContentAsString();
            String repeatedPreview=mvc.perform(write(post(previewPath),owner,oc).content(previewBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(mapper.readTree(repeatedPreview)).isEqualTo(mapper.readTree(previewResponse));
            mvc.perform(write(post(previewPath),employee,ec).content(previewBody)).andExpect(status().isForbidden());
            mvc.perform(write(post(previewPath.replace(warehouse.toString(),UUID.randomUUID().toString())),owner,oc)
                .content(previewBody)).andExpect(status().isForbidden());
            mvc.perform(write(post(previewPath.replace(tenant.toString(),UUID.randomUUID().toString())),owner,oc)
                .content(previewBody)).andExpect(status().isForbidden());
            mvc.perform(write(post(previewPath),owner,oc).content("{\"rawProof\":\"invalid\"}"))
                .andExpect(status().isBadRequest());
            mvc.perform(write(post(completePath),owner,oc).content(handover.replace("\"explicitConfirm\":true","\"explicitConfirm\":false")))
                .andExpect(status().isBadRequest());
            String staleHandover=mapper.writeValueAsString(java.util.Map.of("rawProof",proof,"explicitConfirm",true,
                "expectedVersion",beforeRecovery,"requestKey","qr_http_handover_stale"));
            mvc.perform(write(post(completePath),owner,oc).content(staleHandover))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_NOT_READY_OR_VERSION_CHANGED"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeHandover,"handover preview and rejected commands have no effects");
            String firstHandover=mvc.perform(write(post(completePath),owner,oc).content(handover)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.fulfilledLines").value(1))
                .andExpect(jsonPath("$.rawProof").doesNotExist())
                .andReturn().getResponse().getContentAsString();
            var committedHandover=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            String replayHandover=mvc.perform(write(post(completePath),owner,oc).content(handover))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(mapper.readTree(replayHandover)).isEqualTo(mapper.readTree(firstHandover));
            mvc.perform(write(post(completePath),owner,oc)
                .content(handover.replace("qr_http_handover_001","qr_http_handover_new")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_NOT_READY_OR_VERSION_CHANGED"));
            mvc.perform(write(post(previewPath),owner,oc).content(previewBody)).andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,committedHandover,"committed handover replay and consumed proof denials");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_pickup_handover WHERE tenant_id=? AND order_id=?",Integer.class,tenant,order)).isEqualTo(1);
        }
        NativeBusinessInvariantEvidence.stockConservation(jdbc,tenant,warehouse,itemId,reverse?10:8,0,0,"terminal handover or reverse");
        NativeBusinessInvariantEvidence.handoverLinkedDebit(jdbc,tenant,order,warehouse,itemId,reverse);
        NativeBusinessInvariantEvidence.financialUnchanged(jdbc,tenant,order,xdFinancial,"terminal handover or reverse");
        var beforeTerminalPicking=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        mvc.perform(get(picking+"/exceptions/current").secure(true).cookie(owner)).andExpect(status().isNotFound());
        mvc.perform(get(picking.replace(warehouse.toString(),UUID.randomUUID().toString())+"/exceptions/current").secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(get(picking+"/exceptions/current").secure(true).cookie(employee)).andExpect(status().isForbidden());
        mvc.perform(get(pickingQueue).secure(true).cookie(owner)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(responsibility).secure(true).cookie(owner).param("assigneeUserId",ownerId.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeTerminalPicking,"terminal Picking reads without stock or version changes");
        assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo(reverse?"10":"8");
        assertThat(jdbc.queryForObject("SELECT reserved FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("0");
        if(!reverse){
            // Same buyer/order/warehouse/line: complete the physical return via HTTP, not service fixtures.
            String createReturn=mapper.writeValueAsString(java.util.Map.of("orderLineId",line.toString(),
                "quantity",1,"reasonCode","DAMAGED","policyVersion","UAT_1","requestKey","journey_return_create"));
            String buyerReturns="/api/v1/buyer/orders/by-qr/"+ref+"/returns";
            String returnId=mapper.readTree(mvc.perform(write(post(buyerReturns),buyer,bc).content(createReturn))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("requestId").asText();
            mvc.perform(write(post(buyerReturns),buyer,bc).content(createReturn))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requestId").value(returnId));
            var beforeReturnConflict=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(buyerReturns),buyer,bc).content(mapper.writeValueAsString(java.util.Map.of("orderLineId",line.toString(),"quantity",2,"reasonCode","DAMAGED","policyVersion","UAT_1","requestKey","journey_return_create"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETURN_IDEMPOTENCY_CONFLICT"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeReturnConflict,"return create changed payload replay");
            String sellerReturn=prefix+"/sales/returns/"+returnId;
            mvc.perform(write(post(sellerReturn+"/review"),owner,oc)
                .content("{\"expectedVersion\":0,\"policyVersion\":\"UAT_1\",\"requestKey\":\"journey_return_review\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(1));
            mvc.perform(write(post(sellerReturn+"/approve"),owner,oc)
                .content("{\"expectedVersion\":1,\"policyVersion\":\"UAT_1\",\"requestKey\":\"journey_return_approve\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(2));
            var beforeStaleReview=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(sellerReturn+"/reject"),owner,oc)
                .content("{\"expectedVersion\":1,\"policyVersion\":\"UAT_1\",\"requestKey\":\"journey_return_stale_reject\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETURN_REVIEW_VERSION_CONFLICT"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeStaleReview,"stale return review");
            String returnProofPath="/api/v1/buyer/tenants/"+tenant+"/returns/"+returnId+"/reception-proof";
            String proofBody="{\"requestKey\":\"journey_return_proof\"}";
            var beforeProof=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(returnProofPath),owner,oc).content(proofBody))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.rawProof").doesNotExist());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeProof,"non-buyer proof issuance denied");
            String returnProof=mapper.readTree(mvc.perform(write(post(returnProofPath),buyer,bc)
                .content(proofBody)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString()).get("rawProof").asText();
            var beforeLostProof=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(returnProofPath),buyer,bc).content("{\"requestKey\":\"journey_return_proof\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETURN_PROOF_RECOVERY_REQUIRED"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeLostProof,"lost proof response same key");
            String oldReturnProof=returnProof;
            returnProof=mapper.readTree(mvc.perform(write(post(returnProofPath),buyer,bc)
                .content("{\"requestKey\":\"journey_return_proof_recovery\"}")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.generation").value(2))
                .andReturn().getResponse().getContentAsString()).get("rawProof").asText();
            assertThat(returnProof).isNotEqualTo(oldReturnProof);
            String physicalReturn=warehouseRoot+"/returns/"+returnId;
            String receiveBody="{\"expectedVersion\":2,\"rawProof\":\""+returnProof+"\",\"requestKey\":\"journey_return_receive\"}";
            var beforeReceive=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(physicalReturn+"/receive"),employee,ec).content(receiveBody)).andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeReceive,"return receive without warehouse grant");
            mvc.perform(write(post(physicalReturn+"/receive"),owner,oc).content(receiveBody.replace(returnProof,oldReturnProof)))
                .andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeReceive,"rotated return proof denied");
            NativeBusinessInvariantEvidence.failReturnReceptionInsert(jdbc,tenant,UUID.fromString(returnId),
                ()->mvc.perform(write(post(physicalReturn+"/receive"),owner,oc).content(receiveBody)).andReturn());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeReceive,"return reception and proof consumption rollback");
            mvc.perform(write(post(physicalReturn+"/receive"),owner,oc).content(receiveBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("RECEIVED")).andExpect(jsonPath("$.version").value(4));
            var committedReceive=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(physicalReturn+"/receive"),owner,oc).content(receiveBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(4));
            NativeBusinessInvariantEvidence.unchanged(jdbc,committedReceive,"committed reception replay");
            String inspectPath=physicalReturn+"/inspect";
            String inspectBody="{\"expectedVersion\":4,\"disposition\":\"RESTOCK\",\"evidence\":\"INSPECT_MVP\",\"requestKey\":\"journey_return_inspect\"}";
            mvc.perform(write(post(inspectPath),employee,ec).content(inspectBody))
                .andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,committedReceive,"return inspection without warehouse grant");
            var inspected=mapper.readTree(mvc.perform(write(post(inspectPath),owner,oc).content(inspectBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("INSPECTED"))
                .andExpect(jsonPath("$.version").value(5))
                .andReturn().getResponse().getContentAsString());
            assertThat(inspected.path("evidenceId").asText()).isNotBlank();
            var committedInspection=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(inspectPath),owner,oc).content(inspectBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("INSPECTED"))
                .andExpect(jsonPath("$.version").value(5))
                .andExpect(jsonPath("$.evidenceId").value(inspected.path("evidenceId").asText()));
            NativeBusinessInvariantEvidence.unchanged(jdbc,committedInspection,"committed return inspection replay");
            assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("8");
            NativeBusinessInvariantEvidence.stockConservation(jdbc,tenant,warehouse,itemId,8,0,0,"return inspected before posting");
            NativeBusinessInvariantEvidence.financialUnchanged(jdbc,tenant,order,xdFinancial,"physical return reception and inspection");
            String postingBody="{\"expectedVersion\":5,\"requestKey\":\"journey_return_post\"}";
            var beforePosting=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(physicalReturn+"/inspect"),owner,oc)
                .content("{\"expectedVersion\":5,\"disposition\":\"RESTOCK\",\"evidence\":\"INSPECT_MVP\",\"requestKey\":\"journey_return_inspect\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETURN_INSPECTION_REPLAY_CONFLICT"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforePosting,"return inspection changed version replay");
            NativeBusinessInvariantEvidence.failReturnPostingInsert(jdbc,tenant,UUID.fromString(returnId),
                ()->mvc.perform(write(post(physicalReturn+"/post"),owner,oc).content(postingBody)).andReturn());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforePosting,"return posting and inventory rollback");
            var posted=mapper.readTree(mvc.perform(write(post(physicalReturn+"/post"),owner,oc).content(postingBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("RESTOCKED"))
                .andReturn().getResponse().getContentAsString());
            var committedPosting=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(physicalReturn+"/post"),owner,oc).content(postingBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.evidenceId").value(posted.get("evidenceId").asText()));
            NativeBusinessInvariantEvidence.unchanged(jdbc,committedPosting,"committed return posting replay");
            mvc.perform(write(post(physicalReturn+"/post"),owner,oc).content(postingBody.replace("\"expectedVersion\":5","\"expectedVersion\":6")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETURN_POST_REPLAY_CONFLICT"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,committedPosting,"return posting changed version replay");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_return_posting WHERE tenant_id=? AND return_id=?",
                Integer.class,tenant,UUID.fromString(returnId))).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("9");
            assertThat(jdbc.queryForObject("SELECT reserved FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("0");
            assertThat(jdbc.queryForObject("SELECT status FROM crm.sales_order WHERE tenant_id=? AND id=?",
                String.class,tenant,order)).isEqualTo("COMPLETED");

            NativeBusinessInvariantEvidence.stockConservation(jdbc,tenant,warehouse,itemId,9,0,0,"return restocked");
            NativeBusinessInvariantEvidence.financialUnchanged(jdbc,tenant,order,xdFinancial,"return restock");
            if(postgres)assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_return_posting p
                JOIN crm.sales_return_line l ON l.tenant_id=p.tenant_id AND l.return_id=p.return_id
                JOIN crm.inv_stock_movement m ON m.tenant_id=p.tenant_id AND m.id=p.movement_id
                WHERE p.tenant_id=? AND p.return_id=? AND l.order_id=? AND p.warehouse_id=? AND p.item_id=?
                  AND p.disposition='RESTOCK' AND m.location_id=p.warehouse_id AND m.item_id=p.item_id
                  AND m.delta_quantity=p.quantity AND p.quantity=l.quantity AND p.quantity=1
                """,Integer.class,tenant,UUID.fromString(returnId),order,warehouse,itemId)).isEqualTo(1);
            // Returns R1.1: rediscovery, ownership, role/warehouse and bounded pagination.
            String buyerList="/api/v1/buyer/returns", buyerDetail="/api/v1/buyer/tenants/"+tenant+"/returns/"+returnId;
            String sellerList=prefix+"/sales/returns", warehouseList=warehouseRoot+"/returns";
            mvc.perform(get(buyerList).secure(true).cookie(buyer).param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].returnId").value(returnId));
            mvc.perform(get(buyerList).secure(true).cookie(buyer).param("page","1").param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get(buyerDetail).secure(true).cookie(owner)).andExpect(status().isForbidden());
            mvc.perform(get(buyerList).secure(true).cookie(owner)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            for(String listPath:java.util.List.of(sellerList,warehouseList)){
                mvc.perform(get(listPath).secure(true).cookie(owner).param("state","RESTOCKED").param("size","1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].returnId").value(returnId));
                mvc.perform(get(listPath).secure(true).cookie(owner).param("state","REQUESTED"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
                mvc.perform(get(listPath).secure(true).cookie(owner).param("size","101")).andExpect(status().isBadRequest());
                mvc.perform(get(listPath).secure(true).cookie(buyer)).andExpect(status().isForbidden());
            }
            for(String detailPath:java.util.List.of(sellerReturn,physicalReturn))
                mvc.perform(get(detailPath).secure(true).cookie(buyer)).andExpect(status().isForbidden());
            for(String detailPath:java.util.List.of(buyerDetail,sellerReturn,physicalReturn)){
                Cookie reader=detailPath.equals(buyerDetail)?buyer:owner;
                mvc.perform(get(detailPath).secure(true).cookie(reader)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.summary.returnId").value(returnId))
                    .andExpect(jsonPath("$.summary.state").value("RESTOCKED"))
                    .andExpect(jsonPath("$.summary.rowVersion").value(6))
                    .andExpect(jsonPath("$.lines[0].orderLineId").value(line.toString()))
                    .andExpect(jsonPath("$.lines[0].quantity").value(1))
                    .andExpect(jsonPath("$.events.length()").value(7))
                    .andExpect(jsonPath("$.rawProof").doesNotExist());
                mvc.perform(get(detailPath.replace(returnId,UUID.randomUUID().toString())).secure(true).cookie(reader))
                    .andExpect(status().isForbidden());
            }
            var beforeDeniedReads=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            String otherTenant=UUID.randomUUID().toString();
            String otherWarehouse=UUID.randomUUID().toString();
            for(String path:java.util.List.of(sellerList,sellerReturn,warehouseList,physicalReturn)){
                mvc.perform(get(path).secure(true).cookie(employee)).andExpect(status().isForbidden());
                mvc.perform(get(path.replace(tenant.toString(),otherTenant)).secure(true).cookie(owner))
                    .andExpect(status().isForbidden());
            }
            mvc.perform(get(buyerDetail.replace(tenant.toString(),otherTenant)).secure(true).cookie(buyer))
                .andExpect(status().isForbidden());
            for(String path:java.util.List.of(warehouseList,physicalReturn)){
                mvc.perform(get(path.replace(warehouse.toString(),otherWarehouse)).secure(true).cookie(owner))
                    .andExpect(status().isForbidden());
            }
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeDeniedReads,"return reads outside role, tenant, or warehouse scope");
            // R1.2: reject remaining capacity, exact replay, then reuse released quantity.
            String rejectedId=mapper.readTree(mvc.perform(write(post(buyerReturns),buyer,bc)
                .content(createReturn.replace("journey_return_create","journey_return_reject_create")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("requestId").asText();
            String rejectedPath=sellerList+"/"+rejectedId;
            mvc.perform(write(post(rejectedPath+"/review"),owner,oc)
                .content("{\"expectedVersion\":0,\"policyVersion\":\"UAT_1\",\"requestKey\":\"journey_return_review_reject\"}"))
                .andExpect(status().isOk());
            String rejectBody="{\"expectedVersion\":1,\"policyVersion\":\"UAT_1\",\"requestKey\":\"journey_return_reject\"}";
            mvc.perform(write(post(rejectedPath+"/reject"),buyer,bc).content(rejectBody)).andExpect(status().isForbidden());
            mvc.perform(write(post(rejectedPath+"/reject"),owner,oc).content(rejectBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("REJECTED"));
            var committedReject=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(rejectedPath+"/reject"),owner,oc).content(rejectBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("REJECTED"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,committedReject,"rejected return exact replay");
            // R1.3: independent claim reuses released capacity; dispose quarantined unit.
            String quarantineId=mapper.readTree(mvc.perform(write(post(buyerReturns),buyer,bc)
                .content(createReturn.replace("journey_return_create","journey_return_quarantine_create")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("requestId").asText();
            String qs=sellerList+"/"+quarantineId,qw=warehouseList+"/"+quarantineId;
            mvc.perform(write(post(qs+"/review"),owner,oc)
                .content("{\"expectedVersion\":0,\"policyVersion\":\"UAT_1\",\"requestKey\":\"journey_quarantine_review\"}")).andExpect(status().isOk());
            mvc.perform(write(post(qs+"/approve"),owner,oc)
                .content("{\"expectedVersion\":1,\"policyVersion\":\"UAT_1\",\"requestKey\":\"journey_quarantine_approve\"}")).andExpect(status().isOk());
            String qp=mapper.readTree(mvc.perform(write(post("/api/v1/buyer/tenants/"+tenant+"/returns/"+quarantineId+"/reception-proof"),buyer,bc)
                .content("{\"requestKey\":\"journey_quarantine_proof\"}")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("rawProof").asText();
            mvc.perform(write(post(qw+"/receive"),owner,oc)
                .content("{\"expectedVersion\":2,\"rawProof\":\""+qp+"\",\"requestKey\":\"journey_quarantine_receive\"}")).andExpect(status().isOk());
            mvc.perform(write(post(qw+"/inspect"),owner,oc)
                .content("{\"expectedVersion\":4,\"disposition\":\"QUARANTINE\",\"evidence\":\"QUARANTINE_MVP\",\"requestKey\":\"journey_quarantine_inspect\"}")).andExpect(status().isOk());
            mvc.perform(write(post(qw+"/post"),owner,oc)
                .content("{\"expectedVersion\":5,\"requestKey\":\"journey_quarantine_post\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("QUARANTINED"));
            String quarantineQueue=qw.substring(0,qw.lastIndexOf('/'));
            var beforeQuarantineReads=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(get(quarantineQueue).secure(true).cookie(owner).param("state","QUARANTINED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].returnId").value(quarantineId.toString()));
            mvc.perform(get(quarantineQueue).secure(true).cookie(owner).param("state","QUARANTINED")
                .param("itemId",itemId.toString()).param("orderId",order.toString()).param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].returnId").value(quarantineId));
            for(String filter:java.util.List.of("itemId","orderId"))
                mvc.perform(get(quarantineQueue).secure(true).cookie(owner).param("state","QUARANTINED")
                    .param(filter,UUID.randomUUID().toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get(quarantineQueue).secure(true).cookie(owner).param("state","QUARANTINED")
                .param("itemId",itemId.toString()).param("orderId",order.toString()).param("size","1").param("page","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get(quarantineQueue).secure(true).cookie(buyer).param("itemId",itemId.toString()))
                .andExpect(status().isForbidden());
            mvc.perform(get(quarantineQueue.replace(warehouse.toString(),UUID.randomUUID().toString()))
                .secure(true).cookie(owner).param("itemId",itemId.toString())).andExpect(status().isForbidden());
            mvc.perform(get(qw).secure(true).cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.state").value("QUARANTINED"))
                .andExpect(jsonPath("$.summary.rowVersion").value(6));
            mvc.perform(get(qw).secure(true).cookie(buyer)).andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeQuarantineReads,"FC05 quarantine scoped discovery");
            NativeBusinessInvariantEvidence.stockConservation(jdbc,tenant,warehouse,itemId,9,0,1,"quarantine posted");
            NativeBusinessInvariantEvidence.financialUnchanged(jdbc,tenant,order,xdFinancial,"quarantine posted");
            String resolveBody="{\"expectedVersion\":6,\"action\":\"DISPOSE\",\"evidence\":\"DISPOSE_MVP\",\"requestKey\":\"journey_quarantine_resolve\"}";
            if(quarantineRestock)resolveBody=resolveBody.replace("DISPOSE","RESTOCK");
            String targetState=quarantineRestock?"RESTOCKED":"DISPOSED";
            var beforeResolve=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(qw+"/quarantine/resolve"),buyer,bc).content(resolveBody)).andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeResolve,"unauthorized quarantine disposal");
            mvc.perform(write(post(qw+"/quarantine/resolve"),owner,oc).content(resolveBody)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value(targetState));
            var committedResolve=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(get(quarantineQueue).secure(true).cookie(owner).param("state","QUARANTINED")
                .param("itemId",itemId.toString()).param("orderId",order.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get(quarantineQueue).secure(true).cookie(owner).param("state",targetState)
                .param("itemId",itemId.toString()).param("orderId",order.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].returnId").value(quarantineId));
            mvc.perform(get(qw).secure(true).cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.state").value(targetState))
                .andExpect(jsonPath("$.summary.rowVersion").value(7));
            mvc.perform(write(post(qw+"/quarantine/resolve"),owner,oc).content(resolveBody)).andExpect(status().isOk());
            mvc.perform(write(post(qw+"/quarantine/resolve"),owner,oc).content(resolveBody.replace(quarantineRestock?"\"action\":\"RESTOCK\"":"\"action\":\"DISPOSE\"",quarantineRestock?"\"action\":\"DISPOSE\"":"\"action\":\"RESTOCK\"")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUARANTINE_REPLAY_CONFLICT"));
            NativeBusinessInvariantEvidence.unchanged(jdbc,committedResolve,"quarantine replay and changed action");
            assertThat(jdbc.queryForObject("SELECT quantity FROM crm.inv_return_quarantine_balance WHERE tenant_id=? AND warehouse_id=? AND item_id=?",
                java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("0");
            assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo(quarantineRestock?"10":"9");

            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_return_quarantine_resolution WHERE tenant_id=? AND return_id=?",
                Integer.class,tenant,UUID.fromString(quarantineId))).isEqualTo(1);
            NativeBusinessInvariantEvidence.stockConservation(jdbc,tenant,warehouse,itemId,quarantineRestock?10:9,0,0,"quarantine resolved");
            NativeBusinessInvariantEvidence.financialUnchanged(jdbc,tenant,order,xdFinancial,"quarantine resolved");
            if(quarantineRestock){
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.sales_return_quarantine_resolution q
                    JOIN crm.inv_stock_movement m ON m.tenant_id=q.tenant_id AND m.id=q.stock_movement_id
                    WHERE q.tenant_id=? AND q.return_id=? AND m.delta_quantity=1
                    """,Integer.class,tenant,UUID.fromString(quarantineId))).isEqualTo(1);
                return;
            }

            // R02-Q5: actual seller read/history and successful stocktake cancellation.
            String salesRoot=prefix+"/sales/orders";
            mvc.perform(get(salesRoot).secure(true).cookie(owner).param("status","COMPLETED").param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(order.toString()))
                .andExpect(jsonPath("$.totalElements").value(1));
            mvc.perform(get(salesRoot).secure(true).cookie(owner).param("status","COMPLETED").param("size","1").param("page","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get(salesRoot).secure(true).cookie(owner).param("size","101")).andExpect(status().isBadRequest());
            mvc.perform(get(salesRoot+"/"+order).secure(true).cookie(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.order.id").value(order.toString()))
                .andExpect(jsonPath("$.order.status").value("COMPLETED"))
                .andExpect(jsonPath("$.lines[0].quantity").value(2))
                .andExpect(jsonPath("$.lines[0].unitPriceSnapshot").value(100));
            mvc.perform(get(salesRoot+"/"+order+"/events").secure(true).cookie(owner).param("size","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].eventType").value("COMPLETED"));
            mvc.perform(get(salesRoot+"/"+order).secure(true).cookie(buyer)).andExpect(status().isForbidden());
            mvc.perform(get(salesRoot+"/"+order+"/events").secure(true).cookie(buyer)).andExpect(status().isForbidden());
            String cancelTakes=prefix+"/inventory/stocktakes";
            String cancelStart=mapper.writeValueAsString(java.util.Map.of("locationId",warehouse,
                "itemIds",java.util.List.of(itemId),"requestKey","r02_cancel_"+UUID.randomUUID()));
            UUID cancelTake=UUID.fromString(mapper.readTree(mvc.perform(write(post(cancelTakes),owner,oc).content(cancelStart))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText());
            String cancelPath=cancelTakes+"/"+cancelTake;
            mvc.perform(write(post(cancelPath+"/cancel"),buyer,bc)).andExpect(status().isForbidden());
            mvc.perform(write(post(cancelPath+"/cancel"),owner,oc)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND source_type='STOCKTAKE' AND source_id=?",
                Integer.class,tenant,cancelTake)).isZero();
            assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("9");

            // R02: qualify real counted deltas and diagnostic drift on this isolated tenant
            // after the existing commercial journey, without modifying production code.
            String takes=prefix+"/inventory/stocktakes";
            int book=9;
            for(int counted:new int[]{11,9}){
                String startCount=mapper.writeValueAsString(java.util.Map.of("locationId",warehouse,
                    "itemIds",java.util.List.of(itemId),"requestKey","r02_take_"+UUID.randomUUID()));
                UUID id=UUID.fromString(mapper.readTree(mvc.perform(write(post(takes),owner,oc).content(startCount))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].bookOnHand").value(book))
                    .andReturn().getResponse().getContentAsString()).get("id").asText());
                String take=takes+"/"+id;
                mvc.perform(write(put(take+"/lines/"+itemId),owner,oc)
                    .content("{\"counted\":"+counted+",\"expectedLineVersion\":0}"))
                    .andExpect(status().isOk());
                assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                    java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo(Integer.toString(book));
                String postCount=mapper.writeValueAsString(java.util.Map.of("requestKey","r02_post_"+UUID.randomUUID()));
                mvc.perform(write(post(take+"/post"),owner,oc).content(postCount))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
                var committedCount=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                mvc.perform(write(post(take+"/post"),owner,oc).content(postCount))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
                NativeBusinessInvariantEvidence.unchanged(jdbc,committedCount,"R02 stocktake replay");
                assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                    java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo(Integer.toString(counted));
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND location_id=? AND item_id=?
                      AND source_type='STOCKTAKE' AND source_id=? AND reason_code='STOCKTAKE_ADJUSTMENT'
                      AND delta_quantity=? AND balance_before=? AND balance_after=?
                    """,Integer.class,tenant,warehouse,itemId,id,counted-book,book,counted)).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=? AND source_type='STOCKTAKE' AND source_id=?",
                    Integer.class,tenant,id)).isEqualTo(1);
                book=counted;
            }
            assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(delta_quantity),0) FROM crm.inv_stock_movement WHERE tenant_id=? AND location_id=? AND item_id=?",
                java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("9");
            // Deliberate synthetic projection drift, in a unique test tenant only.
            assertThat(jdbc.queryForObject("SELECT reserved FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("0");
            assertThat(jdbc.update("UPDATE crm.inv_stock_balance SET reserved=1,row_version=row_version+1 WHERE tenant_id=? AND location_id=? AND item_id=?",
                tenant,warehouse,itemId)).isEqualTo(1);
            String runs=prefix+"/inventory/reconciliation/runs";
            var balanceBeforeDiagnostic=jdbc.queryForList("SELECT * FROM crm.inv_stock_balance WHERE tenant_id=? ORDER BY location_id,item_id",tenant);
            var movementsBeforeDiagnostic=jdbc.queryForList("SELECT * FROM crm.inv_stock_movement WHERE tenant_id=? ORDER BY id",tenant);
            var reservesBeforeDiagnostic=jdbc.queryForList("SELECT * FROM crm.inv_stock_reservation WHERE tenant_id=? ORDER BY id",tenant);
            try {
                // Populated diagnostic read routes use the same intentional drift fixture.
                // Compare keyset traversal with independently selected persisted keys.
                String positions=runs.substring(0,runs.length()-"/runs".length())+"/positions";
                String diagnosticPosition=positions+"/"+warehouse+"/"+itemId;
                var expectedPositions=jdbc.queryForList("""
                    SELECT location_id,item_id FROM (
                      SELECT location_id,item_id FROM crm.inv_stock_balance WHERE tenant_id=?
                      UNION SELECT location_id,item_id FROM crm.inv_stock_reservation WHERE tenant_id=?
                      UNION SELECT location_id,item_id FROM crm.inv_stock_movement WHERE tenant_id=?
                    ) p ORDER BY location_id,item_id
                    """,tenant,tenant,tenant);
                assertThat(expectedPositions).isNotEmpty();
                mvc.perform(get(diagnosticPosition).secure(true).cookie(owner)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.locationId").value(warehouse.toString()))
                    .andExpect(jsonPath("$.itemId").value(itemId.toString()))
                    .andExpect(jsonPath("$.finding").value("RESERVED_MISMATCH"))
                    .andExpect(jsonPath("$.reserved").value(1))
                    .andExpect(jsonPath("$.activeReservations").value(0));
                String afterLocation=null,afterItem=null;
                int targetFindings=0;
                for(int index=0;index<expectedPositions.size();index++){
                    var scanRequest=get(positions).secure(true).cookie(owner).param("size","1");
                    if(afterLocation!=null)scanRequest.param("afterLocationId",afterLocation).param("afterItemId",afterItem);
                    var scanPage=mapper.readTree(mvc.perform(scanRequest).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString());
                    assertThat(scanPage.get("inspected").asInt()).isEqualTo(1);
                    boolean more=index+1<expectedPositions.size();
                    assertThat(scanPage.get("hasMore").asBoolean()).isEqualTo(more);
                    var expectedKey=expectedPositions.get(index);
                    for(var finding:scanPage.get("findings")){
                        assertThat(finding.get("locationId").asText()).isEqualTo(expectedKey.get("location_id").toString());
                        assertThat(finding.get("itemId").asText()).isEqualTo(expectedKey.get("item_id").toString());
                        if(finding.get("locationId").asText().equals(warehouse.toString())
                                &&finding.get("itemId").asText().equals(itemId.toString())){
                            assertThat(finding.get("finding").asText()).isEqualTo("RESERVED_MISMATCH");
                            targetFindings++;
                        }
                    }
                    if(more){
                        var cursor=scanPage.get("nextCursor");
                        afterLocation=cursor.get("locationId").asText();afterItem=cursor.get("itemId").asText();
                        assertThat(afterLocation).isEqualTo(expectedKey.get("location_id").toString());
                        assertThat(afterItem).isEqualTo(expectedKey.get("item_id").toString());
                    }else assertThat(scanPage.path("nextCursor").isNull()||scanPage.path("nextCursor").isMissingNode()).isTrue();
                }
                assertThat(targetFindings).isEqualTo(1);
                for(String readPath:java.util.List.of(positions,diagnosticPosition)){
                    mvc.perform(get(readPath).secure(true).cookie(buyer)).andExpect(status().isForbidden());
                    mvc.perform(get(readPath.replace(tenant.toString(),UUID.randomUUID().toString()))
                        .secure(true).cookie(owner)).andExpect(status().isForbidden());
                }
                String diagnosticGrant=root+"/roles/"+role+"/permissions/INVENTORY_STOCK_READ";
                mvc.perform(write(delete(diagnosticGrant),owner,oc)).andExpect(status().isNoContent());
                try{
                    mvc.perform(get(positions).secure(true).cookie(owner)).andExpect(status().isForbidden());
                    mvc.perform(get(diagnosticPosition).secure(true).cookie(owner)).andExpect(status().isForbidden());
                }finally{mvc.perform(write(put(diagnosticGrant),owner,oc)).andExpect(status().isNoContent());}
                String run=mapper.readTree(mvc.perform(write(post(runs),owner,oc)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString()).get("id").asText();
                mvc.perform(write(post(runs+"/"+run+"/advance"),owner,oc).content("{\"size\":20}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.run.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.run.findingCount").value(1))
                    .andExpect(jsonPath("$.newFindings[0].code").value("RESERVED_MISMATCH"));
                mvc.perform(get(runs+"/"+run+"/findings").secure(true).cookie(owner))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].itemId").value(itemId.toString()))
                    .andExpect(jsonPath("$[0].reserved").value(1))
                    .andExpect(jsonPath("$[0].activeReservations").value(0));
                var persistedRun=jdbc.queryForList("SELECT * FROM crm.inv_reconciliation_run WHERE tenant_id=? AND id=?",tenant,UUID.fromString(run));
                var persistedFindings=jdbc.queryForList("SELECT * FROM crm.inv_reconciliation_finding WHERE tenant_id=? AND run_id=? ORDER BY location_id,item_id",tenant,UUID.fromString(run));
                assertThat(persistedFindings).hasSize(1);
                mvc.perform(get(runs+"/"+run).secure(true).cookie(owner))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.findingCount").value(1));
                mvc.perform(get(runs+"/"+run+"/findings").secure(true).cookie(owner).param("size","1").param("page","1"))
                    .andExpect(status().isOk()).andExpect(content().json("[]"));
                for(String readPath:java.util.List.of(runs+"/"+run,runs+"/"+run+"/findings")){
                    mvc.perform(get(readPath).secure(true).cookie(buyer)).andExpect(status().isForbidden());
                    mvc.perform(get(readPath.replace(tenant.toString(),UUID.randomUUID().toString()))
                        .secure(true).cookie(owner)).andExpect(status().isForbidden());
                }
                mvc.perform(write(delete(diagnosticGrant),owner,oc)).andExpect(status().isNoContent());
                try{
                    mvc.perform(get(runs+"/"+run+"/findings").secure(true).cookie(owner)).andExpect(status().isForbidden());
                    mvc.perform(write(post(runs+"/"+run+"/advance"),owner,oc).content("{\"size\":20}"))
                        .andExpect(status().isForbidden());
                }finally{mvc.perform(write(put(diagnosticGrant),owner,oc)).andExpect(status().isNoContent());}
                assertThat(jdbc.queryForList("SELECT * FROM crm.inv_reconciliation_run WHERE tenant_id=? AND id=?",tenant,UUID.fromString(run))).isEqualTo(persistedRun);
                assertThat(jdbc.queryForList("SELECT * FROM crm.inv_reconciliation_finding WHERE tenant_id=? AND run_id=? ORDER BY location_id,item_id",tenant,UUID.fromString(run))).isEqualTo(persistedFindings);
                mvc.perform(write(post(runs+"/"+run+"/advance"),owner,oc).content("{\"size\":20}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.newFindings").isEmpty());
                assertThat(jdbc.queryForList("SELECT * FROM crm.inv_stock_balance WHERE tenant_id=? ORDER BY location_id,item_id",tenant)).isEqualTo(balanceBeforeDiagnostic);
                assertThat(jdbc.queryForList("SELECT * FROM crm.inv_stock_movement WHERE tenant_id=? ORDER BY id",tenant)).isEqualTo(movementsBeforeDiagnostic);
                assertThat(jdbc.queryForList("SELECT * FROM crm.inv_stock_reservation WHERE tenant_id=? ORDER BY id",tenant)).isEqualTo(reservesBeforeDiagnostic);
            } finally {
                jdbc.update("UPDATE crm.inv_stock_balance SET reserved=0,row_version=row_version+1 WHERE tenant_id=? AND location_id=? AND item_id=?",
                    tenant,warehouse,itemId);
            }

            assertPairedQuoteAdmission(tenant,card.get("publicRef").asText(),owner,oc,buyer,bc,buyerId,role);
            // R02-Q6: real seller manual checkout, then the existing order lifecycle.
            String standardRoot=prefix+"/sales/orders";
            String confirmBody=mapper.writeValueAsString(java.util.Map.of("warehouseId",warehouse));
            UUID manualCustomer=UUID.fromString(mapper.readTree(mvc.perform(write(post(prefix+"/crm/customers/companies"),owner,oc)
                .content("{\"name\":\"Manual order customer\"}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText());
            UUID analyticsTemplate=null;
            for(boolean cancel:java.util.List.of(true,false)){
                String manualEmail="r02-"+UUID.randomUUID()+"@example.kz";
                var contact=mapper.readTree(mvc.perform(write(post(prefix+"/crm/contacts"),owner,oc)
                    .content(mapper.writeValueAsString(java.util.Map.of("customerId",manualCustomer,"name","Contact",
                        "email",manualEmail)))).andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString());
                UUID contactId=UUID.fromString(contact.get("id").asText());
                UUID offerId=UUID.fromString(offer.get("id").asText());
                long manualOfferVersion=jdbc.queryForObject("SELECT row_version FROM crm.store_offer WHERE tenant_id=? AND id=?",Long.class,tenant,offerId);
                String manualBody=mapper.writeValueAsString(java.util.Map.of("customerId",manualCustomer,"contactId",contactId,
                    "expectedContactVersion",contact.get("rowVersion").asLong(),"requestKey","r02_"+UUID.randomUUID(),
                    "lines",java.util.List.of(java.util.Map.of("offerId",offerId,"quantity",1,"expectedOfferVersion",manualOfferVersion))));
                mvc.perform(write(post(standardRoot),buyer,bc).content(manualBody)).andExpect(status().isForbidden());
                UUID standard;
                if(cancel){
                    var before=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                    byte[] lookup=context.getBean(EmailIdentityCrypto.class).lookup(manualEmail);
                    String missingCustomer=manualBody.replace(manualCustomer.toString(),UUID.randomUUID().toString());
                    String missingContact=manualBody.replace(contactId.toString(),UUID.randomUUID().toString());
                    assertThat(missingCustomer).isNotEqualTo(manualBody);
                    assertThat(missingContact).isNotEqualTo(manualBody);
                    mvc.perform(write(post(standardRoot),owner,oc).content(missingCustomer))
                        .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
                    mvc.perform(write(post(standardRoot),owner,oc).content(missingContact))
                        .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CONTACT_NOT_FOUND"));
                    mvc.perform(write(post(standardRoot.replace(tenant.toString(),UUID.randomUUID().toString())),owner,oc)
                        .content(manualBody)).andExpect(status().isForbidden());
                    NativeBusinessInvariantEvidence.unchanged(jdbc,before,"FC01 scoped missing/foreign contact");
                    String piiGrant=root+"/roles/"+role+"/permissions/CRM_PII_READ";
                    mvc.perform(write(delete(piiGrant),owner,oc)).andExpect(status().isNoContent());
                    try{
                        var noPii=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                        mvc.perform(write(post(standardRoot),owner,oc).content(manualBody)).andExpect(status().isForbidden());
                        NativeBusinessInvariantEvidence.unchanged(jdbc,noPii,"FC01 missing PII grant");
                    }finally{
                        mvc.perform(write(put(piiGrant),owner,oc)).andExpect(status().isNoContent());
                    }
                    // Role grant changes are legitimate; compare business state before and after
                    // missing customer/contact and foreign denial independently of the grant change.
                    before=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                    long contactVersion=contact.get("rowVersion").asLong();
                    String staleContact=manualBody.replace("\"expectedContactVersion\":"+contactVersion,
                        "\"expectedContactVersion\":"+(contactVersion+1));
                    assertThat(staleContact).isNotEqualTo(manualBody);
                    mvc.perform(write(post(standardRoot),owner,oc).content(staleContact)).andExpect(status().isBadRequest());
                    NativeBusinessInvariantEvidence.unchanged(jdbc,before,"FC01 stale contact version");
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_identity WHERE lookup_hmac=?",
                        Integer.class,lookup)).isZero();
                    // A cryptographically verified bearer is not a Native session,
                    // including when attached to an otherwise valid owner request.
                    var oidcUsers=context.getBean(UserAccountRepository.class);
                    String transportSubject="manual-transport-"+UUID.randomUUID();
                    UUID transportUser=oidcUsers.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),transportSubject,"Transport probe")).getId();
                    try(var issuer=SignedJwtTestAuthority.start()){
                        String bearer=issuer.access(transportSubject);
                        assertThat(new OidcActorResolver(issuer.decoder(),oidcUsers).resolve(bearer).userId()).isEqualTo(transportUser);
                        mvc.perform(post(standardRoot).secure(true).header("Origin",ORIGIN)
                            .header("Authorization","Bearer "+bearer).cookie(oc).header("X-RM-CSRF",oc.getValue())
                            .contentType("application/json").content(manualBody))
                            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_SESSION"));
                        mvc.perform(write(post(standardRoot),owner,oc).header("Authorization","Bearer "+bearer).content(manualBody))
                            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_SESSION"));
                    }
                    NativeBusinessInvariantEvidence.unchanged(jdbc,before,"FC01 signed bearer cannot enter native checkout");
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_identity WHERE lookup_hmac=?",
                        Integer.class,lookup)).isZero();
                    System.out.println("RM_GAZ_FC01_CONTACT_AND_NATIVE_TRANSPORT_PASS");
                    String stale=manualBody.replace("\"expectedOfferVersion\":"+manualOfferVersion,
                        "\"expectedOfferVersion\":"+(manualOfferVersion+1));
                    assertThat(stale).isNotEqualTo(manualBody);
                    mvc.perform(write(post(standardRoot),owner,oc).content(stale))
                        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_RECONFIRM_REQUIRED"));
                    NativeBusinessInvariantEvidence.unchanged(jdbc,before,"FC01 stale price");
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_identity WHERE lookup_hmac=?",
                        Integer.class,lookup)).isZero();
                    if(NativeBusinessInvariantEvidence.postgres(jdbc)){
                        NativeBusinessInvariantEvidence.failManualOrderFinalQrInsert(jdbc,tenant,
                            ()->mvc.perform(write(post(standardRoot),owner,oc).content(manualBody)).andReturn());
                        NativeBusinessInvariantEvidence.unchanged(jdbc,before,"FC01 final QR insert rollback");
                        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_identity WHERE lookup_hmac=?",
                            Integer.class,lookup)).isZero();
                        assertThat(gazManualProcess("PRECOMMIT_HALT",tenant,owner,manualBody,null)).isEqualTo(80);
                        NativeBusinessInvariantEvidence.unchanged(jdbc,before,"FC01 independent JVM precommit rollback");
                        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_identity WHERE lookup_hmac=?",
                            Integer.class,lookup)).isZero();
                    }
                    // Two independent HTTP transactions compete for the same receipt.
                    var start=new java.util.concurrent.CountDownLatch(1);
                    var ready=new java.util.concurrent.CountDownLatch(2);
                    java.util.concurrent.Callable<UUID> create=()->{
                        ready.countDown();w3Await(start);
                        return UUID.fromString(new tools.jackson.databind.ObjectMapper().readTree(
                            mvc.perform(write(post(standardRoot),owner,oc).content(manualBody))
                                .andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value("PLACED"))
                                .andReturn().getResponse().getContentAsString()).get("order").get("orderId").asText());
                    };
                    try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
                        var first=pool.submit(create);var second=pool.submit(create);
                        try{w3Await(ready);}finally{start.countDown();}
                        standard=first.get(60,java.util.concurrent.TimeUnit.SECONDS);
                        assertThat(second.get(60,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(standard);
                    }
                }else if(NativeBusinessInvariantEvidence.postgres(jdbc)){
                    assertThat(gazManualProcess("CREATE_HALT",tenant,owner,manualBody,null)).isEqualTo(81);
                    // No command result crosses the process boundary. Discover the
                    // committed order through the owner record, then recover receipt.
                    standard=jdbc.queryForObject("""
                        SELECT order_id FROM crm.sales_manual_order_origin
                        WHERE tenant_id=? AND customer_id=? AND contact_id=?
                        """,UUID.class,tenant,manualCustomer,contactId);
                    assertThat(standard).isNotNull();
                    var afterHalt=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                    assertThat(gazManualProcess("REPLAY",tenant,owner,manualBody,standard)).isZero();
                    NativeBusinessInvariantEvidence.unchanged(jdbc,afterHalt,"FC01 independent JVM receipt replay");
                    String durableGrant=root+"/roles/"+role+"/permissions/SALES_ORDER_CREATE";
                    mvc.perform(write(delete(durableGrant),owner,oc)).andExpect(status().isNoContent());
                    try{
                        var deniedReplay=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                        assertThat(gazManualProcess("REPLAY_DENIED",tenant,owner,manualBody,standard)).isZero();
                        NativeBusinessInvariantEvidence.unchanged(jdbc,deniedReplay,"FC01 independent JVM revoked receipt");
                    }finally{
                        mvc.perform(write(put(durableGrant),owner,oc)).andExpect(status().isNoContent());
                    }
                }else{
                    standard=UUID.fromString(mapper.readTree(mvc.perform(write(post(standardRoot),owner,oc).content(manualBody))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value("PLACED"))
                        .andReturn().getResponse().getContentAsString()).get("order").get("orderId").asText());
                }
                analyticsTemplate=standard;
                mvc.perform(write(post(standardRoot),owner,oc).content(manualBody))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.order.orderId").value(standard.toString()));
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.sales_manual_order_origin m JOIN crm.sales_order o
                    ON o.tenant_id=m.tenant_id AND o.id=m.order_id
                    WHERE m.tenant_id=? AND m.order_id=? AND m.seller_user_id=? AND m.customer_id=? AND m.contact_id=?
                        AND o.buyer_user_id IS NULL
                    """,Integer.class,tenant,standard,ownerId,manualCustomer,contactId)).isEqualTo(1);
                if(cancel){
                    // A separately admitted session for the same human recovers
                    // the committed receipt without relying on old browser state.
                    String ownerEmail=jdbc.query("""
                        SELECT email_envelope FROM public.iam_email_identity
                        WHERE user_id=? AND lifecycle_state='CURRENT' AND verified_at IS NOT NULL
                        """,rs->{if(!rs.next())throw new AssertionError("missing owner email");
                            return crypto.decrypt(rs.getBytes(1));},ownerId);
                    Cookie recovered=loginForLifecycle(ownerEmail,"long http password 123","198.51.100.93");
                    var recoveredCsrf=csrfCookie();
                    var beforeManualReceiptRecovery=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                    mvc.perform(write(post(standardRoot),recovered,recoveredCsrf).content(manualBody))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.order.orderId").value(standard.toString()));
                    NativeBusinessInvariantEvidence.unchanged(jdbc,beforeManualReceiptRecovery,"FC01 new session receipt recovery");

                    String grant=root+"/roles/"+role+"/permissions/SALES_ORDER_CREATE";
                    mvc.perform(write(delete(grant),owner,oc)).andExpect(status().isNoContent());
                    var revoked=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                    try{
                        mvc.perform(write(post(standardRoot),recovered,recoveredCsrf).content(manualBody))
                            .andExpect(status().isForbidden());
                        NativeBusinessInvariantEvidence.unchanged(jdbc,revoked,"FC01 revoked seller cannot replay");
                    }finally{
                        mvc.perform(write(put(grant),owner,oc)).andExpect(status().isNoContent());
                    }

                    // Rehired employee has no inherited operational grants.
                    // Explicitly admit a separate seller, then prove that a
                    // valid grant does not give access to another actor's receipt.
                    String otherRole=mapper.readTree(mvc.perform(write(post(root+"/roles"),owner,oc)
                        .content("{\"code\":\"FC01_OTHER_SELLER\",\"displayName\":\"Other seller\"}"))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
                    String otherRolePath=root+"/roles/"+otherRole;
                    for(String permission:java.util.List.of("SALES_ORDER_CREATE","CRM_PII_READ"))
                        mvc.perform(write(put(otherRolePath+"/permissions/"+permission),owner,oc))
                            .andExpect(status().isNoContent());
                    mvc.perform(write(put(otherRolePath+"/members/"+employeeId),owner,oc))
                        .andExpect(status().isNoContent());
                    try{
                        var twoActors=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                        var ready=new java.util.concurrent.CountDownLatch(2);
                        var go=new java.util.concurrent.CountDownLatch(1);
                        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
                            var valid=pool.submit(()->{
                                ready.countDown();w3Await(go);
                                return mvc.perform(write(post(standardRoot),recovered,recoveredCsrf).content(manualBody))
                                    .andExpect(status().isOk()).andExpect(jsonPath("$.order.orderId").value(standard.toString())).andReturn();
                            });
                            var foreign=pool.submit(()->{
                                ready.countDown();w3Await(go);
                                return mvc.perform(write(post(standardRoot),employee,ec).content(manualBody))
                                    .andExpect(status().isBadRequest()).andReturn();
                            });
                            try{w3Await(ready);}finally{go.countDown();}
                            valid.get(60,java.util.concurrent.TimeUnit.SECONDS);
                            foreign.get(60,java.util.concurrent.TimeUnit.SECONDS);
                        }
                        NativeBusinessInvariantEvidence.unchanged(jdbc,twoActors,"FC01 simultaneous distinct actor receipt scope");
                    }finally{
                        mvc.perform(write(delete(otherRolePath+"/members/"+employeeId),owner,oc))
                            .andExpect(status().isNoContent());
                    }
                }
                var placed=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                String changed=manualBody.replace("\"quantity\":1","\"quantity\":2");
                assertThat(changed).isNotEqualTo(manualBody);
                mvc.perform(write(post(standardRoot),owner,oc).content(changed)).andExpect(status().isBadRequest());
                NativeBusinessInvariantEvidence.unchanged(jdbc,placed,"FC01 changed request key replay");
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=? AND order_id=?",
                    Integer.class,tenant,standard)).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_order_line WHERE tenant_id=? AND order_id=?",
                    Integer.class,tenant,standard)).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_order_status_event WHERE tenant_id=? AND order_id=? AND event_type='PLACED'",
                    Integer.class,tenant,standard)).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.int_canonical_fact WHERE tenant_id=? AND subject_id=? AND source_kind='ORDER_PLACED'",
                    Integer.class,tenant,standard)).isEqualTo(1);
                if(cancel && NativeBusinessInvariantEvidence.postgres(jdbc))
                    gazPopulatedAnalytics(tenant,standard,warehouse,itemId,owner,oc,buyer,bc,role);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_order_qr_reference WHERE tenant_id=? AND order_id=?",
                    Integer.class,tenant,standard)).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=? AND order_id=?",
                    Integer.class,tenant,standard)).isZero();
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM public.iam_email_delivery_outbox d
                    JOIN crm.sales_order o ON o.pending_email_identity_id=d.email_identity_id
                    WHERE o.tenant_id=? AND o.id=?
                    """,Integer.class,tenant,standard)).isEqualTo(1);
                String commandPath=standardRoot+"/"+standard;
                assertThat(jdbc.queryForObject("SELECT fulfillment_mode FROM crm.sales_order WHERE tenant_id=? AND id=?",
                    String.class,tenant,standard)).isEqualTo("STANDARD");
                var beforeDenied=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                mvc.perform(write(post(commandPath+"/confirm"),buyer,bc).content(confirmBody))
                    .andExpect(status().isForbidden());
                mvc.perform(write(post(commandPath+"/confirm"),owner,oc).content("{}"))
                    .andExpect(status().isBadRequest());
                NativeBusinessInvariantEvidence.unchanged(jdbc,beforeDenied,"R02 denied confirm");
                for(String permission:java.util.List.of("SALES_ORDER_CONFIRM","INVENTORY_RESERVE")){
                    String commandGrant=root+"/roles/"+role+"/permissions/"+permission;
                    mvc.perform(write(delete(commandGrant),owner,oc)).andExpect(status().isNoContent());
                    try{
                        var deniedState=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                        mvc.perform(write(post(commandPath+"/confirm"),owner,oc).content(confirmBody))
                            .andExpect(status().isForbidden());
                        NativeBusinessInvariantEvidence.unchanged(jdbc,deniedState,"R02 revoked "+permission);
                    }finally{mvc.perform(write(put(commandGrant),owner,oc)).andExpect(status().isNoContent());}
                }
                mvc.perform(write(post(commandPath+"/confirm"),owner,oc).content(confirmBody))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"))
                    .andExpect(jsonPath("$.affectedLines").value(1));
                var confirmedStandard=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                mvc.perform(write(post(commandPath+"/confirm"),owner,oc).content(confirmBody))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.affectedLines").value(0));
                NativeBusinessInvariantEvidence.unchanged(jdbc,confirmedStandard,"R02 confirm replay");
                assertThat(jdbc.queryForObject("SELECT reserved FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                    java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("1");
                String reservationRoot=prefix+"/inventory/reservations";
                String reservationId=mapper.readTree(mvc.perform(get(reservationRoot).secure(true).cookie(owner)
                    .param("orderId",standard.toString()).param("state","ACTIVE"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                    .andReturn().getResponse().getContentAsString()).get("items").get(0).get("id").asText();
                var reservationReadBefore=gazInventoryReadFingerprint(tenant);
                mvc.perform(get(reservationRoot+"/"+reservationId).secure(true).cookie(owner))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ACTIVE"))
                    .andExpect(jsonPath("$.orderId").value(standard.toString()))
                    .andExpect(jsonPath("$.locationId").value(warehouse.toString()))
                    .andExpect(jsonPath("$.itemId").value(itemId.toString()))
                    .andExpect(jsonPath("$.quantity").value(1));
                mvc.perform(get(commandPath).secure(true).cookie(owner))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.order.id").value(standard.toString()));
                mvc.perform(get(reservationRoot+"/"+reservationId+"/events").secure(true).cookie(owner))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.items[0].eventType").value("RESERVED"));
                mvc.perform(get(reservationRoot).secure(true).cookie(owner).param("orderId",standard.toString())
                    .param("locationId",warehouse.toString()).param("itemId",itemId.toString()).param("state","ACTIVE"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(reservationId));
                mvc.perform(get(reservationRoot).secure(true).cookie(owner).param("orderId",standard.toString())
                    .param("locationId",UUID.randomUUID().toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
                mvc.perform(get(reservationRoot+"/"+reservationId+"/events").secure(true).cookie(buyer))
                    .andExpect(status().isForbidden());
                assertThat(gazInventoryReadFingerprint(tenant)).isEqualTo(reservationReadBefore);
                mvc.perform(get(reservationRoot+"/"+UUID.randomUUID()).secure(true).cookie(owner))
                    .andExpect(status().isBadRequest());
                mvc.perform(get(reservationRoot+"/"+reservationId).secure(true).cookie(buyer)).andExpect(status().isForbidden());
                var bookedBeforeTerminal=NativeBusinessInvariantEvidence.postgres(jdbc)
                    ? gazBookedLifecycleValues(tenant,standard,owner,oc):null;
                String terminal=cancel?"cancel":"fulfill", terminalState=cancel?"CANCELLED":"COMPLETED";
                var beforeTerminalDenial=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                mvc.perform(write(post(commandPath+"/"+terminal),buyer,bc)).andExpect(status().isForbidden());
                mvc.perform(write(post(commandPath.replace(tenant.toString(),UUID.randomUUID().toString())+"/"+terminal),owner,oc))
                    .andExpect(status().isForbidden());
                NativeBusinessInvariantEvidence.unchanged(jdbc,beforeTerminalDenial,"R02 terminal buyer/foreign denial");
                for(String permission:cancel?java.util.List.of("SALES_ORDER_CANCEL","INVENTORY_RELEASE"):
                        java.util.List.of("SALES_ORDER_FULFILL","INVENTORY_FULFILL")){
                    String terminalGrant=root+"/roles/"+role+"/permissions/"+permission;
                    mvc.perform(write(delete(terminalGrant),owner,oc)).andExpect(status().isNoContent());
                    try{
                        var deniedState=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                        mvc.perform(write(post(commandPath+"/"+terminal),owner,oc)).andExpect(status().isForbidden());
                        NativeBusinessInvariantEvidence.unchanged(jdbc,deniedState,"R02 revoked "+permission);
                    }finally{mvc.perform(write(put(terminalGrant),owner,oc)).andExpect(status().isNoContent());}
                }
                mvc.perform(write(post(commandPath+"/"+terminal),owner,oc))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value(terminalState))
                    .andExpect(jsonPath("$.affectedLines").value(1));
                mvc.perform(get(reservationRoot+"/"+reservationId).secure(true).cookie(owner))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.state").value(cancel?"RELEASED":"FULFILLED"));
                mvc.perform(get(reservationRoot).secure(true).cookie(owner).param("orderId",standard.toString()).param("state","ACTIVE"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
                var terminalInventory=gazInventoryReadFingerprint(tenant);
                mvc.perform(get(reservationRoot).secure(true).cookie(owner).param("orderId",standard.toString())
                    .param("state",cancel?"RELEASED":"FULFILLED"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(reservationId));
                // Compare event ordering with persisted rows instead of assuming timestamps cannot tie.
                var eventIds=jdbc.queryForList("SELECT id FROM crm.inv_reservation_event WHERE tenant_id=? AND reservation_id=? ORDER BY occurred_at DESC,id DESC",
                    UUID.class,tenant,UUID.fromString(reservationId));
                assertThat(eventIds).hasSize(2);
                for(int page=0;page<2;page++)
                    mvc.perform(get(reservationRoot+"/"+reservationId+"/events").secure(true).cookie(owner)
                        .param("page",Integer.toString(page)).param("size","1"))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                        .andExpect(jsonPath("$.items[0].id").value(eventIds.get(page).toString()));
                mvc.perform(get(reservationRoot+"/"+reservationId+"/events").secure(true).cookie(owner)
                    .param("page","2").param("size","1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
                assertThat(jdbc.queryForList("SELECT event_type FROM crm.inv_reservation_event WHERE tenant_id=? AND reservation_id=?",
                    String.class,tenant,UUID.fromString(reservationId))).containsExactlyInAnyOrder("RESERVED",cancel?"RELEASED":"FULFILLED");
                mvc.perform(get(commandPath).secure(true).cookie(owner))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value(terminalState));
                assertThat(gazInventoryReadFingerprint(tenant)).isEqualTo(terminalInventory);
                var committedStandard=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                mvc.perform(write(post(commandPath+"/"+terminal),owner,oc))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.affectedLines").value(0));
                mvc.perform(write(post(commandPath+"/"+(cancel?"fulfill":"cancel")),owner,oc))
                    .andExpect(status().isConflict());
                NativeBusinessInvariantEvidence.unchanged(jdbc,committedStandard,"R02 terminal replay and opposite denial");
                if(bookedBeforeTerminal!=null){
                    var analyticsRead=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                    assertThat(gazBookedLifecycleValues(tenant,standard,owner,oc)).containsExactlyElementsOf(bookedBeforeTerminal);
                    NativeBusinessInvariantEvidence.unchanged(jdbc,analyticsRead,"FC01/05/09 terminal BOOKED history read");
                }
                assertThat(gazInventoryReadFingerprint(tenant)).isEqualTo(terminalInventory);
                assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                    java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo(cancel?"9":"8");
                assertThat(jdbc.queryForObject("SELECT reserved FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
                    java.math.BigDecimal.class,tenant,warehouse,itemId)).isEqualByComparingTo("0");
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id=? AND order_id=? AND state=?",
                    Integer.class,tenant,standard,cancel?"RELEASED":"FULFILLED")).isEqualTo(1);
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.inv_stock_movement m JOIN crm.inv_stock_reservation r
                      ON r.tenant_id=m.tenant_id AND r.id=m.reservation_id
                    WHERE r.tenant_id=? AND r.order_id=? AND m.movement_kind='FULFILLMENT'
                    """,Integer.class,tenant,standard)).isEqualTo(cancel?0:1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_order_status_event WHERE tenant_id=? AND order_id=?",
                    Integer.class,tenant,standard)).isEqualTo(3);
                // FINAL.06N: qualify the Native history transport independently of OIDC.
                // The persisted owner event stream is the ordering oracle; do not
                // use a previous HTTP response as the expected order.
                String historyPath=commandPath+"/events";
                var expectedHistory=jdbc.query("""
                    SELECT id,event_type,occurred_at FROM crm.sales_order_status_event
                    WHERE tenant_id=? AND order_id=? ORDER BY occurred_at DESC,id DESC
                    """,(rs,n)->new kz.rm.sales.dto.SalesOrderDetail.StatusEvent(
                        rs.getObject(1,UUID.class),rs.getString(2),rs.getTimestamp(3).toInstant()),tenant,standard);
                assertThat(expectedHistory).hasSize(3);
                assertThat(expectedHistory.stream().map(kz.rm.sales.dto.SalesOrderDetail.StatusEvent::eventType).toList())
                    .containsExactlyInAnyOrder("PLACED","CONFIRMED",terminalState);
                var beforeHistory=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                for(int size:java.util.List.of(1,2,100)){
                    var seen=new java.util.ArrayList<UUID>();
                    int pages=(expectedHistory.size()+size-1)/size;
                    for(int page=0;page<=pages;page++){
                        var rows=mapper.readTree(mvc.perform(get(historyPath).secure(true).cookie(owner)
                            .param("page",Integer.toString(page)).param("size",Integer.toString(size)))
                            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
                        int start=Math.min(page*size,expectedHistory.size());
                        int end=Math.min(start+size,expectedHistory.size());
                        assertThat(rows.isArray()).isTrue();
                        assertThat(rows.size()).isEqualTo(end-start);
                        for(int i=0;i<rows.size();i++){
                            var row=rows.get(i);
                            var expectedEvent=expectedHistory.get(start+i);
                            assertThat(row.size()).isEqualTo(3);
                            assertThat(row.path("id").asText()).isEqualTo(expectedEvent.id().toString());
                            assertThat(row.path("eventType").asText()).isEqualTo(expectedEvent.eventType());
                            assertThat(java.time.Instant.parse(row.path("occurredAt").asText())).isEqualTo(expectedEvent.occurredAt());
                            seen.add(expectedEvent.id());
                        }
                    }
                    assertThat(seen).containsExactlyElementsOf(expectedHistory.stream()
                        .map(kz.rm.sales.dto.SalesOrderDetail.StatusEvent::id).toList());
                    assertThat(seen).doesNotHaveDuplicates();
                }
                var defaultHistory=mvc.perform(get(historyPath).secure(true).cookie(owner))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                    .andReturn().getResponse().getContentAsString();
                var defaultRows=mapper.readTree(defaultHistory);
                for(int i=0;i<expectedHistory.size();i++)
                    assertThat(defaultRows.get(i).path("id").asText()).isEqualTo(expectedHistory.get(i).id().toString());
                mvc.perform(get(historyPath).secure(true)).andExpect(status().isUnauthorized());
                mvc.perform(get(historyPath).secure(true).cookie(buyer)).andExpect(status().isForbidden());
                mvc.perform(get(historyPath.replace(tenant.toString(),UUID.randomUUID().toString()))
                    .secure(true).cookie(owner)).andExpect(status().isForbidden());
                for(var invalid:java.util.List.of(java.util.List.of("-1","1"),java.util.List.of("0","0"),java.util.List.of("0","101")))
                    mvc.perform(get(historyPath).secure(true).cookie(owner).param("page",invalid.get(0)).param("size",invalid.get(1)))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
                NativeBusinessInvariantEvidence.unchanged(jdbc,beforeHistory,"FINAL.06N Native history read and denial");
                String historyGrant=root+"/roles/"+role+"/permissions/SALES_ORDER_READ";
                mvc.perform(write(delete(historyGrant),owner,oc)).andExpect(status().isNoContent());
                try{
                    var revokedHistory=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
                    mvc.perform(get(historyPath).secure(true).cookie(owner).param("page","1").param("size","1"))
                        .andExpect(status().isForbidden());
                    NativeBusinessInvariantEvidence.unchanged(jdbc,revokedHistory,"FINAL.06N revoked history read");
                }finally{
                    mvc.perform(write(put(historyGrant),owner,oc)).andExpect(status().isNoContent());
                }
                mvc.perform(get(historyPath).secure(true).cookie(owner))
                    .andExpect(status().isOk()).andExpect(content().json(defaultHistory));
                assertThat(jdbc.query("""
                    SELECT id,event_type,occurred_at FROM crm.sales_order_status_event
                    WHERE tenant_id=? AND order_id=? ORDER BY occurred_at DESC,id DESC
                    """,(rs,n)->new kz.rm.sales.dto.SalesOrderDetail.StatusEvent(
                        rs.getObject(1,UUID.class),rs.getString(2),rs.getTimestamp(3).toInstant()),tenant,standard))
                    .containsExactlyElementsOf(expectedHistory);
                System.out.println("RM_GAZ_NATIVE_ORDERED_HISTORY_PASS "+terminalState);
            }
            if(NativeBusinessInvariantEvidence.postgres(jdbc)){
                long analyticsCalendar=jdbc.queryForObject("SELECT max(version) FROM crm.int_calendar_policy WHERE tenant_id=?",Long.class,tenant);
                var closedDay=java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusMonths(2).withDayOfMonth(15);
                new kz.rm.intelligence.SalesReportMaterializationEvidence(context,jdbc,
                    context.getBean(org.springframework.transaction.PlatformTransactionManager.class))
                    .gazNativeDashboardL3(mvc,owner,oc,ORIGIN,tenant,analyticsCalendar,java.util.Objects.requireNonNull(analyticsTemplate),closedDay);
            }
            String missingStandard=standardRoot+"/"+UUID.randomUUID();
            var beforeMissing=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(get(missingStandard).secure(true).cookie(owner)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
            mvc.perform(get(missingStandard+"/events").secure(true).cookie(owner)).andExpect(status().isBadRequest());
            mvc.perform(write(post(missingStandard+"/confirm"),owner,oc).content(confirmBody))
                .andExpect(status().isBadRequest());
            mvc.perform(get(standardRoot.replace(tenant.toString(),UUID.randomUUID().toString()))
                .secure(true).cookie(owner)).andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,beforeMissing,"R02 scoped missing and foreign tenant");

        }
        if(buyerChange)
            assertBuyerPickupTerminalLifecycle(tenant,order,buyerId,ownerId,owner,buyer,bc,ref,readyVersion);
    }

    /** Native HTTP and signed OIDC service paths share the same negotiated-price ledger. */
    private void assertPairedQuoteAdmission(UUID tenant,String publicRef,Cookie owner,Cookie oc,Cookie buyer,Cookie bc,UUID buyerId,String role) throws Exception {
        var mapper=new tools.jackson.databind.ObjectMapper();
        String proposalBody="{\"publicRef\":\""+publicRef+"\",\"quantity\":1,\"proposedUnitPrice\":90,\"currency\":\"KZT\",\"requestKey\":\"paired_native_proposal\"}";
        var submitted=mapper.readTree(mvc.perform(write(post("/api/v1/buyer/price-proposals"),buyer,bc).content(proposalBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("AWAITING_SELLER")).andReturn().getResponse().getContentAsString());
        String sellerRoot="/api/v1/tenants/"+tenant+"/sales/price-proposals/";
        String sellerDiscovery=sellerRoot.substring(0,sellerRoot.length()-1);
        String buyerDiscovery="/api/v1/buyer/price-proposals";
        String discoveredId=submitted.get("proposalId").asText();
        UUID discoveredUuid=UUID.fromString(discoveredId);
        var beforeDiscovery=jdbc.queryForList("SELECT * FROM crm.sales_price_proposal WHERE tenant_id=? AND id=?",tenant,discoveredUuid);
        var beforeEvents=jdbc.queryForList("SELECT * FROM crm.sales_price_proposal_event WHERE tenant_id=? AND proposal_id=? ORDER BY revision",tenant,discoveredUuid);
        mvc.perform(get(sellerDiscovery).secure(true).cookie(owner).param("page","0").param("size","100"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(0))
            .andExpect(jsonPath("$.size").value(100))
            .andExpect(jsonPath("$.items[*].current.proposalId").value(org.hamcrest.Matchers.hasItem(discoveredId)));
        mvc.perform(get(buyerDiscovery).secure(true).cookie(buyer).param("size","100"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[*].current.proposalId").value(org.hamcrest.Matchers.hasItem(discoveredId)));
        mvc.perform(get(sellerDiscovery).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(buyerDiscovery).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(sellerDiscovery).secure(true).cookie(buyer)).andExpect(status().isForbidden());
        mvc.perform(get(sellerDiscovery).secure(true).cookie(owner).param("size","101")).andExpect(status().isBadRequest());
        mvc.perform(get(buyerDiscovery).secure(true).cookie(buyer).param("size","0")).andExpect(status().isBadRequest());
        mvc.perform(get(sellerRoot+discoveredId).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.current.state").value("AWAITING_SELLER"));
        assertThat(jdbc.queryForList("SELECT * FROM crm.sales_price_proposal WHERE tenant_id=? AND id=?",tenant,discoveredUuid)).isEqualTo(beforeDiscovery);
        assertThat(jdbc.queryForList("SELECT * FROM crm.sales_price_proposal_event WHERE tenant_id=? AND proposal_id=? ORDER BY revision",tenant,discoveredUuid)).isEqualTo(beforeEvents);
        String proposalGrant="/api/v1/tenants/"+tenant+"/iam/roles/"+role+"/permissions/SALES_PROPOSAL_RESPOND";
        mvc.perform(write(delete(proposalGrant),owner,oc)).andExpect(status().isNoContent());
        try{
            var revokedProposal=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(get(sellerDiscovery).secure(true).cookie(owner)).andExpect(status().isForbidden());
            mvc.perform(get(sellerRoot+discoveredId).secure(true).cookie(owner)).andExpect(status().isForbidden());
            mvc.perform(get(buyerDiscovery).secure(true).cookie(buyer).param("size","100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].current.proposalId").value(org.hamcrest.Matchers.hasItem(discoveredId)));
            assertThat(jdbc.queryForList("SELECT * FROM crm.sales_price_proposal WHERE tenant_id=? AND id=?",tenant,discoveredUuid)).isEqualTo(beforeDiscovery);
            assertThat(jdbc.queryForList("SELECT * FROM crm.sales_price_proposal_event WHERE tenant_id=? AND proposal_id=? ORDER BY revision",tenant,discoveredUuid)).isEqualTo(beforeEvents);
            NativeBusinessInvariantEvidence.unchanged(jdbc,revokedProposal,"FC02 revoked seller discovery");
        }finally{
            mvc.perform(write(put(proposalGrant),owner,oc)).andExpect(status().isNoContent());
        }
        mvc.perform(get(sellerDiscovery).secure(true).cookie(owner).param("size","100"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[*].current.proposalId").value(org.hamcrest.Matchers.hasItem(discoveredId)));
        mvc.perform(get(sellerRoot+discoveredId).secure(true).cookie(owner)).andExpect(status().isOk());
        String accept="{\"expectedRevision\":"+submitted.get("revision").asLong()+",\"action\":\"ACCEPT\",\"requestKey\":\"paired_native_accept\"}";
        var agreed=mapper.readTree(mvc.perform(write(post(sellerRoot+submitted.get("proposalId").asText()+"/respond"),owner,oc).content(accept))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("AGREED")).andReturn().getResponse().getContentAsString());
        String quotePath="/api/v1/buyer/tenants/"+tenant+"/quotes/"+agreed.get("quoteId").asText()+"/checkout";
        long agreedRevision=agreed.get("agreedRevision").asLong();
        assertThat(agreedRevision).isEqualTo(submitted.get("revision").asLong());
        assertThat(agreed.get("revision").asLong()).isEqualTo(agreedRevision+1);
        mvc.perform(get("/api/v1/buyer/tenants/"+tenant+"/price-proposals/"+submitted.get("proposalId").asText()).secure(true).cookie(buyer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.current.agreedRevision").value(agreedRevision));
        String body="{\"agreedRevision\":"+agreedRevision+",\"quantity\":1,\"agreedUnitPrice\":90,\"currency\":\"KZT\",\"requestKey\":\"paired_native_quote\"}";
        mvc.perform(write(post(quotePath),buyer,bc).content(body.replace("\"agreedRevision\":"+agreedRevision,"\"agreedRevision\":"+(agreedRevision+1))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTE_RECONFIRM_REQUIRED"));
        mvc.perform(write(post(quotePath),owner,oc).content(body)).andExpect(status().isForbidden());
        mvc.perform(write(post(quotePath),buyer,bc).content(body.replace("90","89")))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTE_RECONFIRM_REQUIRED"));
        String nativeOrder=mapper.readTree(mvc.perform(write(post(quotePath),buyer,bc).content(body))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("order").get("orderId").asText();
        mvc.perform(write(post(quotePath),buyer,bc).content(body)).andExpect(status().isOk())
            .andExpect(jsonPath("$.order.orderId").value(nativeOrder));
        mvc.perform(write(post(quotePath),buyer,bc).content(body.replace("paired_native_quote","paired_native_quote_new")))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTE_ALREADY_CONSUMED_OR_INVALID"));

        var users=context.getBean(UserAccountRepository.class);
        String subject="paired-oidc-buyer-"+UUID.randomUUID();
        UUID oidcId=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),subject,"Paired buyer")).getId();
        var proposals=context.getBean(kz.rm.sales.SalesPriceProposalService.class);
        var orders=context.getBean(kz.rm.autoorder.AutoOrderService.class);
        try(var issuer=SignedJwtTestAuthority.start()){
            var oidc=new OidcActorResolver(issuer.decoder(),users).resolve(issuer.access(subject));
            var price=new java.math.BigDecimal("90");
            org.assertj.core.api.Assertions.assertThatThrownBy(()->proposals.submit(oidc,publicRef,1,price,"KZT","paired_oidc_proposal"))
                .isInstanceOf(SecurityException.class);
            VerifiedBuyerEmailFixture.registerAndVerify(emails,crypto,jdbc,oidc,"paired-"+UUID.randomUUID()+"@example.kz");
            var proposal=proposals.submit(oidc,publicRef,1,price,"KZT","paired_oidc_proposal");
            assertThat(proposal.state()).isEqualTo("AWAITING_SELLER");
            mvc.perform(get(buyerDiscovery).secure(true).cookie(buyer).param("size","100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].current.proposalId").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(proposal.proposalId().toString()))))
                .andExpect(jsonPath("$.items[*].current.proposalId").value(org.hamcrest.Matchers.hasItem(discoveredId)));
            mvc.perform(get(sellerDiscovery).secure(true).cookie(owner).param("size","100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].current.proposalId").value(org.hamcrest.Matchers.hasItem(proposal.proposalId().toString())));
            var quote=nativeSessions.withActor(owner.getValue(),actor->proposals.sellerRespond(actor,tenant,proposal.proposalId(),
                proposal.revision(),kz.rm.sales.SalesPriceProposalService.Action.ACCEPT,null,"paired_oidc_accept"));
            assertThat(quote.state()).isEqualTo("AGREED");
            assertThat(quote.getAgreedRevision()).isEqualTo(proposal.revision());
            var ack=new kz.rm.autoorder.AutoOrderService.AcceptedQuoteAck(quote.getAgreedRevision(),1,price,"KZT");
            org.assertj.core.api.Assertions.assertThatThrownBy(()->nativeSessions.withActor(buyer.getValue(),
                actor->orders.checkoutAcceptedQuote(actor,tenant,quote.quoteId(),ack,"paired_oidc_quote")))
                .isInstanceOf(SecurityException.class);
            org.assertj.core.api.Assertions.assertThatThrownBy(()->orders.checkoutAcceptedQuote(oidc,tenant,quote.quoteId(),
                new kz.rm.autoorder.AutoOrderService.AcceptedQuoteAck(quote.getAgreedRevision(),1,new java.math.BigDecimal("89"),"KZT"),"paired_oidc_quote"))
                .isInstanceOf(kz.rm.sales.CommercialConflictException.class).hasMessage("QUOTE_RECONFIRM_REQUIRED");
            var order=orders.checkoutAcceptedQuote(oidc,tenant,quote.quoteId(),ack,"paired_oidc_quote");
            assertThat(orders.checkoutAcceptedQuote(oidc,tenant,quote.quoteId(),ack,"paired_oidc_quote")).isEqualTo(order);
            org.assertj.core.api.Assertions.assertThatThrownBy(()->orders.checkoutAcceptedQuote(oidc,tenant,quote.quoteId(),ack,"paired_oidc_quote_new"))
                .isInstanceOf(kz.rm.sales.CommercialConflictException.class).hasMessage("QUOTE_ALREADY_CONSUMED_OR_INVALID");
            for(UUID id:java.util.List.of(UUID.fromString(nativeOrder),order.order().orderId())){
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.sales_order o JOIN public.iam_email_identity e
                      ON e.id=o.pending_email_identity_id AND e.current_owner_id=o.buyer_user_id
                    WHERE o.tenant_id=? AND o.id=? AND o.buyer_user_id=? AND o.total_amount=90
                      AND e.lifecycle_state='CURRENT' AND e.verified_at IS NOT NULL
                    """,Integer.class,tenant,id,id.equals(UUID.fromString(nativeOrder))?buyerId:oidcId)).isEqualTo(1);
            }
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_checkout_receipt WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(3);

        // Synthetic expiry setup only: use the existing service-test clock fixture,
        // then prove that both real list endpoints project EXPIRED without materializing it.
        var expired=mapper.readTree(mvc.perform(write(post(buyerDiscovery),buyer,bc)
            .content(proposalBody.replace("paired_native_proposal","paired_native_expired")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        UUID expiredId=UUID.fromString(expired.path("proposalId").asText());
        var past=java.time.Instant.now().minusSeconds(5);
        assertThat(jdbc.update("""
            UPDATE crm.sales_price_proposal SET created_at=?,expires_at=?,updated_at=?
            WHERE tenant_id=? AND id=?
            """,java.sql.Timestamp.from(past.minusSeconds(3600)),java.sql.Timestamp.from(past),
            java.sql.Timestamp.from(past.minusSeconds(3600)),tenant,expiredId)).isEqualTo(1);
        var expiredBefore=jdbc.queryForList("SELECT * FROM crm.sales_price_proposal WHERE tenant_id=? AND id=?",tenant,expiredId);
        var expiredEvents=jdbc.queryForList("SELECT * FROM crm.sales_price_proposal_event WHERE tenant_id=? AND proposal_id=? ORDER BY revision",tenant,expiredId);
        var expiredReceipts=jdbc.queryForList("SELECT * FROM crm.sales_proposal_command_receipt WHERE tenant_id=?",tenant);
        var beforeExpired=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        String expiredFilter="$.items[?(@.current.proposalId == '"+expiredId+"')].current";
        for(String listPath:java.util.List.of(sellerDiscovery,buyerDiscovery)){
            Cookie reader=listPath.equals(sellerDiscovery)?owner:buyer;
            mvc.perform(get(listPath).secure(true).cookie(reader).param("size","100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(expiredFilter+".state").value(org.hamcrest.Matchers.contains("EXPIRED")))
                .andExpect(jsonPath(expiredFilter+".nextActor").value(org.hamcrest.Matchers.contains("NONE")));
        }
        mvc.perform(get(sellerRoot+expiredId).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.current.state").value("EXPIRED"));
        mvc.perform(get("/api/v1/buyer/tenants/"+tenant+"/price-proposals/"+expiredId).secure(true).cookie(buyer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.current.state").value("EXPIRED"));
        mvc.perform(write(post(sellerRoot+expiredId+"/respond"),owner,oc)
            .content("{\"expectedRevision\":"+expired.path("revision").asLong()+",\"action\":\"ACCEPT\",\"requestKey\":\"paired_expired_accept\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROPOSAL_EXPIRED"));
        assertThat(jdbc.queryForList("SELECT * FROM crm.sales_price_proposal WHERE tenant_id=? AND id=?",tenant,expiredId)).isEqualTo(expiredBefore);
        assertThat(jdbc.queryForList("SELECT * FROM crm.sales_price_proposal_event WHERE tenant_id=? AND proposal_id=? ORDER BY revision",tenant,expiredId)).isEqualTo(expiredEvents);
        assertThat(jdbc.queryForList("SELECT * FROM crm.sales_proposal_command_receipt WHERE tenant_id=?",tenant)).containsExactlyInAnyOrderElementsOf(expiredReceipts);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_accepted_quote WHERE tenant_id=? AND proposal_id=?",Integer.class,tenant,expiredId)).isZero();
        NativeBusinessInvariantEvidence.unchanged(jdbc,beforeExpired,"FC02 expired discovery and response denial");
        System.out.println("RM_GAZ_FC02_DISCOVERY_EXPIRY_AND_REVOCATION_PASS");
    }

    @Test void fasPickingOpenApiMatchesNativeHandlers() throws Exception {
        var mapping=context.getBean("requestMappingHandlerMapping",org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class);
        var handlers=new java.util.TreeMap<String,org.springframework.web.method.HandlerMethod>();
        var types=java.util.Set.of(kz.rm.sales.PickingController.class,kz.rm.sales.PickingRecoveryController.class,
            kz.rm.sales.PickingQueueController.class,kz.rm.sales.PickingResponsibilityController.class);
        for(var entry:mapping.getHandlerMethods().entrySet()){
            if(!types.contains(entry.getValue().getBeanType()))continue;
            for(var method:entry.getKey().getMethodsCondition().getMethods())
                for(String path:entry.getKey().getPatternValues())
                    assertThat(handlers.put(method.name()+" "+path,entry.getValue())).isNull();
        }
        var doc=new tools.jackson.databind.ObjectMapper().readValue(java.nio.file.Files.readString(java.nio.file.Path.of("docs/api/rm-native-picking-v1.openapi.json")),java.util.Map.class);
        var documented=new java.util.TreeSet<String>();
        var ids=new java.util.HashSet<String>();
        var paths=(java.util.Map<?,?>)doc.get("paths");
        var schemas=(java.util.Map<?,?>)((java.util.Map<?,?>)doc.get("components")).get("schemas");
        for(var path:paths.entrySet())for(var method:((java.util.Map<?,?>)path.getValue()).entrySet()){
            String key=method.getKey().toString().toUpperCase(java.util.Locale.ROOT)+" "+path.getKey();
            assertThat(documented.add(key)).isTrue();
            var operation=(java.util.Map<?,?>)method.getValue();
            assertThat(ids.add(operation.get("operationId").toString())).isTrue();
            var handler=handlers.get(key);
            assertThat(handler).as(key).isNotNull();
            var body=java.util.Arrays.stream(handler.getMethod().getParameters()).filter(x->x.isAnnotationPresent(org.springframework.web.bind.annotation.RequestBody.class)).findFirst();
            assertThat(operation.containsKey("requestBody")).isEqualTo(body.isPresent());
            if(body.isPresent()){
                var request=(java.util.Map<?,?>)operation.get("requestBody");
                var media=(java.util.Map<?,?>)((java.util.Map<?,?>)request.get("content")).get("application/json");
                String schemaRef=((java.util.Map<?,?>)media.get("schema")).get("$ref").toString();
                var properties=(java.util.Map<?,?>)((java.util.Map<?,?>)schemas.get(schemaRef.substring(schemaRef.lastIndexOf('/')+1))).get("properties");
                assertThat(properties.keySet().stream().map(Object::toString).sorted().toList())
                    .containsExactlyElementsOf(java.util.Arrays.stream(body.get().getType().getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).sorted().toList());
            }
            var queries=new java.util.TreeSet<String>();
            for(var entry:(java.util.List<?>)operation.get("parameters")){
                var parameter=(java.util.Map<?,?>)entry;
                if("query".equals(parameter.get("in")))queries.add(parameter.get("name").toString());
            }
            var actualQueries=new java.util.TreeSet<String>();
            for(var parameter:handler.getMethod().getParameters()){
                var annotation=parameter.getAnnotation(org.springframework.web.bind.annotation.RequestParam.class);
                if(annotation!=null)actualQueries.add(annotation.name().isEmpty()?(annotation.value().isEmpty()?parameter.getName():annotation.value()):annotation.name());
            }
            assertThat(queries).containsExactlyElementsOf(actualQueries);
            assertThat(((java.util.Map<?,?>)operation.get("responses")).containsKey("200")).isTrue();
        }
        assertThat(documented).hasSize(13).containsExactlyElementsOf(handlers.keySet());
    }

    @Test void allNativeRoutesMatchFrozenSecurityInventoryAndCommerceOpenApi() throws Exception {
        var mapping=context.getBean("requestMappingHandlerMapping",
            org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class);
        var actual=new java.util.TreeSet<String>();
        for(var entry:mapping.getHandlerMethods().entrySet()){
            if(!kz.rm.http.NativeHttpContracts.isNativeController(entry.getValue().getBeanType()))continue;
            assertThat(entry.getKey().getMethodsCondition().getMethods()).isNotEmpty();
            for(var method:entry.getKey().getMethodsCondition().getMethods())
                for(String path:entry.getKey().getPatternValues())
                    assertThat(actual.add(method.name()+" "+path)).as("Unique native route "+path).isTrue();
        }
        java.util.List<String> expected;
        try(var input=getClass().getResourceAsStream("/contracts/native-v1.routes")){
            assertThat(input).isNotNull();
            expected=new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).lines().toList();
        }
        assertThat(expected).doesNotHaveDuplicates();
        assertThat(actual).containsExactlyElementsOf(expected.stream().map(s->s.substring(0,s.lastIndexOf(' '))).toList());
        // Compare the pinned routes with the explicit security allowlist without
        // rewriting the filter chain or adding any new admission mechanism.
        String source=java.nio.file.Files.readString(java.nio.file.Path.of(
            "src/main/java/kz/rm/iam/RmNativeHttpSecurity.java"));
        var groups=java.util.regex.Pattern.compile(
            "a\\.requestMatchers\\(org\\.springframework\\.http\\.HttpMethod\\.(\\w+),([\\s\\S]*?)\\)\\.(authenticated|permitAll)\\(\\)").matcher(source);
        var allowed=new java.util.TreeSet<String>();
        while(groups.find()){
            for(String expression:groups.group(2).split(",",-1)){
                var path=new StringBuilder();
                for(String operand:expression.trim().split("\\s*\\+\\s*",-1)){
                    String token=operand.trim();
                    if(token.matches("\"[^\"\\\\]*\"")){
                        path.append(token,1,token.length()-1);
                    }else{
                        assertThat(token).matches("ApiRoutes\\.[A-Z][A-Z0-9_]*");
                        var field=kz.rm.url.ApiRoutes.class.getField(token.substring("ApiRoutes.".length()));
                        assertThat(field.getType()).isEqualTo(String.class);
                        assertThat(java.lang.reflect.Modifier.isStatic(field.getModifiers())).isTrue();
                        assertThat(java.lang.reflect.Modifier.isFinal(field.getModifiers())).isTrue();
                        path.append((String)field.get(null));
                    }
                }
                assertThat(allowed.add(groups.group(1)+" "+path+" "+
                    (groups.group(3).equals("authenticated")?"SESSION":"CSRF_ONLY"))).isTrue();
            }
        }
        assertThat(allowed).containsExactlyElementsOf(expected);

        // Reviewed Commerce OpenAPI covers buyer/proposal and existing seller order operations.
        var mapper=new tools.jackson.databind.ObjectMapper();
        var openapi=mapper.readValue(java.nio.file.Files.readString(java.nio.file.Path.of(
            "docs/api/rm-native-commerce-v1.openapi.json")),java.util.Map.class);
        var paths=(java.util.Map<?,?>)openapi.get("paths");
        var documented=new java.util.TreeSet<String>();
        for(var path:paths.entrySet())for(var method:((java.util.Map<?,?>)path.getValue()).entrySet())
            documented.add(method.getKey().toString().toUpperCase(java.util.Locale.ROOT)+" "+path.getKey());
        assertThat(documented).hasSize(30).isSubsetOf(actual);
        var buyerHistory=(java.util.Map<?,?>)((java.util.Map<?,?>)paths.get("/api/v1/buyer/orders")).get("get");
        var buyerHistoryHandler=mapping.getHandlerMethods().entrySet().stream()
            .filter(e->e.getKey().getPatternValues().contains("/api/v1/buyer/orders")
                &&e.getKey().getMethodsCondition().getMethods().contains(org.springframework.web.bind.annotation.RequestMethod.GET))
            .map(java.util.Map.Entry::getValue).findFirst().orElseThrow();
        var buyerHistoryResponses=(java.util.Map<?,?>)buyerHistory.get("responses");
        assertNativeFoundationRecord(nativeFoundationJsonSchema((java.util.Map<?,?>)buyerHistoryResponses.get("200")),
            (java.util.Map<?,?>)((java.util.Map<?,?>)openapi.get("components")).get("schemas"),
            buyerHistoryHandler.getMethod().getGenericReturnType());
        // Both collection contracts must be present and match actual generic page DTOs.
        for(String discoveryPath:java.util.List.of("/api/v1/buyer/price-proposals",
                "/api/v1/tenants/{tenantId}/sales/price-proposals")){
            var operation=(java.util.Map<?,?>)((java.util.Map<?,?>)paths.get(discoveryPath)).get("get");
            var handler=mapping.getHandlerMethods().entrySet().stream()
                .filter(e->e.getKey().getPatternValues().contains(discoveryPath)
                    &&e.getKey().getMethodsCondition().getMethods().contains(org.springframework.web.bind.annotation.RequestMethod.GET))
                .map(java.util.Map.Entry::getValue).findFirst().orElseThrow();
            var responses=(java.util.Map<?,?>)operation.get("responses");
            assertNativeFoundationRecord(nativeFoundationJsonSchema((java.util.Map<?,?>)responses.get("200")),
                (java.util.Map<?,?>)((java.util.Map<?,?>)openapi.get("components")).get("schemas"),
                handler.getMethod().getGenericReturnType());
        }
        // All ten seller order routes have reviewed contracts.
        var reviewedSales=new java.util.TreeSet<String>(documented.stream()
            .filter(route->route.contains("/sales/orders")).toList());
        assertThat(reviewedSales).hasSize(11);
        assertThat(reviewedSales).containsExactlyInAnyOrderElementsOf(actual.stream()
            .filter(route->route.contains("/sales/orders")).toList());
        var components=(java.util.Map<?,?>)openapi.get("components");
        var schemas=(java.util.Map<?,?>)components.get("schemas");
        for(Class<?> dto:java.util.List.of(kz.rm.autoorder.BuyerCheckoutController.Checkout.class,
            kz.rm.autoorder.BuyerCheckoutController.Proposal.class,kz.rm.autoorder.BuyerCheckoutController.Respond.class,
            kz.rm.autoorder.BuyerCheckoutController.Quote.class,kz.rm.sales.SellerPriceProposalController.Respond.class,
            kz.rm.sales.SalesOrderController.ManualOrderRequest.class,kz.rm.sales.SalesOrderController.ManualLine.class)){
            var schema=(java.util.Map<?,?>)schemas.get(dto.getSimpleName());
            var properties=(java.util.Map<?,?>)schema.get("properties");
            assertThat(properties.keySet().stream().map(Object::toString).sorted().toList()).containsExactlyElementsOf(
                java.util.Arrays.stream(dto.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).sorted().toList());
        }
    }


    @Test void catalogOrganizationAndFileMetadataOpenApiMatchesNativeHandlers() throws Exception {
        var mapping=context.getBean("requestMappingHandlerMapping",
            org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class);
        var handlers=new java.util.TreeMap<String,org.springframework.web.method.HandlerMethod>();
        for(var entry:mapping.getHandlerMethods().entrySet()){
            if(!kz.rm.http.NativeHttpContracts.isNativeController(entry.getValue().getBeanType()))continue;
            for(var method:entry.getKey().getMethodsCondition().getMethods())
                for(String path:entry.getKey().getPatternValues())
                    if(path.matches("/api/v1/tenants/\\{tenantId\\}/(catalog|organization|files|storefront|inventory/(stocktakes|reconciliation|positions|movements|reservations|receipts|corrections|write-offs|transfers)|fx)(/.*)?")
                        ||path.startsWith("/api/v1/reference/fx/"))
                        assertThat(handlers.put(method.name()+" "+path,entry.getValue())).isNull();
        }
        var mapper=new tools.jackson.databind.ObjectMapper();
        var doc=mapper.readValue(java.nio.file.Files.readString(java.nio.file.Path.of(
            "docs/api/rm-native-foundation-v1.openapi.json")),java.util.Map.class);
        var schemas=(java.util.Map<?,?>)((java.util.Map<?,?>)doc.get("components")).get("schemas");
        var paths=(java.util.Map<?,?>)doc.get("paths");
        var documented=new java.util.TreeSet<String>();
        var ids=new java.util.HashSet<Object>();
        for(var path:paths.entrySet())for(var method:((java.util.Map<?,?>)path.getValue()).entrySet()){
            String key=method.getKey().toString().toUpperCase(java.util.Locale.ROOT)+" "+path.getKey();
            assertThat(documented.add(key)).isTrue();
            var handler=handlers.get(key);
            assertThat(handler).as(key).isNotNull();
            var operation=(java.util.Map<?,?>)method.getValue();
            assertThat(ids.add(operation.get("operationId"))).as(key+" unique operationId").isTrue();
            var body=java.util.Arrays.stream(handler.getMethod().getParameters())
                .filter(x->x.isAnnotationPresent(org.springframework.web.bind.annotation.RequestBody.class)).findFirst();
            boolean binary=key.equals("PUT /api/v1/tenants/{tenantId}/files/upload-intents/{fileId}/content");
            assertThat(operation.containsKey("requestBody")).as(key+" request body").isEqualTo(body.isPresent()||binary);
            if(binary){
                var request=(java.util.Map<?,?>)operation.get("requestBody");
                assertThat(request.get("required")).isEqualTo(true);
                assertThat(((java.util.Map<?,?>)request.get("content")).containsKey("application/octet-stream")).isTrue();
                assertThat(handler.getMethodAnnotation(org.springframework.web.bind.annotation.PutMapping.class).consumes())
                    .containsExactly("application/octet-stream");
            }
            if(body.isPresent()){
                var request=(java.util.Map<?,?>)operation.get("requestBody");
                assertThat(request.get("required")).isEqualTo(true);
                var schema=nativeFoundationJsonSchema(request);
                assertNativeFoundationRecord(schema,schemas,body.get().getParameterizedType());
            }
            var status=handler.getMethodAnnotation(org.springframework.web.bind.annotation.ResponseStatus.class);
            String success=Integer.toString(status==null?200:status.value().value());
            var responses=(java.util.Map<?,?>)operation.get("responses");
            var response=(java.util.Map<?,?>)responses.get(success);
            assertThat(response).as(key+" HTTP "+success).isNotNull();
            if(handler.getMethod().getReturnType()==void.class)assertThat(response.containsKey("content")).isFalse();
            else if(handler.getMethod().getReturnType()==org.springframework.http.ResponseEntity.class){
                if(key.equals("GET /api/v1/reference/fx/nbrk/{currency}")){
                    var generic=(java.lang.reflect.ParameterizedType)handler.getMethod().getGenericReturnType();
                    assertNativeFoundationRecord(nativeFoundationJsonSchema(response),schemas,generic.getActualTypeArguments()[0]);
                    assertThat(responses.containsKey("404")).isTrue();
                }else{
                    assertThat(handler.getMethod().getGenericReturnType().getTypeName()).isEqualTo("org.springframework.http.ResponseEntity<byte[]>");
                assertThat(((java.util.Map<?,?>)response.get("content")).containsKey("application/octet-stream")).isTrue();
                }
            }else assertNativeFoundationRecord(nativeFoundationJsonSchema(response),schemas,handler.getMethod().getGenericReturnType());
            var parameters=(java.util.List<?>)operation.get("parameters");
            var documentedParams=new java.util.TreeSet<String>();
            for(var p:parameters){
                var parameter=(java.util.Map<?,?>)p;
                if("cookie".equals(parameter.get("in"))){
                    assertThat(parameter.get("name")).as(key+" security cookie").isEqualTo("__Host-rm-csrf");
                    assertThat(parameter.get("required")).isEqualTo(true);
                    assertThat(key.startsWith("GET ")).isFalse();
                }else if(!"header".equals(parameter.get("in")))
                    assertThat(documentedParams.add(parameter.get("in")+":"+parameter.get("name"))).isTrue();
            }
            var handlerParams=new java.util.TreeSet<String>();
            for(var p:handler.getMethod().getParameters()){
                var pv=p.getAnnotation(org.springframework.web.bind.annotation.PathVariable.class);
                var qp=p.getAnnotation(org.springframework.web.bind.annotation.RequestParam.class);
                if(pv!=null)handlerParams.add("path:"+(pv.value().isEmpty()?(pv.name().isEmpty()?p.getName():pv.name()):pv.value()));
                if(qp!=null)handlerParams.add("query:"+(qp.value().isEmpty()?(qp.name().isEmpty()?p.getName():qp.name()):qp.value()));
            }
            assertThat(documentedParams).as(key+" parameters").containsExactlyElementsOf(handlerParams);
        }
        assertThat(documented).hasSize(108).containsExactlyElementsOf(handlers.keySet());
        var galleryPaths=paths.entrySet().stream().filter(e->e.getKey().toString().contains("/gallery")).toList();
        assertThat(galleryPaths).hasSize(4);
        for(var entry:galleryPaths)for(var method:((java.util.Map<?,?>)entry.getValue()).entrySet()){
            var op=(java.util.Map<?,?>)method.getValue();
            var headerNames=((java.util.List<?>)op.get("parameters")).stream().map(p->(java.util.Map<?,?>)p)
                .filter(p->"header".equals(p.get("in"))).map(p->{assertThat(p.get("required")).isEqualTo(true);return p.get("name").toString();}).sorted().toList();
            if("get".equals(method.getKey()))assertThat(headerNames).isEmpty();
            else assertThat(headerNames).containsExactly("Origin","X-RM-CSRF");
            var responses=(java.util.Map<?,?>)op.get("responses");
            for(String error:java.util.List.of("400","401","403","409","503")){
                var response=(java.util.Map<?,?>)responses.get(error);
                assertThat(((java.util.Map<?,?>)response.get("content")).containsKey("application/problem+json")).isTrue();
            }
        }
        assertNativeFoundationRecord(java.util.Map.of("$ref","#/components/schemas/FxSellerConfiguration"),
            schemas,kz.rm.fx.SkuFxSellerApprovalService.Configuration.class);
        assertNativeFoundationRecord(java.util.Map.of("$ref","#/components/schemas/FxSellerHistory"),
            schemas,kz.rm.fx.SkuFxSellerApprovalService.History.class);
        assertNativeFoundationRecord(java.util.Map.of("$ref","#/components/schemas/GalleryImage"),
            schemas,kz.rm.files.CatalogPublicProductMedia.GalleryImage.class);
        assertNativeFoundationRecord(java.util.Map.of("$ref","#/components/schemas/FxAutoGovernanceLimits"),
            schemas,kz.rm.fx.auto.FxAutoGovernanceController.Limits.class);
        assertNativeFoundationRecord(java.util.Map.of("$ref","#/components/schemas/FxAutoGovernanceTarget"),
            schemas,kz.rm.fx.auto.FxAutoGovernanceController.Target.class);
        assertNativeFoundationRecord(java.util.Map.of("$ref","#/components/schemas/InventoryStocktakeLine"),
            schemas,kz.rm.inventory.dto.InventoryStocktakeDto.Line.class);
        assertNativeFoundationRecord(java.util.Map.of("$ref","#/components/schemas/InventoryReconciliationCursor"),
            schemas,kz.rm.inventory.AuthenticatedInventoryReconciliation.Cursor.class);
        assertNativeFoundationRecord(java.util.Map.of("$ref","#/components/schemas/InventoryReconciliationDiscrepancy"),
            schemas,kz.rm.inventory.AuthenticatedInventoryReconciliation.Discrepancy.class);
        assertNativeFoundationRecord(java.util.Map.of("$ref","#/components/schemas/InventoryReconciliationRun"),
            schemas,kz.rm.inventory.AuthenticatedInventoryReconciliationRuns.Run.class);
        assertNativeFoundationRecord(java.util.Map.of("$ref","#/components/schemas/InventoryReconciliationFinding"),
            schemas,kz.rm.inventory.AuthenticatedInventoryReconciliationRuns.Finding.class);
    }

    private static java.util.Map<?,?> nativeFoundationJsonSchema(java.util.Map<?,?> holder){
        var media=(java.util.Map<?,?>)((java.util.Map<?,?>)holder.get("content")).get("application/json");
        return (java.util.Map<?,?>)media.get("schema");
    }

    private static void assertNativeFoundationRecord(java.util.Map<?,?> schema,java.util.Map<?,?> schemas,
                                                      java.lang.reflect.Type type){
        if(type instanceof java.lang.reflect.ParameterizedType generic && generic.getRawType()==java.util.List.class){
            assertThat(schema.get("type")).isEqualTo("array");
            assertNativeFoundationRecord((java.util.Map<?,?>)schema.get("items"),schemas,generic.getActualTypeArguments()[0]);
            return;
        }
        var raw=type instanceof java.lang.reflect.ParameterizedType generic
            ? (Class<?>)generic.getRawType() : (Class<?>)type;
        assertThat(raw.isRecord()).as(raw.getName()).isTrue();
        String reference=(String)schema.get("$ref");
        java.util.Map<?,?> definition=schema;
        if(reference!=null){
            assertThat(reference).startsWith("#/components/schemas/");
            definition=(java.util.Map<?,?>)schemas.get(reference.substring("#/components/schemas/".length()));
        }else assertThat(schema.get("type")).isEqualTo("object");
        var properties=(java.util.Map<?,?>)definition.get("properties");
        assertThat(properties.keySet().stream().map(Object::toString).sorted().toList()).as(raw.getName())
            .containsExactlyElementsOf(java.util.Arrays.stream(raw.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName).sorted().toList());
        if(type instanceof java.lang.reflect.ParameterizedType generic && raw==kz.rm.http.BusinessHttpPage.class){
            var items=(java.util.Map<?,?>)properties.get("items");
            assertThat(items.get("type")).isEqualTo("array");
            assertNativeFoundationRecord((java.util.Map<?,?>)items.get("items"),schemas,generic.getActualTypeArguments()[0]);
        }
    }

    /** BOOKED facts are historical placement, not mutable order state. */
    private java.util.List<java.math.BigDecimal> gazBookedLifecycleValues(UUID tenant,UUID order,Cookie owner,Cookie csrf)throws Exception{
        long calendar=jdbc.queryForObject("SELECT max(version) FROM crm.int_calendar_policy WHERE tenant_id=?",Long.class,tenant);
        var day=jdbc.queryForObject("""
            SELECT occurred_at FROM crm.sales_order_status_event
            WHERE tenant_id=? AND order_id=? AND event_type='PLACED'
            """,(rs,n)->rs.getTimestamp(1).toInstant().atOffset(java.time.ZoneOffset.UTC).toLocalDate(),tenant,order);
        String scope="{\"metric\":\"BOOKED_ORDERS\",\"calendarVersion\":"+calendar+
            ",\"period\":\"D\",\"anchor\":\""+day+"\",\"warehouses\":[]}";
        String amount=scope.replace("BOOKED_ORDERS","BOOKED_AMOUNT").replace("\"warehouses\":[]","\"warehouses\":[],\"currency\":\"KZT\"");
        String body="{\"scopes\":["+scope+","+amount+"],\"anchors\":[\""+day+"\"]}";
        var board=new tools.jackson.databind.ObjectMapper().readTree(mvc.perform(write(post(
            "/api/v1/tenants/"+tenant+"/intelligence/metrics/dashboard"),owner,csrf).content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.series.length()").value(2))
            .andReturn().getResponse().getContentAsString());
        var values=new java.util.ArrayList<java.math.BigDecimal>();
        for(var series:board.path("series")){
            var value=series.path("window").path("points").get(0).path("result").path("value");
            assertThat(value.isNumber()).isTrue();
            values.add(value.decimalValue().stripTrailingZeros());
        }
        assertThat(values).hasSize(2).allSatisfy(v->assertThat(v).isPositive());
        return java.util.List.copyOf(values);
    }

    /** Same committed manual checkout fixture; compare to owner tables, not analytical views. */
    private void gazPopulatedAnalytics(UUID tenant,UUID order,UUID warehouse,UUID item,
            Cookie owner,Cookie oc,Cookie buyer,Cookie bc,String role)throws Exception{
        var sessions=context.getBean(NativeSessionService.class);
        long calendar=sessions.withActor(owner.getValue(),actor->context.getBean(kz.rm.intelligence.CalendarPolicyService.class)
            .append(actor,tenant,"Etc/UTC",0).version());
        var day=jdbc.queryForObject("""
            SELECT occurred_at FROM crm.sales_order_status_event
            WHERE tenant_id=? AND order_id=? AND event_type='PLACED'
            """,(rs,n)->rs.getTimestamp(1).toInstant().atOffset(java.time.ZoneOffset.UTC).toLocalDate(),tenant,order);
        var lo=day.atStartOfDay().atOffset(java.time.ZoneOffset.UTC);
        var hi=day.plusDays(1).atStartOfDay().atOffset(java.time.ZoneOffset.UTC);
        var expectedOrders=jdbc.queryForObject("""
            SELECT count(*)::numeric FROM crm.sales_order_status_event e
            WHERE e.tenant_id=? AND e.event_type='PLACED' AND e.occurred_at>=? AND e.occurred_at<?
              AND EXISTS(SELECT 1 FROM crm.sales_order_line l WHERE l.tenant_id=e.tenant_id AND l.order_id=e.order_id)
              AND 1=(SELECT count(*) FROM crm.sales_order_status_event x
                WHERE x.tenant_id=e.tenant_id AND x.order_id=e.order_id AND x.event_type='PLACED')
            """,java.math.BigDecimal.class,tenant,lo,hi);
        var expectedAmount=jdbc.queryForObject("""
            SELECT sum(l.quantity*l.unit_price_snapshot) FROM crm.sales_order_line l
            WHERE l.tenant_id=? AND trim(l.currency)='KZT'
              AND EXISTS(SELECT 1 FROM crm.sales_order_status_event e WHERE e.tenant_id=l.tenant_id
                AND e.order_id=l.order_id AND e.event_type='PLACED' AND e.occurred_at>=? AND e.occurred_at<?)
              AND 1=(SELECT count(*) FROM crm.sales_order_status_event x
                WHERE x.tenant_id=l.tenant_id AND x.order_id=l.order_id AND x.event_type='PLACED')
            """,java.math.BigDecimal.class,tenant,lo,hi);
        assertThat(expectedOrders).isPositive();assertThat(expectedAmount).isPositive();
        String root="/api/v1/tenants/"+tenant;
        String metrics=root+"/intelligence/metrics";
        String scope="{\"metric\":\"BOOKED_ORDERS\",\"calendarVersion\":"+calendar+
            ",\"period\":\"D\",\"anchor\":\""+day+"\",\"warehouses\":[]}";
        String amount=scope.replace("BOOKED_ORDERS","BOOKED_AMOUNT").replace("\"warehouses\":[]","\"warehouses\":[],\"currency\":\"KZT\"");
        String anchors="[\""+day+"\",\""+day.plusDays(2)+"\"]";
        String window="{\"scope\":"+scope+",\"anchors\":"+anchors+"}";
        String dashboard="{\"scopes\":["+scope+","+amount+"],\"anchors\":"+anchors+"}";
        String stock=scope.replace("BOOKED_ORDERS","STOCK_IN").replace("\"warehouses\":[]",
            "\"sku\":\""+item+"\",\"warehouses\":[\""+warehouse+"\"]");
        String unassigned=stock.replace("\"warehouses\":[\""+warehouse+"\"]",
            "\"warehouses\":[\""+warehouse+"\",\""+UUID.randomUUID()+"\"]");
        var mapper=new tools.jackson.databind.ObjectMapper();
        var before=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
        var history=mapper.readTree(mvc.perform(write(post(metrics+"/window"),owner,oc).content(window))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var board=mapper.readTree(mvc.perform(write(post(metrics+"/dashboard"),owner,oc).content(dashboard))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var a=board.path("series").get(0).path("window").path("points");
        var b=board.path("series").get(1).path("window").path("points");
        assertThat(a.get(0).path("result").path("value").decimalValue()).isEqualByComparingTo(expectedOrders);
        assertThat(b.get(0).path("result").path("value").decimalValue()).isEqualByComparingTo(expectedAmount);
        assertThat(history.path("points").get(0).path("result").path("value").decimalValue()).isEqualByComparingTo(expectedOrders);
        // Independent owner-table comparisons for all three existing BOOKED HTTP operations.
        var directOrders=mapper.readTree(mvc.perform(write(post(metrics+"/query"),owner,oc).content(scope))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var directAmount=mapper.readTree(mvc.perform(write(post(metrics+"/query"),owner,oc).content(amount))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(directOrders.path("value").decimalValue()).isEqualByComparingTo(expectedOrders);
        assertThat(directAmount.path("value").decimalValue()).isEqualByComparingTo(expectedAmount);
        assertThat(directAmount.path("currency").asText()).isEqualTo("KZT");
        String amountWindow="{\"scope\":"+amount+",\"anchors\":"+anchors+"}";
        var amountHistory=mapper.readTree(mvc.perform(write(post(metrics+"/window"),owner,oc).content(amountWindow))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(amountHistory.path("points").get(0).path("result").path("value").decimalValue()).isEqualByComparingTo(expectedAmount);
        assertThat(amountHistory.path("points").get(1).path("result").path("value").isNull()).isTrue();
        mvc.perform(write(post(metrics+"/query"),buyer,bc).content(amount)).andExpect(status().isForbidden());
        mvc.perform(write(post(metrics+"/window"),buyer,bc).content(amountWindow)).andExpect(status().isForbidden());
        mvc.perform(write(post(metrics+"/query"),owner,oc).content(scope.replace("BOOKED_ORDERS","BOOKED_AMOUNT")))
            .andExpect(status().isBadRequest());
        String foreignMetrics="/api/v1/tenants/"+UUID.randomUUID()+"/intelligence/metrics";
        mvc.perform(write(post(foreignMetrics+"/query"),owner,oc).content(amount)).andExpect(status().isForbidden());
        mvc.perform(write(post(foreignMetrics+"/window"),owner,oc).content(amountWindow)).andExpect(status().isForbidden());
        mvc.perform(write(post(foreignMetrics+"/dashboard"),owner,oc).content(dashboard)).andExpect(status().isForbidden());
        for(var points:java.util.List.of(a,b)){
            assertThat(points.get(0).path("result").path("quality").asText()).isEqualTo("PARTIAL");
            assertThat(points.get(1).path("result").path("value").isNull()).isTrue();
            assertThat(points.get(1).path("result").path("quality").asText()).isEqualTo("MISSING");
            for(int i=0;i<2;i++){
                assertThat(points.get(i).path("result").path("sourceRevision")).isEqualTo(a.get(0).path("result").path("sourceRevision"));
                assertThat(points.get(i).path("result").path("observedAt")).isEqualTo(a.get(0).path("result").path("observedAt"));
            }
        }
        mvc.perform(write(post(metrics+"/dashboard"),buyer,bc).content(dashboard)).andExpect(status().isForbidden());
        mvc.perform(write(post(metrics+"/query"),owner,oc).content(stock)).andExpect(status().isOk());
        mvc.perform(write(post(metrics+"/query"),owner,oc).content(unassigned)).andExpect(status().isForbidden());
        NativeBusinessInvariantEvidence.unchanged(jdbc,before,"FC09 populated reads and denied scope");
        String fulfilled=stock.replace("STOCK_IN","FULFILLED_LINES");
        String mixed="{\"scopes\":["+stock+","+fulfilled+"],\"anchors\":[\""+day+"\"]}";
        mvc.perform(write(post(metrics+"/dashboard"),owner,oc).content(mixed))
            .andExpect(status().isOk()).andExpect(jsonPath("$.series.length()").value(2));
        UUID analyticsOwner=sessions.withActor(owner.getValue(),VerifiedActor::userId);
        String warehouseScope=root+"/iam/warehouses/"+warehouse+"/staff/"+analyticsOwner;
        mvc.perform(write(delete(warehouseScope),owner,oc)).andExpect(status().isNoContent());
        try{
            var revokedWarehouse=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(metrics+"/dashboard"),owner,oc).content(mixed)).andExpect(status().isForbidden());
            mvc.perform(write(post(metrics+"/query"),owner,oc).content(stock)).andExpect(status().isForbidden());
            mvc.perform(write(post(metrics+"/dashboard"),owner,oc).content(dashboard)).andExpect(status().isOk());
            NativeBusinessInvariantEvidence.unchanged(jdbc,revokedWarehouse,"FC09 real warehouse scope revoked");
        }finally{
            mvc.perform(write(put(warehouseScope),owner,oc)).andExpect(status().isNoContent());
        }
        String grant=root+"/iam/roles/"+role+"/permissions/SALES_ORDER_READ";
        mvc.perform(write(delete(grant),owner,oc)).andExpect(status().isNoContent());
        try{
            var revoked=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(metrics+"/window"),owner,oc).content(window)).andExpect(status().isForbidden());
            mvc.perform(write(post(metrics+"/query"),owner,oc).content(amount)).andExpect(status().isForbidden());
            mvc.perform(write(post(metrics+"/window"),owner,oc).content(amountWindow)).andExpect(status().isForbidden());
            mvc.perform(write(post(metrics+"/dashboard"),owner,oc).content(dashboard)).andExpect(status().isForbidden());
            mvc.perform(write(post(metrics+"/query"),owner,oc).content(stock)).andExpect(status().isOk());
            mvc.perform(write(post(metrics+"/dashboard"),owner,oc).content(mixed)).andExpect(status().isForbidden());
            NativeBusinessInvariantEvidence.unchanged(jdbc,revoked,"FC09 revoked analytics");
        }finally{
            mvc.perform(write(put(grant),owner,oc)).andExpect(status().isNoContent());
        }
        mvc.perform(write(post(metrics+"/dashboard"),owner,oc).content(dashboard)).andExpect(status().isOk());
        mvc.perform(write(post(metrics+"/dashboard"),owner,oc).content(mixed)).andExpect(status().isOk());
        String stockGrant=root+"/iam/roles/"+role+"/permissions/INVENTORY_STOCK_READ";
        mvc.perform(write(delete(stockGrant),owner,oc)).andExpect(status().isNoContent());
        try{
            var revokedStock=NativeBusinessInvariantEvidence.capture(jdbc,tenant,true);
            mvc.perform(write(post(metrics+"/dashboard"),owner,oc).content(mixed)).andExpect(status().isForbidden());
            mvc.perform(write(post(metrics+"/dashboard"),owner,oc).content(dashboard)).andExpect(status().isOk());
            NativeBusinessInvariantEvidence.unchanged(jdbc,revokedStock,"FC09 mixed stock grant revoked");
        }finally{
            mvc.perform(write(put(stockGrant),owner,oc)).andExpect(status().isNoContent());
        }
        mvc.perform(write(post(metrics+"/dashboard"),owner,oc).content(mixed)).andExpect(status().isOk());
    }

    @Test void reportDispatchRecoveryAndNativeBinaryPg() throws Exception {
        w3Postgres17();
        var owner = registeredSession("127.0.0.61");
        var recipient = registeredSession("127.0.0.62");
        kz.rm.intelligence.ReportDispatchEvidence.verify(context, mvc, owner, recipient, csrfCookie(), ORIGIN);
    }

    private record W3RaceTenant(UUID id,Cookie session,Cookie csrf,String root){}
    private W3RaceTenant w3RaceTenant(String address)throws Exception{
        Cookie session=registeredSession(address),csrf=csrfCookie();
        UUID tenant=UUID.randomUUID();
        var mapper=new tools.jackson.databind.ObjectMapper();
        mvc.perform(write(post("/api/v1/iam/me/tenants"),session,csrf)
            .content(mapper.writeValueAsString(java.util.Map.of("tenantId",tenant,"legalName","W3 Race LLP",
                "displayName","W3 Race","countryCode","KZ","additional",false))))
            .andExpect(status().isOk());
        String root="/api/v1/tenants/"+tenant;
        String role=mapper.readTree(mvc.perform(write(post(root+"/iam/roles"),session,csrf)
            .content("{\"code\":\"W3_RACE\",\"displayName\":\"W3 race\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        for(String permission:java.util.List.of("FILES_UPLOAD","FILES_READ","FILES_ATTACH","FILES_DETACH","FILES_DELETE",
            "CATALOG_WRITE","CATALOG_READ","CRM_READ","CRM_WRITE","CRM_PII_READ"))
            mvc.perform(write(put(root+"/iam/roles/"+role+"/permissions/"+permission),session,csrf))
                .andExpect(status().isNoContent());
        mvc.perform(write(put(root+"/iam/roles/"+role+"/own-working-role"),session,csrf)).andExpect(status().isNoContent());
        return new W3RaceTenant(tenant,session,csrf,root);
    }
    private void w3Postgres17()throws Exception{
        try(var c=context.getBean(javax.sql.DataSource.class).getConnection()){
            boolean pg="PostgreSQL".equals(c.getMetaData().getDatabaseProductName());
            if(Boolean.getBoolean("rm.w3.q1.required")){
                assertThat(pg).isTrue();assertThat(c.getMetaData().getDatabaseMajorVersion()).isEqualTo(17);
            }else org.junit.jupiter.api.Assumptions.assumeTrue(pg,"W3 PostgreSQL qualification");
        }
    }
    private static void w3Await(java.util.concurrent.CountDownLatch latch){
        try{assertThat(latch.await(25,java.util.concurrent.TimeUnit.SECONDS)).isTrue();}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new AssertionError(interrupted);}
    }
    private byte[] w3Picture()throws Exception{
        var image=new java.awt.image.BufferedImage(4,4,java.awt.image.BufferedImage.TYPE_INT_RGB);
        var out=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image,"png",out);return out.toByteArray();
    }
    private UUID w3Upload(W3RaceTenant t,byte[] bytes,boolean shared)throws Exception{
        var mapper=new tools.jackson.databind.ObjectMapper();
        String path=t.root()+"/files/"+(shared?"media/":"")+"upload-intents";
        UUID file=UUID.fromString(mapper.readTree(mvc.perform(write(post(path),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("mimeType","image/png","declaredSizeBytes",bytes.length,
                "requestKey","W3_UPLOAD_"+UUID.randomUUID())))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("fileId").asText());
        var completion=kz.rm.files.NativeUploadQualificationFixture.withCleanScanner(context,()->{});
        assertThat(completion.acceptNative(t.session().getValue(),t.id(),file,bytes.length,
            new java.io.ByteArrayInputStream(bytes)).state()).isEqualTo("AVAILABLE");
        return file;
    }
    private UUID w3Item(W3RaceTenant t)throws Exception{
        var mapper=new tools.jackson.databind.ObjectMapper();
        return UUID.fromString(mapper.readTree(mvc.perform(write(post(t.root()+"/catalog/items"),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("sku","G-"+UUID.randomUUID(),
                "kind","PRODUCT","locale","ru","sourceName","W3 Race product"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());
    }
    private long w3GalleryVersion(W3RaceTenant t,UUID item){
        return jdbc.queryForObject("SELECT gallery_version FROM crm.cat_item WHERE tenant_id=? AND id=?",Long.class,t.id(),item);
    }
    private long w3FileVersion(W3RaceTenant t,UUID file){
        return jdbc.queryForObject("SELECT row_version FROM crm.file_object WHERE tenant_id=? AND id=?",Long.class,t.id(),file);
    }
    private int w3Receipts(W3RaceTenant t,UUID item,String key){
        return jdbc.queryForObject("SELECT count(*) FROM crm.file_gallery_command_receipt WHERE tenant_id=? AND item_id=? AND request_key=?",
            Integer.class,t.id(),item,key);
    }
    private void w3Deleted(W3RaceTenant t,UUID file){
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,t.id(),file)).isEqualTo("DELETED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_storage WHERE tenant_id=? AND file_id=?",Integer.class,t.id(),file)).isZero();
    }

    private java.net.URI requiredCanonicalLink(org.springframework.mock.web.MockHttpServletResponse response,
            String relation,String independentPath) {
        String expected="<"+canonicalUrls.baseUrl()+independentPath+">; rel=\""+relation+"\"";
        assertThat(response.getHeaders("Link")).containsExactly(expected);
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        String value=response.getHeader("Link");
        return java.net.URI.create(value.substring(1,value.indexOf('>')));
    }

    @Test void avatarNativeHttpReturnsExactBytesAndRejectsDetachedOrRevokedReferences()throws Exception{
        w3Postgres17();
        var t=w3RaceTenant("192.0.2.154");
        var mapper=new tools.jackson.databind.ObjectMapper();
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        String customer=mapper.readTree(mvc.perform(write(post(t.root()+"/crm/customers/companies"),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("name","Avatar HTTP company","katoCode",kato))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        byte[] bytes=w3Picture();
        UUID first=w3Upload(t,bytes,false),second=w3Upload(t,bytes,false);
        String path=t.root()+"/files/avatars/CUSTOMER/"+customer;
        var firstResponse=mvc.perform(write(put(path),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("fileId",first,"expectedVersion",0,"remove",false))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(1))
            .andExpect(jsonPath("$.mimeType").value("image/png"))
            .andReturn().getResponse();
        String firstId=mapper.readTree(firstResponse.getContentAsString()).get("attachmentId").asText();
        var firstLink=requiredCanonicalLink(firstResponse,"enclosure",t.root()+"/files/customer-attachments/"+firstId+"/content");
        String download=t.root()+"/files/customer-attachments/";
        mvc.perform(get(firstLink).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(firstLink).secure(true).cookie(t.session()))
            .andExpect(status().isOk()).andExpect(content().contentType("application/octet-stream"))
            .andExpect(content().bytes(bytes)).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(header().string("X-Content-Type-Options","nosniff"));
        mvc.perform(get(path).secure(true).cookie(t.session())).andExpect(status().isOk())
            .andExpect(jsonPath("$.attachmentId").value(firstId))
            .andExpect(header().string("Link","<"+firstLink+">; rel=\"enclosure\""));
        var foreign=w3RaceTenant("192.0.2.155");
        mvc.perform(get(foreign.root()+"/files/customer-attachments/"+firstId+"/content").secure(true).cookie(foreign.session()))
            .andExpect(status().is4xxClientError());
        var replacementResponse=mvc.perform(write(put(path),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("fileId",second,"expectedVersion",1,"remove",false))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(3))
            .andReturn().getResponse();
        String next=mapper.readTree(replacementResponse.getContentAsString()).get("attachmentId").asText();
        var nextLink=requiredCanonicalLink(replacementResponse,"enclosure",download+next+"/content");
        mvc.perform(get(firstLink).secure(true).cookie(t.session())).andExpect(status().is4xxClientError());
        mvc.perform(get(nextLink).secure(true).cookie(t.session()))
            .andExpect(status().isOk()).andExpect(content().bytes(bytes));
        String role=jdbc.queryForObject("SELECT id FROM public.iam_tenant_role WHERE tenant_id=? AND role_code='W3_RACE'",UUID.class,t.id()).toString();
        mvc.perform(write(delete(t.root()+"/iam/roles/"+role+"/permissions/CRM_PII_READ"),t.session(),t.csrf()))
            .andExpect(status().isNoContent());
        mvc.perform(get(nextLink).secure(true).cookie(t.session())).andExpect(status().isForbidden());
        mvc.perform(write(put(t.root()+"/iam/roles/"+role+"/permissions/CRM_PII_READ"),t.session(),t.csrf()))
            .andExpect(status().isNoContent());
        var reads=kz.rm.files.NativeUploadQualificationFixture.readsAfterStorage(context,()->{
            try{
                mvc.perform(write(delete(t.root()+"/iam/roles/"+role+"/permissions/FILES_READ"),t.session(),t.csrf()))
                    .andExpect(status().isNoContent());
            }catch(Exception ex){throw new AssertionError(ex);}
        });
        org.assertj.core.api.Assertions.assertThatThrownBy(()->reads.customer(t.session().getValue(),t.id(),UUID.fromString(next)))
            .isInstanceOf(SecurityException.class);
        mvc.perform(get(nextLink).secure(true).cookie(t.session())).andExpect(status().isForbidden());
    }

    @Test void avatarContactAndEmployeeNativeHttpRespectOwnerLifecycle()throws Exception{
        w3Postgres17();
        var t=w3RaceTenant("192.0.2.156");
        var mapper=new tools.jackson.databind.ObjectMapper();
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        String customer=mapper.readTree(mvc.perform(write(post(t.root()+"/crm/customers/companies"),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("name","Avatar contact company","katoCode",kato))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String contact=mapper.readTree(mvc.perform(write(post(t.root()+"/crm/contacts"),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("customerId",customer,"name","Avatar contact"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        byte[] bytes=w3Picture();
        UUID contactFile=w3Upload(t,bytes,false);
        String contactPath=t.root()+"/files/avatars/CONTACT/"+contact;
        String contactAttachment=mapper.readTree(mvc.perform(write(put(contactPath),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("fileId",contactFile,"expectedVersion",0,"remove",false))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("attachmentId").asText();
        String downloads=t.root()+"/files/customer-attachments/";
        mvc.perform(get(downloads+contactAttachment+"/content").secure(true).cookie(t.session()))
            .andExpect(status().isOk()).andExpect(content().bytes(bytes));
        mvc.perform(get(t.root()+"/crm/contacts").secure(true).cookie(t.session()).param("customerId",customer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].avatar.attachmentId").value(contactAttachment));
        Cookie employee=registeredSession("192.0.2.157"),ec=csrfCookie();
        String iam=t.root()+"/iam";
        String share=mapper.readTree(mvc.perform(write(post("/api/v1/iam/me/invitation-code"),employee,ec)
            .content(mapper.writeValueAsString(java.util.Map.of("tenantId",t.id()))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("token").asText();
        String member=mapper.readTree(mvc.perform(write(post(iam+"/invitations/redeem-code"),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("token",share))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("userId").asText();
        mvc.perform(write(post(iam+"/invitations/accept"),employee,ec)).andExpect(status().isOk());
        String role=jdbc.queryForObject("SELECT id FROM public.iam_tenant_role WHERE tenant_id=? AND role_code='W3_RACE'",UUID.class,t.id()).toString();
        mvc.perform(write(put(iam+"/roles/"+role+"/members/"+member),t.session(),t.csrf())).andExpect(status().isNoContent());
        var employeeTenant=new W3RaceTenant(t.id(),employee,ec,t.root());
        UUID file=w3Upload(employeeTenant,bytes,false);
        String employeePath=t.root()+"/files/avatars/EMPLOYEE/"+member;
        String attachment=mapper.readTree(mvc.perform(write(put(employeePath),employee,ec)
            .content(mapper.writeValueAsString(java.util.Map.of("fileId",file,"expectedVersion",0,"remove",false))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("attachmentId").asText();
        mvc.perform(get(downloads+attachment+"/content").secure(true).cookie(t.session()))
            .andExpect(status().isOk()).andExpect(content().bytes(bytes));
        mvc.perform(get(iam+"/members/"+member).secure(true).cookie(t.session()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.member.avatar.attachmentId").value(attachment));
        long version=jdbc.queryForObject("""
            SELECT m.row_version FROM public.iam_org_membership m JOIN public.iam_workspace w ON w.organization_id=m.organization_id
            WHERE w.id=? AND m.user_id=?
            """,Long.class,t.id(),UUID.fromString(member));
        mvc.perform(write(post(iam+"/members/"+member+"/offboard"),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",version)))).andExpect(status().isOk());
        mvc.perform(get(downloads+attachment+"/content").secure(true).cookie(t.session())).andExpect(status().isForbidden());
        mvc.perform(get(iam+"/members/"+member).secure(true).cookie(t.session()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.member.status").value("LEFT"))
            .andExpect(jsonPath("$.member.avatar").doesNotExist());
    }

    @Test void avatarFinalPopulatedHttpSqlBudgetAndBinaryUpload()throws Exception{
        w3Postgres17();
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.getBoolean("rm.avatar.final.required"),"dedicated avatar final qualification");
        assertThat(context.getBean(javax.sql.DataSource.class)).isInstanceOf(kz.rm.tasks.RadarSqlProbe.Wrapped.class);
        var t=w3RaceTenant("192.0.2.158");
        var mapper=new tools.jackson.databind.ObjectMapper();
        String iam=t.root()+"/iam";
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        String owner=mapper.readTree(mvc.perform(get(iam+"/members/search").secure(true).cookie(t.session()).param("role","OWNER"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("items").get(0).get("userId").asText();
        byte[] bytes=w3Picture();
        String intents=t.root()+"/files/upload-intents";
        String file=mapper.readTree(mvc.perform(write(post(intents),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("mimeType","image/png","declaredSizeBytes",bytes.length,"requestKey","AVATAR_FINAL_"+UUID.randomUUID()))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("fileId").asText();
        mvc.perform(write(put(intents+"/"+file+"/content"),t.session(),t.csrf()).contentType("application/octet-stream").content(bytes))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("AVAILABLE"));
        for(int n=0;n<100;n++){
            String customer=mapper.readTree(mvc.perform(write(post(t.root()+"/crm/customers/companies"),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("name","Avatar budget "+n,"katoCode",kato))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
            String contact=mapper.readTree(mvc.perform(write(post(t.root()+"/crm/contacts"),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("customerId",customer,"name","Budget contact "+n))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
            UUID image=n==0?UUID.fromString(file):w3Upload(t,bytes,false);
            for(String[] pair:new String[][]{{"CUSTOMER",customer},{"CONTACT",contact}}){
                UUID source=pair[0].equals("CUSTOMER")?image:w3Upload(t,bytes,false);
                String attachment=mapper.readTree(mvc.perform(write(put(t.root()+"/files/avatars/"+pair[0]+"/"+pair[1]),t.session(),t.csrf())
                    .content(mapper.writeValueAsString(java.util.Map.of("fileId",source,"expectedVersion",0,"remove",false))))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("attachmentId").asText();
                if(n==0)mvc.perform(get(t.root()+"/files/customer-attachments/"+attachment+"/content").secure(true).cookie(t.session()))
                    .andExpect(status().isOk()).andExpect(content().bytes(bytes));
            }
            UUID user;
            if(n==0)user=UUID.fromString(owner);
            else{
                var account=context.getBean(UserAccountRepository.class).saveAndFlush(new UserAccountEntity(UUID.randomUUID(),"avatar-budget-"+UUID.randomUUID(),"Budget employee"));
                user=account.getId();
                UUID org=jdbc.queryForObject("SELECT organization_id FROM public.iam_workspace WHERE id=?",UUID.class,t.id());
                context.getBean(OrganizationMembershipRepository.class).saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org,user,OrganizationMembershipEntity.Role.MEMBER));
            }
            mvc.perform(write(put(iam+"/members/"+user+"/personnel"),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("employeeNumber","AV"+n,"lastName","Budget","firstName","Employee","expectedVersion",0))))
                .andExpect(status().isOk());
            UUID employeeFile=w3Upload(t,bytes,false);
            mvc.perform(write(put(t.root()+"/files/avatars/EMPLOYEE/"+user),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("fileId",employeeFile,"expectedVersion",0,"remove",false))))
                .andExpect(status().isOk());
        }
        for(String resource:java.util.List.of("customers","contacts","members","personnel")){
            long baseline=-1;
            for(int size:new int[]{1,10,25,50,100}){
                var request=switch(resource){
                    case "customers","contacts" -> get(t.root()+"/crm/"+resource).secure(true).cookie(t.session()).param("size",Integer.toString(size));
                    case "members" -> get(iam+"/members/search").secure(true).cookie(t.session()).param("size",Integer.toString(size));
                    default -> write(post(iam+"/members/search"),t.session(),t.csrf()).content(mapper.writeValueAsString(java.util.Map.of("page",0,"size",size)));
                };
                try(var trace=kz.rm.tasks.RadarSqlProbe.capture(false)){
                    var pageResponse=mvc.perform(request).andExpect(status().isOk())
                        .andExpect(jsonPath("$.items.length()").value(size)).andReturn().getResponse().getContentAsString();
                    for(var item:mapper.readTree(pageResponse).get("items"))
                        assertThat(item.get("avatar").get("attachmentId").asText()).isNotBlank().isNotEqualTo("null");
                    assertThat(trace.avatarQueries()).as(resource+" avatar SQL").isEqualTo(1);
                    long expectedKms=resource.equals("contacts")||resource.equals("personnel")?1:0;
                    assertThat(trace.kmsQueries()).as(resource+" bounded KMS SQL").isEqualTo(expectedKms);
                    long nonKms=trace.executions()-trace.kmsQueries();
                    System.out.printf("AVATAR-FINAL resource=%s size=%d total=%d kms=%d avatar=%d%n",resource,size,trace.executions(),trace.kmsQueries(),trace.avatarQueries());
                    if(size==1)baseline=nonKms;else assertThat(nonKms).as(resource+" non-KMS SQL growth").isLessThanOrEqualTo(baseline);
                }
            }
        }
    }

    @Test void r08NativeGalleryAndScannerHttp()throws Exception{
        w3Postgres17();
        boolean fixtureEnabled=Boolean.getBoolean("rm.avatar.http.clean-fixture");
        if(Boolean.getBoolean("rm.r08.http.required"))assertThat(fixtureEnabled).isTrue();
        else org.junit.jupiter.api.Assumptions.assumeTrue(fixtureEnabled,"R08 HTTP scanner fixture");
        var t=w3RaceTenant("192.0.2.171");
        var foreign=w3RaceTenant("192.0.2.172");
        var mapper=new tools.jackson.databind.ObjectMapper();
        byte[] bytes=w3Picture();
        String intents=t.root()+"/files/media/upload-intents";
        UUID source=UUID.fromString(mapper.readTree(mvc.perform(write(post(intents),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("mimeType","image/png","declaredSizeBytes",bytes.length,
                "requestKey","R08_HTTP_"+UUID.randomUUID())))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("fileId").asText());
        String upload=t.root()+"/files/upload-intents/"+source+"/content";
        try(var ignored=kz.rm.files.NativeUploadQualificationFixture.httpScannerError()){
            mvc.perform(write(put(upload),t.session(),t.csrf()).contentType("application/octet-stream").content(bytes))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("BINARY_IO_UNAVAILABLE"));
        }
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,t.id(),source)).isEqualTo("STAGED");
        assertThat(jdbc.queryForObject("SELECT scan_status FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,t.id(),source)).isEqualTo("NOT_SCANNED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_object WHERE tenant_id=? AND id=? AND processing_token IS NOT NULL",Integer.class,t.id(),source)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_storage WHERE tenant_id=? AND file_id=?",Integer.class,t.id(),source)).isZero();
        mvc.perform(write(put(upload),t.session(),t.csrf()).contentType("application/octet-stream").content(bytes))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("AVAILABLE")).andExpect(jsonPath("$.scanStatus").value("CLEAN"));
        mvc.perform(get(t.root()+"/files/media/"+source+"/content").secure(true).cookie(t.session()))
            .andExpect(status().isOk()).andExpect(content().bytes(bytes));
        UUID item=w3Item(t),foreignItem=w3Item(foreign);
        String gallery=t.root()+"/catalog/items/"+item+"/gallery";
        String rev=mapper.readTree(mvc.perform(get(gallery).secure(true).cookie(t.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("revision").asText();
        long version=w3GalleryVersion(t,item);
        String key="R08_ADD_"+UUID.randomUUID();
        String add=mapper.writeValueAsString(java.util.Map.of("sourceFileId",source,"sortOrder",0,"requestKey",key,
            "expectedRevision",rev,"sellerApproved",true));
        String first=mvc.perform(write(post(gallery+"/images"),t.session(),t.csrf()).content(add))
            .andExpect(status().isOk()).andExpect(jsonPath("$.images.length()").value(1))
            .andExpect(jsonPath("$.images[0].sourceFileId").value(source.toString())).andReturn().getResponse().getContentAsString();
        var firstJson=mapper.readTree(first);
        String old=firstJson.get("mainImageId").asText(),next=firstJson.get("revision").asText();
        mvc.perform(write(post(gallery+"/images"),t.session(),t.csrf()).content(add))
            .andExpect(status().isOk()).andExpect(content().json(first));
        mvc.perform(write(post(gallery+"/images"),t.session(),t.csrf()).content(add.replace(key,"R08_STALE_"+UUID.randomUUID())))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GALLERY_STALE_REVISION"));
        assertThat(w3GalleryVersion(t,item)).isEqualTo(version+1);
        assertThat(w3Receipts(t,item,key)).isEqualTo(1);
        String replaceKey="R08_REPLACE_"+UUID.randomUUID();
        String replace=mapper.writeValueAsString(java.util.Map.of("sourceFileId",source,"sortOrder",0,"requestKey",replaceKey,
            "expectedRevision",next,"replaceImageId",old,"sellerApproved",true));
        String replacement=mvc.perform(write(post(gallery+"/images"),t.session(),t.csrf()).content(replace))
            .andExpect(status().isOk()).andExpect(jsonPath("$.images.length()").value(1))
            .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(replacement).get("mainImageId").asText()).isNotEqualTo(old);
        mvc.perform(write(post(gallery+"/images"),t.session(),t.csrf()).content(replace))
            .andExpect(status().isOk()).andExpect(content().json(replacement));
        assertThat(w3GalleryVersion(t,item)).isEqualTo(version+3);
        assertThat(w3Receipts(t,item,replaceKey)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_catalog_public_variant WHERE tenant_id=? AND id=?",String.class,t.id(),UUID.fromString(old))).isEqualTo("REVOKED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_catalog_public_variant WHERE tenant_id=? AND item_id=? AND state='ACTIVE'",Integer.class,t.id(),item)).isEqualTo(1);
        String foreignGallery=foreign.root()+"/catalog/items/"+foreignItem+"/gallery";
        String foreignRev=mapper.readTree(mvc.perform(get(foreignGallery).secure(true).cookie(foreign.session())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("revision").asText();
        long foreignVersion=w3GalleryVersion(foreign,foreignItem);
        String foreignKey="R08_FOREIGN_"+UUID.randomUUID();
        mvc.perform(write(post(foreignGallery+"/images"),foreign.session(),foreign.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("sourceFileId",source,"sortOrder",0,"requestKey",foreignKey,
                "expectedRevision",foreignRev,"sellerApproved",true))))
            .andExpect(status().isForbidden());
        mvc.perform(get(foreign.root()+"/files/media/"+source+"/content").secure(true).cookie(foreign.session()))
            .andExpect(status().isForbidden());
        assertThat(w3GalleryVersion(foreign,foreignItem)).isEqualTo(foreignVersion);
        assertThat(w3Receipts(foreign,foreignItem,foreignKey)).isZero();
        assertThat(w3GalleryVersion(t,item)).isEqualTo(version+3);

        // FAS Gallery: the same Native HTTP contract for PRODUCT and SERVICE.
        String galleryIam=t.root()+"/iam";
        Cookie galleryEmployee=registeredSession("192.0.2.173"),galleryEmployeeCsrf=csrfCookie();
        String galleryInvite=mapper.readTree(mvc.perform(write(post("/api/v1/iam/me/invitation-code"),galleryEmployee,galleryEmployeeCsrf)
            .content(mapper.writeValueAsString(java.util.Map.of("tenantId",t.id()))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("token").asText();
        String galleryMember=mapper.readTree(mvc.perform(write(post(galleryIam+"/invitations/redeem-code"),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("token",galleryInvite))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("userId").asText();
        mvc.perform(write(post(galleryIam+"/invitations/accept"),galleryEmployee,galleryEmployeeCsrf)).andExpect(status().isOk());
        String galleryRole=mapper.readTree(mvc.perform(write(post(galleryIam+"/roles"),t.session(),t.csrf())
            .content("{\"code\":\"FAS_GALLERY_EMPLOYEE\",\"displayName\":\"Gallery employee\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String employeePermissions=galleryIam+"/roles/"+galleryRole+"/permissions/";
        var galleryPermissions=java.util.List.of("FILES_READ","FILES_UPLOAD","FILES_ATTACH","FILES_DETACH","CATALOG_READ","CATALOG_WRITE");
        for(String permission:galleryPermissions)
            mvc.perform(write(put(employeePermissions+permission),t.session(),t.csrf())).andExpect(status().isNoContent());
        mvc.perform(write(put(galleryIam+"/roles/"+galleryRole+"/members/"+galleryMember),t.session(),t.csrf()))
            .andExpect(status().isNoContent());
        String galleryOwnerRole=jdbc.queryForObject("SELECT id FROM public.iam_tenant_role WHERE tenant_id=? AND role_code='W3_RACE'",UUID.class,t.id()).toString();
        for(String permission:java.util.List.of("CATALOG_PRICE_MANAGE","CATALOG_PUBLISH"))
            mvc.perform(write(put(galleryIam+"/roles/"+galleryOwnerRole+"/permissions/"+permission),t.session(),t.csrf()))
                .andExpect(status().isNoContent());
        UUID service=UUID.fromString(mapper.readTree(mvc.perform(write(post(t.root()+"/catalog/items"),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("sku","G-"+UUID.randomUUID(),"kind","SERVICE",
                "locale","ru","sourceName","FAS gallery service"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());
        for(UUID galleryItem:java.util.List.of(item,service)){
            String path=t.root()+"/catalog/items/"+galleryItem+"/gallery";
            var initial=mapper.readTree(mvc.perform(get(path).secure(true).cookie(t.session()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            long baseVersion=w3GalleryVersion(t,galleryItem);
            String prefix="FAS_G_"+UUID.randomUUID();
            if(galleryItem.equals(service)){
                assertThat(initial.get("images").size()).isZero();
                String firstBody=mapper.writeValueAsString(java.util.Map.of("sourceFileId",source,"sortOrder",0,
                    "requestKey",prefix+"_FIRST","expectedRevision",initial.get("revision").asText(),"sellerApproved",true));
                String result=mvc.perform(write(post(path+"/images"),t.session(),t.csrf()).content(firstBody))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.images.length()").value(1))
                    .andReturn().getResponse().getContentAsString();
                mvc.perform(write(post(path+"/images"),t.session(),t.csrf()).content(firstBody))
                    .andExpect(status().isOk()).andExpect(content().json(result));
                var added=mapper.readTree(result);
                String firstId=added.get("mainImageId").asText();
                String replaceBody=mapper.writeValueAsString(java.util.Map.of("sourceFileId",source,"sortOrder",0,
                    "requestKey",prefix+"_REPLACE","expectedRevision",added.get("revision").asText(),
                    "replaceImageId",firstId,"sellerApproved",true));
                String replaced=mvc.perform(write(post(path+"/images"),t.session(),t.csrf()).content(replaceBody))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.images.length()").value(1))
                    .andReturn().getResponse().getContentAsString();
                mvc.perform(write(post(path+"/images"),t.session(),t.csrf()).content(replaceBody))
                    .andExpect(status().isOk()).andExpect(content().json(replaced));
                initial=mapper.readTree(replaced);
                assertThat(initial.get("mainImageId").asText()).isNotEqualTo(firstId);
                assertThat(w3GalleryVersion(t,galleryItem)).isEqualTo(baseVersion+3);
                assertThat(w3Receipts(t,galleryItem,prefix+"_FIRST")).isEqualTo(1);
                assertThat(w3Receipts(t,galleryItem,prefix+"_REPLACE")).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT state FROM crm.file_catalog_public_variant WHERE tenant_id=? AND id=?",
                    String.class,t.id(),UUID.fromString(firstId))).isEqualTo("REVOKED");
            }
            assertThat(initial.get("images").size()).isEqualTo(1);
            long beforeSecond=w3GalleryVersion(t,galleryItem);
            String initialRevision=initial.get("revision").asText(), firstId=initial.get("mainImageId").asText();
            String secondBody=mapper.writeValueAsString(java.util.Map.of("sourceFileId",source,"sortOrder",1,
                "requestKey",prefix+"_SECOND","expectedRevision",initialRevision,"sellerApproved",true));
            mvc.perform(write(post(path+"/images"),t.session(),t.csrf())
                .content(secondBody.replace("\"sellerApproved\":true","\"sellerApproved\":false")))
                .andExpect(status().isBadRequest());
            assertThat(w3GalleryVersion(t,galleryItem)).isEqualTo(beforeSecond);
            assertThat(w3Receipts(t,galleryItem,prefix+"_SECOND")).isZero();
            String secondResult=mvc.perform(write(post(path+"/images"),t.session(),t.csrf()).content(secondBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.images.length()").value(2))
                .andReturn().getResponse().getContentAsString();
            var two=mapper.readTree(secondResult);
            String secondId=two.get("images").get(1).get("id").asText(), twoRevision=two.get("revision").asText();
            String order=mapper.writeValueAsString(java.util.Map.of("imageIds",java.util.List.of(secondId,firstId),
                "expectedRevision",twoRevision,"requestKey",prefix+"_ORDER"));
            String reordered=mvc.perform(write(put(path+"/order"),t.session(),t.csrf()).content(order))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mainImageId").value(secondId))
                .andExpect(jsonPath("$.images[0].sortOrder").value(0)).andReturn().getResponse().getContentAsString();
            mvc.perform(write(put(path+"/order"),t.session(),t.csrf()).content(order))
                .andExpect(status().isOk()).andExpect(content().json(reordered));
            mvc.perform(write(put(path+"/order"),t.session(),t.csrf()).content(order.replace(prefix+"_ORDER",prefix+"_STALE")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GALLERY_STALE_REVISION"));
            String orderedRevision=mapper.readTree(reordered).get("revision").asText();
            String remove=mapper.writeValueAsString(java.util.Map.of("expectedRevision",orderedRevision,"requestKey",prefix+"_REMOVE"));
            String removePath=path+"/images/"+secondId+"/remove";
            String removed=mvc.perform(write(post(removePath),t.session(),t.csrf()).content(remove))
                .andExpect(status().isOk()).andExpect(jsonPath("$.images.length()").value(1))
                .andExpect(jsonPath("$.mainImageId").value(firstId)).andReturn().getResponse().getContentAsString();
            mvc.perform(write(post(removePath),t.session(),t.csrf()).content(remove))
                .andExpect(status().isOk()).andExpect(content().json(removed));
            mvc.perform(write(post(removePath),t.session(),t.csrf()).content(remove.replace(prefix+"_REMOVE",prefix+"_REMOVE_STALE")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GALLERY_STALE_REVISION"));
            mvc.perform(get(path).secure(true).cookie(t.session())).andExpect(status().isOk()).andExpect(content().json(removed));
            mvc.perform(get(path).secure(true)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).secure(true).cookie(foreign.session())).andExpect(status().isForbidden());
            mvc.perform(write(post(path+"/images"),foreign.session(),foreign.csrf()).content(secondBody))
                .andExpect(status().isForbidden());
            mvc.perform(write(put(path+"/order"),foreign.session(),foreign.csrf()).content(order))
                .andExpect(status().isForbidden());
            mvc.perform(write(post(removePath),foreign.session(),foreign.csrf()).content(remove))
                .andExpect(status().isForbidden());
            assertThat(w3GalleryVersion(t,galleryItem)).isEqualTo(beforeSecond+3);
            for(String suffix:java.util.List.of("_SECOND","_ORDER","_REMOVE"))
                assertThat(w3Receipts(t,galleryItem,prefix+suffix)).isEqualTo(1);
            for(String suffix:java.util.List.of("_STALE","_REMOVE_STALE"))
                assertThat(w3Receipts(t,galleryItem,prefix+suffix)).isZero();
            assertThat(jdbc.queryForObject("SELECT state FROM crm.file_catalog_public_variant WHERE tenant_id=? AND id=?",
                String.class,t.id(),UUID.fromString(secondId))).isEqualTo("REVOKED");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_catalog_public_variant WHERE tenant_id=? AND item_id=? AND state='ACTIVE'",
                Integer.class,t.id(),galleryItem)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",
                String.class,t.id(),source)).isEqualTo("AVAILABLE");

            // Publish through the actual catalog owner HTTP lifecycle, without a storefront offer.
            String itemPath=t.root()+"/catalog/items/"+galleryItem;
            long itemVersion=jdbc.queryForObject("SELECT row_version FROM crm.cat_item WHERE tenant_id=? AND id=?",Long.class,t.id(),galleryItem);
            var priced=mapper.readTree(mvc.perform(write(post(itemPath+"/prices"),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("amount",new java.math.BigDecimal("100.0000"),
                    "currency","KZT","validFrom",java.time.Instant.now().minusSeconds(100).toString(),"expectedVersion",itemVersion))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            mvc.perform(write(post(itemPath+"/publish"),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",priced.get("rowVersion").asLong()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PUBLISHED"));
            mvc.perform(get(path).secure(true).cookie(galleryEmployee)).andExpect(status().isOk()).andExpect(content().json(removed));
            var stable=mapper.readTree(removed);
            String stableRev=stable.get("revision").asText();
            int occupied=stable.get("images").get(0).get("sortOrder").asInt(),free=occupied==0?1:0;
            String addKey=prefix+"_RBAC_ADD",replacementKey=prefix+"_RBAC_REPLACE",orderKey=prefix+"_RBAC_ORDER",removeKey=prefix+"_RBAC_REMOVE";
            String a=mapper.writeValueAsString(java.util.Map.of("sourceFileId",source,"sortOrder",free,"requestKey",addKey,
                "expectedRevision",stableRev,"sellerApproved",true));
            String b=mapper.writeValueAsString(java.util.Map.of("sourceFileId",source,"sortOrder",occupied,"requestKey",replacementKey,
                "expectedRevision",stableRev,"replaceImageId",firstId,"sellerApproved",true));
            String o=mapper.writeValueAsString(java.util.Map.of("imageIds",java.util.List.of(firstId),"expectedRevision",stableRev,"requestKey",orderKey));
            String r=mapper.writeValueAsString(java.util.Map.of("expectedRevision",stableRev,"requestKey",removeKey));
            String existingRemove=path+"/images/"+firstId+"/remove";
            long stableVersion=w3GalleryVersion(t,galleryItem);
            var stableVariants=w3VariantDigests(t,galleryItem);
            var stableStorage=w3StorageDigests(t);
            for(String permission:galleryPermissions){
                mvc.perform(write(delete(employeePermissions+permission),t.session(),t.csrf())).andExpect(status().isNoContent());
                boolean readRequired=permission.equals("FILES_READ")||permission.equals("CATALOG_READ");
                boolean writeRequired=readRequired||permission.equals("CATALOG_WRITE");
                if(readRequired)mvc.perform(get(path).secure(true).cookie(galleryEmployee)).andExpect(status().isForbidden());
                else mvc.perform(get(path).secure(true).cookie(galleryEmployee)).andExpect(status().isOk()).andExpect(content().json(removed));
                if(writeRequired||permission.equals("FILES_ATTACH")||permission.equals("FILES_UPLOAD"))
                    mvc.perform(write(post(path+"/images"),galleryEmployee,galleryEmployeeCsrf).content(a)).andExpect(status().isForbidden());
                mvc.perform(write(post(path+"/images"),galleryEmployee,galleryEmployeeCsrf).content(b)).andExpect(status().isForbidden());
                if(writeRequired||permission.equals("FILES_ATTACH"))
                    mvc.perform(write(put(path+"/order"),galleryEmployee,galleryEmployeeCsrf).content(o)).andExpect(status().isForbidden());
                if(writeRequired||permission.equals("FILES_DETACH"))
                    mvc.perform(write(post(existingRemove),galleryEmployee,galleryEmployeeCsrf).content(r)).andExpect(status().isForbidden());
                assertThat(w3GalleryVersion(t,galleryItem)).isEqualTo(stableVersion);
                assertThat(w3VariantDigests(t,galleryItem)).isEqualTo(stableVariants);
                assertThat(w3StorageDigests(t)).isEqualTo(stableStorage);
                for(String deniedKey:java.util.List.of(addKey,replacementKey,orderKey,removeKey))
                    assertThat(w3Receipts(t,galleryItem,deniedKey)).isZero();
                mvc.perform(write(put(employeePermissions+permission),t.session(),t.csrf())).andExpect(status().isNoContent());
            }
            // Positive employee control: every mutation on published item.
            var employeeAdded=mapper.readTree(mvc.perform(write(post(path+"/images"),galleryEmployee,galleryEmployeeCsrf).content(a))
                .andExpect(status().isOk()).andExpect(jsonPath("$.images.length()").value(2))
                .andReturn().getResponse().getContentAsString());
            String employeeId=employeeAdded.get("images").get(0).get("id").asText();
            if(employeeId.equals(firstId))employeeId=employeeAdded.get("images").get(1).get("id").asText();
            String employeeReplace=mapper.writeValueAsString(java.util.Map.of("sourceFileId",source,"sortOrder",free,
                "requestKey",replacementKey,"expectedRevision",employeeAdded.get("revision").asText(),"replaceImageId",employeeId,"sellerApproved",true));
            var employeeReplaced=mapper.readTree(mvc.perform(write(post(path+"/images"),galleryEmployee,galleryEmployeeCsrf).content(employeeReplace))
                .andExpect(status().isOk()).andExpect(jsonPath("$.images.length()").value(2))
                .andReturn().getResponse().getContentAsString());
            String currentId=employeeReplaced.get("images").get(0).get("id").asText();
            if(currentId.equals(firstId))currentId=employeeReplaced.get("images").get(1).get("id").asText();
            String employeeOrder=mapper.writeValueAsString(java.util.Map.of("imageIds",java.util.List.of(currentId,firstId),
                "expectedRevision",employeeReplaced.get("revision").asText(),"requestKey",orderKey));
            var employeeOrdered=mapper.readTree(mvc.perform(write(put(path+"/order"),galleryEmployee,galleryEmployeeCsrf).content(employeeOrder))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mainImageId").value(currentId))
                .andReturn().getResponse().getContentAsString());
            String employeeRemove=mapper.writeValueAsString(java.util.Map.of("expectedRevision",employeeOrdered.get("revision").asText(),"requestKey",removeKey));
            String employeeRemovePath=path+"/images/"+currentId+"/remove";
            mvc.perform(write(post(employeeRemovePath),galleryEmployee,galleryEmployeeCsrf).content(employeeRemove))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mainImageId").value(firstId));
            for(String acceptedKey:java.util.List.of(addKey,replacementKey,orderKey,removeKey))
                assertThat(w3Receipts(t,galleryItem,acceptedKey)).isEqualTo(1);
            mvc.perform(write(delete(employeePermissions+"FILES_DETACH"),t.session(),t.csrf())).andExpect(status().isNoContent());
            mvc.perform(write(post(employeeRemovePath),galleryEmployee,galleryEmployeeCsrf).content(employeeRemove)).andExpect(status().isForbidden());
            mvc.perform(write(put(employeePermissions+"FILES_DETACH"),t.session(),t.csrf())).andExpect(status().isNoContent());
            long archiveVersion=jdbc.queryForObject("SELECT row_version FROM crm.cat_item WHERE tenant_id=? AND id=?",Long.class,t.id(),galleryItem);
            mvc.perform(write(post(itemPath+"/archive"),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",archiveVersion))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ARCHIVED"));
            long archivedGalleryVersion=w3GalleryVersion(t,galleryItem);
            var archivedVariants=w3VariantDigests(t,galleryItem);
            var archivedStorage=w3StorageDigests(t);
            mvc.perform(get(path).secure(true).cookie(galleryEmployee)).andExpect(status().isBadRequest());
            mvc.perform(write(post(path+"/images"),galleryEmployee,galleryEmployeeCsrf).content(a)).andExpect(status().isBadRequest());
            mvc.perform(write(put(path+"/order"),galleryEmployee,galleryEmployeeCsrf).content(employeeOrder)).andExpect(status().isBadRequest());
            mvc.perform(write(post(employeeRemovePath),galleryEmployee,galleryEmployeeCsrf).content(employeeRemove)).andExpect(status().isBadRequest());
            assertThat(w3GalleryVersion(t,galleryItem)).isEqualTo(archivedGalleryVersion);
            assertThat(w3VariantDigests(t,galleryItem)).isEqualTo(archivedVariants);
            assertThat(w3StorageDigests(t)).isEqualTo(archivedStorage);
            for(String acceptedKey:java.util.List.of(addKey,replacementKey,orderKey,removeKey))
                assertThat(w3Receipts(t,galleryItem,acceptedKey)).isEqualTo(1);
            System.out.println("FAS_GALLERY_HTTP_LIFECYCLE kind="+(galleryItem.equals(service)?"SERVICE":"PRODUCT")+" rbac=6 archived=denied");
        }

        String privateIntents=t.root()+"/files/upload-intents";
        UUID infected=UUID.fromString(mapper.readTree(mvc.perform(write(post(privateIntents),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("mimeType","image/png","declaredSizeBytes",bytes.length,
                "requestKey","R08_INFECTED_"+UUID.randomUUID())))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("fileId").asText());
        String infectedUpload=privateIntents+"/"+infected+"/content";
        try(var ignored=kz.rm.files.NativeUploadQualificationFixture.httpScannerInfected()){
            mvc.perform(write(put(infectedUpload),t.session(),t.csrf()).contentType("application/octet-stream").content(bytes))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("BINARY_IO_UNAVAILABLE"));
        }
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,t.id(),infected)).isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject("SELECT scan_status FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,t.id(),infected)).isEqualTo("INFECTED");
        long rejectedVersion=w3FileVersion(t,infected);
        mvc.perform(write(put(infectedUpload),t.session(),t.csrf()).contentType("application/octet-stream").content(bytes))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FILE_UPLOAD_NOT_ELIGIBLE"));
        mvc.perform(get(t.root()+"/files/media/"+infected+"/content").secure(true).cookie(t.session()).param("scope","OWN_UPLOADS"))
            .andExpect(status().isForbidden());
        assertThat(w3FileVersion(t,infected)).isEqualTo(rejectedVersion);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_storage WHERE tenant_id=? AND file_id=?",Integer.class,t.id(),infected)).isZero();
        assertThat(kz.rm.files.NativeUploadQualificationFixture.storageProbe(context).listKeys(t.id(),infected)).isEmpty();

        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        java.util.List<UUID> customers=new java.util.ArrayList<>();
        for(int i=0;i<2;i++){
            customers.add(UUID.fromString(mapper.readTree(mvc.perform(write(post(t.root()+"/crm/customers/companies"),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("name","R08 attachment "+UUID.randomUUID(),"katoCode",kato))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText()));
        }
        UUID document=w3Upload(t,bytes,false);
        String attachments=t.root()+"/files/customer-attachments";
        String attach=mapper.writeValueAsString(java.util.Map.of("fileId",document,"customerId",customers.getFirst(),"purpose","ACCOUNTING"));
        String attachment=mapper.readTree(mvc.perform(write(post(attachments),t.session(),t.csrf()).content(attach))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("attachmentId").asText();
        mvc.perform(write(post(attachments),t.session(),t.csrf()).content(attach))
            .andExpect(status().isOk()).andExpect(jsonPath("$.attachmentId").value(attachment));
        mvc.perform(write(post(attachments),t.session(),t.csrf()).content(attach.replace(customers.getFirst().toString(),customers.getLast().toString())))
            .andExpect(status().isForbidden());
        String listing=t.root()+"/files/customers/"+customers.getFirst()+"/attachments";
        mvc.perform(get(listing).secure(true).cookie(t.session()).param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].attachmentId").value(attachment));
        mvc.perform(get(attachments+"/"+attachment+"/content").secure(true).cookie(t.session()))
            .andExpect(status().isOk()).andExpect(content().bytes(bytes));
        mvc.perform(get(foreign.root()+"/files/customer-attachments/"+attachment+"/content").secure(true).cookie(foreign.session()))
            .andExpect(status().is4xxClientError());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=? AND detached_at IS NULL",Integer.class,t.id(),document)).isEqualTo(1);
        mvc.perform(write(delete(attachments+"/"+attachment),t.session(),t.csrf())).andExpect(status().isNoContent());
        mvc.perform(write(delete(attachments+"/"+attachment),t.session(),t.csrf())).andExpect(status().isNoContent());
        mvc.perform(get(listing).secure(true).cookie(t.session())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(attachments+"/"+attachment+"/content").secure(true).cookie(t.session())).andExpect(status().is4xxClientError());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=? AND detached_at IS NOT NULL",Integer.class,t.id(),document)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,t.id(),document)).isEqualTo("AVAILABLE");
    }

    @Test void w3q12NativeAddAndReplaceRejectStaleConcurrentWriter()throws Exception{
        w3Postgres17();
        var t=w3RaceTenant("192.0.2.141");var item=w3Item(t);var source=w3Upload(t,w3Picture(),true);
        var media=kz.rm.files.NativeUploadQualificationFixture.galleryWithCleanScanner(context);
        String token=t.session().getValue();
        for(boolean replace:new boolean[]{false,true}){
            var before=media.gallery(token,t.id(),item);
            long version=w3GalleryVersion(t,item);
            UUID old=replace?before.mainImageId():null;
            String loserKey="W3_LOSER_"+UUID.randomUUID(),winnerKey="W3_WINNER_"+UUID.randomUUID();
            var scan=new java.util.concurrent.CountDownLatch(1);
            var release=new java.util.concurrent.CountDownLatch(1);
            var paused=kz.rm.files.NativeUploadQualificationFixture.galleryWithCleanScanner(context,()->{
                scan.countDown();w3Await(release);
            });
            try(var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
                try{
                    var loser=pool.submit(()->paused.addNative(token,t.id(),item,source,0,loserKey,before.revision(),old,true));
                    w3Await(scan);
                    // First command already admitted and reached scan, no DB lock spans this IO.
                    var winner=media.addNative(token,t.id(),item,source,0,winnerKey,before.revision(),old,true);
                    release.countDown();
                    org.assertj.core.api.Assertions.assertThatThrownBy(()->loser.get(20,java.util.concurrent.TimeUnit.SECONDS))
                        .isInstanceOf(java.util.concurrent.ExecutionException.class)
                        .hasRootCauseMessage("GALLERY_STALE_REVISION");
                    assertThat(media.gallery(token,t.id(),item)).isEqualTo(winner);
                    assertThat(winner.images()).hasSize(1);
                    assertThat(w3GalleryVersion(t,item)).isEqualTo(version+(replace?2:1));
                    assertThat(w3Receipts(t,item,loserKey)).isZero();
                    assertThat(w3Receipts(t,item,winnerKey)).isEqualTo(1);
                    assertThat(media.addNative(token,t.id(),item,source,0,winnerKey,before.revision(),old,true)).isEqualTo(winner);
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_catalog_public_variant WHERE tenant_id=? AND item_id=? AND state='ACTIVE'",
                        Integer.class,t.id(),item)).isEqualTo(1);
                    if(replace)assertThat(jdbc.queryForObject("SELECT state FROM crm.file_catalog_public_variant WHERE tenant_id=? AND id=?",
                        String.class,t.id(),old)).isEqualTo("REVOKED");
                    System.out.printf("W3-Q1 native scan overlap replace=%s winner=%s%n",replace,winner.mainImageId());
                }finally{release.countDown();}
            }
        }
    }

    @Test void w3q13DeleteDuringGalleryScanAndPrivateReadPreventsAdmission()throws Exception{
        w3Postgres17();
        var t=w3RaceTenant("192.0.2.142");var item=w3Item(t);
        var source=w3Upload(t,w3Picture(),true);String token=t.session().getValue();
        var lifecycle=context.getBean(kz.rm.files.MediaFileLifecycle.class);
        var media=kz.rm.files.NativeUploadQualificationFixture.galleryWithCleanScanner(context);
        var before=media.gallery(token,t.id(),item);long version=w3GalleryVersion(t,item);
        long fileVersion=w3FileVersion(t,source);
        var scan=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        String key="W3_DELETE_RACE_"+UUID.randomUUID();
        var paused=kz.rm.files.NativeUploadQualificationFixture.galleryWithCleanScanner(context,()->{
            scan.countDown();w3Await(release);
        });
        try(var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
            try{
                var publish=pool.submit(()->paused.addNative(token,t.id(),item,source,0,key,before.revision(),null,true));
                w3Await(scan);
                assertThat(lifecycle.delete(token,t.id(),source,fileVersion).state()).isEqualTo("DELETED");
                release.countDown();
                org.assertj.core.api.Assertions.assertThatThrownBy(()->publish.get(20,java.util.concurrent.TimeUnit.SECONDS))
                    .isInstanceOf(java.util.concurrent.ExecutionException.class).hasRootCauseInstanceOf(SecurityException.class);
                assertThat(media.gallery(token,t.id(),item)).isEqualTo(before);
                assertThat(w3GalleryVersion(t,item)).isEqualTo(version);
                assertThat(w3Receipts(t,item,key)).isZero();
                w3Deleted(t,source);
            }finally{release.countDown();}
        }
        var privateFile=w3Upload(t,w3Picture(),false);
        long privateVersion=w3FileVersion(t,privateFile);
        var read=new java.util.concurrent.CountDownLatch(1);
        var readRelease=new java.util.concurrent.CountDownLatch(1);
        var reader=kz.rm.files.NativeUploadQualificationFixture.readsAfterStorage(context,()->{
            read.countDown();w3Await(readRelease);
        });
        try(var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
            try{
                var pending=pool.submit(()->reader.media(token,t.id(),kz.rm.files.EnterpriseMediaLibrary.Scope.OWN_UPLOADS,privateFile));
                w3Await(read);
                assertThat(lifecycle.delete(token,t.id(),privateFile,privateVersion).state()).isEqualTo("DELETED");
                readRelease.countDown();
                org.assertj.core.api.Assertions.assertThatThrownBy(()->pending.get(20,java.util.concurrent.TimeUnit.SECONDS))
                    .isInstanceOf(java.util.concurrent.ExecutionException.class).hasRootCauseInstanceOf(SecurityException.class);
                w3Deleted(t,privateFile);
            }finally{readRelease.countDown();}
        }
    }

    @Test void w3q13CrmAttachAndDeleteAreMutuallyExclusive()throws Exception{
        w3Postgres17();
        var t=w3RaceTenant("192.0.2.143");String token=t.session().getValue();
        var mapper=new tools.jackson.databind.ObjectMapper();
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        String customer=mapper.readTree(mvc.perform(write(post(t.root()+"/crm/customers/companies"),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("name","W3 Race company","katoCode",kato))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        var first=w3Upload(t,w3Picture(),false);var second=w3Upload(t,w3Picture(),false);
        String attachPath=t.root()+"/files/customer-attachments";
        String firstBody=mapper.writeValueAsString(java.util.Map.of("fileId",first,"customerId",customer,"purpose","ACCOUNTING"));
        String secondBody=mapper.writeValueAsString(java.util.Map.of("fileId",second,"customerId",customer,"purpose","ACCOUNTING"));
        var lifecycle=context.getBean(kz.rm.files.MediaFileLifecycle.class);
        long firstVersion=w3FileVersion(t,first),secondVersion=w3FileVersion(t,second);
        mvc.perform(write(post(attachPath),t.session(),t.csrf()).content(firstBody)).andExpect(status().isOk());
        org.assertj.core.api.Assertions.assertThatThrownBy(()->lifecycle.delete(token,t.id(),first,firstVersion))
            .hasMessage("FILE_REFERENCED");
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,t.id(),first)).isEqualTo("AVAILABLE");
        var deleting=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var paused=kz.rm.files.NativeUploadQualificationFixture.deletionBeforeStorage(context,()->{
            deleting.countDown();w3Await(release);
        });
        try(var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
            try{
                var pending=pool.submit(()->paused.delete(token,t.id(),second,secondVersion));
                w3Await(deleting);
                assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,t.id(),second)).isEqualTo("DELETING");
                mvc.perform(write(post(attachPath),t.session(),t.csrf()).content(secondBody)).andExpect(status().isForbidden());
                assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=?",Integer.class,t.id(),second)).isZero();
                release.countDown();
                assertThat(pending.get(20,java.util.concurrent.TimeUnit.SECONDS).state()).isEqualTo("DELETED");
                w3Deleted(t,second);
            }finally{release.countDown();}
        }
    }

    /** Child process owns its Spring context and DB pool. Session and request
     * pass through a private stdin pipe, never CLI arguments or CI artifacts. */
    private int gazManualProcess(String mode,UUID tenant,Cookie owner,String body,UUID expected)throws Exception{
        String cp=System.getProperty("surefire.test.class.path");
        assertThat(cp).as("Surefire child classpath").isNotBlank();
        var command=java.util.List.of(java.nio.file.Path.of(System.getProperty("java.home"),"bin","java").toString(),
            "-cp",cp,"kz.rm.sales.GazManualOrderProcessWorker",mode,tenant.toString(),expected==null?"-":expected.toString());
        var builder=new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        for(String key:java.util.List.of("RM_KMS_ROOT_KEY_BASE64","RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64",
            "RM_IAM_EMAIL_LOOKUP_KEY_BASE64","RM_IAM_NATIVE_SESSION_KEY_BASE64","RM_IAM_NATIVE_RATE_KEY_BASE64",
            "RM_IAM_PROFILE_ENCRYPTION_KEY_BASE64","RM_IAM_PHONE_LOOKUP_KEY_BASE64")){
            builder.environment().put(key,context.getEnvironment().getRequiredProperty(key));
        }
        for(String key:java.util.List.of("spring.datasource.url","spring.datasource.username","spring.datasource.password",
            "rm.files.local-root","rm.files.rustfs.enabled")){
            String value=context.getEnvironment().getProperty(key);
            if(value!=null)builder.environment().put(key.toUpperCase(java.util.Locale.ROOT).replace('.','_').replace('-','_'),value);
        }
        Process child=builder.start();
        try{
            try(var input=new java.io.BufferedWriter(new java.io.OutputStreamWriter(child.getOutputStream(),java.nio.charset.StandardCharsets.UTF_8))){
                input.write(owner.getValue());input.newLine();input.write(body);input.newLine();
            }
            if(!child.waitFor(90,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("GAZ manual worker timeout: "+mode);
            int exit=child.exitValue();
            System.out.printf("RM_GAZ_MANUAL_PROCESS mode=%s exit=%d%n",mode,exit);
            return exit;
        }finally{
            if(child.isAlive()){child.destroyForcibly();child.waitFor(10,java.util.concurrent.TimeUnit.SECONDS);}
        }
    }

    private int w3Crash(W3RaceTenant t,String mode,UUID id,String... arguments)throws Exception{
        String cp=System.getProperty("surefire.test.class.path");
        assertThat(cp).as("Surefire child classpath").isNotBlank();
        var dir=java.nio.file.Files.createTempDirectory("w3-crash-");
        var credential=dir.resolve("session");
        var log=dir.resolve("child.log");
        Process child=null;
        try{
            if(!"RECOVER".equals(mode)){
                java.nio.file.Files.writeString(credential,t.session().getValue());
                try{java.nio.file.Files.setPosixFilePermissions(credential,java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));}
                catch(UnsupportedOperationException ignored){}
            }
            var command=new java.util.ArrayList<>(java.util.List.of(
                java.nio.file.Path.of(System.getProperty("java.home"),"bin","java").toString(),
                "-cp",cp,"kz.rm.files.W3CrashWorker",mode,t.id().toString(),id.toString(),credential.toString()));
            command.addAll(java.util.List.of(arguments));
            var builder=new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
            for(String key:java.util.List.of("RM_KMS_ROOT_KEY_BASE64","RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64",
                "RM_IAM_EMAIL_LOOKUP_KEY_BASE64","RM_IAM_NATIVE_SESSION_KEY_BASE64","RM_IAM_NATIVE_RATE_KEY_BASE64",
                "RM_IAM_PROFILE_ENCRYPTION_KEY_BASE64","RM_IAM_PHONE_LOOKUP_KEY_BASE64")){
                builder.environment().put(key,context.getEnvironment().getRequiredProperty(key));
            }
            // Child shares exact DB and local object root; never log credentials.
            for(String key:java.util.List.of("spring.datasource.url","spring.datasource.username","spring.datasource.password",
                "rm.files.local-root","rm.files.rustfs.enabled")){
                String value=context.getEnvironment().getProperty(key);
                if(value!=null)builder.environment().put(key.toUpperCase(java.util.Locale.ROOT).replace('.','_').replace('-','_'),value);
            }
            child=builder.start();
            if(!child.waitFor(90,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("W3 child timeout: "+mode);
            int exit=child.exitValue();
            System.out.printf("W3-Q1.4 process mode=%s exit=%d%n",mode,exit);
            return exit;
        }finally{
            if(child!=null&&child.isAlive()){child.destroyForcibly();child.waitFor(10,java.util.concurrent.TimeUnit.SECONDS);}
            java.nio.file.Files.deleteIfExists(credential);
            java.nio.file.Files.deleteIfExists(log);
            java.nio.file.Files.deleteIfExists(dir);
        }
    }
    private java.util.List<String> w3StorageDigests(W3RaceTenant t){
        return jdbc.queryForList("SELECT md5(to_jsonb(s)::text) FROM crm.file_storage s WHERE tenant_id=? ORDER BY 1",String.class,t.id());
    }
    private java.util.List<String> w3VariantDigests(W3RaceTenant t,UUID item){
        return jdbc.queryForList("SELECT md5(to_jsonb(v)::text) FROM crm.file_catalog_public_variant v WHERE tenant_id=? AND item_id=? ORDER BY 1",String.class,t.id(),item);
    }

    @Test void w3q14IndependentJvmHaltBeforeAndAfterGalleryCommit()throws Exception{
        w3Postgres17();
        var t=w3RaceTenant("192.0.2.144");var item=w3Item(t);var source=w3Upload(t,w3Picture(),true);
        String token=t.session().getValue();
        var media=kz.rm.files.NativeUploadQualificationFixture.galleryWithCleanScanner(context);
        var empty=media.gallery(token,t.id(),item);
        var first=media.addNative(token,t.id(),item,source,0,"W3_FIRST_"+UUID.randomUUID(),empty.revision(),null,true);
        var before=media.addNative(token,t.id(),item,source,1,"W3_SECOND_"+UUID.randomUUID(),first.revision(),null,true);
        UUID a=before.images().get(0).id(),b=before.images().get(1).id();
        long version=w3GalleryVersion(t,item);
        var pointers=w3StorageDigests(t);
        var variants=w3VariantDigests(t,item);
        assertThat(pointers).hasSize(3);
        String key="W3_PRE_"+UUID.randomUUID();
        assertThat(w3Crash(t,"GALLERY_PRE",item,before.revision(),key,b.toString(),a.toString())).isEqualTo(71);
        // A fresh service read takes the item lock, so PG has observed child disconnect.
        assertThat(media.gallery(token,t.id(),item)).isEqualTo(before);
        assertThat(w3GalleryVersion(t,item)).isEqualTo(version);
        assertThat(w3Receipts(t,item,key)).isZero();
        assertThat(w3VariantDigests(t,item)).isEqualTo(variants);
        assertThat(w3StorageDigests(t)).isEqualTo(pointers);
        var committed=media.reorder(token,t.id(),item,java.util.List.of(b,a),before.revision(),key);
        assertThat(committed.mainImageId()).isEqualTo(b);
        assertThat(w3Receipts(t,item,key)).isEqualTo(1);
        assertThat(w3GalleryVersion(t,item)).isEqualTo(version+1);

        String afterKey="W3_POST_"+UUID.randomUUID();
        assertThat(w3Crash(t,"GALLERY_POST",item,committed.revision(),afterKey,a.toString(),b.toString())).isEqualTo(72);
        var after=media.gallery(token,t.id(),item);
        assertThat(after.mainImageId()).isEqualTo(a);
        assertThat(after.revision()).isNotEqualTo(before.revision());
        assertThat(w3GalleryVersion(t,item)).isEqualTo(version+2);
        assertThat(w3Receipts(t,item,afterKey)).isEqualTo(1);
        var afterVariants=w3VariantDigests(t,item);
        assertThat(media.reorder(token,t.id(),item,java.util.List.of(a,b),committed.revision(),afterKey)).isEqualTo(after);
        assertThat(w3GalleryVersion(t,item)).isEqualTo(version+2);
        assertThat(w3Receipts(t,item,afterKey)).isEqualTo(1);
        assertThat(w3VariantDigests(t,item)).isEqualTo(afterVariants);
        assertThat(w3StorageDigests(t)).isEqualTo(pointers);
        var storage=kz.rm.files.NativeUploadQualificationFixture.storageProbe(context);
        for(var row:jdbc.queryForList("""
            SELECT s.storage_key,f.size_bytes,f.sha256
            FROM crm.file_storage s JOIN crm.file_object f ON f.tenant_id=s.tenant_id AND f.id=s.file_id
            WHERE s.tenant_id=?
            """,t.id())){
            assertThat(storage.matches((String)row.get("storage_key"),((Number)row.get("size_bytes")).longValue(),(String)row.get("sha256"))).isTrue();
        }
    }

    @Test void w3q14IndependentJvmRecoversDeletionBeforeAndAfterBlobRemoval()throws Exception{
        w3Postgres17();
        var t=w3RaceTenant("192.0.2.145");
        UUID before=w3Upload(t,w3Picture(),false),after=w3Upload(t,w3Picture(),false);
        var storage=kz.rm.files.NativeUploadQualificationFixture.storageProbe(context);
        String beforeKey=jdbc.queryForObject("SELECT storage_key FROM crm.file_storage WHERE tenant_id=? AND file_id=?",String.class,t.id(),before);
        String afterKey=jdbc.queryForObject("SELECT storage_key FROM crm.file_storage WHERE tenant_id=? AND file_id=?",String.class,t.id(),after);
        long beforeVersion=w3FileVersion(t,before),afterVersion=w3FileVersion(t,after);
        assertThat(w3Crash(t,"DELETE_PRE_IO",before,Long.toString(beforeVersion))).isEqualTo(73);
        assertThat(w3Crash(t,"DELETE_POST_IO",after,Long.toString(afterVersion))).isEqualTo(74);
        for(UUID file:java.util.List.of(before,after)){
            assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,t.id(),file)).isEqualTo("DELETING");
            assertThat(jdbc.queryForObject("SELECT state FROM crm.file_storage WHERE tenant_id=? AND file_id=?",String.class,t.id(),file)).isEqualTo("DELETING");
        }
        assertThat(storage.exists(beforeKey)).isTrue();
        assertThat(storage.exists(afterKey)).isFalse();
        assertThat(w3FileVersion(t,before)).isEqualTo(beforeVersion+1);
        assertThat(w3FileVersion(t,after)).isEqualTo(afterVersion+1);
        nativeSessions.logout(t.session().getValue());
        // Trusted recovery starts in a new process, with no session file.
        assertThat(w3Crash(t,"RECOVER",before)).isZero();
        assertThat(w3Crash(t,"RECOVER",after)).isZero();
        w3Deleted(t,before);w3Deleted(t,after);
        assertThat(w3FileVersion(t,before)).isEqualTo(beforeVersion+2);
        assertThat(w3FileVersion(t,after)).isEqualTo(afterVersion+2);
        assertThat(storage.exists(beforeKey)).isFalse();
        assertThat(storage.exists(afterKey)).isFalse();
        assertThat(storage.listKeys(t.id(),before)).isEmpty();
        assertThat(storage.listKeys(t.id(),after)).isEmpty();
    }

    @Test void nativeUploadFencesSessionAcrossScanAndRequiresExactReplay() throws Exception {
        Cookie session=registeredSession("192.0.2.131"),csrf=csrfCookie();
        UUID tenant=UUID.randomUUID();
        var mapper=new tools.jackson.databind.ObjectMapper();
        mvc.perform(write(post("/api/v1/iam/me/tenants"),session,csrf)
            .content("{\"tenantId\":\""+tenant+"\",\"legalName\":\"Native Files LLP\",\"displayName\":\"Native Files\",\"countryCode\":\"KZ\",\"additional\":false}"))
            .andExpect(status().isOk());
        String root="/api/v1/tenants/"+tenant;
        String role=mapper.readTree(mvc.perform(write(post(root+"/iam/roles"),session,csrf)
            .content("{\"code\":\"NATIVE_FILES\",\"displayName\":\"Native files\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        for(String permission:java.util.List.of("FILES_UPLOAD","FILES_READ","FILES_ATTACH","FILES_DETACH","FILES_DELETE","CATALOG_WRITE","CATALOG_READ"))
            mvc.perform(write(put(root+"/iam/roles/"+role+"/permissions/"+permission),session,csrf)).andExpect(status().isNoContent());
        mvc.perform(write(put(root+"/iam/roles/"+role+"/own-working-role"),session,csrf)).andExpect(status().isNoContent());

        byte[] pdf="%PDF-1.4\n1 0 obj\n<< >>\nendobj\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        String intent=root+"/files/upload-intents";
        String begin="{\"mimeType\":\"application/pdf\",\"declaredSizeBytes\":"+pdf.length+",\"requestKey\":\"native_upload_first\"}";
        var fileUrls=context.getBean(kz.rm.url.FileUrlResolver.class);
        var beginResponse=mvc.perform(write(post(fileUrls.beginUpload(tenant)),session,csrf).content(begin))
            .andExpect(status().isOk()).andReturn().getResponse();
        UUID first=UUID.fromString(mapper.readTree(beginResponse.getContentAsString()).get("fileId").asText());
        var canonicalUpload=requiredCanonicalLink(beginResponse,"edit-media",root+"/files/upload-intents/"+first+"/content");
        assertThat(canonicalUpload).isEqualTo(fileUrls.upload(tenant,first));
        mvc.perform(write(post(intent),session,csrf).content(begin))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fileId").value(first.toString()))
            .andExpect(jsonPath("$.state").value("STAGED"))
            .andExpect(header().string("Link","<"+canonicalUpload+">; rel=\"edit-media\""));
        mvc.perform(get(fileUrls.uploadIntent(tenant,first)).secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fileId").value(first.toString()))
            .andExpect(jsonPath("$.scanStatus").value("NOT_SCANNED"))
            .andExpect(jsonPath("$.declaredSizeBytes").value(pdf.length))
            .andExpect(header().string("Link","<"+canonicalUpload+">; rel=\"edit-media\""));
        mvc.perform(write(post(intent),session,csrf).content(begin.replace("application/pdf","image/png")))
            .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_object WHERE tenant_id=? AND request_key=?",
            Integer.class,tenant,"native_upload_first")).isEqualTo(1);
        var upload=canonicalUpload;
        mvc.perform(write(put(upload),session,csrf).contentType("application/octet-stream").content(new byte[]{1}))
            .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT scan_status FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,tenant,first))
            .isEqualTo("NOT_SCANNED");

        // Real session and metadata/storage beans; only the scan verdict is synthetic.
        var clean=kz.rm.files.NativeUploadQualificationFixture.withCleanScanner(context,()->{});
        assertThat(clean.acceptNative(session.getValue(),tenant,first,pdf.length,new java.io.ByteArrayInputStream(pdf)).state())
            .isEqualTo("AVAILABLE");
        mvc.perform(write(put(upload),session,csrf).contentType("application/octet-stream").content(pdf))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fileId").value(first.toString()))
            .andExpect(jsonPath("$.state").value("AVAILABLE")).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(header().doesNotExist("Link"));
        byte[] changed=pdf.clone();changed[10]^=1;
        mvc.perform(write(put(upload),session,csrf).contentType("application/octet-stream").content(changed))
            .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_storage WHERE tenant_id=? AND file_id=?",Integer.class,tenant,first))
            .isEqualTo(1);

        String media=root+"/files/media";
        mvc.perform(get(media).secure(true).cookie(session).param("scope","OWN_UPLOADS").param("fileId",first.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.items[0].fileId").value(first.toString()));
        mvc.perform(get(media).secure(true).cookie(session).param("fileId",first.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(media+"/"+first+"/content").secure(true).cookie(session))
            .andExpect(status().isForbidden());
        mvc.perform(get(fileUrls.media(tenant,first,kz.rm.files.EnterpriseMediaLibrary.Scope.OWN_UPLOADS)).secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(content().bytes(pdf)).andExpect(header().string("X-Content-Type-Options","nosniff"));
        mvc.perform(write(post(media+"/upload-intents"),session,csrf).content(begin))
            .andExpect(status().isBadRequest());
        var image=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB);
        var png=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image,"png",png);
        byte[] picture=png.toByteArray();
        String mediaBody="{\"mimeType\":\"image/png\",\"declaredSizeBytes\":"+picture.length+",\"requestKey\":\"native_media_first\"}";
        var mediaResponse=mvc.perform(write(post(fileUrls.beginMediaUpload(tenant)),session,csrf).content(mediaBody))
            .andExpect(status().isOk()).andReturn().getResponse();
        UUID mediaId=UUID.fromString(mapper.readTree(mediaResponse.getContentAsString()).get("fileId").asText());
        assertThat(requiredCanonicalLink(mediaResponse,"edit-media",root+"/files/upload-intents/"+mediaId+"/content"))
            .isEqualTo(fileUrls.upload(tenant,mediaId));
        mvc.perform(write(post(intent),session,csrf).content(mediaBody)).andExpect(status().isBadRequest());
        clean.acceptNative(session.getValue(),tenant,mediaId,picture.length,new java.io.ByteArrayInputStream(picture));
        mvc.perform(get(media).secure(true).cookie(session).param("fileId",mediaId.toString()).param("mimeType","image/png"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.items[0].downloadable").value(true));
        mvc.perform(get(media+"/"+mediaId+"/content").secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(content().bytes(picture));
        mvc.perform(get(media+"/"+mediaId+"/content").secure(true).cookie(session).param("scope","OWN_UPLOADS"))
            .andExpect(status().isForbidden());

        Cookie colleague=registeredSession("192.0.2.132"),cc=csrfCookie();
        String iam=root+"/iam";
        String share=mapper.readTree(mvc.perform(write(post("/api/v1/iam/me/invitation-code"),colleague,cc)
            .content("{\"tenantId\":\""+tenant+"\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("token").asText();
        String member=mapper.readTree(mvc.perform(write(post(iam+"/invitations/redeem-code"),session,csrf)
            .content("{\"token\":\""+share+"\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("userId").asText();
        mvc.perform(write(post(iam+"/invitations/accept"),colleague,cc)).andExpect(status().isOk());
        String reader=mapper.readTree(mvc.perform(write(post(iam+"/roles"),session,csrf)
            .content("{\"code\":\"MEDIA_READER\",\"displayName\":\"Media reader\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(write(put(iam+"/roles/"+reader+"/permissions/FILES_READ"),session,csrf)).andExpect(status().isNoContent());
        mvc.perform(write(put(iam+"/roles/"+reader+"/members/"+member),session,csrf)).andExpect(status().isNoContent());
        String stagedKey="native_upload_reopen";
        UUID stagedId=UUID.fromString(mapper.readTree(mvc.perform(write(post(intent),session,csrf)
            .content(begin.replace("native_upload_first",stagedKey)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("fileId").asText());
        mvc.perform(get(intent+"/"+stagedId).secure(true).cookie(colleague)).andExpect(status().isBadRequest());
        mvc.perform(get(intent+"/"+first).secure(true).cookie(session)).andExpect(status().isBadRequest());
        mvc.perform(get(intent+"/"+stagedId).secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fileId").value(stagedId.toString()));
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,tenant,stagedId))
            .isEqualTo("STAGED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_storage WHERE tenant_id=? AND file_id=?",Integer.class,tenant,stagedId))
            .isZero();
        mvc.perform(get(media).secure(true).cookie(colleague)).andExpect(status().isForbidden());
        mvc.perform(write(put(iam+"/roles/"+reader+"/permissions/CATALOG_READ"),session,csrf)).andExpect(status().isNoContent());
        mvc.perform(get(fileUrls.media(tenant,mediaId,kz.rm.files.EnterpriseMediaLibrary.Scope.CATALOG_MEDIA)).secure(true).cookie(colleague))
            .andExpect(status().isOk()).andExpect(content().bytes(picture));
        mvc.perform(get(media+"/"+first+"/content").secure(true).cookie(colleague).param("scope","OWN_UPLOADS"))
            .andExpect(status().isForbidden());
        mvc.perform(write(delete(iam+"/roles/"+reader+"/permissions/CATALOG_READ"),session,csrf)).andExpect(status().isNoContent());
        mvc.perform(get(media+"/"+mediaId+"/content").secure(true).cookie(colleague)).andExpect(status().isForbidden());

        var galleryService=kz.rm.files.NativeUploadQualificationFixture.galleryWithCleanScanner(context);
        UUID product=UUID.fromString(mapper.readTree(mvc.perform(write(post(root+"/catalog/items"),session,csrf)
            .content(mapper.writeValueAsString(java.util.Map.of("sku","G-"+UUID.randomUUID(),"kind","PRODUCT","locale","ru","sourceName","Gallery product"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());
        UUID service=UUID.fromString(mapper.readTree(mvc.perform(write(post(root+"/catalog/items"),session,csrf)
            .content(mapper.writeValueAsString(java.util.Map.of("sku","G-"+UUID.randomUUID(),"kind","SERVICE","locale","ru","sourceName","Gallery service"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());
        String gallery=root+"/catalog/items/"+product+"/gallery";
        String emptyRevision=mapper.readTree(mvc.perform(get(gallery).secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.images.length()").value(0))
            .andReturn().getResponse().getContentAsString()).get("revision").asText();
        var g1=galleryService.addNative(session.getValue(),tenant,product,mediaId,0,"gallery_add_one",emptyRevision,null,true);
        var g2=galleryService.addNative(session.getValue(),tenant,product,mediaId,1,"gallery_add_two",g1.revision(),null,true);
        assertThat(g2.images()).hasSize(2);
        UUID one=g2.images().get(0).id(),two=g2.images().get(1).id();
        String ordering=mapper.writeValueAsString(java.util.Map.of("imageIds",java.util.List.of(two,one),"expectedRevision",g2.revision(),"requestKey","gallery_reorder_1"));
        mvc.perform(write(put(gallery+"/order"),session,csrf).content(ordering))
            .andExpect(status().isOk()).andExpect(jsonPath("$.mainImageId").value(two.toString()))
            .andExpect(jsonPath("$.images[0].sortOrder").value(0));
        mvc.perform(write(put(gallery+"/order"),session,csrf).content(ordering))
            .andExpect(status().isOk()).andExpect(jsonPath("$.mainImageId").value(two.toString()));
        mvc.perform(write(put(gallery+"/order"),session,csrf).content(ordering.replace("gallery_reorder_1","gallery_reorder_2")))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GALLERY_STALE_REVISION"));
        var reordered=galleryService.gallery(session.getValue(),tenant,product);
        var restored=galleryService.reorder(session.getValue(),tenant,product,java.util.List.of(one,two),reordered.revision(),"gallery_restore_1");
        assertThat(restored.revision()).isNotEqualTo(g2.revision());
        reordered=galleryService.reorder(session.getValue(),tenant,product,java.util.List.of(two,one),restored.revision(),"gallery_restore_2");
        var replaced=galleryService.addNative(session.getValue(),tenant,product,mediaId,0,"gallery_replace_one",reordered.revision(),two,true);
        assertThat(galleryService.addNative(session.getValue(),tenant,product,mediaId,0,"gallery_replace_one",reordered.revision(),two,true)).isEqualTo(replaced);
        assertThat(replaced.images()).hasSize(2);
        assertThat(replaced.mainImageId()).isNotEqualTo(two);
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_catalog_public_variant WHERE tenant_id=? AND id=?",String.class,tenant,two)).isEqualTo("REVOKED");
        var serviceGallery=galleryService.gallery(session.getValue(),tenant,service);
        var shared=galleryService.addNative(session.getValue(),tenant,service,mediaId,0,"gallery_service_one",serviceGallery.revision(),null,true);
        assertThat(shared.images().getFirst().sourceFileId()).isEqualTo(mediaId);
        mvc.perform(write(post(gallery+"/images/"+one+"/remove"),session,csrf)
            .content(mapper.writeValueAsString(java.util.Map.of("expectedRevision",replaced.revision(),"requestKey","gallery_remove_one"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.images.length()").value(1));
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,tenant,mediaId)).isEqualTo("AVAILABLE");
        mvc.perform(get(gallery).secure(true).cookie(colleague)).andExpect(status().isForbidden());

        mvc.perform(get(media+"/"+mediaId+"/references").secure(true).cookie(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.gallerySources").value(4));
        long mediaVersion=jdbc.queryForObject("SELECT row_version FROM crm.file_object WHERE tenant_id=? AND id=?",Long.class,tenant,mediaId);
        mvc.perform(write(post(media+"/"+mediaId+"/delete"),session,csrf)
            .content(mapper.writeValueAsString(java.util.Map.of("expectedVersion",mediaVersion))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FILE_REFERENCED"));
        long privateVersion=jdbc.queryForObject("SELECT row_version FROM crm.file_object WHERE tenant_id=? AND id=?",Long.class,tenant,first);
        String deleteBody=mapper.writeValueAsString(java.util.Map.of("expectedVersion",privateVersion));
        mvc.perform(write(post(media+"/"+first+"/delete"),session,csrf).content(deleteBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("DELETED"));
        mvc.perform(write(post(media+"/"+first+"/delete"),session,csrf).content(deleteBody))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("DELETED"));
        mvc.perform(get(media+"/"+first+"/content").secure(true).cookie(session).param("scope","OWN_UPLOADS"))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_storage WHERE tenant_id=? AND file_id=?",Integer.class,tenant,first)).isZero();

        UUID second=UUID.fromString(mapper.readTree(mvc.perform(write(post(intent),session,csrf)
            .content(begin.replace("native_upload_first","native_upload_second")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("fileId").asText());
        var revoked=kz.rm.files.NativeUploadQualificationFixture.withCleanScanner(context,()->nativeSessions.logout(session.getValue()));
        org.assertj.core.api.Assertions.assertThatThrownBy(()->revoked.acceptNative(session.getValue(),tenant,second,pdf.length,new java.io.ByteArrayInputStream(pdf)))
            .isInstanceOf(IamAccessException.class);
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,tenant,second))
            .isEqualTo("STAGED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_storage WHERE tenant_id=? AND file_id=?",Integer.class,tenant,second))
            .isZero();
        mvc.perform(write(put(intent+"/"+second+"/content"),session,csrf).contentType("application/octet-stream").content(pdf))
            .andExpect(status().isUnauthorized());
    }


    @Test void nativeIntelligenceOverviewChecksDtoAndFreshPermissions() throws Exception {
        Cookie owner=registeredSession("192.0.2.181"), outsider=registeredSession("192.0.2.182"), csrf=csrfCookie();
        UUID tenant=UUID.randomUUID();
        var mapper=new tools.jackson.databind.ObjectMapper();
        String prefix="/api/v1/tenants/"+tenant;
        String ownerId=mapper.readTree(mvc.perform(write(post("/api/v1/iam/me/tenants"),owner,csrf)
            .content(mapper.writeValueAsString(java.util.Map.of("tenantId",tenant,"legalName","INT Qualification LLP",
                "displayName","INT Qualification","countryCode","KZ","additional",false))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("ownerUserId").asText();
        String role=mapper.readTree(mvc.perform(write(post(prefix+"/iam/roles"),owner,csrf)
            .content("{\"code\":\"INT_READER\",\"displayName\":\"Intelligence reader\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        for(String grant:java.util.List.of("CRM_READ","CRM_WRITE","SALES_ORDER_READ",
            "ORGANIZATION_LOCATION_READ","ORGANIZATION_LOCATION_WRITE","INVENTORY_STOCK_READ"))
            mvc.perform(write(put(prefix+"/iam/roles/"+role+"/permissions/"+grant),owner,csrf))
                .andExpect(status().isNoContent());
        mvc.perform(write(put(prefix+"/iam/roles/"+role+"/own-working-role"),owner,csrf))
            .andExpect(status().isNoContent());
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        String customer=mapper.readTree(mvc.perform(write(post(prefix+"/crm/customers/companies"),owner,csrf)
            .content(mapper.writeValueAsString(java.util.Map.of("name","INT Company","katoCode",kato))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String view=prefix+"/intelligence/customers/"+customer+"/overview";
        mvc.perform(get(view).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.customer.id").value(customer))
            .andExpect(jsonPath("$.interactions.totalElements").value(0))
            .andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get(view).secure(true).cookie(owner).param("size","101")).andExpect(status().isBadRequest());
        mvc.perform(get(view).secure(true).cookie(outsider)).andExpect(status().isForbidden());
        mvc.perform(get(prefix+"/intelligence/customers/"+UUID.randomUUID()+"/overview").secure(true).cookie(owner))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
        String warehouse=mapper.readTree(mvc.perform(write(post(prefix+"/organization/locations"),owner,csrf)
            .content(mapper.writeValueAsString(java.util.Map.of("type","WAREHOUSE","name","INT warehouse","katoCode",kato))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        for(String orders:java.util.List.of(prefix+"/crm/customers/"+customer+"/buyer-orders",
                prefix+"/intelligence/customers/"+customer+"/orders")){
            for(String hint:java.util.List.of(ownerId,UUID.randomUUID().toString()))
                mvc.perform(get(orders).secure(true).cookie(owner).param("expectedBuyerUserId",hint))
                    .andExpect(status().isOk()).andExpect(content().json("[]"));
        }
        // Existing consent lifecycle: pending -> revoked, with no implicit consent on stale/terminal commands.
        String buyerLinkPath=prefix+"/crm/customers/"+customer+"/buyer-link";
        UUID linkedBuyer=nativeSessions.withActor(outsider.getValue(),VerifiedActor::userId);
        String proposal=mapper.writeValueAsString(java.util.Map.of("buyerUserId",linkedBuyer,"requestKey","crm_int_link_001"));
        var proposed=mapper.readTree(mvc.perform(write(post(buyerLinkPath),owner,csrf).content(proposal))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PENDING"))
            .andReturn().getResponse().getContentAsString());
        UUID linkId=UUID.fromString(proposed.get("id").asText());
        mvc.perform(write(post(buyerLinkPath),owner,csrf).content(proposal))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(linkId.toString()));
        mvc.perform(write(post(buyerLinkPath),owner,csrf).content(proposal.replace("crm_int_link_001","crm_int_link_002")))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUYER_LINK_ALREADY_EXISTS"));
        String revokePath="/api/v1/buyer/tenants/"+tenant+"/crm-links/"+linkId+"/revoke";
        mvc.perform(write(post(revokePath),outsider,csrf).content("{\"expectedVersion\":1}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUYER_LINK_STALE_VERSION"));
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.customer_buyer_link WHERE tenant_id=? AND id=?",
            Long.class,tenant,linkId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.customer_buyer_link_event WHERE tenant_id=? AND link_id=?",
            Integer.class,tenant,linkId)).isEqualTo(1);
        mvc.perform(write(post(revokePath),outsider,csrf).content("{\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("REVOKED"));
        mvc.perform(write(post(revokePath),outsider,csrf).content("{\"expectedVersion\":1}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUYER_LINK_STATE_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.customer_buyer_link WHERE tenant_id=? AND id=?",
            Long.class,tenant,linkId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.customer_buyer_link_event WHERE tenant_id=? AND link_id=?",
            Integer.class,tenant,linkId)).isEqualTo(2);
        mvc.perform(get(buyerLinkPath).secure(true).cookie(owner)).andExpect(status().isNotFound());
        mvc.perform(get(buyerLinkPath+"/history").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        String contractView=prefix+"/intelligence/customers/"+customer+"/contracts";
        String taskView=prefix+"/intelligence/customers/"+customer+"/tasks";
        mvc.perform(get(contractView).secure(true).cookie(owner).param("asOf","2026-01-01"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(contractView).secure(true).cookie(outsider).param("asOf","2026-01-01"))
            .andExpect(status().isForbidden());
        mvc.perform(write(post(prefix+"/crm/contracts"),owner,csrf)
            .content(mapper.writeValueAsString(java.util.Map.of("customerId",customer,"code","INT-001",
                "startsOn","2026-01-01","endsOn","2026-12-31","asOf","2026-12-01"))))
            .andExpect(status().isCreated());
        mvc.perform(get(contractView).secure(true).cookie(owner).param("asOf","2026-12-01"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.items[0].contractCode").value("INT-001"));
        mvc.perform(get(taskView).secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(write(put(prefix+"/iam/roles/"+role+"/permissions/TASK_READ"),owner,csrf))
            .andExpect(status().isNoContent());
        mvc.perform(get(taskView).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.items").isEmpty());
        String activity=prefix+"/intelligence/customers/"+customer+"/activity";
        mvc.perform(get(activity).secure(true).cookie(owner).param("from","2026-01-01T00:00:00Z")
            .param("to","2027-01-01T00:00:00Z")).andExpect(status().isOk())
            .andExpect(jsonPath("$.items").isArray());
        mvc.perform(get(activity).secure(true).cookie(outsider).param("from","2026-01-01T00:00:00Z")
            .param("to","2027-01-01T00:00:00Z")).andExpect(status().isForbidden());
        mvc.perform(write(delete(prefix+"/iam/roles/"+role+"/permissions/TASK_READ"),owner,csrf))
            .andExpect(status().isNoContent());
        mvc.perform(get(taskView).secure(true).cookie(owner)).andExpect(status().isForbidden());
        String orderSummary=prefix+"/intelligence/customers/"+customer+"/order-summary";
        String from="2026-01-01T00:00:00Z",to="2026-02-01T00:00:00Z";
        mvc.perform(get(orderSummary).secure(true).cookie(owner).param("from",from).param("to",to))
            .andExpect(status().isOk()).andExpect(jsonPath("$.coverage").value("LINK_UNAVAILABLE"))
            .andExpect(jsonPath("$.buckets").isEmpty());
        mvc.perform(get(orderSummary).secure(true).cookie(outsider).param("from",from).param("to",to))
            .andExpect(status().isForbidden());
        mvc.perform(get(orderSummary).secure(true).cookie(owner).param("from",to).param("to",from))
            .andExpect(status().isBadRequest());
        mvc.perform(write(delete(prefix+"/iam/roles/"+role+"/permissions/SALES_ORDER_READ"),owner,csrf))
            .andExpect(status().isNoContent());
        mvc.perform(get(orderSummary).secure(true).cookie(owner).param("from",from).param("to",to))
            .andExpect(status().isForbidden());
        String reservationSummary=prefix+"/intelligence/warehouses/"+warehouse+"/items/"+UUID.randomUUID()+"/reservation-summary";
        mvc.perform(get(reservationSummary).secure(true).cookie(owner)).andExpect(status().isForbidden());
        String abc=prefix+"/intelligence/warehouses/"+warehouse+"/abc-xyz";
        mvc.perform(get(abc).secure(true).cookie(outsider).param("currency","KZT").param("endExclusive","2026-01-05"))
            .andExpect(status().isForbidden());
        mvc.perform(get(abc).secure(true).cookie(owner).param("currency","KZT").param("endExclusive","2026-01-06"))
            .andExpect(status().isBadRequest());
        String stock=prefix+"/intelligence/warehouses/"+warehouse+"/overview";
        mvc.perform(get(stock).secure(true).cookie(owner)).andExpect(status().isForbidden());
        String scope=prefix+"/iam/warehouses/"+warehouse+"/staff/"+ownerId;
        mvc.perform(write(put(scope),owner,csrf)).andExpect(status().isNoContent());
        mvc.perform(get(stock).secure(true).cookie(owner)).andExpect(status().isOk())
            .andExpect(jsonPath("$.warehouse.id").value(warehouse))
            .andExpect(jsonPath("$.positions.totalElements").value(0));
        mvc.perform(get(stock).secure(true).cookie(outsider)).andExpect(status().isForbidden());
        mvc.perform(get(reservationSummary).secure(true).cookie(outsider)).andExpect(status().isForbidden());
        mvc.perform(write(delete(scope),owner,csrf)).andExpect(status().isNoContent());
        mvc.perform(get(reservationSummary).secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(get(stock).secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(write(delete(prefix+"/iam/roles/"+role+"/permissions/CRM_READ"),owner,csrf))
            .andExpect(status().isNoContent());
        mvc.perform(get(contractView).secure(true).cookie(owner).param("asOf","2026-12-01"))
            .andExpect(status().isForbidden());
        mvc.perform(get(view).secure(true).cookie(owner)).andExpect(status().isForbidden());
    }


    @Test void nativeAnalyticalPatternRejectsMalformedDatesAndEnforcesTenantAdmission() throws Exception {
        Cookie actor=registeredSession("192.0.2.183"),csrf=csrfCookie();
        String root="/api/v1/tenants/"+UUID.randomUUID()+"/intelligence";
        String scope="""
            {"metric":"BOOKED_ORDERS","calendarVersion":1,"period":"D","anchor":"2026-01-02","warehouses":[]}
            """.strip();
        String pattern="""
            {"scope":%s,"anchors":%s,"policyVersion":1,"absoluteThreshold":1,
             "relativeThreshold":0.1,"anomalyPolicyVersion":1,"sigmaMultiplier":3,"maxBaselineCv":0.5}
            """;
        for(String dates:java.util.List.of("[]","[\"2026-01-02\"]","[\"2026-02-30\",\"2026-01-02\"]",
                "[null,\"2026-01-02\"]","[20260101,\"2026-01-02\"]","[\"2026-01-01T00:00:00Z\",\"2026-01-02\"]")){
            mvc.perform(write(post(root+"/conclusions/pattern"),actor,csrf).content(pattern.formatted(scope,dates)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        // Valid wire shape must reach domain authorization; unknown tenant is forbidden.
        mvc.perform(write(post(root+"/conclusions/pattern"),actor,csrf)
            .content(pattern.formatted(scope,"[\"2026-01-01\",\"2026-01-02\"]")))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(write(post(root+"/metrics/query"),actor,csrf).content(scope))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        String window="{\"scope\":%s,\"anchors\":%s}";
        for(String invalid:java.util.List.of("[]","[null]","[20260101]","[\"2026-02-30\"]",
                "[\"2026-01-01\",\"2026-01-01\"]",
                "["+"\"2026-01-01\",".repeat(12)+"\"2026-01-02\"]"))
            mvc.perform(write(post(root+"/metrics/window"),actor,csrf).content(window.formatted(scope,invalid)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(write(post(root+"/metrics/window"),actor,csrf)
            .content(window.formatted(scope,"[\"2026-01-01\",\"2026-01-02\"]")))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test void everyNativeRouteRejectsInvalidAdmissionWithStableProblems() throws Exception {
        NativeRuntimeContractQualification.negativeAdmission(mvc,csrfCookie());
    }

    @Test void everyNativeRequestBodyRejectsMalformedJsonBeforeBusinessExecution() throws Exception {
        var mapping=context.getBean("requestMappingHandlerMapping",
            org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class);
        NativeRuntimeContractQualification.malformedRequests(mvc,mapping,registeredSession("192.0.2.121"),csrfCookie());
    }

    @Test void sensitiveNativeDtoWireShapesUseApplicationJackson() throws Exception {
        NativeRuntimeContractQualification.sensitiveSerialization(context);
    }

    @Test void typedNativeErrorsResolveThroughMvcWithoutLeakingDiagnostics() throws Exception {
        var mapping=context.getBean("requestMappingHandlerMapping",
            org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class);
        NativeRuntimeContractQualification.typedErrorMatrix(context,mapping);
    }

    // R8.1: actual native-session MVC wire projection, not an independent
    // production admission or a replacement for the service-level race suites.
    private void r81HttpNull(String operation,String field,tools.jackson.databind.JsonNode response){
        var value=response.get(field);
        assertThat(value==null||value.isNull()).as(operation+" "+field+" is not a public value").isTrue();
        System.out.printf("R81_HTTP_WIRE_SHAPE operation=%s field=%s shape=%s%n",
                operation,field,value==null?"OMITTED":"EXPLICIT_NULL");
    }

    @Test void r81NativeKatoCrmSelectorAndMutationWireShape() throws Exception {
        var t=w3RaceTenant("192.0.2.211");
        var foreign=w3RaceTenant("192.0.2.212");
        var mapper=new tools.jackson.databind.ObjectMapper();
        String reference="/api/v1/reference/kato/regions";
        mvc.perform(get(reference).secure(true)).andExpect(status().isUnauthorized());
        var regions=mapper.readTree(mvc.perform(get(reference).secure(true).cookie(t.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(20))
                .andReturn().getResponse().getContentAsString());
        var prefixes=new java.util.HashSet<String>();
        for(var region:regions){
            String code=region.get("code").asText();
            assertThat(code).matches("[0-9]{9}");
            assertThat(prefixes.add(code.substring(0,2))).isTrue();
            assertThat(region.get("nameRus").asText()).isNotBlank();
        }
        String kato=regions.get(0).get("code").asText();
        String zone=kato.substring(0,2);
        String customers=t.root()+"/crm/customers",contacts=t.root()+"/crm/contacts",
                contracts=t.root()+"/crm/contracts";
        var person=mapper.readTree(mvc.perform(write(post(customers+"/persons"),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("name","R81 HTTP person","katoCode",kato))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String personId=person.get("id").asText();
        r81HttpNull("crmCreatepersons","name",person);
        var revised=mapper.readTree(mvc.perform(write(put(customers+"/"+personId+"/person"),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("name","R81 HTTP revised","katoCode",kato,
                        "expectedVersion",person.get("rowVersion").asLong()))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        r81HttpNull("crmUpdateperson","name",revised);
        mvc.perform(get(customers+"/"+personId).secure(true).cookie(t.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("R81 HTTP revised"))
                .andExpect(jsonPath("$.regionZoneId").value(zone));
        String company=mapper.readTree(mvc.perform(write(post(customers+"/companies"),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("name","R81 HTTP company","katoCode",kato))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("R81 HTTP company"))
                .andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(write(post(customers+"/companies"),t.session(),t.csrf())
                .content("{\"name\":\"R81 HTTP no region\"}")).andExpect(status().isCreated());
        mvc.perform(write(post(foreign.root()+"/crm/customers/companies"),foreign.session(),foreign.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("name","R81 foreign company","katoCode",kato))))
                .andExpect(status().isCreated());
        var filtered=mapper.readTree(mvc.perform(get(customers).secure(true).cookie(t.session())
                .param("regionZoneId",zone)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2)).andReturn().getResponse().getContentAsString());
        var ids=new java.util.HashSet<String>();
        for(var item:filtered.get("items")){
            ids.add(item.get("id").asText());
            assertThat(item.get("regionZoneId").asText()).isEqualTo(zone);
        }
        assertThat(ids).containsExactlyInAnyOrder(personId,company);
        mvc.perform(get(customers).secure(true).cookie(t.session()).param("regionZoneId",kato))
                .andExpect(status().isBadRequest());
        mvc.perform(get(customers).secure(true).cookie(foreign.session()).param("regionZoneId",zone))
                .andExpect(status().isForbidden());

        var contact=mapper.readTree(mvc.perform(write(post(contacts),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("customerId",company,"name","R81 contact",
                        "email","r81-before@example.kz","phone","+77001234567"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String contactId=contact.get("id").asText();
        var changed=mapper.readTree(mvc.perform(write(put(contacts+"/"+contactId),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("name","R81 contact revised",
                        "email","r81-after@example.kz","phone","+77001234568",
                        "expectedVersion",contact.get("rowVersion").asLong()))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for(String field:java.util.List.of("name","email","phone")){
            r81HttpNull("crmCreateContact",field,contact);
            r81HttpNull("crmUpdateContact",field,changed);
        }
        mvc.perform(get(contacts+"/"+contactId).secure(true).cookie(t.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value("r81-after@example.kz"));

        String asOf="2026-12-11";
        var contract=mapper.readTree(mvc.perform(write(post(contracts),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("customerId",company,"code","R81-OPEN",
                        "startsOn","2026-12-10","asOf",asOf))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        r81HttpNull("crmContractCreate","endsOn",contract);
        String contractId=contract.get("id").asText();
        var active=mapper.readTree(mvc.perform(write(put(contracts+"/"+contractId+"/status"),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("status","ACTIVE","asOf",asOf,
                        "expectedVersion",contract.get("rowVersion").asLong()))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        r81HttpNull("crmContractChangeStatus","endsOn",active);
        var page=mapper.readTree(mvc.perform(get(contracts).secure(true).cookie(t.session())
                .param("customerId",company).param("asOf",asOf))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].expiryIndicator").value("OPEN_ENDED"))
                .andReturn().getResponse().getContentAsString());
        r81HttpNull("crmContractList","endsOn",page.get("items").get(0));
        mvc.perform(write(post(contracts),t.session(),t.csrf())
                .content(mapper.writeValueAsString(java.util.Map.of("customerId",company,"code","R81-DATED",
                        "startsOn",asOf,"endsOn","2027-01-11","asOf",asOf))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.endsOn").value("2027-01-11"));
    }

    @Test void fasCrmCustomerContactArchiveRestorePreservesHistory() throws Exception {
        w3Postgres17();
        var t=w3RaceTenant("192.0.2.183");
        var foreign=w3RaceTenant("192.0.2.184");
        var mapper=new tools.jackson.databind.ObjectMapper();
        String customers=t.root()+"/crm/customers",contacts=t.root()+"/crm/contacts";
        String customer=mapper.readTree(mvc.perform(write(post(customers+"/companies"),t.session(),t.csrf())
            .content("{\"name\":\"FAS company\"}")).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString()).get("id").asText();
        String cp=customers+"/"+customer;
        String contact=mapper.readTree(mvc.perform(write(post(contacts),t.session(),t.csrf())
            .content(mapper.writeValueAsString(java.util.Map.of("customerId",customer,"name","FAS contact"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String pp=contacts+"/"+contact;
        mvc.perform(write(put(cp+"/company"),t.session(),t.csrf())
            .content("{\"name\":\"FAS company updated\",\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(1));
        mvc.perform(write(post(pp+"/archive"),t.session(),t.csrf()).content("{\"expectedVersion\":0}"))
            .andExpect(status().isNoContent());
        mvc.perform(write(post(cp+"/archive"),t.session(),t.csrf()).content("{\"expectedVersion\":1}"))
            .andExpect(status().isNoContent());
        mvc.perform(get(cp+"/status").secure(true).cookie(t.session()))
            .andExpect(status().isOk()).andExpect(content().string("\"ARCHIVED\""));
        mvc.perform(get(customers).secure(true).cookie(t.session()).param("status","ARCHIVED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(customer))
            .andExpect(jsonPath("$.items[0].rowVersion").value(2));
        mvc.perform(get(cp).secure(true).cookie(t.session())).andExpect(status().isNotFound());
        mvc.perform(write(post(pp+"/restore"),t.session(),t.csrf()).content("{\"expectedVersion\":1}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONTACT_PARENT_STATE_CONFLICT"));
        mvc.perform(write(post(cp+"/restore"),t.session(),t.csrf()).content("{\"expectedVersion\":1}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUSTOMER_STATE_OR_VERSION_CONFLICT"));
        mvc.perform(write(post(cp+"/restore"),t.session(),t.csrf()).content("{\"expectedVersion\":2}"))
            .andExpect(status().isNoContent());
        mvc.perform(get(cp).secure(true).cookie(t.session())).andExpect(status().isOk())
            .andExpect(jsonPath("$.rowVersion").value(3));
        mvc.perform(get(pp+"/status").secure(true).cookie(t.session())).andExpect(status().isOk())
            .andExpect(content().string("\"ARCHIVED\""));
        mvc.perform(write(post(pp+"/restore"),t.session(),t.csrf()).content("{\"expectedVersion\":1}"))
            .andExpect(status().isNoContent());
        mvc.perform(get(pp).secure(true).cookie(t.session())).andExpect(status().isOk())
            .andExpect(jsonPath("$.rowVersion").value(2));
        for(String action:java.util.List.of("archive","restore"))
            mvc.perform(write(post(foreign.root()+"/crm/contacts/"+contact+"/"+action),foreign.session(),foreign.csrf())
                .content("{\"expectedVersion\":2}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CONTACT_NOT_FOUND"));
        mvc.perform(write(post(foreign.root()+"/crm/customers/"+customer+"/restore"),foreign.session(),foreign.csrf())
            .content("{\"expectedVersion\":3}"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
        mvc.perform(get(cp+"/history").secure(true).cookie(t.session())).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3));
        mvc.perform(get(pp+"/history").secure(true).cookie(t.session())).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3));
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.customer WHERE tenant_id=? AND id=?",
            Long.class,t.id(),UUID.fromString(customer))).isEqualTo(3L);
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.contact WHERE tenant_id=? AND id=?",
            Long.class,t.id(),UUID.fromString(contact))).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.customer_change_event WHERE tenant_id=? AND customer_id=?",
            Integer.class,t.id(),UUID.fromString(customer))).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.contact_change_event WHERE tenant_id=? AND contact_id=?",
            Integer.class,t.id(),UUID.fromString(contact))).isEqualTo(3);
    }

    @Test void fasInventoryReconciliationDiscoversAndResumesDurableRuns() throws Exception {
        var mapper=new tools.jackson.databind.ObjectMapper();
        Cookie owner=registeredSession("192.0.2.181"),oc=csrfCookie();
        UUID tenant=UUID.randomUUID(),other=UUID.randomUUID();
        String path="/api/v1/tenants/"+tenant+"/inventory/reconciliation/runs";
        String second="/api/v1/tenants/"+other+"/inventory/reconciliation/runs";
        String role=null;
        for(UUID id:java.util.List.of(tenant,other)){
            String root="/api/v1/tenants/"+id+"/iam";
            mvc.perform(write(post("/api/v1/iam/me/tenants"),owner,oc)
                .content(mapper.writeValueAsString(java.util.Map.of("tenantId",id,"legalName","Reconciliation LLP",
                    "displayName","Reconciliation","countryCode","KZ","additional",id.equals(other)))))
                .andExpect(status().isOk());
            String r=mapper.readTree(mvc.perform(write(post(root+"/roles"),owner,oc)
                .content("{\"code\":\"INV_FAS\",\"displayName\":\"Inventory FAS\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
            mvc.perform(write(put(root+"/roles/"+r+"/permissions/INVENTORY_STOCK_READ"),owner,oc)).andExpect(status().isNoContent());
            mvc.perform(write(put(root+"/roles/"+r+"/own-working-role"),owner,oc)).andExpect(status().isNoContent());
            if(id.equals(tenant))role=r;
        }
        mvc.perform(get(path).secure(true).cookie(owner)).andExpect(status().isOk()).andExpect(content().json("[]"));
        String first=mapper.readTree(mvc.perform(write(post(path),owner,oc))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String next=mapper.readTree(mvc.perform(write(post(path),owner,oc))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        assertThat(next).isNotEqualTo(first);
        mvc.perform(write(post(path+"/"+first+"/advance"),owner,oc).content("{\"size\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.run.status").value("COMPLETED"));
        mvc.perform(get(path).secure(true).cookie(owner).param("status","RUNNING"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(next));
        mvc.perform(get(path+"/"+next).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RUNNING"));
        mvc.perform(get(path+"/"+first).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
        mvc.perform(write(post(path+"/"+next+"/fail"),owner,oc))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"));
        mvc.perform(write(post(path+"/"+next+"/advance"),owner,oc).content("{\"size\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.run.status").value("FAILED"))
            .andExpect(jsonPath("$.run.inspectedPositions").value(0))
            .andExpect(jsonPath("$.newFindings").isEmpty());
        mvc.perform(write(post(path+"/"+first+"/fail"),owner,oc))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
        String positions=path.substring(0,path.length()-"/runs".length())+"/positions";
        mvc.perform(get(positions).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.inspected").value(0))
            .andExpect(jsonPath("$.findings").isEmpty()).andExpect(jsonPath("$.hasMore").value(false));
        mvc.perform(get(positions).secure(true).cookie(owner).param("afterLocationId",UUID.randomUUID().toString()))
            .andExpect(status().isBadRequest());
        mvc.perform(get(positions+"/"+UUID.randomUUID()+"/"+UUID.randomUUID()).secure(true).cookie(owner))
            .andExpect(status().isBadRequest());
        var expectedRunIds=jdbc.queryForList(
            "SELECT id FROM crm.inv_reconciliation_run WHERE tenant_id=? ORDER BY started_at DESC,id DESC",
            UUID.class,tenant);
        var found=new java.util.HashSet<String>();
        for(int page=0;page<2;page++){
            var response=mapper.readTree(mvc.perform(get(path).secure(true).cookie(owner)
                .param("size","1").param("page",Integer.toString(page))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andReturn().getResponse().getContentAsString());
            assertThat(response.get(0).get("id").asText()).isEqualTo(expectedRunIds.get(page).toString());
            assertThat(found.add(response.get(0).get("id").asText())).isTrue();
        }
        assertThat(found).containsExactlyInAnyOrder(first,next);
        mvc.perform(get(path).secure(true).cookie(owner).param("size","1").param("page","2"))
            .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(path+"/"+next).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"));
        mvc.perform(get(path).secure(true).cookie(owner).param("size","101")).andExpect(status().isBadRequest());
        mvc.perform(get(path).secure(true).cookie(owner).param("status","INVALID")).andExpect(status().isBadRequest());
        mvc.perform(get(second).secure(true).cookie(owner)).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(second+"/"+next).secure(true).cookie(owner)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RECONCILIATION_RUN_NOT_FOUND"));
        mvc.perform(write(post(second+"/"+next+"/fail"),owner,oc)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RECONCILIATION_RUN_NOT_FOUND"));
        mvc.perform(get(path+"/"+next+"/findings").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(content().json("[]"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_reconciliation_run WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_reconciliation_run WHERE tenant_id=?",Integer.class,other)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM crm.inv_reconciliation_run WHERE tenant_id=? AND id=?",
            String.class,tenant,UUID.fromString(next))).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id=?",Integer.class,tenant)).isZero();
        // FINAL.06T–06W-RQ.4: independent HTTP administrative fence.
        // A real active employee with stock-read only must not inherit the owner's
        // TENANT_RBAC_MANAGE. Establish membership and grant through native IAM.
        Cookie stockReader=registeredSession("192.0.2.185"),sc=csrfCookie();
        String tenantPrefix="/api/v1/tenants/"+tenant;
        String iam=tenantPrefix+"/iam";
        mvc.perform(write(post("/api/v1/iam/me/tenants/"+tenant+"/select"),owner,oc))
            .andExpect(status().isOk());
        String share=issueCode(stockReader,sc,tenant);
        String readerId=mapper.readTree(mvc.perform(write(post(iam+"/invitations/redeem-code"),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("token",share))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("userId").asText();
        var invitation=mapper.readTree(mvc.perform(write(post(iam+"/invitations/versioned"),owner,oc)
            .content(mapper.writeValueAsString(java.util.Map.of("userId",readerId))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        mvc.perform(write(post(iam+"/invitations/"+invitation.get("invitationId").asText()+"/accept"),stockReader,sc)
            .content(mapper.writeValueAsString(java.util.Map.of("generation",invitation.get("generation").asLong(),
                "expectedVersion",invitation.get("rowVersion").asLong()))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(write(post("/api/v1/iam/me/tenants/"+tenant+"/select"),stockReader,sc))
            .andExpect(status().isOk());
        String readerRole=mapper.readTree(mvc.perform(write(post(iam+"/roles"),owner,oc)
            .content("{\"code\":\"INV_STOCK_ONLY\",\"displayName\":\"Stock reader only\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(write(put(iam+"/roles/"+readerRole+"/permissions/INVENTORY_STOCK_READ"),owner,oc))
            .andExpect(status().isNoContent());
        mvc.perform(write(put(iam+"/roles/"+readerRole+"/members/"+readerId),owner,oc))
            .andExpect(status().isNoContent());
        mvc.perform(get(iam+"/me/access").secure(true).cookie(stockReader))
            .andExpect(status().isOk()).andExpect(jsonPath("$.permissions.length()").value(1));
        // Positive control: the same session really can read ordinary stock.
        mvc.perform(get(tenantPrefix+"/inventory/positions").secure(true).cookie(stockReader))
            .andExpect(status().isOk());
        var beforeAdminDeniedRuns=jdbc.queryForList("SELECT * FROM crm.inv_reconciliation_run WHERE tenant_id=? ORDER BY id",tenant);
        var beforeAdminDeniedFindings=jdbc.queryForList("SELECT * FROM crm.inv_reconciliation_finding WHERE tenant_id=? ORDER BY run_id,location_id,item_id",tenant);
        var beforeAdminDeniedBalances=jdbc.queryForList("SELECT * FROM crm.inv_stock_balance WHERE tenant_id=? ORDER BY location_id,item_id",tenant);
        var beforeAdminDeniedMovements=jdbc.queryForList("SELECT * FROM crm.inv_stock_movement WHERE tenant_id=? ORDER BY id",tenant);
        var beforeAdminDeniedReservations=jdbc.queryForList("SELECT * FROM crm.inv_stock_reservation WHERE tenant_id=? ORDER BY id",tenant);
        for(String readPath:java.util.List.of(positions,positions+"/"+UUID.randomUUID()+"/"+UUID.randomUUID(),
                path,path+"/"+first,path+"/"+first+"/findings"))
            mvc.perform(get(readPath).secure(true).cookie(stockReader)).andExpect(status().isForbidden());
        mvc.perform(write(post(path),stockReader,sc)).andExpect(status().isForbidden());
        mvc.perform(write(post(path+"/"+first+"/advance"),stockReader,sc).content("{\"size\":1}"))
            .andExpect(status().isForbidden());
        mvc.perform(write(post(path+"/"+next+"/fail"),stockReader,sc)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForList("SELECT * FROM crm.inv_reconciliation_run WHERE tenant_id=? ORDER BY id",tenant)).isEqualTo(beforeAdminDeniedRuns);
        assertThat(jdbc.queryForList("SELECT * FROM crm.inv_reconciliation_finding WHERE tenant_id=? ORDER BY run_id,location_id,item_id",tenant)).isEqualTo(beforeAdminDeniedFindings);
        assertThat(jdbc.queryForList("SELECT * FROM crm.inv_stock_balance WHERE tenant_id=? ORDER BY location_id,item_id",tenant)).isEqualTo(beforeAdminDeniedBalances);
        assertThat(jdbc.queryForList("SELECT * FROM crm.inv_stock_movement WHERE tenant_id=? ORDER BY id",tenant)).isEqualTo(beforeAdminDeniedMovements);
        assertThat(jdbc.queryForList("SELECT * FROM crm.inv_stock_reservation WHERE tenant_id=? ORDER BY id",tenant)).isEqualTo(beforeAdminDeniedReservations);
        mvc.perform(write(delete("/api/v1/tenants/"+tenant+"/iam/roles/"+role+"/permissions/INVENTORY_STOCK_READ"),owner,oc))
            .andExpect(status().isNoContent());
        mvc.perform(get(path).secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(get(positions).secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(get(path+"/"+next).secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(get(path+"/"+next+"/findings").secure(true).cookie(owner)).andExpect(status().isForbidden());
        mvc.perform(write(post(path),owner,oc)).andExpect(status().isForbidden());
        mvc.perform(write(post(path+"/"+next+"/fail"),owner,oc)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_reconciliation_run WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(2);
        mvc.perform(write(post(path+"/"+first+"/advance"),owner,oc).content("{\"size\":1}"))
            .andExpect(status().isForbidden());
    }

    @Test void fasPublicStorefrontOpenApiMatchesAnonymousHandlers() throws Exception {
        var mapping=context.getBean("requestMappingHandlerMapping",
            org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class);
        var handlers=new java.util.TreeMap<String,org.springframework.web.method.HandlerMethod>();
        for(var e:mapping.getHandlerMethods().entrySet()){
            if(e.getValue().getBeanType()!=kz.rm.storefront.PublicStorefrontController.class)continue;
            for(var method:e.getKey().getMethodsCondition().getMethods())
                for(String path:e.getKey().getPatternValues()){
                    assertThat(method.name()).isEqualTo("GET");
                    assertThat(handlers.put(path,e.getValue())).isNull();
                }
        }
        var mapper=new tools.jackson.databind.ObjectMapper();
        var doc=mapper.readValue(java.nio.file.Files.readString(java.nio.file.Path.of(
            "docs/api/rm-public-storefront-v1.openapi.json")),java.util.Map.class);
        assertThat((java.util.List<?>)doc.get("security")).isEmpty();
        var paths=(java.util.Map<?,?>)doc.get("paths");
        assertThat(paths.keySet().stream().map(Object::toString).sorted().toList())
            .containsExactlyElementsOf(handlers.keySet());
        assertThat(handlers).hasSize(2);
        var schemas=(java.util.Map<?,?>)((java.util.Map<?,?>)doc.get("components")).get("schemas");
        for(var e:handlers.entrySet()){
            var methods=(java.util.Map<?,?>)paths.get(e.getKey());
            assertThat(methods.keySet().stream().map(Object::toString).toList()).containsExactly("get");
            var op=(java.util.Map<?,?>)methods.get("get");
            var params=new java.util.TreeSet<String>();
            for(var value:(java.util.List<?>)op.get("parameters")){
                var param=(java.util.Map<?,?>)value;
                assertThat(params.add(param.get("in")+":"+param.get("name"))).isTrue();
            }
            var actual=new java.util.TreeSet<String>();
            for(var parameter:e.getValue().getMethod().getParameters()){
                if(parameter.isAnnotationPresent(org.springframework.web.bind.annotation.PathVariable.class))
                    actual.add("path:"+parameter.getName());
                else if(parameter.isAnnotationPresent(org.springframework.web.bind.annotation.RequestParam.class))
                    actual.add("query:"+parameter.getName());
                else throw new AssertionError("Unexpected anonymous handler parameter");
            }
            assertThat(params).containsExactlyElementsOf(actual);
            var response=(java.util.Map<?,?>)((java.util.Map<?,?>)op.get("responses")).get("200");
            var headers=(java.util.Map<?,?>)response.get("headers");
            assertThat(((java.util.Map<?,?>)((java.util.Map<?,?>)headers.get("Cache-Control")).get("schema")).get("const"))
                .isEqualTo("no-store");
            var type=(java.lang.reflect.ParameterizedType)e.getValue().getMethod().getGenericReturnType();
            assertThat(type.getRawType()).isEqualTo(org.springframework.http.ResponseEntity.class);
            if(e.getKey().contains("/images/")){
                assertThat(type.getActualTypeArguments()[0]).isEqualTo(byte[].class);
                assertThat(((java.util.Map<?,?>)response.get("content")).containsKey("image/png")).isTrue();
            }else{
                assertNativeFoundationRecord(nativeFoundationJsonSchema(response),schemas,type.getActualTypeArguments()[0]);
                var card=(java.util.Map<?,?>)schemas.get("PublicCard");
                var images=(java.util.Map<?,?>)((java.util.Map<?,?>)card.get("properties")).get("images");
                assertNativeFoundationRecord((java.util.Map<?,?>)images.get("items"),schemas,kz.rm.files.CatalogPublicProductMedia.Image.class);
            }
        }
    }

    private static void assertReviewedRadarContract(
            org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping mapping,
            tools.jackson.databind.JsonNode exported) throws Exception {
        var doc=new tools.jackson.databind.ObjectMapper().readValue(java.nio.file.Files.readString(java.nio.file.Path.of(
            "docs/api/rm-native-tasks-v1.openapi.json")),java.util.Map.class);
        var schemas=(java.util.Map<?,?>)((java.util.Map<?,?>)doc.get("components")).get("schemas");
        var handlers=new java.util.TreeMap<String,org.springframework.web.method.HandlerMethod>();
        for(var entry:mapping.getHandlerMethods().entrySet()){
            if(!kz.rm.http.NativeHttpContracts.isNativeController(entry.getValue().getBeanType()))continue;
            for(var verb:entry.getKey().getMethodsCondition().getMethods())
                for(String path:entry.getKey().getPatternValues())
                    if(path.equals("/api/v1/tenants/{tenantId}/tasks")
                            ||path.startsWith("/api/v1/tenants/{tenantId}/tasks/")
                            ||path.equals("/api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks")
                            ||path.startsWith("/api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks/")
                            ||path.equals("/api/v1/tenants/{tenantId}/iam/responsibility/tasks")
                            ||path.startsWith("/api/v1/tenants/{tenantId}/iam/responsibility/tasks/"))
                        assertThat(handlers.put(verb.name()+" "+path,entry.getValue())).isNull();
        }
        var reviewed=new java.util.TreeSet<String>();
        for(var path:((java.util.Map<?,?>)doc.get("paths")).entrySet())
            for(var method:((java.util.Map<?,?>)path.getValue()).entrySet()){
                String verb=method.getKey().toString();
                String key=verb.toUpperCase(java.util.Locale.ROOT)+" "+path.getKey();
                assertThat(reviewed.add(key)).isTrue();
                var handler=handlers.get(key);
                assertThat(handler).as(key).isNotNull();
                var op=(java.util.Map<?,?>)method.getValue();
                var body=java.util.Arrays.stream(handler.getMethod().getParameters())
                    .filter(q->q.isAnnotationPresent(org.springframework.web.bind.annotation.RequestBody.class)).findFirst();
                assertThat(op.containsKey("requestBody")).as(key).isEqualTo(body.isPresent());
                if(body.isPresent())
                    assertNativeFoundationRecord(nativeFoundationJsonSchema((java.util.Map<?,?>)op.get("requestBody")),
                        schemas,body.get().getParameterizedType());
                var responses=(java.util.Map<?,?>)op.get("responses");
                assertNativeFoundationRecord(nativeFoundationJsonSchema((java.util.Map<?,?>)responses.get("200")),
                    schemas,handler.getMethod().getGenericReturnType());
                var actual=new java.util.TreeSet<String>();
                for(var parameter:(java.util.List<?>)op.get("parameters")){
                    var q=(java.util.Map<?,?>)parameter;
                    // CSRF cookie/header and Origin are filter-level transport contracts,
                    // not @PathVariable or @RequestParam handler parameters.
                    if("cookie".equals(q.get("in"))){
                        assertThat(q.get("name")).as(key+" security cookie").isEqualTo("__Host-rm-csrf");
                        assertThat(q.get("required")).as(key+" security cookie required").isEqualTo(true);
                        assertThat(verb).isIn("post","put","delete","patch");
                    }else if(!"header".equals(q.get("in"))){
                        assertThat(actual.add(q.get("in")+":"+q.get("name"))).isTrue();
                    }
                }
                var expected=new java.util.TreeSet<String>();
                for(var q:handler.getMethod().getParameters()){
                    var pv=q.getAnnotation(org.springframework.web.bind.annotation.PathVariable.class);
                    var qp=q.getAnnotation(org.springframework.web.bind.annotation.RequestParam.class);
                    if(pv!=null)expected.add("path:"+(pv.value().isEmpty()?(pv.name().isEmpty()?q.getName():pv.name()):pv.value()));
                    if(qp!=null)expected.add("query:"+(qp.value().isEmpty()?(qp.name().isEmpty()?q.getName():qp.name()):qp.value()));
                }
                assertThat(actual).as(key+" parameters").containsExactlyElementsOf(expected);
                var runtime=exported.get("paths").get(path.getKey().toString()).get(verb);
                assertThat(runtime.get("x-rm-contract-status").asText()).isEqualTo("REVIEWED_DOCUMENT");
                assertThat(runtime.get("responses").get("403").get("content").has("application/problem+json")).isTrue();
                if(body.isPresent())
                    assertThat(runtime.get("responses").get("409").get("content").has("application/problem+json")).isTrue();
            }
        assertThat(reviewed).hasSize(29);
        assertThat(reviewed).isSubsetOf(handlers.keySet());
    }

    private static void assertReviewedIamLifecycleContract(
            org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping mapping,
            tools.jackson.databind.JsonNode exported) throws Exception {
        var doc=new tools.jackson.databind.ObjectMapper().readValue(java.nio.file.Files.readString(java.nio.file.Path.of(
            "docs/api/rm-native-iam-lifecycle-v1.openapi.json")),java.util.Map.class);
        var schemas=(java.util.Map<?,?>)((java.util.Map<?,?>)doc.get("components")).get("schemas");
        var expected=java.util.Set.of(
            "POST /api/v1/tenants/{tenantId}/iam/invitations/versioned",
            "POST /api/v1/tenants/{tenantId}/iam/invitations/{invitationId}/accept",
            "POST /api/v1/tenants/{tenantId}/iam/invitations/{invitationId}/cancel",
            "POST /api/v1/tenants/{tenantId}/iam/members/{userId}/offboard",
            "GET /api/v1/tenants/{tenantId}/iam/members/{userId}/offboarding",
            "POST /api/v1/tenants/{tenantId}/iam/members/{userId}/rehire",
            "GET /api/v1/iam/me/invitations/versioned",
            "GET /api/v1/iam/me/sessions",
            "DELETE /api/v1/iam/me/sessions/{sessionId}",
            "DELETE /api/v1/iam/me/sessions");
        var handlers=new java.util.TreeMap<String,org.springframework.web.method.HandlerMethod>();
        for(var entry:mapping.getHandlerMethods().entrySet()){
            if(!kz.rm.http.NativeHttpContracts.isNativeController(entry.getValue().getBeanType()))continue;
            for(var verb:entry.getKey().getMethodsCondition().getMethods())
                for(String path:entry.getKey().getPatternValues()){
                    String key=verb.name()+" "+path;
                    if(expected.contains(key))assertThat(handlers.put(key,entry.getValue())).isNull();
                }
        }
        assertThat(handlers.keySet()).containsExactlyInAnyOrderElementsOf(expected);
        var reviewed=new java.util.TreeSet<String>();
        for(var path:((java.util.Map<?,?>)doc.get("paths")).entrySet())
            for(var method:((java.util.Map<?,?>)path.getValue()).entrySet()){
                String verb=method.getKey().toString();
                String key=verb.toUpperCase(java.util.Locale.ROOT)+" "+path.getKey();
                assertThat(reviewed.add(key)).isTrue();
                var handler=handlers.get(key);
                assertThat(handler).as(key).isNotNull();
                var op=(java.util.Map<?,?>)method.getValue();
                var body=java.util.Arrays.stream(handler.getMethod().getParameters())
                    .filter(p->p.isAnnotationPresent(org.springframework.web.bind.annotation.RequestBody.class)).findFirst();
                assertThat(op.containsKey("requestBody")).as(key).isEqualTo(body.isPresent());
                if(body.isPresent()){
                    var request=(java.util.Map<?,?>)op.get("requestBody");
                    assertThat(request.get("required")).isEqualTo(true);
                    assertNativeFoundationRecord(nativeFoundationJsonSchema(request),schemas,body.get().getParameterizedType());
                }
                var responses=(java.util.Map<?,?>)op.get("responses");
                var runtime=exported.get("paths").get(path.getKey().toString()).get(verb);
                assertThat(runtime.get("x-rm-contract-status").asText()).isEqualTo("REVIEWED_DOCUMENT");
                assertThat(runtime.get("x-rm-admission").asText()).isEqualTo("SESSION");
                if(verb.equals("delete")){
                    assertThat(handler.getMethod().getGenericReturnType().getTypeName()).isEqualTo("org.springframework.http.ResponseEntity<java.lang.Void>");
                    assertThat(((java.util.Map<?,?>)responses.get("204")).containsKey("content")).isFalse();
                    assertThat(runtime.get("responses").get("204").has("content")).isFalse();
                }else{
                    assertNativeFoundationRecord(nativeFoundationJsonSchema((java.util.Map<?,?>)responses.get("200")),
                        schemas,handler.getMethod().getGenericReturnType());
                }
                var actual=new java.util.TreeSet<String>();
                for(var parameter:(java.util.List<?>)op.get("parameters")){
                    var p=(java.util.Map<?,?>)parameter;
                    assertThat(actual.add(p.get("in")+":"+p.get("name"))).isTrue();
                    assertThat(p.get("required")).isEqualTo(true);
                }
                var params=new java.util.TreeSet<String>();
                for(var p:handler.getMethod().getParameters()){
                    var pv=p.getAnnotation(org.springframework.web.bind.annotation.PathVariable.class);
                    if(pv!=null)params.add("path:"+(pv.value().isEmpty()?(pv.name().isEmpty()?p.getName():pv.name()):pv.value()));
                }
                if(!verb.equals("get")){
                    params.add("header:X-RM-CSRF");params.add("header:Origin");
                    var exportedParams=new java.util.HashSet<String>();
                    for(var p:runtime.get("parameters"))exportedParams.add(p.get("in").asText()+":"+p.get("name").asText());
                    assertThat(exportedParams).contains("header:X-RM-CSRF","header:Origin","cookie:__Host-rm-csrf");
                }
                assertThat(actual).as(key+" parameters").containsExactlyElementsOf(params);
                for(String status:java.util.List.of("400","401","403","503"))
                    assertThat(runtime.get("responses").get(status).get("content").has("application/problem+json")).as(key+" "+status).isTrue();
                if(body.isPresent())assertThat(runtime.get("responses").get("409").get("content").has("application/problem+json")).isTrue();
            }
        assertThat(reviewed).containsExactlyInAnyOrderElementsOf(expected);
        var pending=(java.util.Map<?,?>)((java.util.Map<?,?>)((java.util.Map<?,?>)schemas.get("OffboardingSummary")).get("properties")).get("pending");
        assertThat(((java.util.Map<?,?>)pending.get("properties")).keySet().stream().map(Object::toString).toList())
            .containsExactlyInAnyOrder("CRM","TASKS","QR");
        var mapper=new tools.jackson.databind.ObjectMapper();
        var wire=mapper.readTree(mapper.writeValueAsString(new IamMemberController.PendingResponsibilities(1,2,3)));
        assertThat(wire.get("CRM").asLong()).isEqualTo(1);
        assertThat(wire.get("TASKS").asLong()).isEqualTo(2);
        assertThat(wire.get("QR").asLong()).isEqualTo(3);
        assertThat(wire.size()).isEqualTo(3);
    }

    @Test void exportCompleteNativeOpenApiStructuralContract() throws Exception {
        var mapping=context.getBean("requestMappingHandlerMapping",
            org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class);
        NativeRuntimeContractQualification.canonicalUrlInventory(context,mvc,mapping);
        var output=java.nio.file.Path.of("target/qr07-full-pg/native-openapi");
        kz.rm.http.NativeOpenApiQualificationExport.export(mapping,output,context.getBean(tools.jackson.databind.ObjectMapper.class));
        kz.rm.http.TechnicalInventoryRuntimeExport.export(context,"native-storefront",output.resolve("technical-inventory.json"));
        var spec=new tools.jackson.databind.ObjectMapper().readTree(
            java.nio.file.Files.readString(output.resolve("rm-native-v1.openapi.json")));
        assertReviewedRadarContract(mapping,spec);
        assertReviewedIamLifecycleContract(mapping,spec);
        var paths=spec.get("paths");
        var login=paths.get("/api/v1/iam/auth/login").get("post");
        assertThat(login.get("security").size()).isZero();
        assertThat(login.get("responses").get("204").has("content")).isFalse();
        for(String status:java.util.List.of("429","503")){
            var response=login.get("responses").get(status);
            assertThat(response.get("headers").get("Retry-After").get("schema").get("const").asText()).isEqualTo("60");
            assertThat(response.get("content").has("application/problem+json")).isTrue();
        }
        for(String path:java.util.List.of("/api/v1/tenants/{tenantId}/iam/invitations","/api/v1/tenants/{tenantId}/iam/invitations/versioned"))
            assertThat(paths.get(path).get("post").get("responses").get("409").get("content").has("application/problem+json")).isTrue();
        assertThat(paths.get("/api/v1/iam/me/profile").get("get").get("responses").get("404").get("content").has("application/problem+json")).isTrue();
        var reconciliation=new tools.jackson.databind.ObjectMapper().readTree(java.nio.file.Files.readString(output.resolve("rm-native-v1-reconciliation.json")));
        assertThat(reconciliation.get("routes").asInt()).isEqualTo(361);
        for(String reportPath:java.util.List.of("/reports","/reports/{instanceId}","/reports/{instanceId}/content","/radar/reports")){
            var operation=paths.get("/api/v1/tenants/{tenantId}"+reportPath).get("get");
            assertThat(operation.get("x-rm-admission").asText()).isEqualTo("SESSION");
            assertThat(operation.get("x-rm-contract-status").asText()).isEqualTo("REVIEWED_DOCUMENT");
        }
        for(var operation:reconciliation.get("operations").properties()){
            var row=operation.getValue();
            assertThat(row.get("responseTypes").isArray()).as(operation.getKey()).isTrue();
            assertThat(row.get("responseFields").isArray()).isTrue();
            assertThat(row.get("responseExposureFindings").isArray()).isTrue();
            assertThat(row.get("runtimeSerializationEvidence").asText()).isEqualTo("NOT_ASSERTED");
            assertThat(row.get("businessApiAuditExecution").asText()).isEqualTo("NOT_ASSERTED");
            assertThat(row.get("businessApiAuditStatus").asText())
                .isIn("NOT_AUDITED","SOURCE_REVIEWED","NEEDS_REWORK");
            if(row.get("controller").asText().endsWith("CatalogGroupController")
                ||row.get("controller").asText().endsWith("StorefrontManagementController")
                ||row.get("controller").asText().endsWith("StorefrontOfferController")){
                assertThat(row.get("businessApiAuditStatus").asText()).isEqualTo("NEEDS_REWORK");
                assertThat(row.get("businessApiAuditFindings").size()).isPositive();
            }
            for(var finding:row.get("responseExposureFindings"))
                assertThat(finding.asText()).as(operation.getKey())
                    .doesNotContain("FORBIDDEN_SECRET_FIELD","JPA_ENTITY");
        }
        String memberPath="/api/v1/tenants/{tenantId}/iam/members/{userId}";
        for(String suffix:java.util.List.of("", "/effective-access", "/offboarding")){
            var operation=reconciliation.get("operations").get("GET "+memberPath+suffix);
            for(String evidence:java.util.List.of("tenantScopeEvidence","objectScopeEvidence","negativeDomainEvidence","revocationEvidence"))
                assertThat(operation.get(evidence).asText()).startsWith("recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions");
        }
        assertThat(paths.get(memberPath+"/effective-access").get("get").get("responses").get("404")
            .get("content").has("application/problem+json")).isTrue();
        var analytical=paths.get("/api/v1/tenants/{tenantId}/intelligence/conclusions/pattern")
            .get("post").get("requestBody").get("content").get("application/json").get("schema");
        var anchors=analytical.get("properties").get("anchors");
        assertThat(anchors.get("minItems").asInt()).isEqualTo(2);
        assertThat(anchors.get("maxItems").asInt()).isEqualTo(12);
        assertThat(anchors.get("items").get("format").asText()).isEqualTo("date");
        assertThat(anchors.get("x-rm-null-elements").asText()).isEqualTo("REJECT");
        assertThat(analytical.get("properties").get("scope").get("additionalProperties").asBoolean()).isFalse();
        // Reviewed contracts use local schema refs; never assume the structural draft's inline shape.
        java.util.function.UnaryOperator<tools.jackson.databind.JsonNode> resolveMetricSchema = schema -> {
            assertThat(schema).isNotNull();
            if(!schema.has("$ref"))return schema;
            String reference=schema.get("$ref").asText();
            String prefix="#/components/schemas/";
            assertThat(reference).startsWith(prefix);
            var resolved=spec.get("components").get("schemas").get(reference.substring(prefix.length()));
            assertThat(resolved).as(reference).isNotNull();
            assertThat(resolved.isObject()).as(reference).isTrue();
            assertThat(resolved.has("$ref")).as(reference+" unexpected chained reference").isFalse();
            return resolved;
        };
        var metricResponse=resolveMetricSchema.apply(paths.get("/api/v1/tenants/{tenantId}/intelligence/metrics/query")
            .get("post").get("responses").get("200").get("content").get("application/json").get("schema"));
        assertThat(metricResponse.get("properties").get("value").get("anyOf").get(1).get("type").asText()).isEqualTo("null");
        var windowOperation=paths.get("/api/v1/tenants/{tenantId}/intelligence/metrics/window").get("post");
        var windowInput=resolveMetricSchema.apply(windowOperation.get("requestBody").get("content").get("application/json").get("schema"));
        assertThat(windowInput.get("properties").get("anchors").get("maxItems").asInt()).isEqualTo(12);
        assertThat(windowInput.get("properties").get("anchors").get("items").get("format").asText()).isEqualTo("date");
        assertThat(windowInput.get("properties").get("anchors").get("x-rm-null-elements").asText()).isEqualTo("REJECT");
        var windowSchema=resolveMetricSchema.apply(windowOperation.get("responses").get("200").get("content").get("application/json").get("schema"));
        var windowPoint=resolveMetricSchema.apply(windowSchema.get("properties").get("points").get("items"));
        var windowResult=resolveMetricSchema.apply(windowPoint.get("properties").get("result")).get("properties");
        assertThat(windowResult.get("value").get("anyOf").get(1).get("type").asText()).isEqualTo("null");
        assertThat(windowResult.has("sourceRevision")).isTrue();
        assertThat(windowResult).isEqualTo(metricResponse.get("properties"));
        var dashboardOperation=paths.get("/api/v1/tenants/{tenantId}/intelligence/metrics/dashboard").get("post");
        var dashboardInput=resolveMetricSchema.apply(dashboardOperation.get("requestBody").get("content").get("application/json").get("schema"));
        assertThat(dashboardInput.get("properties").get("scopes").get("maxItems").asInt()).isEqualTo(3);
        assertThat(dashboardInput.get("properties").get("anchors").get("maxItems").asInt()).isEqualTo(12);
        var scopes=dashboardInput.get("properties").get("scopes");
        assertThat(scopes.get("minItems").asInt()).isEqualTo(1);
        assertThat(scopes.get("x-rm-null-elements").asText()).isEqualTo("REJECT");
        assertThat(resolveMetricSchema.apply(scopes.get("items")).get("additionalProperties").asBoolean()).isFalse();
        assertThat(dashboardInput.get("additionalProperties").asBoolean()).isFalse();
        var dashboardSchema=resolveMetricSchema.apply(dashboardOperation.get("responses").get("200").get("content").get("application/json").get("schema"));
        var dashboardSeries=resolveMetricSchema.apply(dashboardSchema.get("properties").get("series").get("items"));
        var dashboardWindow=resolveMetricSchema.apply(dashboardSeries.get("properties").get("window"));
        var dashboardPoint=resolveMetricSchema.apply(dashboardWindow.get("properties").get("points").get("items"));
        var dashboardResult=resolveMetricSchema.apply(dashboardPoint.get("properties").get("result")).get("properties");
        assertThat(dashboardResult).isEqualTo(windowResult);
        for(String suffix:java.util.List.of("query","window","dashboard")){
            String path="/api/v1/tenants/{tenantId}/intelligence/metrics/"+suffix;
            var op=paths.get(path).get("post");
            assertThat(op.get("x-rm-admission").asText()).isEqualTo("SESSION");
            assertThat(op.get("x-rm-contract-status").asText()).isEqualTo("REVIEWED_DOCUMENT");
            assertThat(reconciliation.get("operations").get("POST "+path).get("contractStatus").asText()).isEqualTo("REVIEWED_DOCUMENT");
            for(String status:java.util.List.of("400","401","403")){
                assertThat(op.path("responses").has(status)).as(path+" explicit response "+status).isTrue();
                assertThat(op.path("responses").path(status).path("content").has("application/problem+json"))
                    .as(path+" problem media "+status).isTrue();
            }
        }
        var conclusionResponse=paths.get("/api/v1/tenants/{tenantId}/intelligence/conclusions/pattern")
            .get("post").get("responses").get("200").get("content").get("application/json").get("schema");
        assertThat(conclusionResponse.get("properties").get("decisionEligibility").get("const").asText()).isEqualTo("BLOCKED");
        assertThat(reconciliation.get("operations").get("PUT /api/v1/iam/me/profile").get("serviceEvidence").asText()).contains("saveOwnProfile");
        var rehire=paths.get("/api/v1/tenants/{tenantId}/iam/members/{userId}/rehire").get("post");
        assertThat(rehire.get("responses").get("409").get("content").has("application/problem+json")).isTrue();
        assertThat(rehire.get("x-rm-admission").asText()).isEqualTo("SESSION");
        assertThat(rehire.get("x-rm-contract-status").asText()).isEqualTo("REVIEWED_DOCUMENT");
    }

    @Test void nativeIamV1RouteContractIsFrozenAndAuthenticatedRoutesRejectAnonymous() throws Exception {
        var mapping=context.getBean("requestMappingHandlerMapping",
                org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class);
        var actual=new java.util.TreeSet<String>();
        for(var entry:mapping.getHandlerMethods().entrySet()){
            var handler=entry.getValue();
            Class<?> type=handler.getBeanType();
            if(!kz.rm.http.NativeHttpContracts.isNativeController(type))continue;
            if(!type.getPackageName().equals("kz.rm.iam") &&
                    !type.equals(kz.rm.tasks.TaskResponsibilityController.class))continue;
            for(var method:entry.getKey().getMethodsCondition().getMethods())
                for(String path:entry.getKey().getPatternValues())
                    assertThat(actual.add(method.name()+" "+path+" "+type.getSimpleName()+"#"+handler.getMethod().getName()))
                            .as("Unique native route "+path).isTrue();
        }
        java.util.List<String> expected;
        try(var input=getClass().getResourceAsStream("/contracts/iam-native-v1.routes")){
            assertThat(input).isNotNull();
            expected=new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).lines().toList();
        }
        assertThat(actual).containsExactlyElementsOf(expected);
        // Every protected GET is exercised through the real security filter.
        // Unsafe requests without CSRF must fail before business processing.
        for(String row:expected){
            String[] fields=row.split(" ");
            String path=fields[1].replaceAll("\\{[^}]+\\}",UUID.randomUUID().toString());
            if(fields[0].equals("GET")){
                if(!path.equals("/api/v1/iam/auth/csrf"))
                    mvc.perform(get(path).secure(true)).andExpect(status().isUnauthorized());
            }else{
                mvc.perform(request(org.springframework.http.HttpMethod.valueOf(fields[0]),path)
                        .secure(true).header("Origin",ORIGIN).contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
            }
        }
    }

    @Test void invitationCodeRevocationRotationExpiryAndTenantBinding() throws Exception {
        Cookie owner=registeredSession(),employee=registeredSession(),other=registeredSession();
        Cookie ownerCsrf=csrfCookie(),employeeCsrf=csrfCookie(),otherCsrf=csrfCookie();
        UUID tenant=UUID.randomUUID(),foreign=UUID.randomUUID();
        for(var pair:java.util.List.of(java.util.Map.entry(tenant,owner),java.util.Map.entry(foreign,other))){
            Cookie csrf=pair.getKey().equals(tenant)?ownerCsrf:otherCsrf;
            mvc.perform(write(post("/api/v1/iam/me/tenants"),pair.getValue(),csrf)
                .content("{\"tenantId\":\""+pair.getKey()+"\",\"legalName\":\"Invite test LLP\",\"displayName\":\"Invite test\",\"countryCode\":\"KZ\",\"additional\":false}"))
                .andExpect(status().isOk());
        }
        String root="/api/v1/tenants/"+tenant+"/iam";
        String endpoint="/api/v1/iam/me/invitation-code";
        String first=issueCode(employee,employeeCsrf,tenant);
        String second=issueCode(employee,employeeCsrf,tenant);
        assertThat(first).isNotEqualTo(second);
        mvc.perform(write(post(root+"/invitations/redeem-code"),owner,ownerCsrf)
            .content("{\"token\":\""+first+"\"}")).andExpect(status().isForbidden());
        mvc.perform(write(post("/api/v1/tenants/"+foreign+"/iam/invitations/redeem-code"),other,otherCsrf)
            .content("{\"token\":\""+second+"\"}")).andExpect(status().isForbidden());
        mvc.perform(write(delete(endpoint),employee,employeeCsrf)).andExpect(status().isNoContent());
        mvc.perform(write(post(root+"/invitations/redeem-code"),owner,ownerCsrf)
            .content("{\"token\":\""+second+"\"}")).andExpect(status().isForbidden());
        String expired=issueCode(employee,employeeCsrf,tenant);
        // Deterministic expiry fixture; do not sleep or alter the production TTL.
        var now=java.time.Instant.now();
        assertThat(jdbc.update("""
            UPDATE public.iam_member_share_code SET issued_at=?,expires_at=?
            WHERE tenant_id=? AND token_digest=?
            """,java.sql.Timestamp.from(now.minusSeconds(1200)),java.sql.Timestamp.from(now.minusSeconds(600)),
            tenant,crypto.tokenHash("rm:iam:member-share:v1:"+expired))).isEqualTo(1);
        mvc.perform(write(post(root+"/invitations/redeem-code"),owner,ownerCsrf)
            .content("{\"token\":\""+expired+"\"}")).andExpect(status().isForbidden());
        mvc.perform(get(root+"/members/search").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        String valid=issueCode(employee,employeeCsrf,tenant);
        mvc.perform(write(post(root+"/invitations/redeem-code"),owner,ownerCsrf)
            .content("{\"token\":\""+valid+"\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("INVITED"));
    }

    private String issueCode(Cookie employee,Cookie csrf,UUID tenant) throws Exception {
        String response=mvc.perform(write(post("/api/v1/iam/me/invitation-code"),employee,csrf)
            .content("{\"tenantId\":\""+tenant+"\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return new tools.jackson.databind.ObjectMapper().readTree(response).get("token").asText();
    }

    @Test void enterpriseVersionedInvitationAndDomainAdmission() throws Exception {
        Cookie owner=registeredSession("192.0.2.81"),employee=registeredSession("192.0.2.82"),
            cancelled=registeredSession("192.0.2.83");
        Cookie oc=csrfCookie(),ec=csrfCookie(),cc=csrfCookie();
        var mapper=new tools.jackson.databind.ObjectMapper();
        UUID tenant=UUID.randomUUID();
        String me="/api/v1/iam/me",prefix="/api/v1/tenants/"+tenant,root=prefix+"/iam";
        String body="{\"tenantId\":\""+tenant+"\",\"legalName\":\"Contract LLP\",\"displayName\":\"Contract\",\"countryCode\":\"KZ\",\"additional\":false}";
        String first=mvc.perform(write(post(me+"/tenants"),owner,oc).content(body))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mvc.perform(write(post(me+"/tenants"),owner,oc).content(body)).andExpect(status().isOk())
            .andExpect(content().json(first));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM security.kms_tenant_key WHERE tenant_id=?",Integer.class,tenant)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.tenant_currency_policy_event WHERE tenant_id=? AND action_code='INITIALIZED'",Integer.class,tenant)).isEqualTo(1);
        mvc.perform(write(post(me+"/tenants/"+tenant+"/select"),owner,oc)).andExpect(status().isOk());
        // Obtain the target IDs through owner-authorized code redemption, not an account lookup.
        String code=issueCode(employee,ec,tenant);
        String employeeId=mapper.readTree(mvc.perform(write(post(root+"/invitations/redeem-code"),owner,oc)
            .content("{\"token\":\""+code+"\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("userId").asText();
        String code2=issueCode(cancelled,cc,tenant);
        String cancelledId=mapper.readTree(mvc.perform(write(post(root+"/invitations/redeem-code"),owner,oc)
            .content("{\"token\":\""+code2+"\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("userId").asText();
        var invitation=mapper.readTree(mvc.perform(write(post(root+"/invitations/versioned"),owner,oc)
            .content("{\"userId\":\""+employeeId+"\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var withdrawn=mapper.readTree(mvc.perform(write(post(root+"/invitations/versioned"),owner,oc)
            .content("{\"userId\":\""+cancelledId+"\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String accept=root+"/invitations/"+invitation.get("invitationId").asText()+"/accept";
        String decision="{\"generation\":"+invitation.get("generation").asLong()+",\"expectedVersion\":"+invitation.get("rowVersion").asLong()+"}";
        mvc.perform(get(me+"/invitations/versioned").secure(true).cookie(employee)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(write(post(me+"/tenants/"+tenant+"/select"),employee,ec)).andExpect(status().isForbidden());
        mvc.perform(write(post(root+"/members/"+employeeId+"/restore"),owner,oc)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("IAM_MEMBERSHIP_STATUS_CONFLICT"));
        mvc.perform(write(post(accept),cancelled,cc).content(decision)).andExpect(status().isForbidden());
        // Fresh owner UI discovers the current invitation from the member list/detail,
        // without retaining either create response or assuming a membership version.
        mvc.perform(get(root+"/members/search").secure(true).cookie(owner).param("status","INVITED").param("userId",cancelledId))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.items[0].userId").value(cancelledId));
        var outgoing=mapper.readTree(mvc.perform(get(root+"/members/"+cancelledId).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.latestInvitation.status").value("PENDING"))
            .andExpect(jsonPath("$.latestInvitation.invitationId").value(withdrawn.get("invitationId").asText()))
            .andReturn().getResponse().getContentAsString());
        mvc.perform(get(root+"/members/"+cancelledId).secure(true).cookie(employee)).andExpect(status().isForbidden());
        var latest=outgoing.path("latestInvitation");
        String cancel=root+"/invitations/"+latest.path("invitationId").asText()+"/cancel";
        String cancelBody="{\"userId\":\""+cancelledId+"\",\"generation\":"+latest.path("generation").asLong()+",\"expectedVersion\":"+latest.path("rowVersion").asLong()+",\"membershipVersion\":"+outgoing.path("member").path("rowVersion").asLong()+"}";
        mvc.perform(write(post(cancel),owner,oc).content(cancelBody)).andExpect(status().isOk());
        mvc.perform(write(post(cancel),owner,oc).content(cancelBody)).andExpect(status().isConflict());
        mvc.perform(get(root+"/members/"+cancelledId).secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.latestInvitation.status").value("CANCELLED"))
            .andExpect(jsonPath("$.latestInvitation.rowVersion").value(latest.path("rowVersion").asLong()+1));
        mvc.perform(get(me+"/invitations/versioned").secure(true).cookie(cancelled)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(write(post(root+"/invitations/"+withdrawn.get("invitationId").asText()+"/accept"),cancelled,cc)
            .content("{\"generation\":1,\"expectedVersion\":0}")).andExpect(status().isConflict());
        mvc.perform(write(post(accept),employee,ec).content(decision)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(write(post(accept),employee,ec).content(decision)).andExpect(status().isOk());
        mvc.perform(write(post(me+"/tenants/"+tenant+"/select"),employee,ec)).andExpect(status().isOk());
        mvc.perform(get(root+"/me/access").secure(true).cookie(employee)).andExpect(status().isOk()).andExpect(jsonPath("$.permissions.length()").value(0));
        for(String path:java.util.List.of("/crm/customers","/tasks","/inventory/positions"))
            mvc.perform(get(prefix+path).secure(true).cookie(employee)).andExpect(status().isForbidden());
        String role=mapper.readTree(mvc.perform(write(post(root+"/roles"),owner,oc)
            .content("{\"code\":\"CONTRACT_READER\",\"displayName\":\"Contract reader\"}")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(write(post(root+"/roles"),owner,oc)
            .content("{\"code\":\"CONTRACT_READER\",\"displayName\":\"Duplicate\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IAM_ROLE_CODE_CONFLICT"));
        mvc.perform(write(put(root+"/roles/"+role+"/permissions/TENANT_RBAC_MANAGE"),owner,oc)).andExpect(status().isForbidden());
        mvc.perform(write(put(root+"/roles/"+role+"/permissions/CRM_READ"),owner,oc)).andExpect(status().isNoContent());
        mvc.perform(write(put(root+"/roles/"+role+"/members/"+employeeId),owner,oc)).andExpect(status().isNoContent());
        mvc.perform(get(prefix+"/crm/customers").secure(true).cookie(employee)).andExpect(status().isOk());
        mvc.perform(write(put(root+"/roles/"+role+"/active"),owner,oc).content("{\"active\":false}")).andExpect(status().isNoContent());
        mvc.perform(get(prefix+"/crm/customers").secure(true).cookie(employee)).andExpect(status().isForbidden());
        mvc.perform(write(put(root+"/roles/"+role+"/active"),owner,oc).content("{\"active\":true}")).andExpect(status().isNoContent());
        mvc.perform(get(prefix+"/crm/customers").secure(true).cookie(employee)).andExpect(status().isOk());
        mvc.perform(write(post(root+"/members/"+employeeId+"/suspend"),owner,oc)).andExpect(status().isNoContent());
        mvc.perform(get(prefix+"/crm/customers").secure(true).cookie(employee)).andExpect(status().isForbidden());
        mvc.perform(write(post(root+"/members/"+employeeId+"/restore"),owner,oc)).andExpect(status().isNoContent());
        mvc.perform(get(prefix+"/crm/customers").secure(true).cookie(employee)).andExpect(status().isOk());
        mvc.perform(write(post(root+"/suspend"),owner,oc)).andExpect(status().isNoContent());
        mvc.perform(write(post(root+"/suspend"),owner,oc)).andExpect(status().isForbidden());
        mvc.perform(get(prefix+"/crm/customers").secure(true).cookie(employee)).andExpect(status().isForbidden());
        mvc.perform(write(post(root+"/restore"),owner,oc)).andExpect(status().isNoContent());
        mvc.perform(get(prefix+"/crm/customers").secure(true).cookie(employee)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=? AND action_code='MEMBER_JOINED'",Integer.class,tenant)).isEqualTo(1);
    }

    @Test void selfProfileAndSessionContract() throws Exception {
        Cookie a=registeredSession("192.0.2.71"),b=registeredSession("192.0.2.72");
        Cookie csrf=csrfCookie();
        String profile="/api/v1/iam/me/profile",sessions="/api/v1/iam/me/sessions";
        mvc.perform(get(profile).secure(true).cookie(a))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_PROVISIONED"));
        mvc.perform(write(put(profile),a,csrf).content("{\"displayName\":\"First\",\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(0));
        mvc.perform(write(put(profile),a,csrf).content("{\"displayName\":\"Second\",\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.rowVersion").value(1));
        mvc.perform(write(put(profile),a,csrf).content("{\"displayName\":\"Stale\",\"expectedVersion\":0}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROFILE_VERSION_CONFLICT"));
        mvc.perform(get(profile).secure(true).cookie(a)).andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value("Second")).andExpect(jsonPath("$.rowVersion").value(1));
        mvc.perform(get(profile).secure(true).cookie(b)).andExpect(status().isNotFound());
        var mapper=new tools.jackson.databind.ObjectMapper();
        var own=mapper.readTree(mvc.perform(get(sessions).secure(true).cookie(a)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        var other=mapper.readTree(mvc.perform(get(sessions).secure(true).cookie(b)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        assertThat(own.size()).isEqualTo(1);assertThat(other.size()).isEqualTo(1);
        assertThat(own.get(0).get("current").asBoolean()).isTrue();
        String ownId=own.get(0).get("id").asText(),foreignId=other.get(0).get("id").asText();
        assertThat(ownId).isNotEqualTo(foreignId);
        mvc.perform(write(delete(sessions+"/"+foreignId),a,csrf)).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(get(sessions).secure(true).cookie(b)).andExpect(status().isOk());
        mvc.perform(write(delete(sessions+"/"+ownId),a,csrf)).andExpect(status().isNoContent());
        mvc.perform(get(sessions).secure(true).cookie(a)).andExpect(status().isUnauthorized());
        var all=mvc.perform(write(delete(sessions),b,csrf)).andExpect(status().isNoContent()).andReturn().getResponse();
        assertThat(all.getHeaders("Set-Cookie")).anyMatch(v->v.startsWith(NativeSessionCookie.NAME+"=")&&v.contains("Max-Age=0"));
        mvc.perform(get(sessions).secure(true).cookie(b)).andExpect(status().isUnauthorized());
    }

    @Test void nativeRegistrationResetEmailChangeAndPasswordChangeThroughHttp() throws Exception {
        String email=unusedLifecycleMailbox(-1);
        String newEmail=unusedLifecycleMailbox(lifecycleRateBucket(email));
        String initialPassword="Initial test password 123",resetPassword="Reset test password 456",finalPassword="Final test password 789";
        String auth="/api/v1/iam/auth",me="/api/v1/iam/me";
        // Dedicated synthetic source: this test exercises real rate admission,
        // without sharing the 30/min source budget with other MVC fixtures.
        String source="192.0.2.41";
        var registration=mvc.perform(publicAuthPost(auth+"/registrations",source)
            .content("{\"email\":\""+email+"\"}"))
            .andExpect(status().isAccepted()).andReturn().getResponse();
        assertThat(registration.getHeaders("Set-Cookie")).noneMatch(v->v.startsWith(NativeSessionCookie.NAME+"="));
        Proof signup=queuedProof(email,"NATIVE_REGISTRATION");
        String signupBody=proofBody(signup,initialPassword);
        mvc.perform(publicAuthPost(auth+"/password-reset-confirmations",source).content(signupBody))
            .andExpect(status().isBadRequest());
        var verification=mvc.perform(publicAuthPost(auth+"/registrations/verify",source).content(signupBody))
            .andExpect(status().isNoContent()).andReturn().getResponse();
        assertThat(verification.getHeaders("Set-Cookie")).noneMatch(v->v.startsWith(NativeSessionCookie.NAME+"="));
        mvc.perform(publicAuthPost(auth+"/registrations/verify",source).content(signupBody))
            .andExpect(status().isBadRequest());
        Cookie original=loginForLifecycle(email,initialPassword,source);
        mvc.perform(get(me+"/email-verification").secure(true).cookie(original))
            .andExpect(status().isOk()).andExpect(jsonPath("$.emailVerified").value(true));
        mvc.perform(publicAuthPost(auth+"/password-reset-requests",source)
            .content("{\"email\":\""+email+"\"}")).andExpect(status().isAccepted());
        Proof reset=queuedProof(email,"PASSWORD_RESET");
        mvc.perform(publicAuthPost(auth+"/password-reset-confirmations",source).content(proofBody(reset,resetPassword)))
            .andExpect(status().isNoContent());
        mvc.perform(publicAuthPost(auth+"/password-reset-confirmations",source).content(proofBody(reset,resetPassword)))
            .andExpect(status().isBadRequest());
        mvc.perform(get(me+"/tenants").secure(true).cookie(original)).andExpect(status().isUnauthorized());
        mvc.perform(publicAuthPost(auth+"/login",source).content(loginBody(email,initialPassword)))
            .andExpect(status().isUnauthorized());
        Cookie resetSession=loginForLifecycle(email,resetPassword,source);
        Cookie csrf=csrfCookie();
        mvc.perform(write(post(me+"/email-change-requests"),resetSession,csrf)
            .with(r->{r.setRemoteAddr(source);return r;})
            .content("{\"email\":\""+newEmail+"\"}")).andExpect(status().isOk());
        Proof change=queuedProof(newEmail,"CHANGE_EMAIL");
        mvc.perform(write(post(me+"/email-change-confirmations"),resetSession,csrf)
            .with(r->{r.setRemoteAddr(source);return r;})
            .content("{\"challengeId\":\""+change.id()+"\",\"proof\":\""+change.token()+"\"}"))
            .andExpect(status().isNoContent());
        mvc.perform(get(me+"/tenants").secure(true).cookie(resetSession)).andExpect(status().isUnauthorized());
        Cookie changedEmail=loginForLifecycle(newEmail,resetPassword,source);
        Cookie changeCsrf=csrfCookie();
        mvc.perform(write(post(me+"/password/change"),changedEmail,changeCsrf)
            .with(r->{r.setRemoteAddr(source);return r;})
            .content("{\"email\":\""+newEmail+"\",\"oldPassword\":\""+resetPassword+"\",\"newPassword\":\""+finalPassword+"\"}"))
            .andExpect(status().isNoContent());
        mvc.perform(get(me+"/tenants").secure(true).cookie(changedEmail)).andExpect(status().isUnauthorized());
        mvc.perform(publicAuthPost(auth+"/login",source).content(loginBody(newEmail,resetPassword)))
            .andExpect(status().isUnauthorized());
        Cookie finalSession=loginForLifecycle(newEmail,finalPassword,source);
        mvc.perform(get(me+"/email-verification").secure(true).cookie(finalSession))
            .andExpect(status().isOk()).andExpect(jsonPath("$.emailVerified").value(true));
    }

    // The real limiter hashes unrelated subjects into 4096 shared buckets.
    // Allocate an unused test subject rather than resetting counters or raising
    // production limits. This lifecycle consumes exactly five old-mailbox attempts.
    private int lifecycleRateBucket(String mailbox) throws Exception {
        var mac=javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(java.util.Base64.getDecoder()
            .decode("BQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQU="),"HmacSHA256"));
        return java.nio.ByteBuffer.wrap(mac.doFinal(("rm:iam:rate:v1:subject:"+mailbox)
            .getBytes(java.nio.charset.StandardCharsets.UTF_8))).getInt() & 4095;
    }

    private String unusedLifecycleMailbox(int excludedBucket) throws Exception {
        for(int attempt=0;attempt<256;attempt++){
            String candidate="lifecycle-"+UUID.randomUUID()+"@example.kz";
            int bucket=lifecycleRateBucket(candidate);
            if(bucket==excludedBucket)continue;
            Integer used=jdbc.queryForObject("SELECT attempts FROM public.iam_native_auth_rate WHERE scope='SUBJECT' AND bucket=?",Integer.class,bucket);
            if(used!=null && used==0)return candidate;
        }
        throw new AssertionError("No unused lifecycle fixture rate bucket");
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder publicAuthPost(String path,String source) throws Exception {
        Cookie csrf=csrfCookie();
        return post(path).secure(true).cookie(csrf).header("Origin",ORIGIN)
            .header("X-RM-CSRF",csrf.getValue()).contentType("application/json")
            .with(r->{r.setRemoteAddr(source);return r;});
    }

    private static String loginBody(String email,String password){
        return "{\"email\":\""+email+"\",\"password\":\""+password+"\"}";
    }

    private static String proofBody(Proof proof,String password){
        return "{\"challengeId\":\""+proof.id()+"\",\"proof\":\""+proof.token()+"\",\"password\":\""+password+"\"}";
    }

    private Cookie loginForLifecycle(String email,String password,String source) throws Exception {
        var response=mvc.perform(publicAuthPost("/api/v1/iam/auth/login",source).content(loginBody(email,password)))
            .andExpect(status().isNoContent()).andReturn().getResponse();
        String header=response.getHeaders("Set-Cookie").stream()
            .filter(v->v.startsWith(NativeSessionCookie.NAME+"=")).findFirst().orElseThrow();
        return new Cookie(NativeSessionCookie.NAME,header.substring(header.indexOf('=')+1,header.indexOf(';')));
    }

    /** Test-only mailbox fixture. Verify the durable outbox contract, not actual delivery. */
    private Proof queuedProof(String email,String purpose){
        Proof proof=jdbc.query("""
            SELECT c.id,c.token_envelope FROM public.iam_email_verification_challenge c
            JOIN public.iam_email_identity e ON e.id=c.email_identity_id
            JOIN public.iam_email_delivery_outbox o ON o.challenge_id=c.id
              AND o.email_identity_id=e.id AND o.state='PENDING'
            WHERE e.active_lookup_hmac=? AND c.purpose=? AND c.consumed_at IS NULL
            """,rs->{if(!rs.next())throw new AssertionError("No queued proof");
            var value=new Proof(rs.getObject(1,UUID.class),crypto.decrypt(rs.getBytes(2)));
            if(rs.next())throw new AssertionError("Ambiguous queued proof");
            return value;},crypto.lookup(email),purpose);
        assertThat(proof).isNotNull();
        return proof;
    }

    @Test void concurrentNativeInvitationRedemptionAndAcceptanceCommitOnce() throws Exception {
        Cookie owner=registeredSession("192.0.2.42"),employee=registeredSession("192.0.2.43");
        Cookie ownerCsrf=csrfCookie(),employeeCsrf=csrfCookie();
        UUID tenant=UUID.randomUUID();
        mvc.perform(write(post("/api/v1/iam/me/tenants"),owner,ownerCsrf)
            .content("{\"tenantId\":\""+tenant+"\",\"legalName\":\"Concurrent invitation LLP\",\"displayName\":\"Concurrent invitation\",\"countryCode\":\"KZ\",\"additional\":false}"))
            .andExpect(status().isOk());
        String root="/api/v1/tenants/"+tenant+"/iam";
        String code=issueCode(employee,employeeCsrf,tenant);
        var redeemed=raceRequests(()->mvc.perform(write(post(root+"/invitations/redeem-code"),owner,ownerCsrf)
            .content("{\"token\":\""+code+"\"}")).andReturn().getResponse().getStatus());
        assertThat(redeemed).containsExactlyInAnyOrder(200,403);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM public.iam_member_share_code
            WHERE tenant_id=? AND token_digest=? AND consumed_at IS NOT NULL
            """,Integer.class,tenant,crypto.tokenHash("rm:iam:member-share:v1:"+code))).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=? AND action_code='MEMBER_INVITED'
            """,Integer.class,tenant)).isEqualTo(1);
        var accepted=raceRequests(()->mvc.perform(write(post(root+"/invitations/accept"),employee,employeeCsrf))
            .andReturn().getResponse().getStatus());
        assertThat(accepted).containsExactly(200,200);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM public.iam_tenant_rbac_event WHERE tenant_id=? AND action_code='MEMBER_JOINED'
            """,Integer.class,tenant)).isEqualTo(1);
        mvc.perform(get(root+"/members/search").secure(true).cookie(owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get(root+"/me/access").secure(true).cookie(employee))
            .andExpect(status().isOk()).andExpect(jsonPath("$.permissions.length()").value(0));
    }

    /** Separate HTTP request threads and transaction boundaries, bounded deadlines.
     * Simultaneous arrival is tested; exhaustive forced interleavings remain separate. */
    /** Real HTTP filter/controller/service requests inside explicitly held PG
     * transactions. The outer transaction exists only to observe commit order. */
    private org.springframework.test.web.servlet.MvcResult orderedNativeHttpRace(
            java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> winner,
            java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> waiter,
            boolean rollbackWinner) throws Exception {
        var tx=new org.springframework.transaction.support.TransactionTemplate(
            context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        var held=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var holderPid=new java.util.concurrent.CompletableFuture<Integer>();
        var waiterPid=new java.util.concurrent.CompletableFuture<Integer>();
        var seconds=java.util.concurrent.TimeUnit.SECONDS;
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            try{
                var first=pool.submit(()->tx.execute(status->{
                    holderPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    var response=performRaceRequest(winner);
                    assertThat(response.getResponse().getStatus()).isBetween(200,299);
                    held.countDown();
                    try{if(!release.await(15,seconds))throw new AssertionError("HTTP transaction release timeout");}
                    catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new AssertionError(interrupted);}
                    if(rollbackWinner)status.setRollbackOnly();
                    return response;
                }));
                assertThat(held.await(10,seconds)).isTrue();
                var second=pool.submit(()->tx.execute(status->{
                    waiterPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    var response=performRaceRequest(waiter);
                    if(response.getResponse().getStatus()>=400)status.setRollbackOnly();
                    return response;
                }));
                int holder=holderPid.get(5,seconds),waiting=waiterPid.get(5,seconds);
                long deadline=System.nanoTime()+seconds.toNanos(5);boolean blocked=false;
                while(System.nanoTime()<deadline){
                    blocked=Boolean.TRUE.equals(jdbc.queryForObject(
                        "SELECT CAST(? AS INTEGER)=ANY(pg_blocking_pids(?))",Boolean.class,holder,waiting));
                    if(blocked)break;
                    Thread.sleep(20);
                }
                assertThat(blocked).as("Native HTTP waiter blocked by actual PostgreSQL holder").isTrue();
                release.countDown();
                first.get(15,seconds);
                return second.get(15,seconds);
            }finally{release.countDown();}
        }
    }

    private static org.springframework.test.web.servlet.MvcResult performRaceRequest(
            java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> request){
        try{return request.call();}
        catch(Exception failure){throw new AssertionError("HTTP race request failed",failure);}
    }

    private static java.util.List<Integer> raceRequests(java.util.concurrent.Callable<Integer> request) throws Exception {
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        var ready=new java.util.concurrent.CountDownLatch(2);
        var go=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<Integer> contender=()->{
            ready.countDown();
            if(!go.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("Race start timeout");
            return request.call();
        };
        try{
            var first=pool.submit(contender);
            var second=pool.submit(contender);
            assertThat(ready.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            go.countDown();
            return java.util.List.of(first.get(30,java.util.concurrent.TimeUnit.SECONDS),
                second.get(30,java.util.concurrent.TimeUnit.SECONDS));
        }finally{
            go.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        }
    }

    private Cookie csrfCookie() throws Exception {
        Cookie result=mvc.perform(get("/api/v1/iam/auth/csrf").secure(true)).andExpect(status().isOk())
            .andReturn().getResponse().getCookie("__Host-rm-csrf");
        assertThat(result).isNotNull();
        return result;
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder write(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,Cookie session,Cookie csrf) {
        return request.secure(true).cookie(session,csrf).header("Origin",ORIGIN)
            .header("X-RM-CSRF",csrf.getValue()).contentType("application/json");
    }
    @Test void crmNativeNamespaceRejectsAnonymousBearerAndMissingCsrf() throws Exception {
        String root="/api/v1/tenants/"+UUID.randomUUID()+"/crm";
        for(String resource:java.util.List.of("customers","contacts","categories","contracts","interactions")) {
            mvc.perform(get(root+"/"+resource).secure(true)).andExpect(status().isUnauthorized());
            mvc.perform(get(root+"/"+resource).secure(true).header("Authorization","Bearer invalid"))
                .andExpect(status().isUnauthorized());
        }
        mvc.perform(post(root+"/customers/persons").secure(true).header("Origin",ORIGIN)
            .contentType("application/json").content("{}")).andExpect(status().isForbidden());
    }
    private record Proof(UUID id,String token){
        @Override public String toString(){return "Proof[REDACTED]";}
    }

    @Test void reportingAndManagerCalendarRequireNativeSecurity() throws Exception {
        String prefix="/api/v1/tenants/"+UUID.randomUUID();
        String line=prefix+"/employees/"+UUID.randomUUID()+"/manager";
        for(String path:java.util.List.of(line,prefix+"/tasks/manager/calendar")){
            mvc.perform(get(path).secure(true)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).secure(true).header("Authorization","Bearer invalid")).andExpect(status().isUnauthorized());
        }
        mvc.perform(put(line).secure(true).header("Origin",ORIGIN).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(delete(line).secure(true).header("Origin",ORIGIN).param("expectedVersion","0"))
            .andExpect(status().isForbidden());
    }
}
