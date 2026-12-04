package kz.rm.http;

import org.springframework.core.ResolvableType;
import org.springframework.http.ResponseEntity;
import java.util.*;
import java.lang.reflect.*;
import tools.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Static inventory: findings require review, never evidence of an executed authorization check. */
final class NativeResponseExposureInventory {
    private NativeResponseExposureInventory(){}
    record Report(List<String> types,List<String> fields,List<String> findings,List<String> approvedFields,String status){}
    static Report inspect(Method method){
        return inspect(method,new ObjectMapper());
    }
    static Report inspect(Method method,ObjectMapper mapper){
        return inspect(method,mapper,"UNBOUND");
    }
    static Report inspect(Method method,ObjectMapper mapper,String route){
        var types=new TreeSet<String>();var fields=new TreeSet<String>();var findings=new TreeSet<String>();var approved=new TreeSet<String>();
        walk(ResolvableType.forMethodReturnType(method),"$",new HashSet<>(),types,fields,findings,mapper,route,approved);
        return new Report(List.copyOf(types),List.copyOf(fields),List.copyOf(findings),List.copyOf(approved),
            findings.isEmpty()?"STATIC_NO_FLAGS":"REVIEW_REQUIRED");
    }
    private static void walk(ResolvableType t,String path,Set<String> active,Set<String> types,
                             Set<String> fields,Set<String> findings,ObjectMapper mapper,String route,Set<String> approved){
        Class<?> c=t.resolve();
        if(c==null||c==Object.class){findings.add(path+": OPAQUE_TYPE "+t);return;}
        types.add(c.getName());
        if(c.isAnnotationPresent(jakarta.persistence.Entity.class)){
            findings.add(path+": JPA_ENTITY "+c.getName());return;
        }
        if(java.security.Key.class.isAssignableFrom(c)
            || c.getName().equals("kz.rm.security.kms.EncryptedValue")
            || c.getName().startsWith("kz.rm.security.kms.TenantKeyEntity")){
            findings.add(path+": CRYPTOGRAPHIC_MATERIAL "+c.getName());return;
        }
        if(c==Void.class||c==void.class||c.isPrimitive()||c.isEnum()||c==String.class||
            c==Boolean.class||c==Character.class||Number.class.isAssignableFrom(c)||c==UUID.class||
            c.getPackageName().equals("java.time"))return;
        if(c==byte[].class){findings.add(path+": BINARY_CONTRACT_REVIEW");return;}
        if(ResponseEntity.class.isAssignableFrom(c)||Optional.class.isAssignableFrom(c)){
            walk(t.getGeneric(0),path,active,types,fields,findings,mapper,route,approved);return;
        }
        if(Map.class.isAssignableFrom(c)){
            findings.add(path+": MAP_KEY_AND_VALUE_REVIEW");
            walk(t.as(Map.class).getGeneric(1),path+".*",active,types,fields,findings,mapper,route,approved);return;
        }
        if(Collection.class.isAssignableFrom(c)){
            walk(t.as(Collection.class).getGeneric(0),path+"[]",active,types,fields,findings,mapper,route,approved);return;
        }
        if(c.isArray()){walk(t.getComponentType(),path+"[]",active,types,fields,findings,mapper,route,approved);return;}
        if(!c.isRecord()){findings.add(path+": NON_RECORD_SERIALIZATION_REVIEW "+c.getName());return;}
        String marker=t.toString();
        if(active.size()>=16||!active.add(marker)){findings.add(path+": RECURSIVE_OR_DEPTH_LIMIT");return;}
        try{
            var declared=new TreeSet<String>();
            for(var component:c.getRecordComponents()){
                var property=component.getAccessor().getAnnotation(JsonProperty.class);
                declared.add(property!=null&&!property.value().isEmpty()?property.value():component.getName());
            }
            var config=mapper.serializationConfig();
            var introspector=config.classIntrospectorInstance().forOperation(config);
            var jacksonType=mapper.constructType(c);
            var annotations=introspector.introspectClassAnnotations(jacksonType);
            var bean=introspector.introspectForSerialization(jacksonType,annotations);
            if(bean.findAnyGetter()!=null||bean.findJsonValueAccessor()!=null
                ||annotations.hasAnnotation(tools.jackson.databind.annotation.JsonSerialize.class))
                findings.add(path+": CUSTOM_SERIALIZATION_REVIEW");
            for(var property:bean.findProperties()){
                if(!property.couldSerialize())continue;
                String name=property.getName();
                String p=path+"."+name;
                var member=property.getAccessor();
                if(member==null)continue;
                var annotation=member.getAnnotation(JsonProperty.class);
                if(!declared.contains(name)&&(annotation==null||annotation.value().isEmpty()))
                    findings.add(p+": ADDITIONAL_JACKSON_PROPERTY");
                if(member.hasAnnotation(com.fasterxml.jackson.annotation.JsonUnwrapped.class))
                    findings.add(p+": CUSTOM_SERIALIZATION_REVIEW");
                var type=member.getAnnotated() instanceof Method method
                    ? method.getGenericReturnType() : ((Field)member.getAnnotated()).getGenericType();
                fields.add(p+" : "+type.getTypeName());
                classify(name,p,findings,c,route,approved);
                walk(ResolvableType.forType(type,t),p,active,types,fields,findings,mapper,route,approved);
            }
        }finally{active.remove(marker);}
    }
    private static void classify(String name,String path,Set<String> findings,Class<?> dto,String route,Set<String> approved){
        String normalized=name.replaceAll("[^A-Za-z0-9]","").toLowerCase(Locale.ROOT);
        if(normalized.matches(".*(passwordhash|passworddigest|privatekey|keymaterial|sessiontokendigest|ciphertext|hmackey|rootkey|secretkey|credentialhash).*"))
            findings.add(path+": FORBIDDEN_SECRET_FIELD");
        else if(normalized.matches(".*(password|credential|privatekey|secret|ciphertext|envelope|hmac|token|rawproof|storagekey|storagepath|objectkey|keymaterial|keyslot|digest|sha256|email|phone|personnel|firstname|lastname|middlename).*"))
        {
            String purpose=NativeSensitiveExposurePolicy.purpose(route,dto,path);
            if(purpose==null)findings.add(path+": SENSITIVE_FIELD_REVIEW");
            else approved.add(path+" : "+dto.getName()+" : "+purpose);
        }
    }
}
