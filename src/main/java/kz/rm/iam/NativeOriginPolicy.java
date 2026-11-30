package kz.rm.iam;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collections;
import java.util.List;

/** Exact configured browser origin, no Host/X-Forwarded-Host inference. */
final class NativeOriginPolicy {
    private final String allowed;
    NativeOriginPolicy(String allowed) {
        URI uri=URI.create(allowed);
        if(!"https".equals(uri.getScheme()) || uri.getHost()==null
                || uri.getRawUserInfo()!=null || uri.getRawQuery()!=null
                || uri.getRawFragment()!=null || !uri.getRawPath().isEmpty())
            throw new IllegalArgumentException("Native HTTP requires an exact HTTPS origin");
        this.allowed=allowed;
    }
    boolean permits(HttpServletRequest request) {
        List<String> origins=Collections.list(request.getHeaders("Origin"));
        boolean safe="GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
        if(origins.isEmpty())return safe;
        return origins.size()==1 && allowed.equals(origins.getFirst());
    }
}
