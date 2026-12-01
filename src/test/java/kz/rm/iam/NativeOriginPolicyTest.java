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
