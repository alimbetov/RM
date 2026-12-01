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
 * Native namespace is closed by default; explicit routes are available only
 * in qualification mode. CSRF stays enabled even when OIDC is configured.
 * No JWT-to-cookie fallback, no servlet HttpSession, no production admission.
 */
@Configuration(proxyBeanMethods=false)
public class RmNativeHttpSecurity {
    @Bean
    CookieCsrfTokenRepository nativeCsrfRepository() {
        var csrf=CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrf.setCookieName("__Host-rm-csrf");
        csrf.setHeaderName("X-RM-CSRF");
        csrf.setCookieCustomizer(c->c.secure(true).path("/").sameSite("Strict"));
        return csrf;
    }

    @Bean
    @Order(10)
    SecurityFilterChain rmNativeReservedChain(HttpSecurity http,NativeSessionService sessions,
            CookieCsrfTokenRepository csrf,
            @org.springframework.beans.factory.annotation.Value("${rm.security.native.qualification-enabled:false}") boolean qualification,
            @org.springframework.beans.factory.annotation.Value("${rm.security.native.origin:}") String origin) throws Exception {
        http.securityMatcher("/api/v1/iam/**","/api/v1/tenants/*/iam/**","/api/v1/tenants/*/organization/**")
            .csrf(c->c.csrfTokenRepository(csrf)
                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
            .requestCache(c->c.disable())
            .sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a->{
                if(qualification) {
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/tenants/{tenantId}/organization/currency-policy","/api/v1/tenants/{tenantId}/organization/currency-policy/allowed").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/tenants/{tenantId}/organization/currency-policy/initialize").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/tenants/{tenantId}/organization/currency-policy/allowed/{currency}/{purpose}","/api/v1/tenants/{tenantId}/organization/currency-policy/pricing-anchors/{currency}").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/tenants/{tenantId}/organization/locations","/api/v1/tenants/{tenantId}/organization/locations/{locationId}").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/tenants/{tenantId}/organization/locations","/api/v1/tenants/{tenantId}/organization/locations/{locationId}/deactivate",
                        "/api/v1/tenants/{tenantId}/organization/locations/{locationId}/reactivate","/api/v1/tenants/{tenantId}/organization/locations/{locationId}/close").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/tenants/{tenantId}/organization/locations/{locationId}").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/iam/auth/csrf").permitAll();
                    a.requestMatchers(org.springframework.http.HttpMethod.GET,
                        "/api/v1/iam/me/sessions",
                        "/api/v1/iam/me/profile",
                        "/api/v1/iam/me/email-verification",
                        "/api/v1/iam/me/tenants",
                        "/api/v1/iam/me/global-roles",
                        "/api/v1/iam/me/invitations",
                        "/api/v1/tenants/{tenantId}/iam/me/access",
                        "/api/v1/tenants/{tenantId}/iam/me/roles",
                        "/api/v1/tenants/{tenantId}/iam/members",
                        "/api/v1/tenants/{tenantId}/iam/roles",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions",
                        "/api/v1/tenants/{tenantId}/iam/roles/assignments").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/iam/auth/registrations",
                        "/api/v1/iam/auth/registrations/verify",
                        "/api/v1/iam/auth/login",
                        "/api/v1/iam/auth/password-reset-requests",
                        "/api/v1/iam/auth/password-reset-confirmations",
                        "/api/v1/iam/auth/logout").permitAll();
                    a.requestMatchers(org.springframework.http.HttpMethod.POST,
                        "/api/v1/iam/me/password/change",
                        "/api/v1/iam/me/email-change-requests",
                        "/api/v1/iam/me/email-change-confirmations",
                        "/api/v1/iam/me/tenants/{tenantId}/select",
                        "/api/v1/iam/me/tenants",
                        "/api/v1/tenants/{tenantId}/iam/invitations",
                        "/api/v1/tenants/{tenantId}/iam/invitations/accept",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}/suspend",
                        "/api/v1/tenants/{tenantId}/iam/members/{userId}/restore",
                        "/api/v1/tenants/{tenantId}/iam/suspend",
                        "/api/v1/tenants/{tenantId}/iam/restore",
                        "/api/v1/tenants/{tenantId}/iam/roles",
                        "/api/v1/tenants/{tenantId}/iam/ownership-transfers",
                        "/api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}/accept").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.DELETE,
                        "/api/v1/iam/me/sessions/{sessionId}",
                        "/api/v1/iam/me/sessions",
                        "/api/v1/iam/me/email-change-requests",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions/{permission}",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/members/{userId}",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/own-working-role",
                        "/api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}",
                        "/api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff/{userId}").authenticated();
                    a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/iam/me/profile",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/active",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions/{permission}",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/members/{userId}",
                        "/api/v1/tenants/{tenantId}/iam/roles/{roleId}/own-working-role",
                        "/api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff/{userId}").authenticated();
                }
                a.anyRequest().denyAll();
            })
            .exceptionHandling(e->e
                .authenticationEntryPoint((request,response,ex)->RmSecurityProblems.write(response,401,"INVALID_SESSION"))
                .accessDeniedHandler((request,response,ex)->RmSecurityProblems.write(response,403,"ACCESS_DENIED")));
        if(qualification)http.addFilterBefore(new NativeCookieAuthenticationFilter(sessions,new NativeOriginPolicy(origin)),
                org.springframework.security.web.csrf.CsrfFilter.class);
        return http.build();
    }
}
