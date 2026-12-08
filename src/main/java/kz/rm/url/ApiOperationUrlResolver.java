package kz.rm.url;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Resolve an exact registered RM MVC operation; no public route-discovery endpoint.
 * Mapping presence is not authorization or production admission. */
@Component
public class ApiOperationUrlResolver {
    private static final Pattern VARIABLE=Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]*)}");
    private final PublicUrlResolver urls;
    private final ObjectProvider<RequestMappingHandlerMapping> mappings;

    public ApiOperationUrlResolver(PublicUrlResolver urls,
            @Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> mappings) {
        this.urls=urls;this.mappings=mappings;
    }

    public URI resolveWithQuery(RequestMethod method,String template,Map<String,?> variables,
            Map<String,java.util.List<String>> query) {
        return urls.withQuery(resolve(method,template,variables),query);
    }

    public URI resolve(RequestMethod method,String template,Map<String,?> variables) {
        Objects.requireNonNull(method,"HTTP method required");
        Objects.requireNonNull(variables,"Route variables required");
        if(template==null || !template.startsWith(ApiRoutes.API_V1+"/"))
            throw new IllegalArgumentException("RM API route required");
        boolean registered=mappings.getObject().getHandlerMethods().keySet().stream().anyMatch(info->
            info.getMethodsCondition().getMethods().contains(method) && info.getPatternValues().contains(template));
        if(!registered)throw new IllegalArgumentException("RM operation not registered");
        var matcher=VARIABLE.matcher(template);
        var names=new HashSet<String>();
        var values=new ArrayList<Object>();
        while(matcher.find()){
            String name=matcher.group(1);
            names.add(name);
            if(!variables.containsKey(name))throw new IllegalArgumentException("Missing route variable");
            values.add(variables.get(name));
        }
        if(!names.equals(variables.keySet()))throw new IllegalArgumentException("Unexpected route variable");
        return urls.resolve(template,values.toArray());
    }
}
