package kz.rm.security.kms;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Full maintenance must enable both rotation and migration together.
 * PostgreSQL scheduling uses the existing distributed key-row fence. */
@Component
public final class KmsDeploymentGuard {
    public KmsDeploymentGuard(
            @Value("${rm.kms.deployment.mode:multi-pod}") String mode,
            @Value("${rm.kms.rotation.enabled:false}") boolean rotationEnabled,
            @Value("${rm.kms.migration.enabled:false}") boolean migrationEnabled) {
        if (!"multi-pod".equals(mode) && !"single-jvm".equals(mode)) {
            throw new IllegalStateException("Unsupported RM-KMS deployment mode");
        }
        if (rotationEnabled != migrationEnabled) {
            throw new IllegalStateException(
                    "RM-KMS rotation and migration must be enabled together for distributed generation fencing");
        }
    }
}
