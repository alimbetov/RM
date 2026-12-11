package kz.rm.url;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("rm.url")
public record RmUrlProperties(String scheme, String hostname, int port, String contextPath) {
    public RmUrlProperties {
        if (!"http".equals(scheme) && !"https".equals(scheme))
            throw new IllegalArgumentException("RM URL scheme must be http or https");
        if (hostname == null || hostname.length() > 253 ||
            !hostname.matches("(?i)[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*"))
            throw new IllegalArgumentException("Invalid RM hostname");
        hostname = hostname.toLowerCase(java.util.Locale.ROOT);
        if (port < 1 || port > 65535)
            throw new IllegalArgumentException("Invalid RM public port");
        contextPath = contextPath == null ? "" : contextPath;
        if (!contextPath.matches("(?:/[A-Za-z0-9_-]+)*"))
            throw new IllegalArgumentException("Invalid RM public context path");
    }
}
