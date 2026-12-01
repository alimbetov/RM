package kz.rm.crm;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class CrmHttpErrorHandlerTest {
    @Test void expectedConflictsAreSafeStable409() {
        var handler=new CrmHttpErrorHandler();
        for(var code:CrmConflictException.Code.values()){
            var result=handler.conflict(new CrmConflictException(code,"private diagnostic"));
            assertThat(result.getStatusCode().value()).isEqualTo(409);
            assertThat(result.getBody().getProperties().get("code")).isEqualTo(code.name());
            assertThat(result.getBody().toString()).doesNotContain("private diagnostic");
        }
    }
    @Test void tenantLocalAbsenceIsSafe404() {
        var handler=new CrmHttpErrorHandler();
        for(var code:CrmNotFoundException.Code.values()){
            var result=handler.notFound(new CrmNotFoundException(code,"private diagnostic"));
            assertThat(result.getStatusCode().value()).isEqualTo(404);
            assertThat(result.getBody().getProperties().get("code")).isEqualTo(code.name());
            assertThat(result.getBody().toString()).doesNotContain("private diagnostic");
        }
    }
}
