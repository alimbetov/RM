package kz.rm.http;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class NativeResponseExposureInventoryTest {
    @Test void contextualApprovalDoesNotTransferToAnotherRouteOrDto() throws Exception {
        var method=kz.rm.iam.IamAuthController.class.getMethod("csrf",org.springframework.security.web.csrf.CsrfToken.class);
        var mapper=new tools.jackson.databind.ObjectMapper();
        var accepted=NativeResponseExposureInventory.inspect(method,mapper,"GET /api/v1/iam/auth/csrf");
        assertThat(accepted.approvedFields()).anyMatch(x->x.contains("$.token"));
        assertThat(NativeResponseExposureInventory.inspect(method,mapper,"GET /other").findings())
            .anyMatch(x->x.contains("$.token: SENSITIVE_FIELD_REVIEW"));
        assertThat(NativeSensitiveExposurePolicy.purpose("GET /api/v1/iam/auth/csrf",Safe.class,"$.token")).isNull();
    }
    record Safe(UUID id,long rowVersion){}
    record HiddenGetter(UUID id){
        public String getPasswordHash(){return "synthetic-only";}
    }
    HiddenGetter hidden(){return null;}
    @Test void jacksonAdditionalGetterIsFlaggedAndActuallySerialized() throws Exception {
        var mapper=new tools.jackson.databind.ObjectMapper();
        var json=mapper.readTree(mapper.writeValueAsString(new HiddenGetter(UUID.randomUUID())));
        assertThat(json.has("passwordHash")).isTrue();
        var report=NativeResponseExposureInventory.inspect(getClass().getDeclaredMethod("hidden"),mapper);
        assertThat(report.findings()).anyMatch(x->x.contains("passwordHash: ADDITIONAL_JACKSON_PROPERTY"))
            .anyMatch(x->x.contains("passwordHash: FORBIDDEN_SECRET_FIELD"));
    }
    record Sensitive(String passwordHash,String email){}
    public record Computed(UUID id) {
        public String getPrivateKey() { return "fixture"; }
        @com.fasterxml.jackson.annotation.JsonProperty("label")
        public String label() { return "fixture"; }
    }
    record Nested(List<Sensitive> items,Map<String,Object> payload){}
    ResponseEntity<List<Safe>> safe(){return null;}
    Nested nested(){return null;}
    Computed computed(){return null;}
    List<kz.rm.security.kms.EncryptedValue> encrypted(){return null;}
    kz.rm.iam.OrganizationEntity entity(){return null;}
    @Test void recursiveInventoryDistinguishesFlagsFromSafeShape() throws Exception {
        var safe=NativeResponseExposureInventory.inspect(getClass().getDeclaredMethod("safe"));
        assertThat(safe.findings()).isEmpty();
        assertThat(safe.fields()).anyMatch(x->x.contains("rowVersion"));
        var nested=NativeResponseExposureInventory.inspect(getClass().getDeclaredMethod("nested"));
        assertThat(nested.findings()).anyMatch(x->x.contains("passwordHash")).anyMatch(x->x.contains("email"))
            .anyMatch(x->x.contains("MAP_KEY_AND_VALUE_REVIEW")).anyMatch(x->x.contains("OPAQUE_TYPE"));
        assertThat(NativeResponseExposureInventory.inspect(getClass().getDeclaredMethod("entity")).findings())
            .anyMatch(x->x.contains("JPA_ENTITY"));
    }
    @Test void detectsAdditionalJacksonGettersAndNestedCryptoMaterial() throws Exception {
        var result = NativeResponseExposureInventory.inspect(getClass().getDeclaredMethod("computed"));
        assertThat(result.fields()).contains("$.label : java.lang.String");
        assertThat(result.findings()).containsExactly(
            "$.privateKey: ADDITIONAL_JACKSON_PROPERTY", "$.privateKey: FORBIDDEN_SECRET_FIELD");
        var encrypted = NativeResponseExposureInventory.inspect(getClass().getDeclaredMethod("encrypted"));
        assertThat(encrypted.findings()).singleElement().asString().contains("CRYPTOGRAPHIC_MATERIAL");
    }

}
