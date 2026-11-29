package kz.rm.iam;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Service;

/** Dedicated EVT audience/client; shares the existing cryptographic resolver.
 * Not a JwtDecoder bean, not a user token or an Intelligence token.
 */
@Service
@ConditionalOnProperty(name="rm.evt.worker-discovery.enabled",havingValue="true")
public class EvtServiceActorResolver {
    private final OidcServiceActorResolver delegate;
    @Autowired
    EvtServiceActorResolver(UserAccountRepository users,
            @Value("${rm.evt.worker-discovery.jwks-uri}") String jwks,
            @Value("${rm.evt.worker-discovery.issuer}") String issuer,
            @Value("${rm.evt.worker-discovery.audience}") String audience,
            @Value("${rm.evt.worker-discovery.client-id}") String client,
            @Value("${rm.security.oidc.audience:}") String userAudience,
            @Value("${rm.intelligence.scheduler.service-audience:}") String intAudience){
        this(OidcServiceActorResolver.verifiedDecoder(jwks,issuer,audience),users,audience,client);
        if(audience.equals(userAudience)||audience.equals(intAudience))
            throw new IllegalArgumentException("EVT_SERVICE_AUDIENCE_COLLISION");
    }
    EvtServiceActorResolver(JwtDecoder decoder,UserAccountRepository users,String audience,String client){
        this.delegate=new OidcServiceActorResolver(decoder,users,audience,client,VerifiedServiceActor.Purpose.EVT_DISCOVERY);
    }
    public VerifiedServiceActor resolve(String token){return delegate.resolve(token);}
}
