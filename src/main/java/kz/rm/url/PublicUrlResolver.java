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
        if (route == null || !route.matches("(?:/(?:[A-Za-z0-9_-]+|\\{[A-Za-z][A-Za-z0-9_]*\\}))+"))
            throw new IllegalArgumentException("Invalid RM route");
        long expected = route.chars().filter(ch -> ch == '{').count();
        if (variables == null || expected != variables.length)
            throw new IllegalArgumentException("RM route variable count mismatch");
        for (Object variable : variables) {
            if (variable == null || !variable.toString().matches("[A-Za-z0-9_.~:-]+")
                    || ".".equals(variable.toString()) || "..".equals(variable.toString()))
                throw new IllegalArgumentException("Invalid RM route variable");
        }
        return builder().path(route).encode().buildAndExpand(variables).toUri();
    }

    // Query values are data, not URI syntax. Encode each value before assembly.
    public URI resolveWithQuery(String route, java.util.Map<String,java.util.List<String>> query,
            Object... variables) {
        return withQuery(resolve(route,variables),query);
    }

    URI withQuery(URI resolved, java.util.Map<String,java.util.List<String>> query) {
        java.util.Objects.requireNonNull(query,"Query required");
        var builder=UriComponentsBuilder.fromUri(resolved);
        for(var entry:query.entrySet()){
            String name=entry.getKey();
            if(name==null || !name.matches("[A-Za-z][A-Za-z0-9_-]{0,63}")
                    || entry.getValue()==null || entry.getValue().isEmpty())
                throw new IllegalArgumentException("Invalid RM query parameter");
            for(String value:entry.getValue()){
                if(value==null || value.length()>4096 || value.chars().anyMatch(Character::isISOControl))
                    throw new IllegalArgumentException("Invalid RM query value");
                builder.queryParam(name,org.springframework.web.util.UriUtils.encode(value,java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        return builder.build(true).toUri();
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
