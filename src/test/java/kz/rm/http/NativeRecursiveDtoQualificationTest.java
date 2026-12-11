package kz.rm.http;

import jakarta.validation.Valid;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;
import java.lang.reflect.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class NativeRecursiveDtoQualificationTest {
    private final JsonMapper parser=JsonMapper.builder().build();

    @Test void everyNativeRequestRecordHasSupportedRecursiveWireShape() throws Exception {
        var resolver=new org.springframework.core.io.support.PathMatchingResourcePatternResolver();
        var readers=new org.springframework.core.type.classreading.CachingMetadataReaderFactory(resolver);
        var roots=new HashSet<Class<?>>();
        int controllers=0;
        for(var resource:resolver.getResources("classpath*:kz/rm/**/*.class")){
            var metadata=readers.getMetadataReader(resource).getAnnotationMetadata();
            if(!metadata.hasAnnotation(RestController.class.getName()))continue;
            var type=Class.forName(metadata.getClassName(),false,getClass().getClassLoader());
            if(!NativeHttpContracts.isNativeController(type))continue;
            controllers++;
            for(var method:type.getDeclaredMethods())for(var param:method.getParameters()){
                if(!param.isAnnotationPresent(RequestBody.class))continue;
                assertThat(param.isAnnotationPresent(Valid.class)).as(method.toString()).isTrue();
                roots.add(param.getType());
            }
        }
        assertThat(controllers).isGreaterThan(50);
        assertThat(roots.size()).isGreaterThan(30);
        for(var type:roots){
            var sample=recordSample(type,new HashSet<>());
            assertThatCode(()->NativeStrictJsonAdvice.validateRecord(parser.readTree(parser.writeValueAsString(sample)),type))
                .as(type.getName()).doesNotThrowAnyException();
            var unknown=new LinkedHashMap<>(sample);unknown.put("unregisteredWireField",true);
            assertThatThrownBy(()->NativeStrictJsonAdvice.validateRecord(parser.readTree(parser.writeValueAsString(unknown)),type))
                .as(type.getName()).isInstanceOf(IllegalArgumentException.class);
        }
    }

    // Shape-only sample, not a valid business command or permission.
    private static Map<String,Object> recordSample(Class<?> type,Set<Class<?>> stack){
        assertThat(type.isRecord()).as(type.getName()).isTrue();
        assertThat(stack.add(type)).as("Recursive request DTO "+type.getName()).isTrue();
        try{
            var result=new LinkedHashMap<String,Object>();
            for(var field:type.getRecordComponents()){
                Class<?> c=field.getType();
                Object value;
                if(c.isRecord()){
                    assertThat(field.getAccessor().isAnnotationPresent(Valid.class)||
                        field.getAnnotatedType().isAnnotationPresent(Valid.class)).as(field.toString()).isTrue();
                    value=recordSample(c,stack);
                }else if(c==List.class){
                    assertThat(field.getGenericType()).isInstanceOf(ParameterizedType.class);
                    var generic=(ParameterizedType)field.getGenericType();
                    assertThat(generic.getActualTypeArguments()[0]).isInstanceOf(Class.class);
                    Class<?> element=(Class<?>)generic.getActualTypeArguments()[0];
                    if(element.isRecord()){
                        var annotated=(AnnotatedParameterizedType)field.getAnnotatedType();
                        assertThat(annotated.getAnnotatedActualTypeArguments()[0].isAnnotationPresent(Valid.class)||
                            field.getAccessor().isAnnotationPresent(Valid.class)).as(field.toString()).isTrue();
                    }
                    value=List.of(element.isRecord()?recordSample(element,stack):scalar(element));
                }else value=scalar(c);
                result.put(field.getName(),value);
            }
            return result;
        }finally{stack.remove(type);}
    }

    private static Object scalar(Class<?> c){
        if(c==String.class)return "sample";
        if(c==UUID.class)return "12345678-1234-4321-8123-123456789abc";
        if(c==java.time.LocalDate.class)return "2026-01-01";
        if(c==java.time.Instant.class)return "2026-01-01T00:00:00Z";
        if(c==boolean.class||c==Boolean.class)return true;
        if(c==int.class||c==Integer.class||c==long.class||c==Long.class)return 1;
        if(c==java.math.BigDecimal.class)return new java.math.BigDecimal("1.25");
        if(c.isEnum())return ((Enum<?>)c.getEnumConstants()[0]).name();
        throw new AssertionError("Unqualified input wire type "+c.getName());
    }

    @Test void manualOrderLinesAreStrictlyValidatedWithoutGenericListAdmission(){
        var type=kz.rm.sales.SalesOrderController.ManualOrderRequest.class;
        String line="{\"offerId\":\"12345678-1234-4321-8123-123456789abc\",\"quantity\":1,\"expectedOfferVersion\":0}";
        java.util.function.Function<String,String> body=lines->"{\"lines\":"+lines+"}";
        assertThatCode(()->NativeStrictJsonAdvice.validateRecord(parser.readTree(body.apply("["+line+"]")),type))
            .doesNotThrowAnyException();
        for(String invalid:List.of("{}", "[null]", "[1]", "[\""+UUID.randomUUID()+"\"]",
                "["+line.replace("\"quantity\":1","\"quantity\":\"1\"")+"]",
                "["+line.replace("\"quantity\":1","\"quantity\":1.5")+"]",
                "["+line.replace("\"expectedOfferVersion\":0","\"expectedOfferVersion\":\"0\"")+"]",
                "["+line.replace("\"quantity\":1","\"quantity\":2147483648")+"]",
                "["+line.replace("\"expectedOfferVersion\":0","\"expectedOfferVersion\":9223372036854775808")+"]",
                "["+line.replace("12345678-1234-4321-8123-123456789abc","1-1-1-1-1")+"]",
                "["+line.replace("\"quantity\":1","\"quantity\":1,\"unitPrice\":100")+"]",
                "["+String.join(",",java.util.Collections.nCopies(101,line))+"]")){
            assertThatThrownBy(()->NativeStrictJsonAdvice.validateRecord(parser.readTree(body.apply(invalid)),type))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test void evtRecipientWireArrayUsesBoundedCanonicalUuidList(){
        var type=kz.rm.evt.NativeEventPolicyController.Draft.class;
        String uuid="\"12345678-1234-4321-8123-123456789abc\"";
        java.util.function.Function<String,String> body=recipients->"{\"recipients\":"+recipients+
            ",\"body\":\"Native {{order.id}}\",\"eventKind\":\"ORDER_PLACED\"}";
        for(String valid:List.of("["+uuid+"]","["+uuid+","+uuid+"]"))
            assertThatCode(()->NativeStrictJsonAdvice.validateRecord(parser.readTree(body.apply(valid)),type))
                .doesNotThrowAnyException();
        for(String invalid:List.of("{}",uuid,"[null]","[1]","[\"1-1-1-1-1\"]",
                "["+String.join(",",Collections.nCopies(101,uuid))+"]"))
            assertThatThrownBy(()->NativeStrictJsonAdvice.validateRecord(parser.readTree(body.apply(invalid)),type))
                .isInstanceOf(IllegalArgumentException.class);
        var revision=kz.rm.evt.NativeEventPolicyController.Revision.class;
        assertThatThrownBy(()->NativeStrictJsonAdvice.validateRecord(
            parser.readTree("{\"expectedVersion\":0,\"draft\":"+body.apply("[null]")+"}"),revision))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void nestedAnalyticalDtoRejectsNonCanonicalAndUnknownValues(){
        String scope="{\"metric\":\"BOOKED_ORDERS\",\"calendarVersion\":1,\"period\":\"D\",\"anchor\":\"2026-01-01\",\"warehouses\":[]}";
        var type=kz.rm.intelligence.IntelligenceController.PatternInput.class;
        assertThatCode(()->NativeStrictJsonAdvice.validateRecord(parser.readTree("{\"scope\":"+scope+"}"),type))
            .doesNotThrowAnyException();
        for(String invalid:List.of(scope.replace("2026-01-01","2026-02-30"),
                scope.replace("\"warehouses\":[]","\"warehouses\":[],\"sku\":\"1-1-1-1-1\""),
                scope.replace("\"warehouses\":[]","\"warehouses\":[],\"unexpected\":true"),
                scope.replace("\"calendarVersion\":1","\"calendarVersion\":\"1\""))){
            assertThatThrownBy(()->NativeStrictJsonAdvice.validateRecord(parser.readTree("{\"scope\":"+invalid+"}"),type))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
