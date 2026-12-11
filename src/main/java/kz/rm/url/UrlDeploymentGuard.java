package kz.rm.url;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/** Production naming is a deployment policy, not inferred from request headers. */
@Component
public final class UrlDeploymentGuard {
    public UrlDeploymentGuard(RmUrlProperties properties, PublicUrlResolver resolver, Environment environment,
            @Value("${rm.url.strict-deployment:false}") boolean strict,
            @Value("${rm.security.native.qualification-enabled:false}") boolean nativeEnabled,
            @Value("${rm.security.native.origin:}") String nativeOrigin) {
        if (nativeEnabled) canonicalNativeOrigin(resolver,nativeOrigin);
        if (strict || environment.acceptsProfiles(Profiles.of("prod","production")))
            validate(properties,resolver,nativeEnabled,nativeOrigin);
    }

    static void validate(RmUrlProperties p, PublicUrlResolver resolver, boolean nativeEnabled, String nativeOrigin) {
        String host = p.hostname().toLowerCase(java.util.Locale.ROOT);
        if (!"https".equals(p.scheme()) || !host.contains(".") || host.equals("localhost")
            || host.endsWith(".localhost") || host.matches("[0-9.]+"))
            throw new IllegalStateException("RM deployment requires HTTPS and a configured DNS hostname");
        if (nativeEnabled) canonicalNativeOrigin(resolver,nativeOrigin);
    }

    /** Legacy setting is a compatibility assertion only, never an alternate origin. */
    public static String canonicalNativeOrigin(PublicUrlResolver resolver,String legacyOrigin) {
        String canonical=resolver.origin().toString();
        if (!"https".equals(resolver.origin().getScheme()))
            throw new IllegalStateException("Native HTTP requires canonical HTTPS origin");
        if (legacyOrigin!=null && !legacyOrigin.isBlank() && !canonical.equals(legacyOrigin))
            throw new IllegalStateException("RM native origin must match the canonical deployment origin");
        return canonical;
    }
}
