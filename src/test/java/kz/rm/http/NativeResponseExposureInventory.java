package kz.rm.http;

import org.springframework.core.ResolvableType;
import org.springframework.http.ResponseEntity;
import java.util.*;
import java.lang.reflect.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Static inventory: findings require review, never evidence of an executed authorization check. */
final class NativeResponseExposureInventory {
    private NativeResponseExposureInventory(){}
    record Report(List<String> types,List<String> fields,List<String> findings,String status){}
    static Report inspect(Method method){
        var types=new TreeSet<String>();var fields=new TreeSet<String>();var findings=new TreeSet<String>();
        walk(ResolvableType.forMethodReturnType(method),"$",new HashSet<>(),types,fields,findings);
        return new Report(List.copyOf(types),List.copyOf(fields),List.copyOf(findings),
            findings.isEmpty()?"STATIC_NO_FLAGS":"REVIEW_REQUIRED");
    }
    private static void walk(ResolvableType t,String path,Set<String> active,Set<String> types,
                             Set<String> fields,Set<String> findings){
        Class<?> c=t.resolve();
        if(c==null||c==Object.class){findings.add(path+": OPAQUE_TYPE "+t);return;}
        types.add(c.getName());
        if(c.isAnnotationPresent(jakarta.persistence.Entity.class)){
            findings.add(path+": JPA_ENTITY "+c.getName());return;
        }
        if(c==Void.class||c==void.class||c.isPrimitive()||c.isEnum()||c==String.class||
            c==Boolean.class||c==Character.class||Number.class.isAssignableFrom(c)||c==UUID.class||
            c.getPackageName().equals("java.time"))return;
        if(c==byte[].class){findings.add(path+": BINARY_CONTRACT_REVIEW");return;}
        if(ResponseEntity.class.isAssignableFrom(c)||Optional.class.isAssignableFrom(c)){
            walk(t.getGeneric(0),path,active,types,fields,findings);return;
        }
        if(Map.class.isAssignableFrom(c)){
            findings.add(path+": MAP_KEY_AND_VALUE_REVIEW");
            walk(t.as(Map.class).getGeneric(1),path+".*",active,types,fields,findings);return;
        }
        if(Collection.class.isAssignableFrom(c)){
            walk(t.as(Collection.class).getGeneric(0),path+"[]",active,types,fields,findings);return;
        }
        if(c.isArray()){walk(t.getComponentType(),path+"[]",active,types,fields,findings);return;}
        if(!c.isRecord()){findings.add(path+": NON_RECORD_SERIALIZATION_REVIEW "+c.getName());return;}
        String marker=t.toString();
        if(active.size()>=16||!active.add(marker)){findings.add(path+": RECURSIVE_OR_DEPTH_LIMIT");return;}
        try{
            for(var component:c.getRecordComponents()){
                var accessor=component.getAccessor();
                var ignore=accessor.getAnnotation(JsonIgnore.class);
                var property=accessor.getAnnotation(JsonProperty.class);
                if(ignore!=null&&ignore.value()||property!=null&&property.access()==JsonProperty.Access.WRITE_ONLY)continue;
                String name=property!=null&&!property.value().isEmpty()?property.value():component.getName();
                String p=path+"."+name;
                fields.add(p+" : "+component.getGenericType().getTypeName());
                String normalized=name.replaceAll("[^A-Za-z0-9]","").toLowerCase(Locale.ROOT);
                if(normalized.matches(".*(password|credential|privatekey|secret|ciphertext|envelope|hmac|token|rawproof|storagekey|storagepath|objectkey|keymaterial|keyslot|digest|sha256|email|phone|personnel|firstname|lastname|middlename).*"))
                    findings.add(p+": SENSITIVE_FIELD_REVIEW");
                walk(ResolvableType.forType(component.getGenericType(),t),p,active,types,fields,findings);
            }
        }finally{active.remove(marker);}
    }
}
