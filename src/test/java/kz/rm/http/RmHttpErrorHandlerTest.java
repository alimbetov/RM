package kz.rm.http;

import kz.rm.iam.IamAccessException;
import kz.rm.iam.IamLifecycleException;
import kz.rm.iam.IamProfileException;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class RmHttpErrorHandlerTest {
    @Test void commercialConflictsAreStableSafeProblems(){
        var handler=new RmHttpErrorHandler();
        for(var code:kz.rm.sales.CommercialConflictException.Code.values()){
            var response=handler.commercialConflict(new kz.rm.sales.CommercialConflictException(code));
            assertThat(response.getStatusCode().value()).isEqualTo(409);
            assertThat(response.getBody().getProperties().get("code")).isEqualTo(code.name());
            assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        }
        for(var code:kz.rm.storefront.StorefrontConflictException.Code.values()){
            var response=handler.storefrontConflict(new kz.rm.storefront.StorefrontConflictException(code,"private diagnostic"));
            assertThat(response.getStatusCode().value()).isEqualTo(409);
            assertThat(response.getBody().getProperties().get("code")).isEqualTo(code.name());
            assertThat(response.getBody().toString()).doesNotContain("private diagnostic");
            assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        }
        assertThat(handler.internal(new IllegalStateException("QUOTE_PROPOSAL_INCONSISTENT")).getStatusCode().value()).isEqualTo(500);
    }

    @Test void sellerOrderLifecycleConflictsAreTypedAndSafe(){
        var handler=new RmHttpErrorHandler();
        for(var code:kz.rm.sales.SalesOrderConflictException.Code.values()){
            var response=handler.salesOrderConflict(new kz.rm.sales.SalesOrderConflictException(code,"private diagnostic"));
            assertThat(response.getStatusCode().value()).isEqualTo(409);
            assertThat(response.getBody().getProperties().get("code")).isEqualTo(code.name());
            assertThat(response.getBody().toString()).doesNotContain("private diagnostic");
            assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        }
        assertThat(handler.internal(new IllegalStateException("Confirmed order has inconsistent reservations"))
            .getStatusCode().value()).isEqualTo(500);
    }

    @Test void fxSellerConflictsAreTypedAndInvariantFailuresRemainInternal(){
        var handler=new RmHttpErrorHandler();
        for(var code:kz.rm.fx.FxSellerConflictException.Code.values()){
            var result=handler.fxSellerConflict(new kz.rm.fx.FxSellerConflictException(code));
            assertThat(result.getStatusCode().value()).isEqualTo(409);
            assertThat(result.getBody().getProperties().get("code")).isEqualTo(code.name());
            assertThat(result.getHeaders().getCacheControl()).isEqualTo("no-store");
        }
        for(String diagnostic:java.util.List.of("CUR_R2A_PRICE_REVISION_MISSING","CUR_R2A_STOREFRONT_MISSING","CUR_R2A_NO_PRICE_REVISION")){
            var internal=handler.internal(new IllegalStateException(diagnostic));
            assertThat(internal.getStatusCode().value()).isEqualTo(500);
            assertThat(internal.getBody().toString()).doesNotContain(diagnostic);
        }
    }

    @Test void fxGovernanceConflictsAreTypedAndInvariantFailuresRemainInternal(){
        var handler=new RmHttpErrorHandler();
        for(var code:kz.rm.fx.auto.FxAutoConflictException.Code.values()){
            var result=handler.fxAutoConflict(new kz.rm.fx.auto.FxAutoConflictException(code));
            assertThat(result.getStatusCode().value()).isEqualTo(409);
            assertThat(result.getBody().getProperties().get("code")).isEqualTo(code.name());
            assertThat(result.getHeaders().getCacheControl()).isEqualTo("no-store");
        }
        var internal=handler.internal(new IllegalStateException("FX_AUTO_SCOPE_PAYLOAD_MISMATCH"));
        assertThat(internal.getStatusCode().value()).isEqualTo(500);
        assertThat(internal.getBody().toString()).doesNotContain("FX_AUTO_SCOPE_PAYLOAD_MISMATCH");
    }

    @Test void qrProofRecordsRedactDiagnosticsWithoutChangingAccessor(){
        String secret="X".repeat(43);
        var preview=new kz.rm.sales.PickupHandoverController.Proof(secret);
        var complete=new kz.rm.sales.PickupHandoverController.Complete(secret,true,1L,"sample-key");
        var pickup=new kz.rm.sales.SalesPickupHandoverService.Issued(secret,java.time.Instant.EPOCH,1);
        var receive=new kz.rm.sales.WarehouseReturnController.Receive(1L,secret,"sample-key");
        var returned=new kz.rm.sales.SalesReturnReceptionProofService.Issued(secret,java.time.Instant.EPOCH,1);
        for(Object value:java.util.List.of(preview,complete,pickup,receive,returned))
            assertThat(value.toString()).contains("REDACTED").doesNotContain(secret);
        assertThat(java.util.List.of(preview.rawProof(),complete.rawProof(),pickup.rawProof(),receive.rawProof(),returned.rawProof()))
            .containsOnly(secret);
    }

    @Test void nativeAuthRateLimitContractMatchesSafeHandler() throws Exception {
        var result=new RmHttpErrorHandler().rateLimited(new kz.rm.iam.NativeRateLimitException());
        assertThat(result.getStatusCode().value()).isEqualTo(429);
        assertThat(result.getHeaders().getFirst("Retry-After")).isEqualTo("60");
        assertThat(result.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(result.getHeaders().getContentType()).isEqualTo(org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result.getBody().getProperties().get("code")).isEqualTo("AUTH_RATE_LIMITED");
        assertThat(result.getBody().getType().toString()).isEqualTo("urn:rm:problem:auth-rate-limited");
        var doc=new tools.jackson.databind.ObjectMapper().readTree(java.nio.file.Files.readString(
                java.nio.file.Path.of("docs/api/rm-native-auth-v1.openapi.json")));
        var expected=java.util.Set.of("login","registrations","registrations/verify",
                "password-reset-requests","password-reset-confirmations");
        for(String endpoint:expected){
            var op=doc.path("paths").path("/api/v1/iam/auth/"+endpoint).path("post");
            var limited=op.path("responses").path("429");
            assertThat(op.path("x-rm-contract-status").asText()).isEqualTo("SOURCE_RECONCILED_CANDIDATE");
            assertThat(limited.path("headers").path("Retry-After").path("schema").path("const").asText()).isEqualTo("60");
            assertThat(limited.path("headers").path("Cache-Control").path("schema").path("const").asText()).isEqualTo("no-store");
            assertThat(limited.path("content").path("application/problem+json").path("schema").path("$ref").asText())
                    .isEqualTo("#/components/schemas/AuthRateLimitProblem");
        }
        assertThat(doc.path("paths").path("/api/v1/iam/auth/logout").path("post").path("responses").has("429")).isFalse();
        assertThat(doc.path("paths").path("/api/v1/iam/auth/csrf").path("get").path("responses").has("429")).isFalse();
        var properties=doc.path("components").path("schemas").path("AuthRateLimitProblem").path("properties");
        assertThat(properties.path("status").path("const").asInt()).isEqualTo(result.getStatusCode().value());
        assertThat(properties.path("type").path("const").asText()).isEqualTo(result.getBody().getType().toString());
        assertThat(properties.path("code").path("const").asText()).isEqualTo(result.getBody().getProperties().get("code"));
    }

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
