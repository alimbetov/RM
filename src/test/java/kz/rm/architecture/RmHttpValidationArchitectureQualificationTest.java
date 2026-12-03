package kz.rm.architecture;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestBody;
import static org.assertj.core.api.Assertions.*;

class RmHttpValidationArchitectureQualificationTest {
    @Test void nativeCommandBodiesRequireValidationAndExplicitCas() throws Exception {
        // Inspect class metadata without evaluating @ConditionalOnProperty.
        // Spring component scanning evaluates conditions against the test environment,
        // which deliberately has native HTTP disabled by default.
        var resolver=new org.springframework.core.io.support.PathMatchingResourcePatternResolver();
        var readers=new org.springframework.core.type.classreading.CachingMetadataReaderFactory(resolver);
        var controllers=new java.util.ArrayList<Class<?>>();
        for(var resource:resolver.getResources("classpath*:kz/rm/**/*.class")){
            var metadata=readers.getMetadataReader(resource).getAnnotationMetadata();
            if(!metadata.hasAnnotation(org.springframework.web.bind.annotation.RestController.class.getName()))continue;
            var type=Class.forName(metadata.getClassName(),false,getClass().getClassLoader());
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
                // Packaging deactivation targets a published catalog version (starts at 1),
                // not its row revision (starts at 0). Preserve the stronger domain contract.
                if(p.getType()==kz.rm.sales.PackagingCatalogController.Deactivate.class){
                    assertThat(field.isAnnotationPresent(jakarta.validation.constraints.Positive.class))
                        .as("Published packaging version must be positive").isTrue();
                    var revision=p.getType().getDeclaredField("expectedRevision");
                    assertThat(revision.getType()).isEqualTo(Long.class);
                    assertThat(revision.isAnnotationPresent(NotNull.class)).isTrue();
                    assertThat(revision.isAnnotationPresent(PositiveOrZero.class)).isTrue();
                }else{
                    assertThat(field.isAnnotationPresent(PositiveOrZero.class))
                        .as("CAS validation: "+p.getType().getName()+"."+field.getName()).isTrue();
                }
            }
        }
        assertThat(bodies).isGreaterThan(30);
    }
}
