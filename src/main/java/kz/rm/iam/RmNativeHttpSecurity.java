package kz.rm.iam;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * Native namespace is reserved and denied until an explicitly admitted HTTP
 * adapter is implemented. CSRF stays enabled even when OIDC is configured.
 * No JWT-to-cookie fallback, no servlet HttpSession, no public login yet.
 */
@Configuration(proxyBeanMethods=false)
public class RmNativeHttpSecurity {
    @Bean
    @Order(10)
    SecurityFilterChain rmNativeReservedChain(HttpSecurity http,NativeSessionService sessions,
            @org.springframework.beans.factory.annotation.Value("${rm.security.native.qualification-enabled:false}") boolean qualification,
            @org.springframework.beans.factory.annotation.Value("${rm.security.native.origin:}") String origin) throws Exception {
        var csrf=CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrf.setCookieName("__Host-rm-csrf");
        csrf.setHeaderName("X-RM-CSRF");
        csrf.setCookieCustomizer(c->c.secure(true).path("/").sameSite("Strict"));
        http.securityMatcher("/api/v1/iam/**","/api/v1/tenants/*/iam/**")
            .csrf(c->c.csrfTokenRepository(csrf)
                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
            .requestCache(c->c.disable())
            .sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a->a.anyRequest().denyAll())
            .exceptionHandling(e->e
                .authenticationEntryPoint((request,response,ex)->RmSecurityProblems.write(response,401,"INVALID_SESSION"))
                .accessDeniedHandler((request,response,ex)->RmSecurityProblems.write(response,403,"ACCESS_DENIED")));
        if(qualification)http.addFilterBefore(new NativeCookieAuthenticationFilter(sessions,new NativeOriginPolicy(origin)),
                org.springframework.security.web.csrf.CsrfFilter.class);
        return http.build();
    }
}
