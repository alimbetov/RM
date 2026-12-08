package kz.rm.iam;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Service;

/** Dedicated signed workload audience/client, never a human principal. */
@Service
@ConditionalOnProperty(name="rm.reporting.worker.identity-enabled",havingValue="true")
public class ReportingServiceActorResolver {
    private final OidcServiceActorResolver delegate;
    @Autowired
    ReportingServiceActorResolver(UserAccountRepository users,
        @Value("${rm.reporting.worker.jwks-uri}") String jwks,
        @Value("${rm.reporting.worker.issuer}") String issuer,
        @Value("${rm.reporting.worker.audience}") String audience,
        @Value("${rm.reporting.worker.client-id}") String client,
        @Value("${rm.security.oidc.audience:}") String userAudience,
        @Value("${rm.intelligence.scheduler.service-audience:}") String intAudience,
        @Value("${rm.evt.worker-discovery.audience:}") String evtAudience){
        this(OidcServiceActorResolver.verifiedDecoder(jwks,issuer,audience),users,audience,client);
        if(audience.equals(userAudience)||audience.equals(intAudience)||audience.equals(evtAudience))
            throw new IllegalArgumentException("REPORT_WORKER_AUDIENCE_COLLISION");
    }
    ReportingServiceActorResolver(JwtDecoder decoder,UserAccountRepository users,String audience,String client){
        delegate=new OidcServiceActorResolver(decoder,users,audience,client,VerifiedServiceActor.Purpose.REPORT_EXECUTION);
    }
    public VerifiedServiceActor resolve(String token){return delegate.resolve(token);}
}
