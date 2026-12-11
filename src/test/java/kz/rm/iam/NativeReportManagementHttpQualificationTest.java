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
    "rm.security.native.management-http-qualification-enabled=true",
    "rm.reporting.management.qualification-enabled=true",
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
@org.springframework.context.annotation.Import(kz.rm.files.NativeUploadQualificationFixture.CleanScannerConfig.class)
class NativeReportManagementHttpQualificationTest {
    @Autowired WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") Filter securityFilter;
    @Autowired EmailIdentityService emails;
    @Autowired EmailIdentityCrypto crypto;
    @Autowired JdbcTemplate jdbc;
    @Autowired kz.rm.url.PublicUrlResolver canonicalUrls;
    MockMvc mvc;
    private String ORIGIN;
    @BeforeEach void setup(){ORIGIN=canonicalUrls.origin().toString();mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilter).build();}
    private record Proof(UUID id,String token){
        @Override public String toString(){return "Proof[REDACTED]";}
    }
    @Test void candidateReportManagementHttpLifecyclePg() throws Exception {
        try(var db=context.getBean(javax.sql.DataSource.class).getConnection()){
            org.junit.jupiter.api.Assumptions.assumeTrue("PostgreSQL".equals(db.getMetaData().getDatabaseProductName()),
                "Reporting PostgreSQL qualification");
        }
        var owner=registeredSession("192.0.2.221");
        var recipient=registeredSession("192.0.2.222");
        kz.rm.intelligence.ReportDispatchEvidence.verify(context,mvc,owner,recipient,csrfCookie(),ORIGIN);
        kz.rm.http.TechnicalInventoryRuntimeExport.export(context,"native-report-management",java.nio.file.Path.of("target/rm-technical-inventory/native-report-management.json"));
    }
    private Cookie registeredSession(String source) throws Exception {
        String email="fc-http-"+UUID.randomUUID()+"@example.kz",password="long http password 123";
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

    private Cookie csrfCookie() throws Exception {
        Cookie result=mvc.perform(get("/api/v1/iam/auth/csrf").secure(true)).andExpect(status().isOk())
            .andReturn().getResponse().getCookie("__Host-rm-csrf");
        assertThat(result).isNotNull();
        return result;
    }
}
