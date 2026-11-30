package kz.rm.iam;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import jakarta.servlet.http.Cookie;
import static org.assertj.core.api.Assertions.*;

class RmNativeHttpContractTest {
    @Test void cookieIsHostOnlySecureAndRejectsDuplicates(){
        var clear=NativeSessionCookie.clear();
        assertThat(clear.getName()).isEqualTo("__Host-rm-session");
        assertThat(clear.isSecure()).isTrue();
        assertThat(clear.isHttpOnly()).isTrue();
        assertThat(clear.getPath()).isEqualTo("/");
        assertThat(clear.getDomain()).isNull();
        assertThat(clear.getSameSite()).isEqualTo("Strict");
        assertThat(clear.getMaxAge().isZero()).isTrue();
        var request=new MockHttpServletRequest();
        String token="A".repeat(43);
        request.setCookies(new Cookie(NativeSessionCookie.NAME,token));
        assertThat(NativeSessionCookie.require(request)).isEqualTo(token);
        request.setCookies(new Cookie(NativeSessionCookie.NAME,token),new Cookie(NativeSessionCookie.NAME,token));
        assertThatThrownBy(()->NativeSessionCookie.require(request)).isInstanceOf(IamAccessException.class);
    }
    @Test void securityProblemContainsOnlyPublicFields() throws Exception {
        var response=new MockHttpServletResponse();
        RmSecurityProblems.write(response,401,"INVALID_SESSION");
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getContentAsString()).contains("\"code\":\"INVALID_SESSION\"","\"status\":401");
    }
}
