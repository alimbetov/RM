package kz.rm.http;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class NativeResponseExposureInventoryTest {
    record Safe(UUID id,long rowVersion){}
    record Sensitive(String passwordHash,String email){}
    record Nested(List<Sensitive> items,Map<String,Object> payload){}
    @jakarta.persistence.Entity static class UnsafeEntity {}
    ResponseEntity<List<Safe>> safe(){return null;}
    Nested nested(){return null;}
    UnsafeEntity entity(){return null;}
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
}
