package kz.rm.http;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Explicitly opt-in structural inventory. These contexts do not claim successful
 * business HTTP executions, real JWT admission or PostgreSQL qualification.
 * Route counts are candidate expectations; the independent verifier checks keys.
 */
@TestPropertySource(properties={
    "rm.url.scheme=https",
    "rm.url.hostname=rm.example.test",
    "rm.url.port=443",
    "rm.url.context-path=",
    "RM_KMS_ROOT_KEY_BASE64=BwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwc=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
    "RM_IAM_NATIVE_SESSION_KEY_BASE64=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=",
    "RM_IAM_NATIVE_RATE_KEY_BASE64=BQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQU=",
    "RM_IAM_PROFILE_ENCRYPTION_KEY_BASE64=AwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwM=",
    "RM_IAM_PHONE_LOOKUP_KEY_BASE64=BAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQ=",
    "rm.security.oidc.jwk-set-uri=https://issuer.invalid.test/jwks",
    "rm.security.oidc.issuer=https://issuer.invalid.test",
    "rm.security.oidc.audience=rm-api"
})
@Import({kz.rm.files.NativeUploadQualificationFixture.CleanScannerConfig.class,
    TechnicalInventoryProfileTestBase.DenyOnlyJwt.class})
abstract class TechnicalInventoryProfileTestBase {
    @TestConfiguration(proxyBeanMethods=false)
    static class DenyOnlyJwt {
        @Bean
        @Primary
        @ConditionalOnProperty(name="rm.security.oidc.enabled",havingValue="true")
        JwtDecoder inventoryDenyOnlyJwtDecoder() {
            return value -> { throw new BadJwtException("Structural inventory only"); };
        }
    }

    @Autowired WebApplicationContext context;
    abstract String contextName();
    abstract int expectedRoutes();

    @Test void exportActualProfileMappings() throws Exception {
        var mapping=context.getBean("requestMappingHandlerMapping",RequestMappingHandlerMapping.class);
        long count=mapping.getHandlerMethods().keySet().stream()
            .mapToLong(info->info.getPatternValues().stream()
                .filter(path->path.startsWith("/api/v1/")).count()
                * info.getMethodsCondition().getMethods().size()).sum();
        assertThat(count).as("Candidate profile route count").isEqualTo((long)expectedRoutes());
        TechnicalInventoryRuntimeExport.export(context,contextName(),
            Path.of("target/rm-technical-inventory",contextName()+".json"));
    }
}

@EnabledIfSystemProperty(named="rm.inventory.profiles",matches="true")
@SpringBootTest(properties={
    "rm.security.native.qualification-enabled=false",
    "rm.security.oidc.enabled=false",
    "rm.security.binary.qualification-enabled=false",
    "rm.security.public-storefront.qualification-enabled=false",
    "rm.security.public-communications.qualification-enabled=false",
    "rm.security.native.management-http-qualification-enabled=false",
    "rm.reporting.management.qualification-enabled=false",
    "rm.evt.management.qualification-enabled=false"
})
class TechnicalInventoryDisabledProfileTest extends TechnicalInventoryProfileTestBase {
    @Override String contextName(){return "disabled";}
    @Override int expectedRoutes(){return 1;}
}

@EnabledIfSystemProperty(named="rm.inventory.profiles",matches="true")
@SpringBootTest(properties={
    "rm.security.native.qualification-enabled=true",
    "rm.security.oidc.enabled=false",
    "rm.security.binary.qualification-enabled=false",
    "rm.security.public-storefront.qualification-enabled=false",
    "rm.security.public-communications.qualification-enabled=false",
    "rm.security.native.management-http-qualification-enabled=true",
    "rm.reporting.management.qualification-enabled=false",
    "rm.evt.management.qualification-enabled=true"
})
class TechnicalInventoryNativeEvtManagementProfileTest extends TechnicalInventoryProfileTestBase {
    @Override String contextName(){return "native-evt-management";}
    @Override int expectedRoutes(){return 370;}
}

