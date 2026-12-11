package kz.rm.http;

import jakarta.servlet.Filter;
import org.springframework.core.ResolvableType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;
import tools.jackson.databind.ObjectMapper;

import java.lang.annotation.Annotation;
import java.lang.reflect.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Test-only inventory from the existing application contexts. Never a diagnostic HTTP endpoint.
 * Captures actual MVC registration and first matching security chain for a synthetic path,
 * not a security decision, business execution or wire-serialization proof.
 */
public final class TechnicalInventoryRuntimeExport {
    private TechnicalInventoryRuntimeExport() {}
    private static final String[] FLAGS = {
        "rm.security.native.qualification-enabled", "rm.security.oidc.enabled",
        "rm.security.binary.qualification-enabled", "rm.security.public-storefront.qualification-enabled",
        "rm.security.public-communications.qualification-enabled",
        "rm.security.native.management-http-qualification-enabled",
        "rm.reporting.management.qualification-enabled", "rm.evt.management.qualification-enabled"
    };

    public static void export(WebApplicationContext context, String profile, Path output) throws Exception {
        var mapping=context.getBean("requestMappingHandlerMapping",RequestMappingHandlerMapping.class);
        var mapper=context.getBean(ObjectMapper.class);
        var graph=new TreeMap<String,Object>();
        var operations=new TreeMap<String,Object>();
        var flags=new TreeMap<String,Boolean>();
        for(String flag:FLAGS) flags.put(flag,context.getEnvironment().getProperty(flag,Boolean.class,false));
        Filter filter=context.getBean("springSecurityFilterChain",Filter.class);
        List<SecurityFilterChain> chains=filter instanceof FilterChainProxy proxy
            ? proxy.getFilterChains() : List.of();
        var chainNames=context.getBeansOfType(SecurityFilterChain.class);
        var chainInventory=new ArrayList<Object>();
        for(int index=0;index<chains.size();index++){
            var chain=chains.get(index);
            var names=chainNames.entrySet().stream().filter(e->e.getValue()==chain)
                .map(Map.Entry::getKey).sorted().toList();
            chainInventory.add(row("index",index,"beanNames",names,"filterTypes",
                chain.getFilters().stream().map(f->f.getClass().getName()).toList()));
        }
        for(var entry:mapping.getHandlerMethods().entrySet()){
            var info=entry.getKey();var handler=entry.getValue();var method=handler.getMethod();
            for(String path:info.getPatternValues()){
                if(!path.startsWith("/api/v1/"))continue;
                if(info.getMethodsCondition().getMethods().isEmpty())throw new IllegalStateException("Unbounded HTTP mapping "+path);
                for(var verb:info.getMethodsCondition().getMethods()){
                    String key=verb.name()+" "+path;
                    var params=new ArrayList<Object>();
                    for(int i=0;i<method.getParameterCount();i++){
                        Parameter param=method.getParameters()[i];
                        boolean body=param.isAnnotationPresent(RequestBody.class)||param.isAnnotationPresent(ModelAttribute.class)
                            ||param.isAnnotationPresent(RequestPart.class);
                        boolean wire=body||param.isAnnotationPresent(PathVariable.class)||param.isAnnotationPresent(RequestParam.class)
                            ||param.isAnnotationPresent(RequestHeader.class)||param.isAnnotationPresent(CookieValue.class);
                        var type=ResolvableType.forMethodParameter(method,i);
                        if(wire)visit(type,mapper,graph,new HashSet<>(),0);
                        params.add(row("name",param.getName(),"javaType",type.toString(),
                            "wireParameter",wire,"body",body,"annotations",metadata(param.getAnnotations()),
                            "typeUse",typeUse(param.getAnnotatedType())));
                    }
                    var result=ResolvableType.forMethodReturnType(method);
                    visit(result,mapper,graph,new HashSet<>(),0);
                    var value=row("controller",handler.getBeanType().getName(),"handler",method.getName(),
                        "signature",method.toGenericString(),"parameters",params,"returnType",result.toString(),
                        "consumes",info.getConsumesCondition().getConsumableMediaTypes().stream().map(Object::toString).sorted().toList(),
                        "produces",info.getProducesCondition().getProducibleMediaTypes().stream().map(Object::toString).sorted().toList(),
                        "mappingConditions",row("params",info.getParamsCondition().toString(),"headers",info.getHeadersCondition().toString()),
                        "security",match(context,chains,verb.name(),path),"wireEvidence","NOT_ASSERTED",
                        "ownerPolicy","NOT_ASSERTED","frontendEnabled",false);
                    if(operations.putIfAbsent(key,value)!=null)throw new IllegalStateException("Ambiguous inventory key "+key);
                }
            }
        }
        if(operations.isEmpty())throw new IllegalStateException("No RM runtime mappings");
        var document=row("schema","RM-TECHNICAL-INVENTORY-RUNTIME/1","context",profile,
            "flags",flags,"activeProfiles",Arrays.stream(context.getEnvironment().getActiveProfiles()).sorted().toList(),
            "routeCount",operations.size(),"typeCount",graph.size(),"operations",operations,"types",graph,
            "securityChains",chainInventory,"chainInspection",chains.isEmpty()?"UNAVAILABLE":"FIRST_MATCH_SAMPLE_ONLY",
            "sourceSha",gitHead(),"executionEvidence","NOT_ASSERTED","productionAdmission","HOLD");
        Files.createDirectories(output.getParent());
        Files.writeString(output,mapper.writerWithDefaultPrettyPrinter().writeValueAsString(document)+"\n");
    }

