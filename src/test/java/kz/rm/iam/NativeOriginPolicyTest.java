package kz.rm.iam;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.*;

class NativeOriginPolicyTest {
    @Test void unsafeRequiresExactConfiguredOrigin(){
        var policy=new NativeOriginPolicy("https://rm.example.test");
        var request=new MockHttpServletRequest("POST","/api/v1/iam/auth/login");
        assertThat(policy.permits(request)).isFalse();
        request.addHeader("Origin","https://rm.example.test");
        assertThat(policy.permits(request)).isTrue();
        request.addHeader("Origin","https://evil.example.test");
        assertThat(policy.permits(request)).isFalse();
    }
    @Test void hostnameMigrationChangesAllowedOriginButNotPathsOrCookieScope(){
        var a=new kz.rm.url.PublicUrlResolver(new kz.rm.url.RmUrlProperties("https","old.example.test",443,""));
        var b=new kz.rm.url.PublicUrlResolver(new kz.rm.url.RmUrlProperties("https","new.example.test",8443,"/rm"));
        var oldPolicy=new NativeOriginPolicy(a.origin().toString());
        var newPolicy=new NativeOriginPolicy(b.origin().toString());
        var oldRequest=new MockHttpServletRequest("POST","/api/v1/iam/auth/login");
        oldRequest.addHeader("Origin",a.origin().toString());
        oldRequest.addHeader("X-Forwarded-Host","new.example.test:8443");
        assertThat(oldPolicy.permits(oldRequest)).isTrue();
        assertThat(newPolicy.permits(oldRequest)).isFalse();
        var next=new MockHttpServletRequest("POST","/api/v1/iam/auth/login");
        next.addHeader("Origin",b.origin().toString());
        next.addHeader("Host","internal.example.test");
        assertThat(newPolicy.permits(next)).isTrue();
        assertThat(oldPolicy.permits(next)).isFalse();
        assertThat(b.resolve("/api/v1/iam/auth/login").getPath()).isEqualTo("/rm/api/v1/iam/auth/login");
        var cookie=NativeSessionCookie.clear();
        assertThat(cookie.getDomain()).isNull();
        assertThat(cookie.getPath()).isEqualTo("/");
        assertThat(cookie.isSecure()).isTrue();
    }

    @Test void safeReadsRejectForeignOriginAndBadConfiguration(){
        var policy=new NativeOriginPolicy("https://rm.example.test");
        var request=new MockHttpServletRequest("GET","/api/v1/iam/me");
        assertThat(policy.permits(request)).isTrue();
        request.addHeader("Origin","null");
        assertThat(policy.permits(request)).isFalse();
        assertThatThrownBy(()->new NativeOriginPolicy("http://rm.example.test")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new NativeOriginPolicy("https://rm.example.test/path")).isInstanceOf(IllegalArgumentException.class);
    }
}
