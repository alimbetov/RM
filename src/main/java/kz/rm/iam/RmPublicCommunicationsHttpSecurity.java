package kz.rm.iam;

import kz.rm.url.ApiRoutes;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/** Separate fail-closed capability namespace. Native IAM CSRF stays unchanged. */
@Configuration(proxyBeanMethods=false)
public class RmPublicCommunicationsHttpSecurity {
    @Bean
    @Order(8)
    SecurityFilterChain publicCommunicationsChain(HttpSecurity http,
            @Value("${rm.security.public-communications.qualification-enabled:false}") boolean enabled) throws Exception{
        http.securityMatcher(ApiRoutes.COMMUNICATIONS + "/**")
            .sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(c->c.disable())
            // RFC 8058 clients have no session or CSRF cookie; URL capability is authority.
            .csrf(c->c.ignoringRequestMatchers(ApiRoutes.COMMUNICATIONS + ApiRoutes.UNSUBSCRIBE,
                ApiRoutes.COMMUNICATIONS + ApiRoutes.PREFERENCES,
                ApiRoutes.COMMUNICATIONS + ApiRoutes.UNSUBSCRIBE_ALL))
            .authorizeHttpRequests(a->{
                if(enabled){
                    a.requestMatchers(HttpMethod.GET,ApiRoutes.COMMUNICATIONS + ApiRoutes.PREFERENCES).permitAll();
                    a.requestMatchers(HttpMethod.POST,
                        ApiRoutes.COMMUNICATIONS + ApiRoutes.UNSUBSCRIBE,
                        ApiRoutes.COMMUNICATIONS + ApiRoutes.PREFERENCES,
                        ApiRoutes.COMMUNICATIONS + ApiRoutes.UNSUBSCRIBE_ALL).permitAll();
                }
                a.anyRequest().denyAll();
            })
            .exceptionHandling(e->e
                .authenticationEntryPoint((request,response,ex)->RmSecurityProblems.write(response,401,"ACCESS_DENIED"))
                .accessDeniedHandler((request,response,ex)->RmSecurityProblems.write(response,403,"ACCESS_DENIED")));
        return http.build();
    }
}