    // Only Git object identity; no environment dump, HTTP headers, real tokens or DTO values.
    private static String gitHead() throws Exception {
        var process=new ProcessBuilder("git","rev-parse","--verify","HEAD").redirectErrorStream(true).start();
        String value=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).trim();
        if(process.waitFor()!=0||!value.matches("[0-9a-f]{40}"))throw new IllegalStateException("Inventory requires pinned Git checkout");
        return value;
    }

    private static Map<String,Object> match(WebApplicationContext context,List<SecurityFilterChain> chains,String verb,String template){
        String path=template.replaceAll("\\{[^}]+\\}","12345678-1234-4321-8123-123456789abc");
        var request=new MockHttpServletRequest(context.getServletContext(),verb,path);
        request.setSecure(true);
        // Match the same application-path shape as a root-context MockMvc request.
        ServletRequestPathUtils.parseAndCache(request);
        var matching=new ArrayList<Integer>();
        for(int i=0;i<chains.size();i++)if(chains.get(i).matches(request))matching.add(i);
        return row("samplePath",path,"matchingChainIndexes",matching,
            "firstChainIndex",matching.isEmpty()?null:matching.getFirst(),
            "status",matching.isEmpty()?"CHAIN_REVIEW_REQUIRED":"FIRST_MATCH_SAMPLE_ONLY",
            "authorization","NOT_ASSERTED");
    }

    private static void visit(ResolvableType type,ObjectMapper mapper,Map<String,Object> graph,Set<String> active,int depth){
        String id=type.toString();
        if(graph.containsKey(id)||active.contains(id))return;
        Class<?> raw=type.resolve();
        if(depth>=24){graph.put(id,row("kind","DEPTH_LIMIT","review","REQUIRED"));return;}
        if(raw==null||raw==Object.class){graph.put(id,row("kind","OPAQUE","review","REQUIRED"));return;}
        active.add(id);
        try{
            var args=Arrays.stream(type.getGenerics()).map(ResolvableType::toString).toList();
            var node=row("javaClass",raw.getName(),"genericTypes",args,"wireEvidence","NOT_ASSERTED");
            graph.put(id,node);
            if(raw.isEnum()){
                node.put("kind","ENUM");node.put("javaConstants",Arrays.stream(raw.getEnumConstants()).map(e->((Enum<?>)e).name()).toList());
                node.put("enumWireReview","REQUIRED");return;
            }
            if(raw.isArray()){node.put("kind",raw==byte[].class?"BINARY":"ARRAY");node.put("component",type.getComponentType().toString());visit(type.getComponentType(),mapper,graph,active,depth+1);return;}
            if(raw.isPrimitive()||raw==Void.class||raw==String.class||raw==Boolean.class||raw==Character.class
                ||Number.class.isAssignableFrom(raw)||raw==UUID.class||raw.getPackageName().equals("java.time")){
                node.put("kind","SCALAR");return;
            }
            if(raw.isAnnotationPresent(jakarta.persistence.Entity.class)){node.put("kind","ENTITY_EXPOSURE_REVIEW");return;}
            for(var generic:type.getGenerics())visit(generic,mapper,graph,active,depth+1);
            if(!raw.getName().startsWith("kz.rm.")){
                node.put("kind","EXTERNAL_WRAPPER_OR_TYPE");node.put("wireShapeReview","REQUIRED");return;
            }
            if(!raw.isRecord()){node.put("kind","NON_RECORD_REVIEW");return;}
            node.put("kind","RECORD");
            var fields=new ArrayList<Object>();
            for(var component:raw.getRecordComponents()){
                var fieldType=ResolvableType.forType(component.getGenericType(),type);
                fields.add(row("name",component.getName(),"javaType",fieldType.toString(),
                    "annotations",metadata(component.getAccessor().getAnnotations()),
                    "typeUse",typeUse(component.getAnnotatedType())));
                visit(fieldType,mapper,graph,active,depth+1);
            }
            node.put("recordComponents",fields);
            // Same Jackson 3 introspection API used by NativeResponseExposureInventory.
            var config=mapper.serializationConfig();
            var introspector=config.classIntrospectorInstance().forOperation(config);
            var jacksonType=mapper.constructType(raw);
            var annotations=introspector.introspectClassAnnotations(jacksonType);
            var bean=introspector.introspectForSerialization(jacksonType,annotations);
            var wire=new TreeMap<String,Object>();
            for(var property:bean.findProperties()){
                if(!property.couldSerialize()||property.getAccessor()==null)continue;
                var member=property.getAccessor().getAnnotated();
                Type field=member instanceof Method m?m.getGenericReturnType():
                    member instanceof Field f?f.getGenericType():null;
                if(field==null)continue;
                var fieldType=ResolvableType.forType(field,type);
                wire.put(property.getName(),fieldType.toString());
                visit(fieldType,mapper,graph,active,depth+1);
            }
            node.put("jacksonSerializableProperties",wire);
            node.put("jacksonCustomShapeReview",bean.findAnyGetter()!=null||bean.findJsonValueAccessor()!=null
                ||annotations.hasAnnotation(tools.jackson.databind.annotation.JsonSerialize.class));
            node.put("deserializationEvidence","NOT_ASSERTED");
        }finally{active.remove(id);}
    }
    private static List<String> metadata(Annotation[] annotations){
        return Arrays.stream(annotations).filter(a->{
            String p=a.annotationType().getPackageName();
            return p.startsWith("jakarta.validation")||p.startsWith("com.fasterxml.jackson.annotation")
                ||p.equals("org.springframework.web.bind.annotation");
        }).map(Annotation::toString).sorted().toList();
    }
    private static Map<String,Object> typeUse(AnnotatedType type){
        var row=row("type",type.getType().getTypeName(),"annotations",metadata(type.getAnnotations()));
        if(type instanceof AnnotatedParameterizedType p)row.put("arguments",Arrays.stream(p.getAnnotatedActualTypeArguments()).map(TechnicalInventoryRuntimeExport::typeUse).toList());
        if(type instanceof AnnotatedArrayType a)row.put("component",typeUse(a.getAnnotatedGenericComponentType()));
        return row;
    }
    private static Map<String,Object> row(Object... pairs){
        var result=new LinkedHashMap<String,Object>();
        for(int i=0;i<pairs.length;i+=2)result.put((String)pairs[i],pairs[i+1]);
        return result;
    }
}
