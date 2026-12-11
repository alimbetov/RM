package kz.rm.iam;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Non-live static frontend only. Never matches an API route. */
@Configuration(proxyBeanMethods=false)
@Profile("frontend-smoke & !prod & !production")
@ConditionalOnProperty(name="rm.url.strict-deployment", havingValue="false", matchIfMissing=true)
public class RmFrontendSmokeConfiguration implements WebMvcConfigurer {
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/app/").setViewName("forward:/app/index.html");
    }

    @Bean
    @Order(5)
    SecurityFilterChain rmFrontendSmokeChain(HttpSecurity http) throws Exception {
        http.securityMatcher("/app", "/app/**")
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(c -> c.disable())
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.GET, "/app/", "/app/index.html", "/app/assets/**").permitAll()
                .requestMatchers(HttpMethod.HEAD, "/app/", "/app/index.html", "/app/assets/**").permitAll()
                .anyRequest().denyAll());
        return http.build();
    }
}
