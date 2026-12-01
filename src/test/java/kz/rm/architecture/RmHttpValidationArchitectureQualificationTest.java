package kz.rm.architecture;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestBody;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class RmHttpValidationArchitectureQualificationTest {
    @Test void nativeCommandBodiesRequireValidationAndExplicitCas() throws Exception {
        var scanner=new org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new org.springframework.core.type.filter.AnnotationTypeFilter(
                org.springframework.web.bind.annotation.RestController.class));
        var controllers=new java.util.ArrayList<Class<?>>();
        for(var candidate:scanner.findCandidateComponents("kz.rm")){
            var type=Class.forName(candidate.getBeanClassName(),false,getClass().getClassLoader());
            if(kz.rm.http.NativeHttpContracts.isNativeController(type))controllers.add(type);
        }
        assertThat(controllers).hasSizeGreaterThanOrEqualTo(16);
        int bodies=0;
        for(var type:controllers)for(var method:type.getDeclaredMethods())for(var p:method.getParameters()){
            if(!p.isAnnotationPresent(RequestBody.class))continue;
            bodies++;
            assertThat(p.isAnnotationPresent(Valid.class)).as(method.toString()).isTrue();
            assertThat(p.getType().isRecord()).as("Dedicated input record: "+method).isTrue();
            assertThat(p.getType().isAnnotationPresent(jakarta.persistence.Entity.class)).isFalse();
            for(var field:p.getType().getDeclaredFields())if(field.getName().equals("expectedVersion")){
                assertThat(field.getType()).isEqualTo(Long.class);
                assertThat(field.isAnnotationPresent(NotNull.class)).isTrue();
                assertThat(field.isAnnotationPresent(PositiveOrZero.class)).isTrue();
            }
        }
        assertThat(bodies).isGreaterThan(30);
    }
}
