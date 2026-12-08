package kz.rm.url;

import java.net.URI;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

@Component
public class PublicUrlResolver {
    private final RmUrlProperties properties;

    public PublicUrlResolver(RmUrlProperties properties) {
        this.properties = properties;
    }

    public URI baseUrl() {
        return builder().build().toUri();
    }

    public URI origin() {
        return URI.create(baseUrl().getScheme() + "://" + baseUrl().getRawAuthority());
    }

    public URI apiBaseUrl() {
        return resolve(ApiRoutes.API_V1);
    }

    public URI resolve(String route, Object... variables) {
        // Only application-owned route templates; never accept user-supplied URLs.
        if (route == null || !route.matches("/[A-Za-z0-9_{}-]+(?:/[A-Za-z0-9_{}-]+)*"))
            throw new IllegalArgumentException("Invalid RM route");
        for (Object variable : variables) {
            if (variable == null || !variable.toString().matches("[A-Za-z0-9_-]+"))
                throw new IllegalArgumentException("Invalid RM route variable");
        }
        return builder().path(route).encode().buildAndExpand(variables).toUri();
    }

    private UriComponentsBuilder builder() {
        var builder = UriComponentsBuilder.newInstance().scheme(properties.scheme())
            .host(properties.hostname()).path(properties.contextPath());
        if (!(properties.scheme().equals("https") && properties.port() == 443)
            && !(properties.scheme().equals("http") && properties.port() == 80))
            builder.port(properties.port());
        return builder;
    }
}
