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

/** Reserve the public namespace even with qualification switched off. */
@Configuration(proxyBeanMethods=false)
public class RmPublicStorefrontHttpSecurity {
    @Bean
    @Order(9)
    SecurityFilterChain publicStorefrontChain(HttpSecurity http,
            @Value("${rm.security.public-storefront.qualification-enabled:false}") boolean enabled) throws Exception {
        http.securityMatcher(ApiRoutes.STOREFRONT + "/**")
                .sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c->c.disable())
                .authorizeHttpRequests(a->{
                    if(enabled)a.requestMatchers(HttpMethod.GET,
                            ApiRoutes.STOREFRONT + ApiRoutes.PUBLIC_OFFER,
                            ApiRoutes.STOREFRONT + ApiRoutes.PUBLIC_IMAGE).permitAll();
                    a.anyRequest().denyAll();
                })
                .exceptionHandling(e->e
                    .authenticationEntryPoint((request,response,ex)->RmSecurityProblems.write(response,401,"ACCESS_DENIED"))
                    .accessDeniedHandler((request,response,ex)->RmSecurityProblems.write(response,403,"ACCESS_DENIED")));
        return http.build();
    }
}