@EnabledIfSystemProperty(named="rm.inventory.profiles",matches="true")
@SpringBootTest(properties={
    "rm.security.native.qualification-enabled=false",
    "rm.security.oidc.enabled=false",
    "rm.security.binary.qualification-enabled=false",
    "rm.security.public-storefront.qualification-enabled=false",
    "rm.security.public-communications.qualification-enabled=true",
    "rm.security.native.management-http-qualification-enabled=false",
    "rm.reporting.management.qualification-enabled=false",
    "rm.evt.management.qualification-enabled=false"
})
class TechnicalInventoryPublicCommunicationsProfileTest extends TechnicalInventoryProfileTestBase {
    @Override String contextName(){return "public-communications";}
    @Override int expectedRoutes(){return 5;}
}

@EnabledIfSystemProperty(named="rm.inventory.profiles",matches="true")
@SpringBootTest(properties={
    "rm.security.native.qualification-enabled=false",
    "rm.security.oidc.enabled=true",
    "rm.security.binary.qualification-enabled=true",
    "rm.security.public-storefront.qualification-enabled=false",
    "rm.security.public-communications.qualification-enabled=false",
    "rm.security.native.management-http-qualification-enabled=false",
    "rm.reporting.management.qualification-enabled=false",
    "rm.evt.management.qualification-enabled=false"
})
class TechnicalInventoryOidcBinaryProfileTest extends TechnicalInventoryProfileTestBase {
    @Override String contextName(){return "oidc-binary";}
    @Override int expectedRoutes(){return 11;}
}

@EnabledIfSystemProperty(named="rm.inventory.profiles",matches="true")
@SpringBootTest(properties={
    "rm.security.native.qualification-enabled=true",
    "rm.security.oidc.enabled=true",
    "rm.security.binary.qualification-enabled=true",
    "rm.security.public-storefront.qualification-enabled=true",
    "rm.security.public-communications.qualification-enabled=true",
    "rm.security.native.management-http-qualification-enabled=true",
    "rm.reporting.management.qualification-enabled=true",
    "rm.evt.management.qualification-enabled=true"
})
class TechnicalInventoryCombinedAllProfileTest extends TechnicalInventoryProfileTestBase {
    @Override String contextName(){return "combined-all";}
    @Override int expectedRoutes(){return 391;}
}

// Standalone structural counterparts of the three existing business qualification contexts.
@EnabledIfSystemProperty(named="rm.inventory.profiles",matches="true")
@SpringBootTest(properties={
    "rm.security.native.qualification-enabled=true",
    "rm.security.oidc.enabled=false",
    "rm.security.binary.qualification-enabled=false",
    "rm.security.public-storefront.qualification-enabled=true",
    "rm.security.public-communications.qualification-enabled=false",
    "rm.security.native.management-http-qualification-enabled=false",
    "rm.reporting.management.qualification-enabled=false",
    "rm.evt.management.qualification-enabled=false"
})
class TechnicalInventoryNativeStorefrontProfileTest extends TechnicalInventoryProfileTestBase {
    @Override String contextName(){return "native-storefront";}
    @Override int expectedRoutes(){return 364;}
}

@EnabledIfSystemProperty(named="rm.inventory.profiles",matches="true")
@SpringBootTest(properties={
    "rm.security.native.qualification-enabled=true",
    "rm.security.oidc.enabled=false",
    "rm.security.binary.qualification-enabled=false",
    "rm.security.public-storefront.qualification-enabled=true",
    "rm.security.public-communications.qualification-enabled=false",
    "rm.security.native.management-http-qualification-enabled=true",
    "rm.reporting.management.qualification-enabled=true",
    "rm.evt.management.qualification-enabled=false"
})
class TechnicalInventoryNativeReportManagementProfileTest extends TechnicalInventoryProfileTestBase {
    @Override String contextName(){return "native-report-management";}
    @Override int expectedRoutes(){return 369;}
}

@EnabledIfSystemProperty(named="rm.inventory.profiles",matches="true")
@SpringBootTest(properties={
    "rm.security.native.qualification-enabled=false",
    "rm.security.oidc.enabled=true",
    "rm.security.binary.qualification-enabled=false",
    "rm.security.public-storefront.qualification-enabled=false",
    "rm.security.public-communications.qualification-enabled=false",
    "rm.security.native.management-http-qualification-enabled=false",
    "rm.reporting.management.qualification-enabled=false",
    "rm.evt.management.qualification-enabled=false"
})
class TechnicalInventoryOidcCommercialProfileTest extends TechnicalInventoryProfileTestBase {
    @Override String contextName(){return "oidc-commercial";}
    @Override int expectedRoutes(){return 6;}
}
