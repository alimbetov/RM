package kz.rm.http;

import kz.rm.iam.IamAccessException;
import kz.rm.iam.IamLifecycleException;
import kz.rm.iam.IamProfileException;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class RmHttpErrorHandlerTest {
    @Test void typedErrorsMapWithoutLeakingDiagnostics(){
        var handler=new RmHttpErrorHandler();
        var invalid=handler.iamAccess(new IamAccessException(IamAccessException.Code.INVALID_SESSION,"secret diagnostic"));
        assertThat(invalid.getStatusCode().value()).isEqualTo(401);
        assertThat(invalid.getBody().getProperties().get("code")).isEqualTo("INVALID_SESSION");
        assertThat(invalid.getBody().toString()).doesNotContain("secret diagnostic");
        assertThat(handler.lifecycle(new IamLifecycleException(IamLifecycleException.Code.CREDENTIAL_BUSY,"secret")).getStatusCode().value()).isEqualTo(503);
        assertThat(handler.profile(new IamProfileException(IamProfileException.Code.PROFILE_VERSION_CONFLICT,"secret")).getStatusCode().value()).isEqualTo(409);
        assertThat(handler.internal(new IllegalStateException("database secret")).getStatusCode().value()).isEqualTo(500);
    }
}
