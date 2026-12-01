package kz.rm.architecture;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestMapping;
import static org.assertj.core.api.Assertions.*;

/** Detect direct KMS HTTP publication or controller dependency even when a
 * controller is disabled by configuration. This is not a transitive call graph proof. */
class KmsHttpBoundaryQualificationTest {
    @Test void noControllerDirectlyExposesOrDependsOnKmsTypes() throws Exception {
        var resolver=new PathMatchingResourcePatternResolver();
        var readers=new CachingMetadataReaderFactory(resolver);
        int controllers=0;
        for(var resource:resolver.getResources("classpath*:kz/rm/**/*.class")){
            var metadata=readers.getMetadataReader(resource).getAnnotationMetadata();
            if(!metadata.hasAnnotation(RestController.class.getName()) &&
               !metadata.hasAnnotation(Controller.class.getName()) &&
               !metadata.hasMetaAnnotation(Controller.class.getName()) &&
               !metadata.hasAnnotation(RequestMapping.class.getName()))continue;
            var type=Class.forName(metadata.getClassName(),false,getClass().getClassLoader());
            controllers++;
            assertThat(type.getPackageName()).doesNotStartWith("kz.rm.security.kms");
            for(var field:type.getDeclaredFields())check(field.getGenericType().getTypeName());
            for(var constructor:type.getDeclaredConstructors())
                for(var param:constructor.getGenericParameterTypes())check(param.getTypeName());
            for(var method:type.getDeclaredMethods()){
                check(method.getGenericReturnType().getTypeName());
                for(var param:method.getGenericParameterTypes())check(param.getTypeName());
            }
        }
        assertThat(controllers).isGreaterThanOrEqualTo(16);
        assertThat(java.lang.reflect.Modifier.isPublic(kz.rm.security.kms.TenantKeyService.class
            .getDeclaredMethod("personnelSearchKey",java.util.UUID.class).getModifiers())).isFalse();
    }

    private static void check(String typeName){
        assertThat(typeName).doesNotContain("kz.rm.security.kms.","javax.crypto.SecretKey");
    }
}
