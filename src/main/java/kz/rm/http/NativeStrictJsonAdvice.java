package kz.rm.http;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.io.*;
import java.lang.reflect.Type;

/** Strict native record preflight only; never changes legacy/OIDC Jackson configuration.
 * Bounded replay preserves the application's configured message converter and Bean Validation.
 * No raw JSON is returned, logged or included in exception messages.
 */
@ControllerAdvice
public class NativeStrictJsonAdvice extends RequestBodyAdviceAdapter {
    static final int MAX_BODY_BYTES=64*1024;
    private final JsonMapper parser=JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    @Override
    public boolean supports(MethodParameter parameter,Type targetType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        return NativeHttpContracts.isNativeController(parameter.getContainingClass());
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage input,MethodParameter parameter,
            Type targetType,Class<? extends HttpMessageConverter<?>> converterType) throws IOException {
        byte[] bytes=input.getBody().readNBytes(MAX_BODY_BYTES+1);
        if(bytes.length>MAX_BODY_BYTES)throw invalid(input);
        try {
            validateRecord(parser.readTree(bytes),parameter.getParameterType());
        } catch(tools.jackson.core.JacksonException | IllegalArgumentException rejected) {
            throw invalid(input);
        }
        return new HttpInputMessage() {
            @Override public InputStream getBody(){return new ByteArrayInputStream(bytes);}
            @Override public HttpHeaders getHeaders(){return input.getHeaders();}
        };
    }

    private static HttpMessageNotReadableException invalid(HttpInputMessage input) {
        return new HttpMessageNotReadableException("Invalid native JSON request",input);
    }

    private static boolean canonicalUuid(JsonNode value){
        if(!value.isTextual())return false;
        try{return java.util.UUID.fromString(value.asText()).toString().equalsIgnoreCase(value.asText());}
        catch(IllegalArgumentException malformed){return false;}
    }
    private static boolean canonicalDate(JsonNode value){
        if(!value.isTextual())return false;
        try{return java.time.LocalDate.parse(value.asText()).toString().equals(value.asText());}
        catch(java.time.DateTimeException malformed){return false;}
    }

    static void validateRecord(JsonNode root,Class<?> type) {
        if(root==null || !root.isObject() || !type.isRecord())throw new IllegalArgumentException("Invalid request object");
        var fields=new java.util.HashMap<String,Class<?>>();
        for(var component:type.getRecordComponents())fields.put(component.getName(),component.getType());
        for(var entry:root.properties()) {
            Class<?> field=fields.get(entry.getKey());
            if(field==null)throw new IllegalArgumentException("Unknown request field");
            JsonNode value=entry.getValue();
            if(value.isNull()) {
                if(field.isPrimitive())throw new IllegalArgumentException("Null primitive");
                continue; // required fields remain Bean Validation's responsibility
            }
            boolean valid;
            if(field==java.util.UUID.class)valid=canonicalUuid(value);
            else if(field==java.time.LocalDate.class)valid=canonicalDate(value);
            else if(field==String.class || field.isEnum() || field==java.time.Instant.class)valid=value.isTextual();
            else if(field==Boolean.class || field==boolean.class)valid=value.isBoolean();
            else if(field==Long.class || field==long.class)valid=value.isIntegralNumber()&&value.canConvertToLong();
            else if(field==Integer.class || field==int.class)valid=value.isIntegralNumber()&&value.canConvertToInt();
            else if(field==java.math.BigDecimal.class)valid=value.isNumber();
            else if(field==java.util.List.class) {
                var component=java.util.Arrays.stream(type.getRecordComponents())
                        .filter(c->c.getName().equals(entry.getKey())).findFirst().orElseThrow();
                java.lang.reflect.Type elementType=component.getGenericType() instanceof java.lang.reflect.ParameterizedType generic
                        && generic.getActualTypeArguments().length==1 ? generic.getActualTypeArguments()[0]:null;
                boolean uuidList=elementType==java.util.UUID.class;
                boolean fxTargets=type==kz.rm.fx.auto.FxAutoGovernanceController.Draft.class
                        && entry.getKey().equals("targets")
                        && elementType==kz.rm.fx.auto.FxAutoGovernanceController.Target.class;
                boolean analyticalDates=(type==kz.rm.intelligence.IntelligenceController.PatternInput.class
                        ||type==kz.rm.intelligence.IntelligenceController.WindowInput.class
                        ||type==kz.rm.intelligence.IntelligenceController.DashboardInput.class)
                        && entry.getKey().equals("anchors") && elementType==java.time.LocalDate.class;
                boolean analyticalScopes=type==kz.rm.intelligence.IntelligenceController.DashboardInput.class
                        && entry.getKey().equals("scopes")
                        && elementType==kz.rm.intelligence.IntelligenceController.MetricInput.class;
                boolean manualLines=type==kz.rm.sales.SalesOrderController.ManualOrderRequest.class
                        && entry.getKey().equals("lines")
                        && elementType==kz.rm.sales.SalesOrderController.ManualLine.class;
                valid=(uuidList||fxTargets||analyticalDates||analyticalScopes||manualLines)&&value.isArray()&&value.size()<=(analyticalScopes?3:analyticalDates?12:100);
                if(valid)for(JsonNode element:value) {
                    if(fxTargets){validateRecord(element,kz.rm.fx.auto.FxAutoGovernanceController.Target.class);continue;}
                    if(analyticalScopes){validateRecord(element,kz.rm.intelligence.IntelligenceController.MetricInput.class);continue;}
                    if(manualLines){validateRecord(element,kz.rm.sales.SalesOrderController.ManualLine.class);continue;}
                    if(!(analyticalDates?canonicalDate(element):canonicalUuid(element))){valid=false;break;}
                }
            }
            else if(field.isRecord()) {validateRecord(value,field);valid=true;}
            else throw new IllegalArgumentException("Unqualified native DTO field type");
            if(!valid)throw new IllegalArgumentException("Invalid request field type");
            if(field.isEnum() && java.util.Arrays.stream(field.getEnumConstants())
                    .noneMatch(c->((Enum<?>)c).name().equals(value.asText())))
                throw new IllegalArgumentException("Invalid enumeration");
        }
    }
}
