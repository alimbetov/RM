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
    "rm.security.native.origin=https://rm.example.test",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
    "RM_IAM_NATIVE_SESSION_KEY_BASE64=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=",
    "RM_IAM_NATIVE_RATE_KEY_BASE64=BQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQU=",
    "RM_IAM_PROFILE_ENCRYPTION_KEY_BASE64=AwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwM=",
    "RM_IAM_PHONE_LOOKUP_KEY_BASE64=BAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQ="
})
class IamNativeHttpQualificationTest {
    @Autowired WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") Filter securityFilter;
    @Autowired EmailIdentityService emails;
    @Autowired EmailIdentityCrypto crypto;
    @Autowired JdbcTemplate jdbc;
    MockMvc mvc;
    private static final String ORIGIN="https://rm.example.test";
    @BeforeEach void setup(){mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilter).build();}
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
    @Test void organizationRoutesRejectAnonymousBearerAndMissingCsrf() throws Exception {
        String root="/api/v1/tenants/"+UUID.randomUUID()+"/organization/locations";
        mvc.perform(get(root).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(root).secure(true).header("Authorization","Bearer invalid"))
            .andExpect(status().isUnauthorized());
        mvc.perform(post(root).secure(true).header("Origin",ORIGIN)
            .contentType("application/json").content("{}")).andExpect(status().isForbidden());
    }
    private record Proof(UUID id,String token){}
}
