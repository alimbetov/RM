package kz.rm.http;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.*;
import org.springframework.core.ResolvableType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.AnnotatedElement;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Test-only structural export. Never registers an endpoint or serializes live DTO
 * instances. Reviewed contracts take precedence over inferred schemas.
 */
public final class NativeOpenApiQualificationExport {
    private NativeOpenApiQualificationExport() {}
    private static final String REF="#/components/schemas/";
    private static final Set<String> VERBS=Set.of("GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS","TRACE");
    private static final Map<String,String> AUTH_STATUSES=Map.of(
        "POST /api/v1/iam/auth/registrations","202",
        "POST /api/v1/iam/auth/password-reset-requests","202",
        "POST /api/v1/iam/auth/registrations/verify","204",
        "POST /api/v1/iam/auth/password-reset-confirmations","204",
        "POST /api/v1/iam/auth/login","204",
        "POST /api/v1/iam/auth/logout","204");
    private static final Set<String> EMPTY_204=Set.of(
        "DELETE /api/v1/iam/me/email-change-requests",
        "DELETE /api/v1/iam/me/invitation-code",
        "DELETE /api/v1/iam/me/sessions",
        "DELETE /api/v1/iam/me/sessions/{sessionId}",
        "DELETE /api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}",
        "DELETE /api/v1/tenants/{tenantId}/iam/roles/{roleId}/members/{userId}",
        "DELETE /api/v1/tenants/{tenantId}/iam/roles/{roleId}/own-working-role",
        "DELETE /api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions/{permission}",
        "DELETE /api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff/{userId}",
        "POST /api/v1/iam/me/email-change-confirmations",
        "POST /api/v1/iam/me/password/change",
        "POST /api/v1/tenants/{tenantId}/iam/members/{userId}/restore",
        "POST /api/v1/tenants/{tenantId}/iam/members/{userId}/suspend",
        "POST /api/v1/tenants/{tenantId}/iam/restore",
        "POST /api/v1/tenants/{tenantId}/iam/suspend",
        "PUT /api/v1/tenants/{tenantId}/iam/roles/{roleId}/active",
        "PUT /api/v1/tenants/{tenantId}/iam/roles/{roleId}/members/{userId}",
        "PUT /api/v1/tenants/{tenantId}/iam/roles/{roleId}/own-working-role",
        "PUT /api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions/{permission}",
        "PUT /api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff/{userId}");
    private static final Set<String> NO_STORE_200=Set.of(
        "GET /api/v1/buyer/orders/by-qr/{publicRef}",
        "GET /api/v1/buyer/tenants/{tenantId}/orders/{orderId}/qr",
        "GET /api/v1/tenants/{tenantId}/iam/members/{userId}/personnel",
        "GET /api/v1/tenants/{tenantId}/sales/orders/by-qr/{publicRef}",
        "GET /api/v1/tenants/{tenantId}/sales/orders/{orderId}/qr",
        "POST /api/v1/buyer/orders/by-qr/{publicRef}/pickup-proof",
        "POST /api/v1/buyer/tenants/{tenantId}/orders/{orderId}/qr/rotate",
        "POST /api/v1/buyer/tenants/{tenantId}/returns/{returnId}/reception-proof",
        "POST /api/v1/iam/me/invitation-code",
        "POST /api/v1/tenants/{tenantId}/iam/invitations/redeem-code",
        "POST /api/v1/tenants/{tenantId}/iam/members/search",
        "POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/preview",
        "PUT /api/v1/tenants/{tenantId}/iam/members/{userId}/personnel");
    private static final Set<String> EMPTY_404=Set.of(
        "GET /api/v1/reference/fx/nbrk/{currency}",
        "GET /api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-link",
        "GET /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/current");
    private static final Set<String> CLEARS_SESSION=Set.of(
        "DELETE /api/v1/iam/me/sessions","POST /api/v1/iam/me/password/change",
        "POST /api/v1/iam/me/email-change-confirmations");
    // Audited portable subset observed in the previous exact-SHA export.
    // Fail closed to a Java extension for any future pattern not in this inventory.
    private static final Set<String> PORTABLE_PATTERNS=Set.of(
        "[A-Za-z0-9_-]{32}",
        "[A-Za-z0-9_-]{8,100}",
        "[A-Za-z0-9][A-Za-z0-9_.:-]{0,39}",
        "[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}",
        "[A-Z]{2}",
        "[A-Z]{3}",
        "[0-9]{9}",
        "[A-Z0-9][A-Z0-9_-]{0,39}",
        "ACTIVE|ARCHIVED",
        "[A-Za-z0-9][A-Za-z0-9_./-]{0,79}",
        "PERSON|COMPANY",
        "[0-9]{2}",
        "[0-9a-f]{64}",
        "[A-Za-z0-9_.:-]{1,100}",
        "[A-Z0-9_]{1,64}",
        "USD|EUR|CNY",
        "[A-Z][A-Z0-9_]{0,39}",
        "[A-Za-z0-9_-]{43}",
        "[A-Z][A-Z0-9_]{0,79}",
        "[A-Za-z0-9][A-Za-z0-9_-]{0,39}",
        "[A-Z][A-Z0-9_]{2,63}",
        "[A-Z_]{1,64}",
        "PLACED|CONFIRMED|PREPARING|READY_FOR_PICKUP|REVERSE_PICK_PENDING|OUT_FOR_DELIVERY|COMPLETED|CANCELLED|REJECTED",
        "[A-Z][A-Z0-9_]{1,39}",
        "[A-Za-z0-9_.:-]{1,40}",
        "[A-Za-z0-9][A-Za-z0-9_.:-]{0,119}",
        "[A-Za-z0-9][A-Za-z0-9_.:-]{0,89}",
        "[a-z0-9][a-z0-9-]{2,99}");
    private static Map<String,Object> obj(Object... pairs){
        Map<String,Object> result=new LinkedHashMap<>();
        for(int i=0;i<pairs.length;i+=2)result.put((String)pairs[i],pairs[i+1]);
        return result;
    }
    @SuppressWarnings("unchecked")
    private static Map<String,Object> map(Object value){
        if(!(value instanceof Map<?,?>))throw new IllegalStateException("Expected JSON object");
        return (Map<String,Object>)value;
    }
    private static void require(boolean condition,String message){
        if(!condition)throw new IllegalStateException(message);
    }

    public static void export(RequestMappingHandlerMapping mapping,Path output) throws Exception {
        export(mapping,output,new ObjectMapper());
    }
    public static void export(RequestMappingHandlerMapping mapping,Path output,ObjectMapper mapper) throws Exception {
        var frozen=new TreeMap<String,String>();
        try(var input=NativeOpenApiQualificationExport.class.getResourceAsStream("/contracts/native-v1.routes")){
            require(input!=null,"Missing Native route baseline");
            for(String line:new String(input.readAllBytes(),StandardCharsets.UTF_8).lines().toList()){
                int last=line.lastIndexOf(' ');
                String key=line.substring(0,last),mode=line.substring(last+1);
                require(Set.of("SESSION","CSRF_ONLY").contains(mode),"Unknown security mode "+line);
                require(frozen.put(key,mode)==null,"Duplicate frozen route "+key);
            }
        }
        var handlers=new TreeMap<String,HandlerMethod>();
        for(var entry:mapping.getHandlerMethods().entrySet()){
            if(!NativeHttpContracts.isNativeController(entry.getValue().getBeanType()))continue;
            require(!entry.getKey().getMethodsCondition().getMethods().isEmpty(),"Unbounded method");
            for(var method:entry.getKey().getMethodsCondition().getMethods())
                for(String path:entry.getKey().getPatternValues())
                    require(handlers.put(method.name()+" "+path,entry.getValue())==null,"Duplicate MVC route "+path);
        }
        require(handlers.keySet().equals(frozen.keySet()),"Native MVC/frozen route mismatch");

        var allowedExposure = new TreeSet<String>();
        try (var input = NativeOpenApiQualificationExport.class.getResourceAsStream("/contracts/native-v1.response-exposure")) {
            require(input != null, "Missing native response exposure baseline");
            for (String line : new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                if (line.isBlank() || line.startsWith("#")) continue;
                require(allowedExposure.add(line), "Duplicate reviewed response exposure " + line);
            }
        }
        var observedExposure = new TreeSet<String>();

        var reviewed=new TreeMap<String,Map<String,Object>>();
        var schemas=new TreeMap<String,Object>();
        for(String file:List.of("rm-native-commerce-v1.openapi.json","rm-native-foundation-v1.openapi.json",
                "rm-native-tasks-v1.openapi.json","rm-native-iam-lifecycle-v1.openapi.json","rm-native-crm-v1.openapi.json","rm-native-reporting-v1.openapi.json","rm-native-handover-v1.openapi.json","rm-native-returns-v1.openapi.json","rm-native-notifications-v1.openapi.json")){
            var doc=map(mapper.readValue(Files.readString(Path.of("docs/api",file)),Map.class));
            for(var e:map(map(doc.get("components")).get("schemas")).entrySet()){
                Object old=schemas.putIfAbsent(e.getKey(),e.getValue());
                require(old==null||old.equals(e.getValue()),"Reviewed schema collision "+e.getKey());
            }
            for(var path:map(doc.get("paths")).entrySet())
                for(var operation:map(path.getValue()).entrySet()){
                    String key=operation.getKey().toUpperCase(Locale.ROOT)+" "+path.getKey();
                    require(frozen.containsKey(key),"Reviewed route absent from baseline "+key);
                    require(reviewed.put(key,map(operation.getValue()))==null,"Duplicate reviewed route "+key);
                }
        }
        var statusInventory=new TreeSet<String>();
        statusInventory.addAll(EMPTY_204);statusInventory.addAll(NO_STORE_200);statusInventory.addAll(EMPTY_404);
        statusInventory.addAll(AUTH_STATUSES.keySet());
        statusInventory.addAll(IAM_RATE_LIMITED);statusInventory.addAll(IAM_LIFECYCLE_CONFLICT);
        require(frozen.keySet().containsAll(COMMERCE_EVIDENCE.keySet()),"Stale commerce evidence routes");
        require(frozen.keySet().containsAll(statusInventory),"Stale explicit status inventory");
        var paths=new TreeMap<String,Object>();
        var ids=new HashSet<String>();
        var review=new TreeMap<String,Object>();
        var reconciliation=new TreeMap<String,Object>();
        // Keep newly authored candidates separate from previously reviewed contracts.
        // This crosswalk measures binding/status/field drift; it does not grant reviewed status.
        var sourceCandidates=new TreeMap<String,Map<String,Object>>();
        var candidateSchemas=new TreeMap<String,Map<String,Object>>();
        for(String file:List.of("rm-native-auth-v1.openapi.json","rm-native-reference-settings-v1.openapi.json",
                "rm-native-iam-access-v1.openapi.json","rm-native-intelligence-v1.openapi.json")){
            var doc=map(mapper.readValue(Files.readString(Path.of("docs/api",file)),Map.class));
            var definitions=map(map(doc.get("components")).get("schemas"));
            for(var pathEntry:map(doc.get("paths")).entrySet())for(var method:map(pathEntry.getValue()).entrySet()){
                String candidateKey=method.getKey().toUpperCase(Locale.ROOT)+" "+pathEntry.getKey();
                require(frozen.containsKey(candidateKey),"Candidate absent from Native inventory "+candidateKey);
                require(!reviewed.containsKey(candidateKey),"Candidate collides with reviewed contract "+candidateKey);
                var candidate=map(method.getValue());
                // Only these three existing analytical reads have been explicitly reviewed.
                // The rest of the Intelligence candidate document stays in the candidate gate.
                if(file.equals("rm-native-intelligence-v1.openapi.json")&&reviewedMetric(candidateKey)){
                    require("REVIEWED_DOCUMENT".equals(candidate.get("x-rm-contract-status")),
                        "Missing reviewed analytical contract "+candidateKey);
                    for(var definition:definitions.entrySet()){
                        Object old=schemas.putIfAbsent(definition.getKey(),definition.getValue());
                        require(old==null||old.equals(definition.getValue()),"Analytical schema collision "+definition.getKey());
                    }
                    require(reviewed.put(candidateKey,candidate)==null,"Duplicate reviewed analytical route "+candidateKey);
                    continue;
                }
                require("SOURCE_RECONCILED_CANDIDATE".equals(candidate.get("x-rm-contract-status")),"Unexpected candidate status "+candidateKey);
                require(sourceCandidates.put(candidateKey,candidate)==null,"Duplicate candidate "+candidateKey);
                candidateSchemas.put(candidateKey,definitions);
            }
        }
        var candidateReconciliation=new TreeMap<String,Object>();
        for(var e:handlers.entrySet()){
            String key=e.getKey(),verb=key.substring(0,key.indexOf(' ')),path=key.substring(key.indexOf(' ')+1);
            require(VERBS.contains(verb),"Unsupported HTTP method "+verb);
            var gaps=new TreeSet<String>();
            var inferred=operation(key,verb,path,e.getValue(),frozen.get(key),gaps);
            if(sourceCandidates.containsKey(key)){
                var candidate=sourceCandidates.get(key);
                var differences=new TreeSet<String>();
                if(!taskBindingKeys(candidate).equals(taskBindingKeys(inferred)))differences.add("PATH_QUERY_BINDING");
                if(!Objects.equals(candidate.getOrDefault("security",List.of(obj("nativeSession",List.of()))),
                    inferred.getOrDefault("security",List.of(obj("nativeSession",List.of())))))differences.add("ADMISSION");
                if(candidate.containsKey("requestBody")!=inferred.containsKey("requestBody"))differences.add("REQUEST_BODY_PRESENCE");
                else if(inferred.containsKey("requestBody")){
                    var declared=map(candidate.get("requestBody"));
                    var actual=map(inferred.get("requestBody"));
                    if(!Objects.equals(declared.get("required"),actual.get("required")))differences.add("REQUEST_BODY_REQUIRED");
                    compareCandidateShape(crmJsonSchema(declared),crmJsonSchema(actual),candidateSchemas.get(key),"request",differences);
                }
                var inferredResponses=map(inferred.get("responses"));
                var declaredResponses=map(candidate.get("responses"));
                var success=inferredResponses.keySet().stream().filter(s->s.startsWith("2")).findFirst().orElseThrow();
                if(!declaredResponses.containsKey(success))differences.add("SUCCESS_STATUS:"+success);
                else {
                    var declared=map(declaredResponses.get(success));
                    var actual=map(inferredResponses.get(success));
                    if(declared.containsKey("content")!=actual.containsKey("content"))differences.add("RESPONSE_BODY_PRESENCE");
                    else if(actual.containsKey("content"))compareCandidateShape(crmJsonSchema(declared),crmJsonSchema(actual),
                        candidateSchemas.get(key),"response",differences);
                }
                candidateReconciliation.put(key,obj("status",differences.isEmpty()?"STRUCTURAL_MATCH":"NEEDS_REWORK",
                    "differences",differences,"runtimeWireAcceptance","OPEN"));
            }
            var manual=reviewed.get(key);
            Map<String,Object> op=manual==null?inferred:new LinkedHashMap<>(manual);
            if(manual!=null){
                require(frozen.get(key).equals("SESSION"),"Reviewed security needs explicit reconciliation "+key);
                require(!manual.containsKey("security")||manual.get("security").equals(List.of(obj("nativeSession",List.of()))),
                    "Reviewed session override mismatch "+key);
            }
            if(reviewedMetric(key)){
                require(manual!=null,"Missing reviewed analytical operation "+key);
                // Expand the local schema refs for recursive field, requiredness, enum and format checks.
                // Retain the authored refs in the actual exported document.
                verifyCrmContract(key,map(expandReviewedRefs(manual,schemas,new HashSet<>())),inferred);
                require(manual.containsKey("x-rm-domain-admission"),"Missing analytical permission scope "+key);
            }
            if(Set.of("TaskController","TaskCrmController","TaskManagementController","TaskReadModelController","TaskResponsibilityController")
                    .contains(e.getValue().getBeanType().getSimpleName())){
                require(manual!=null,"Missing reviewed Tasks contract "+key);
                require(taskBindingKeys(manual).equals(taskBindingKeys(inferred)),"Tasks binding drift "+key);
                require(manual.containsKey("requestBody")==inferred.containsKey("requestBody"),"Tasks request body drift "+key);
                if(manual.containsKey("requestBody")){
                    var m=map(manual.get("requestBody"));var i=map(inferred.get("requestBody"));
                    require(Objects.equals(m.get("required"),i.get("required")),"Tasks request required drift "+key);
                    var request=crmJsonSchema(m);
                    if(request.containsKey("$ref"))request=map(schemas.get(((String)request.get("$ref")).substring(REF.length())));
                    verifyCrmShape(request,crmJsonSchema(i),key+" request",true);
                    require(map(manual.get("responses")).containsKey("409"),"Missing Tasks conflict "+key);
                }
                var responses=map(manual.get("responses"));
                require(responses.containsKey("200"),"Missing Tasks success "+key);
                for(String status:List.of("400","401","403","503","default"))
                    require(map(map(responses.get(status)).get("content")).containsKey("application/problem+json"),"Tasks problem response missing "+key+" "+status);
            }
            if(Set.of("CrmCustomerController","CrmContactController","CrmBuyerLinkController","BuyerCrmLinkController",
                    "CrmCategoryController","CrmContractController","CrmInteractionController")
                    .contains(e.getValue().getBeanType().getSimpleName())){
                require(manual!=null,"Missing reviewed CRM contract "+key);
                verifyCrmContract(key,manual,inferred);
            }
            if(Set.of("PackagingCatalogController","SellerPackagingController","BuyerPackagingController")
                    .contains(e.getValue().getBeanType().getSimpleName())){
                require(manual!=null,"Missing reviewed Packaging contract "+key);
                verifyCrmContract(key,manual,inferred);
            }
            if(Set.of("BuyerOrderQrController","SellerOrderQrController").contains(e.getValue().getBeanType().getSimpleName())){
                require(manual!=null,"Missing reviewed Order QR contract "+key);
                verifyCrmContract(key,manual,inferred);
            }
            if("NativeNotificationController".equals(e.getValue().getBeanType().getSimpleName())){
                require(manual!=null,"Missing reviewed Notification contract "+key);
                verifyCrmContract(key,manual,inferred);
                var success=map(map(manual.get("responses")).get("200"));
                var result=crmJsonSchema(success);
                if(key.equals("GET /api/v1/tenants/{tenantId}/notifications"))
                    result=map(map(map(result.get("properties")).get("items")).get("items"));
                if(key.equals("GET /api/v1/tenants/{tenantId}/notifications")
                    ||key.equals("GET /api/v1/tenants/{tenantId}/notifications/{notificationId}")){
                    var readAt=map(map(result.get("properties")).get("readAt"));
                    require(readAt.get("anyOf") instanceof List<?> alternatives
                        && alternatives.stream().map(NativeOpenApiQualificationExport::map)
                            .anyMatch(a->"null".equals(a.get("type"))),
                        "Notification readAt must admit unread null "+key);
                }
                require("no-store".equals(map(map(map(success.get("headers")).get("Cache-Control")).get("schema")).get("const")),
                    "Notification response must be no-store "+key);
            }
            if("InventoryStockController".equals(e.getValue().getBeanType().getSimpleName())){
                require(manual!=null,"Missing reviewed Inventory stock contract "+key);
                verifyCrmContract(key,manual,inferred);
            }
            if(Set.of("BuyerReturnController","SellerReturnController","WarehouseReturnController")
                    .contains(e.getValue().getBeanType().getSimpleName())){
                require(manual!=null,"Missing reviewed Returns contract "+key);
                verifyCrmContract(key,manual,inferred);
                require(map(manual.get("responses")).containsKey("409"),"Missing Returns conflict "+key);
                require(manual.containsKey("x-rm-domain-admission"),"Missing Returns service admission "+key);
            }
            if(Set.of("PickupHandoverController","BuyerPickupController","PickupRecoveryController")
                    .contains(e.getValue().getBeanType().getSimpleName())){
                require(manual!=null,"Missing reviewed Handover contract "+key);
                // Same record-shape and transport parity checks as the reviewed CRM document.
                verifyCrmContract(key,manual,inferred);
                require(map(manual.get("responses")).containsKey("409"),"Missing Handover conflict "+key);
                require(manual.containsKey("x-rm-domain-admission"),"Missing Handover service admission "+key);
            }
            require(ids.add((String)op.get("operationId")),"Duplicate operationId "+key);
            op.put("x-rm-contract-status",manual==null?"STRUCTURAL_DRAFT":"REVIEWED_DOCUMENT");
            op.put("x-rm-admission",frozen.get(key));
            if(!Set.of("GET","HEAD","OPTIONS","TRACE").contains(verb)){
                // Reviewed definitions also need the same cookie/header pair.
                @SuppressWarnings("unchecked")
                var parameters=new ArrayList<Map<String,Object>>((List<Map<String,Object>>)op.getOrDefault("parameters",List.of()));
                addHeader(parameters,"X-RM-CSRF",obj("type","string"));
                addHeader(parameters,"Origin",obj("type","string","format","uri"));
                if(parameters.stream().noneMatch(p->"cookie".equals(p.get("in"))&&"__Host-rm-csrf".equals(p.get("name"))))
                    parameters.add(obj("name","__Host-rm-csrf","in","cookie","required",true,"schema",obj("type","string")));
                op.put("parameters",parameters);
            }
            if(op.containsKey("requestBody") && map(map(op.get("requestBody")).get("content")).containsKey("application/json")){
                var body=map(op.get("requestBody"));
                body.put("x-rm-max-body-bytes",NativeStrictJsonAdvice.MAX_BODY_BYTES);
                body.put("x-rm-json-duplicate-keys","REJECT");
                body.put("x-rm-json-trailing-tokens","REJECT");
                if(manual!=null){
                    var requestSchema=map(map(map(body.get("content")).get("application/json")).get("schema"));
                    var definition=requestSchema.containsKey("$ref")
                        ?map(schemas.get(((String)requestSchema.get("$ref")).substring(REF.length()))):requestSchema;
                    definition.put("additionalProperties",false);
                }
            }
            var responses=map(op.get("responses"));
            // Common filter outcomes apply independently of service-level errors.
            for(String status:List.of("401","403")){
                responses.putIfAbsent(status,obj("description","Native security admission rejected",
                    "content",obj("application/problem+json",obj("schema",obj("$ref",REF+"Problem")))));
            }
            if(frozen.get(key).equals("SESSION")){
                responses.putIfAbsent("503",obj("description","Native authentication unavailable",
                    "content",obj("application/problem+json",obj("schema",obj("$ref",REF+"Problem")))));
                var unavailable=map(responses.get("503"));
                var headers=map(unavailable.computeIfAbsent("headers",h->obj()));
                headers.put("Retry-After",obj("schema",obj("type","string","const","60")));
            }
            // Analytical requests reject invalid DTOs and owner query parameters.
            // Keep explicit 400 separate from the generic unreviewed default.
            if(List.of("POST /api/v1/tenants/{tenantId}/intelligence/metrics/query",
                    "POST /api/v1/tenants/{tenantId}/intelligence/metrics/window",
                    "POST /api/v1/tenants/{tenantId}/intelligence/metrics/dashboard").contains(key)){
                responses.putIfAbsent("400",obj("description","Invalid analytical request, scope or period",
                    "content",obj("application/problem+json",obj("schema",obj("$ref",REF+"Problem")))));
            }
            // Explicit IAM admission outcomes, independent of structural DTO inference.
            if(key.contains("/iam/")){
                if(op.containsKey("requestBody"))iamProblem(responses,"400","Invalid request or proof");
                if(IAM_RATE_LIMITED.contains(key)){
                    iamProblem(responses,"429","Authentication attempt budget exhausted");
                    retryAfter(responses,"429");
                    iamProblem(responses,"503","Authentication or credential processing unavailable");
                    retryAfter(responses,"503");
                }
                if(key.equals("GET /api/v1/iam/me/profile"))
                    iamProblem(responses,"404","PROFILE_NOT_PROVISIONED; initialize with PUT expectedVersion=0");
                if(key.equals("POST /api/v1/tenants/{tenantId}/iam/roles"))
                    iamProblem(responses,"409","IAM_ROLE_CODE_CONFLICT");
                if(key.equals("GET /api/v1/tenants/{tenantId}/iam/members/{userId}/personnel")||key.equals("PUT /api/v1/tenants/{tenantId}/iam/members/{userId}/personnel")||key.equals("GET /api/v1/tenants/{tenantId}/iam/members/{userId}")
                    ||key.equals("GET /api/v1/tenants/{tenantId}/iam/members/{userId}/effective-access"))
                    iamProblem(responses,"404","Tenant member or personnel profile not found");
                if(key.equals("PUT /api/v1/tenants/{tenantId}/iam/members/{userId}/personnel"))
                    iamProblem(responses,"409","Personnel version or employee number conflict");
                if(IAM_LIFECYCLE_CONFLICT.contains(key))
                    iamProblem(responses,"409","IAM lifecycle conflict; inspect Problem.code");
            }
            if(key.equals("PUT /api/v1/tenants/{tenantId}/employees/{userId}/manager")||key.equals("DELETE /api/v1/tenants/{tenantId}/employees/{userId}/manager")){
                iamProblem(responses,"409","REPORTING_VERSION_CONFLICT or REPORTING_CYCLE");
                iamProblem(responses,"400","Invalid reporting line input");
            }
            for(Object response:responses.values()){
                var responseObject=map(response);
                var headers=map(responseObject.computeIfAbsent("headers",h->obj()));
                headers.put("Cache-Control",obj("schema",obj("type","string","const","no-store")));
            }
            if(manual==null){
                gaps.add("Service invariants, nullability, errors and JSON serialization require semantic review");
                op.put("x-rm-review-gaps",List.copyOf(gaps));
                review.put(key,List.copyOf(gaps));
            }
            var handler=e.getValue();
            var requestTypes=Arrays.stream(handler.getMethod().getParameters())
                .filter(p->p.isAnnotationPresent(RequestBody.class)||p.isAnnotationPresent(RequestPart.class)||p.isAnnotationPresent(ModelAttribute.class))
                .map(p->p.getParameterizedType().getTypeName()).toList();
            reconciliation.put(key,obj("controller",handler.getBeanType().getName(),
                "handler",handler.getMethod().getName(),"requestDtoTypes",requestTypes,
                "returnType",handler.getMethod().getGenericReturnType().getTypeName(),
                "operationId",op.get("operationId"),"contractStatus",op.get("x-rm-contract-status"),
                "transportAdmission",frozen.get(key),"businessOperationEvidence","OPEN",
                "serviceEvidence","OPEN","domainPermissionEvidence","OPEN",
                "positiveJourneyEvidence","OPEN","exactShaBusinessQualification","NOT_ASSERTED"));
            var exposure=NativeResponseExposureInventory.inspect(handler.getMethod(),mapper,key);
            var exposureRow=map(reconciliation.get(key));
            exposureRow.put("responseTypes",exposure.types());
            exposureRow.put("responseFields",exposure.fields());
            exposureRow.put("responseExposureFindings",exposure.findings());
            exposureRow.put("responseExposureStatus",exposure.status());
            exposureRow.put("contextualExposureApprovals",exposure.approvedFields());
            for (String finding : exposure.findings()) {
                require(finding.endsWith(": SENSITIVE_FIELD_REVIEW") || finding.endsWith(": BINARY_CONTRACT_REVIEW"),
                    "Unsupported native response exposure " + key + " | " + finding);
                observedExposure.add(key + " | " + finding);
            }
            exposureRow.put("tenantScopeEvidence","OPEN");
            exposureRow.put("objectScopeEvidence","OPEN");
            exposureRow.put("negativeDomainEvidence","OPEN");
            exposureRow.put("revocationEvidence","OPEN");
            if (OWNER_MEMBER_READS.contains(key)) {
                exposureRow.put("tenantScopeEvidence", OWNER_TRANSFER_TEST + " — foreign tenant owner denied");
                exposureRow.put("objectScopeEvidence", OWNER_TRANSFER_TEST + " — member from another tenant denied");
                exposureRow.put("negativeDomainEvidence", OWNER_TRANSFER_TEST + " — same-tenant employee denied");
                exposureRow.put("revocationEvidence", OWNER_TRANSFER_TEST + " — former owner denied with the same session");
            }
            exposureRow.put("runtimeSerializationEvidence","NOT_ASSERTED");
            // Preserve controller findings even if an individual method is reviewed.
            var controllerAudit=handler.getBeanType().getAnnotation(BusinessApiAudit.class);
            var methodAudit=handler.getMethod().getAnnotation(BusinessApiAudit.class);
            var findings=new TreeSet<String>();var journeys=new TreeSet<String>();
            boolean needsRework=false,sourceReviewed=false;
            for(var annotation:Arrays.asList(controllerAudit,methodAudit)){
                if(annotation==null)continue;
                findings.addAll(Arrays.asList(annotation.findings()));
                journeys.addAll(Arrays.asList(annotation.journeys()));
                needsRework|=annotation.status()==BusinessApiAudit.Status.NEEDS_REWORK;
                sourceReviewed|=annotation.status()==BusinessApiAudit.Status.SOURCE_REVIEWED;
            }
            require(!needsRework||!findings.isEmpty(),"Audit finding missing "+key);
            exposureRow.put("businessApiAuditStatus",needsRework?"NEEDS_REWORK":sourceReviewed?"SOURCE_REVIEWED":"NOT_AUDITED");
            exposureRow.put("businessApiAuditFindings",List.copyOf(findings));
            exposureRow.put("businessApiAuditJourneys",List.copyOf(journeys));
            exposureRow.put("businessApiAuditExecution","NOT_ASSERTED");
            var evidence=IAM_SELF_EVIDENCE.get(key);
            if(evidence==null)evidence=COMMERCE_EVIDENCE.get(key);
            if(evidence!=null){
                var row=map(reconciliation.get(key));
                row.put("businessOperationEvidence",evidence.operation());
                row.put("serviceEvidence",evidence.service());
                row.put("domainPermissionEvidence",evidence.admission());
                row.put("positiveJourneyEvidence",evidence.test());
                row.put("semanticReview","SOURCE_REVIEWED_TEST_EXECUTION_PENDING");
            }
            map(paths.computeIfAbsent(path,p->new TreeMap<String,Object>())).put(verb.toLowerCase(Locale.ROOT),op);
        }
        var spec=obj("openapi","3.1.0","info",obj("title","RM Native REST qualification contract",
            "version","1.0.0-qualification","description","All frozen Native routes. Structural drafts are not frontend-ready guarantees. Explicit reviewed binary routes are qualification-only. No OIDC or production admission implied."),
            "security",List.of(obj("nativeSession",List.of())),"paths",paths,
            "components",obj("securitySchemes",obj("nativeSession",obj("type","apiKey","in","cookie","name","__Host-rm-session")),
                "schemas",schemas));
        var unreviewedExposure = new TreeSet<>(observedExposure);
        unreviewedExposure.removeAll(allowedExposure);
        var obsoleteExposure = new TreeSet<>(allowedExposure);
        obsoleteExposure.removeAll(observedExposure);
        require(unreviewedExposure.isEmpty() && obsoleteExposure.isEmpty(),
            "Native response exposure drift. Unreviewed " + unreviewedExposure + "; obsolete " + obsoleteExposure);
        validateRefs(spec,schemas.keySet());
        var report=obj("routes",handlers.size(),"reviewedDocuments",reviewed.size(),
            "structuralDrafts",review.size(),"productionAdmission","HOLD","reviewGaps",review);
        Files.createDirectories(output);
        Files.writeString(output.resolve("rm-native-v1.openapi.json"),mapper.writerWithDefaultPrettyPrinter().writeValueAsString(spec)+"\n");
        Files.writeString(output.resolve("rm-native-v1-review.json"),mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report)+"\n");
        require(candidateReconciliation.keySet().equals(sourceCandidates.keySet()),"Native candidate reconciliation incomplete");
        Files.writeString(output.resolve("rm-native-v1-source-candidates.json"),mapper.writerWithDefaultPrettyPrinter()
            .writeValueAsString(obj("operations",candidateReconciliation,"count",candidateReconciliation.size(),
                "productionAdmission","HOLD"))+"\n");

        require(reconciliation.keySet().equals(frozen.keySet()),"Backend reconciliation inventory mismatch");
        Files.writeString(output.resolve("rm-native-v1-reconciliation.json"),mapper.writerWithDefaultPrettyPrinter().writeValueAsString(obj("routes",reconciliation.size(),"productionAdmission","HOLD","operations",reconciliation))+"\n");
    }

    private static Map<String,Object> operation(String key,String verb,String path,HandlerMethod handler,
                                                 String admission,Set<String> gaps){
        String controller=handler.getBeanType().getSimpleName();
        String id=controller+"_"+handler.getMethod().getName()+"_"+verb.toLowerCase(Locale.ROOT)
            +"_"+path.replaceAll("[^A-Za-z0-9]+","_");
        var params=new ArrayList<Map<String,Object>>();
        var pathNames=new TreeSet<String>();
        var placeholders=Pattern.compile("\\{([^}]+)\\}").matcher(path);
        while(placeholders.find())pathNames.add(placeholders.group(1));
        var documentedPathNames=new TreeSet<String>();
        Map<String,Object> requestBody=null;
        for(var p:handler.getMethod().getParameters()){
            var pv=p.getAnnotation(PathVariable.class);
            var qp=p.getAnnotation(RequestParam.class);
            var hp=p.getAnnotation(RequestHeader.class);
            var rb=p.getAnnotation(RequestBody.class);
            var schemaType=ResolvableType.forType(p.getParameterizedType());
            if(pv!=null||qp!=null||hp!=null){
                String where=pv!=null?"path":qp!=null?"query":"header";
                String name=pv!=null?name(pv.name(),pv.value(),p.getName()):
                    qp!=null?name(qp.name(),qp.value(),p.getName()):name(hp.name(),hp.value(),p.getName());
                boolean required=pv!=null|| (qp!=null?qp.required()&&qp.defaultValue().equals(ValueConstants.DEFAULT_NONE):
                    hp.required()&&hp.defaultValue().equals(ValueConstants.DEFAULT_NONE));
                var s=schema(schemaType,true,gaps,new HashSet<>());
                constraints(s,p,gaps);
                String defaultValue=qp!=null?qp.defaultValue():hp!=null?hp.defaultValue():ValueConstants.DEFAULT_NONE;
                if(!ValueConstants.DEFAULT_NONE.equals(defaultValue))s.put("x-rm-spring-default",defaultValue);
                params.add(obj("name",name,"in",where,"required",required,"schema",s));
                if(pv!=null)documentedPathNames.add(name);
            }else if(rb!=null){
                require(requestBody==null,"Multiple request bodies "+key);
                requestBody=obj("required",rb.required(),"content",obj("application/json",
                    obj("schema",schema(schemaType,true,gaps,new HashSet<>()))));
            }else if(p.isAnnotationPresent(RequestPart.class)||p.isAnnotationPresent(ModelAttribute.class)){
                gaps.add("Non-JSON request binding: "+p.getName());
            }
        }
        require(documentedPathNames.equals(pathNames),"Path parameter mismatch "+key+" "+documentedPathNames);
        if(!Set.of("GET","HEAD","OPTIONS","TRACE").contains(verb)){
            addHeader(params,"X-RM-CSRF",obj("type","string"));
            addHeader(params,"Origin",obj("type","string","format","uri"));
            params.add(obj("name","__Host-rm-csrf","in","cookie","required",true,"schema",obj("type","string")));
        }
        var op=obj("operationId",id,"tags",List.of(controller.replace("Controller","")),
            "parameters",params);
        if(admission.equals("CSRF_ONLY"))op.put("security",List.of());
        if(requestBody!=null)op.put("requestBody",requestBody);
        var type=ResolvableType.forMethodReturnType(handler.getMethod());
        boolean entity=ResponseEntity.class.isAssignableFrom(type.resolve(Object.class));
        if(entity)type=type.getGeneric(0);
        var status=handler.getMethodAnnotation(ResponseStatus.class);
        String success=status!=null?Integer.toString(status.code().value()):AUTH_STATUSES.get(key);
        if(EMPTY_204.contains(key)){
            require(entity&&type.resolve(Object.class)==Void.class,"204 handler signature changed "+key);
            success="204";
        }
        if(NO_STORE_200.contains(key)||EMPTY_404.contains(key)){
            require(entity&&type.resolve(Object.class)!=Void.class,"200 entity signature changed "+key);
            success="200";
        }
        if(success==null){
            success=entity?"2XX":"200";
            if(entity)gaps.add("ResponseEntity status selected at runtime; explicit success status review required");
        }
        var response=obj("description","Declared handler success; structural draft");
        if(type.resolve(Object.class)!=Void.class&&type.resolve(Object.class)!=void.class){
            if(!success.equals("204"))response.put("content",obj("application/json",obj("schema",schema(type,false,gaps,new HashSet<>()))));
        }
        if(key.equals("POST /api/v1/iam/auth/login")||key.equals("POST /api/v1/iam/auth/logout")||
                key.equals("GET /api/v1/iam/auth/csrf")||CLEARS_SESSION.contains(key)){
            response.put("headers",obj("Set-Cookie",obj("description","Server-managed security cookie; inspect HTTP flow","schema",obj("type","string"))));
        }
        if(NO_STORE_200.contains(key))
            response.put("headers",obj("Cache-Control",obj("schema",obj("type","string","const","no-store"))));
        var responses=obj(success,response,"default",obj("description","Typed error; status/code review required",
            "content",obj("application/problem+json",obj("schema",obj("$ref",REF+"Problem")))));
        if(EMPTY_404.contains(key))responses.put("404",obj("description","No matching resource; empty body (ResponseEntity.of/ofNullable). Other typed errors may use Problem Details."));
        op.put("responses",responses);
        return op;
    }

    private record SelfEvidence(String operation,String service,String admission,String test){}
    private static final Map<String,SelfEvidence> COMMERCE_EVIDENCE=Map.ofEntries(
        Map.entry("GET /api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/abc-xyz",new SelfEvidence("Observed ABC and coverage-gated XYZ","AuthorizedAbcXyzService#read -> AbcXyzClassifier#classify","ORGANIZATION_LOCATION_READ; SALES_ORDER_READ; INVENTORY_STOCK_READ; active warehouse assignment","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/activity",new SelfEvidence("Customer activity timeline","NativeCustomerActivityTimeline#read","CRM_READ; SALES_ORDER_READ; TASK_READ; customer projection PII gate; task creator/assignee; current confirmed buyer","IamNativeHttpQualificationTest#nativeIntelligenceOverviewChecksDtoAndFreshPermissions")),
        Map.entry("GET /api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/items/{itemId}/historical-summary",new SelfEvidence("Recorded ledger historical SKU and fulfillment turnover","WarehouseHistoricalAnalytics#read","INVENTORY_STOCK_READ; ORGANIZATION_LOCATION_READ; active warehouse assignment","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/contracts",new SelfEvidence("Customer contracts with expiry evaluation","AuthenticatedCrmQueries#getCustomer -> CrmContractService#list","CRM_READ; CRM_PII_READ where customer projection requires; tenant/customer","IamNativeHttpQualificationTest#nativeIntelligenceOverviewChecksDtoAndFreshPermissions (empty/deny)")),
        Map.entry("GET /api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/tasks",new SelfEvidence("Customer personal linked tasks","AuthenticatedCrmQueries#getCustomer -> TaskCrmFollowupService#listCustomerMine","CRM_READ; TASK_READ; creator or assignee; CRM_PII_READ where customer projection requires","IamNativeHttpQualificationTest#nativeIntelligenceOverviewChecksDtoAndFreshPermissions (empty/deny/revoke)")),
        Map.entry("GET /api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/items/{itemId}/movement-summary",new SelfEvidence("Recorded SKU movement totals","WarehouseReservationAnalytics#movements","INVENTORY_STOCK_READ; ORGANIZATION_LOCATION_READ; active warehouse assignment","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/intelligence/customers/{customerId}/order-summary",new SelfEvidence("Customer order creation cohort","NativeCustomerOrderAnalytics#read -> CrmBuyerLinkService#confirmedBuyerForHistory / AuthenticatedCrmQueries#getCustomer","CRM_READ; SALES_ORDER_READ; CRM_PII_READ where customer projection requires; current confirmed buyer and active customer/account","IamNativeHttpQualificationTest#nativeIntelligenceOverviewChecksDtoAndFreshPermissions (unlinked/deny only)")),
        Map.entry("GET /api/v1/tenants/{tenantId}/intelligence/warehouses/{warehouseId}/items/{itemId}/reservation-summary",new SelfEvidence("Live SKU reservation summary","WarehouseReservationAnalytics#read","INVENTORY_STOCK_READ; ORGANIZATION_LOCATION_READ; active warehouse assignment","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/tasks/calendar", new SelfEvidence(
            "Read own calendar", "TaskReadModelController#calendar -> TaskCalendarQueryService#listMineAfter",
            "TASK_READ; creator or assignee", "IamNativeHttpQualificationTest#suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("GET /api/v1/tenants/{tenantId}/tasks/manager/calendar", new SelfEvidence(
            "Read manager calendar", "TaskManagementController#calendar -> TaskCalendarQueryService#listManagedAfter",
            "TASK_MANAGE + TASK_READ; managerial membership and hierarchy", "IamNativeHttpQualificationTest#suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("GET /api/v1/tenants/{tenantId}/tasks/overdue", new SelfEvidence(
            "Read own overdue tasks", "TaskReadModelController#overdue -> TaskOverdueQueryService#listMine",
            "TASK_READ; creator or assignee", "IamNativeHttpQualificationTest#suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("GET /api/v1/tenants/{tenantId}/tasks/{taskId}/timing", new SelfEvidence(
            "Read own task timing", "TaskReadModelController#timing -> TaskTimingQueryService#getMine",
            "TASK_READ; creator or assignee", "IamNativeHttpQualificationTest#suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("GET /api/v1/tenants/{tenantId}/tasks/manager/overdue", new SelfEvidence(
            "Read overdue tasks", "TaskManagementController#overdue -> TaskCalendarQueryService#listManagedAfter",
            "Native session; TASK_MANAGE and TASK_READ; managerial membership and hierarchy",
            "IamNativeHttpQualificationTest#suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("GET /api/v1/tenants/{tenantId}/sales/orders",new SelfEvidence("Search orders","AuthenticatedSalesQueries#search -> SalesOrderQueryService#search","SALES_ORDER_READ; tenant","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/sales/orders/{orderId}",new SelfEvidence("Read order","AuthenticatedSalesQueries#detail -> SalesOrderQueryService#detail","SALES_ORDER_READ; tenant","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/sales/orders/{orderId}/events",new SelfEvidence("Read order history","AuthenticatedSalesQueries#history -> SalesOrderQueryService#history","SALES_ORDER_READ; tenant","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/orders/{orderId}/confirm",new SelfEvidence("Confirm and reserve","AuthenticatedSalesCommands#confirm -> SalesInventoryCommandService#confirm","SALES_ORDER_CONFIRM + INVENTORY_RESERVE; warehouse scope where required","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/orders/{orderId}/cancel",new SelfEvidence("Cancel and release","AuthenticatedSalesCommands#cancel -> SalesInventoryCommandService#cancel","SALES_ORDER_CANCEL + INVENTORY_RELEASE; warehouse scope where required; reverse-pick guard","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/orders/{orderId}/fulfill",new SelfEvidence("Fulfill non-proof order","AuthenticatedSalesCommands#fulfill -> SalesInventoryCommandService#fulfill","SALES_ORDER_FULFILL + INVENTORY_FULFILL; warehouse scope where required; pickup proof guard","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/inventory/positions",new SelfEvidence("search","AuthenticatedInventoryQueries#search -> StockBalanceQueryService#search","INVENTORY_STOCK_READ; tenant","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/inventory/positions/{locationId}/{itemId}",new SelfEvidence("getPosition","AuthenticatedInventoryQueries#getPosition -> InventoryHistoryQueryService#getPosition","INVENTORY_STOCK_READ; tenant","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/inventory/movements",new SelfEvidence("searchMovements","AuthenticatedInventoryQueries#searchMovements -> InventoryHistoryQueryService#searchMovements","INVENTORY_STOCK_READ; tenant","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/inventory/reservations/{reservationId}/events",new SelfEvidence("reservationHistory","AuthenticatedInventoryQueries#reservationHistory -> InventoryHistoryQueryService#reservationHistory","INVENTORY_STOCK_READ; tenant","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/inventory/receipts",new SelfEvidence("receive","AuthenticatedInventoryCommands#receive -> InventoryAuthorizedCommandService#receive","INVENTORY_RECEIVE; warehouse scope where required","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/inventory/corrections",new SelfEvidence("correct","AuthenticatedInventoryCommands#correct -> InventoryAuthorizedCommandService#correct","INVENTORY_ADJUST; warehouse scope where required","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/inventory/write-offs",new SelfEvidence("writeOff","AuthenticatedInventoryCommands#writeOff -> InventoryAuthorizedCommandService#writeOff","INVENTORY_ADJUST; warehouse scope where required","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/inventory/transfers",new SelfEvidence("transfer","AuthenticatedInventoryCommands#transfer -> InventoryAuthorizedCommandService#transfer","INVENTORY_ADJUST; warehouse scope where required","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/fx/offers/{offerId}/configuration",new SelfEvidence("Reopen current immutable FX configuration","SkuFxSellerApprovalService#configuration -> StorefrontOfferService#get","STOREFRONT_OFFER_MANAGE; tenant/offer; no publication admission","IamNativeHttpQualificationTest#readyPickerOffboardingAndRehireUseNativeHttp")),
        Map.entry("GET /api/v1/tenants/{tenantId}/fx/offers/{offerId}/calculations",new SelfEvidence("Reopen persisted FX calculations and decisions","SkuFxSellerApprovalService#history -> StorefrontOfferService#get","STOREFRONT_OFFER_MANAGE; tenant/offer; bounded historical read","IamNativeHttpQualificationTest#readyPickerOffboardingAndRehireUseNativeHttp")),
        Map.entry("PUT /api/v1/tenants/{tenantId}/fx/offers/{offerId}/policy",new SelfEvidence("configure","SkuFxSellerApprovalService#configure","Verified actor and tenant offer/policy checks; exact delegated permission mapping OPEN","OPEN")),
        Map.entry("PUT /api/v1/tenants/{tenantId}/fx/offers/{offerId}/guardrails",new SelfEvidence("configureGuardrails","SkuFxSellerApprovalService#configureGuardrails","Verified actor and tenant offer/policy checks; exact delegated permission mapping OPEN","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/fx/calculations",new SelfEvidence("calculate","SkuFxSellerApprovalService#calculate","Verified actor and tenant offer/policy checks; exact delegated permission mapping OPEN","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/fx/calculations/{calculationId}/decision",new SelfEvidence("decide","SkuFxSellerApprovalService#decide","Verified actor and tenant offer/policy checks; exact delegated permission mapping OPEN","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking",new SelfEvidence("progress","SalesOrderPreparationService#progress","SALES_ORDER_READ + INVENTORY_STOCK_READ; warehouse","OPEN")),
        Map.entry("PUT /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/assignee",new SelfEvidence("assignPicker","SalesOrderPreparationService#assignPicker","Picking assignment authority; both warehouse scopes; participant fence","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/start",new SelfEvidence("startPreparing","SalesOrderPreparationService#startPreparing","Current picker and warehouse; exact grant mapping OPEN","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/lines/{lineId}/confirm",new SelfEvidence("confirmPicked","SalesOrderPreparationService#confirmPicked","Current picker and warehouse; exact grant mapping OPEN","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/ready",new SelfEvidence("markReadyForPickup","SalesOrderPreparationService#markReadyForPickup","Current picker and warehouse; exact grant mapping OPEN","OPEN")),
        Map.entry("POST /api/v1/buyer/orders/by-qr/{publicRef}/pickup-proof",new SelfEvidence("Issue or rotate pickup proof","SalesPickupHandoverService#issue","Verified current buyer and ready order","IamNativeHttpQualificationTest#readyPickerOffboardingAndRehireUseNativeHttp (candidate)")),
        Map.entry("POST /api/v1/buyer/orders/by-qr/{publicRef}/request-change",new SelfEvidence("Request ready-order change","SalesPickupHandoverService#requestReadyOrderChange","Verified current buyer and ready order","IamNativeHttpQualificationTest#buyerChangeReversePickerOffboardingAndRehireUseNativeHttp (candidate)")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/no-show",new SelfEvidence("Start no-show reverse picking","SalesPickupHandoverService#startPickupNoShowRecovery","SALES_ORDER_CANCEL + INVENTORY_RELEASE; warehouse","IamNativeHttpQualificationTest#reversePickerOffboardingAndRehireUseNativeHttp (candidate)")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/buyer-change",new SelfEvidence("Start buyer-change reverse picking","SalesPickupHandoverService#startBuyerChangeRecovery","SALES_ORDER_CANCEL + INVENTORY_RELEASE; warehouse; buyer-change incident","IamNativeHttpQualificationTest#buyerChangeReversePickerOffboardingAndRehireUseNativeHttp (candidate)")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/lines/{lineId}/reverse",new SelfEvidence("Confirm reverse line","SalesPickupHandoverService#confirmReversePickLine","SALES_ORDER_CANCEL + INVENTORY_RELEASE; warehouse; exact line and quantity","IamNativeHttpQualificationTest#reversePickerOffboardingAndRehireUseNativeHttp (candidate)")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/complete",new SelfEvidence("Complete reverse recovery","SalesPickupHandoverService#completePickupNoShowRecovery","SALES_ORDER_CANCEL + INVENTORY_RELEASE; warehouse; all lines reversed","IamNativeHttpQualificationTest#reversePickerOffboardingAndRehireUseNativeHttp (candidate)")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/preview",new SelfEvidence("Preview pickup proof","SalesPickupHandoverService#preview","SALES_ORDER_READ + INVENTORY_STOCK_READ; warehouse; proof","IamNativeHttpQualificationTest#readyPickerOffboardingAndRehireUseNativeHttp (candidate)")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/complete",new SelfEvidence("Complete pickup once","SalesPickupHandoverService#complete","SALES_ORDER_FULFILL + INVENTORY_FULFILL; warehouse; proof; explicit confirmation","IamNativeHttpQualificationTest#readyPickerOffboardingAndRehireUseNativeHttp (candidate)")),
        Map.entry("GET /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns",new SelfEvidence("warehouseList","SalesReturnQueryService#warehouseList","SALES_ORDER_READ + INVENTORY_STOCK_READ; assigned warehouse","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}",new SelfEvidence("warehouseDetail","SalesReturnQueryService#warehouseDetail","SALES_ORDER_READ + INVENTORY_STOCK_READ; assigned warehouse","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/receive",new SelfEvidence("receive","SalesReturnPhysicalService#receive","SALES_RETURN_RECEIVE; assigned warehouse","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/inspect",new SelfEvidence("inspect","SalesReturnPhysicalService#inspect","SALES_RETURN_INSPECT; assigned warehouse","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/post",new SelfEvidence("post","SalesReturnPhysicalService#post","SALES_RETURN_POST; assigned warehouse","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/quarantine/resolve",new SelfEvidence("resolve","SalesReturnQuarantineResolutionService#resolve","SALES_RETURN_POST + INVENTORY_RECEIVE or INVENTORY_ADJUST by action; assigned warehouse","OPEN")));
    private static final String OWNER_TRANSFER_TEST = "recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions";
    private static final Set<String> OWNER_MEMBER_READS = Set.of(
        "GET /api/v1/tenants/{tenantId}/iam/members/{userId}",
        "GET /api/v1/tenants/{tenantId}/iam/members/{userId}/effective-access",
        "GET /api/v1/tenants/{tenantId}/iam/members/{userId}/offboarding"
    );

    private static final Map<String,SelfEvidence> IAM_SELF_EVIDENCE=Map.ofEntries(
        Map.entry("GET /api/v1/iam/auth/csrf",new SelfEvidence("CSRF bootstrap","IamAuthController#csrf / CookieCsrfTokenRepository","CSRF_ONLY; no actor","loginCookieTenantReadAndLogout")),
        Map.entry("POST /api/v1/iam/auth/registrations",new SelfEvidence("Request registration","NativeAuthHttpAdmission#register -> EmailIdentityService#registerNativeEmail","CSRF_ONLY; rate budget; mailbox proof required","nativeRegistrationResetEmailChangeAndPasswordChangeThroughHttp")),
        Map.entry("POST /api/v1/iam/auth/registrations/verify",new SelfEvidence("Confirm registration","NativeAuthHttpAdmission#confirmRegistration -> EmailIdentityService#confirmNativeRegistration","CSRF_ONLY; rate budget; purpose-bound proof","nativeRegistrationResetEmailChangeAndPasswordChangeThroughHttp")),
        Map.entry("POST /api/v1/iam/auth/login",new SelfEvidence("Login","NativeAuthHttpAdmission#login -> NativeSessionService#login","CSRF_ONLY; rate budget; active verified native credential","loginCookieTenantReadAndLogout")),
        Map.entry("POST /api/v1/iam/auth/logout",new SelfEvidence("Logout","NativeSessionService#logout","CSRF_ONLY; optional own cookie; idempotent","loginCookieTenantReadAndLogout")),
        Map.entry("POST /api/v1/iam/auth/password-reset-requests",new SelfEvidence("Request reset","NativeAuthHttpAdmission#requestReset -> EmailIdentityService#requestNativePasswordReset","CSRF_ONLY; rate budget; no actor","nativeRegistrationResetEmailChangeAndPasswordChangeThroughHttp")),
        Map.entry("POST /api/v1/iam/auth/password-reset-confirmations",new SelfEvidence("Confirm reset","NativeAuthHttpAdmission#confirmReset -> EmailIdentityService#confirmNativePasswordReset","CSRF_ONLY; rate budget; purpose-bound proof","nativeRegistrationResetEmailChangeAndPasswordChangeThroughHttp")),
        Map.entry("GET /api/v1/iam/me/profile",new SelfEvidence("Read own profile","NativeSessionService#withActor -> GlobalUserProfileService#myProfile","SESSION; active self only; no tenant grant","selfProfileAndSessionContract")),
        Map.entry("PUT /api/v1/iam/me/profile",new SelfEvidence("Save own profile","NativeSessionService#withActor -> GlobalUserProfileService#saveOwnProfile","SESSION; active self only; expectedVersion CAS","selfProfileAndSessionContract")),
        Map.entry("GET /api/v1/iam/me/email-verification",new SelfEvidence("Read email verification","NativeSessionService#withActor -> EmailIdentityService#myVerificationStatus","SESSION; active self","nativeRegistrationResetEmailChangeAndPasswordChangeThroughHttp")),
        Map.entry("POST /api/v1/iam/me/password/change",new SelfEvidence("Change own password","NativeAuthHttpAdmission#changePassword -> NativeSessionService#changePassword","SESSION; self; rate budget; credential proof","nativeRegistrationResetEmailChangeAndPasswordChangeThroughHttp")),
        Map.entry("POST /api/v1/iam/me/email-change-requests",new SelfEvidence("Request email change","NativeAuthHttpAdmission#requestEmailChange -> NativeSessionService#requestEmailChange","SESSION; self; rate budget; email stripe","nativeRegistrationResetEmailChangeAndPasswordChangeThroughHttp")),
        Map.entry("POST /api/v1/iam/me/email-change-confirmations",new SelfEvidence("Confirm email change","NativeAuthHttpAdmission#confirmEmailChange -> NativeSessionService#confirmEmailChange","SESSION; self; rate budget; purpose proof","nativeRegistrationResetEmailChangeAndPasswordChangeThroughHttp")),
        Map.entry("DELETE /api/v1/iam/me/email-change-requests",new SelfEvidence("Cancel email change","NativeSessionService#cancelEmailChange -> EmailIdentityService#cancelEmailChange","SESSION; self","OPEN")),
        Map.entry("GET /api/v1/iam/me/sessions",new SelfEvidence("List own sessions","NativeSessionService#mySessions","SESSION; own account only","selfProfileAndSessionContract")),
        Map.entry("DELETE /api/v1/iam/me/sessions/{sessionId}",new SelfEvidence("Revoke own session","NativeSessionService#revokeOwnSession","SESSION; own session ID only","selfProfileAndSessionContract")),
        Map.entry("DELETE /api/v1/iam/me/sessions",new SelfEvidence("Revoke all own sessions","NativeSessionService#logoutAll","SESSION; own account only","selfProfileAndSessionContract")),
        Map.entry("POST /api/v1/iam/me/tenants",new SelfEvidence("Create enterprise","SelfServiceTenantOnboardingService#createFirstTenant/createAdditionalTenant -> TenantReadinessService#prepare","SESSION; verified self; owner replay; KMS/currency in same transaction","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("GET /api/v1/iam/me/tenants",new SelfEvidence("List active enterprises","MyAccessService#myTenants","SESSION; own active memberships","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("POST /api/v1/iam/me/tenants/{tenantId}/select",new SelfEvidence("Select enterprise","SelfServiceTenantOnboardingService#selectTenant","SESSION; active membership; informational selection, no grants","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("GET /api/v1/iam/me/global-roles",new SelfEvidence("List global roles","MyAccessService#myGlobalRoles","SESSION; own roles","OPEN")),
        Map.entry("GET /api/v1/iam/me/invitations",new SelfEvidence("Legacy invitation list","MyAccessService#myPendingInvitations","SESSION; own invited memberships; compatibility projection","OPEN")),
        Map.entry("GET /api/v1/iam/me/invitations/versioned",new SelfEvidence("List live invitations","TenantMemberEnrollmentService#pendingInvitations","SESSION; recipient only; expiry filter","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/invitations",new SelfEvidence("Invite existing account","TenantMemberEnrollmentService#invite","SESSION; owner; target account fence; enforced RBAC","recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/invitations/accept",new SelfEvidence("Accept legacy first invitation","TenantMemberEnrollmentService#accept","SESSION; recipient; generation 1 compatibility only","concurrentNativeInvitationRedemptionAndAcceptanceCommitOnce")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/invitations/versioned",new SelfEvidence("Issue versioned invitation","TenantMemberEnrollmentService#inviteVersioned","SESSION; owner; active target; existing pending replay","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/invitations/{invitationId}/accept",new SelfEvidence("Accept exact invitation","TenantMemberEnrollmentService#acceptVersioned","SESSION; recipient; generation/version/expiry; recovery fence","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/invitations/{invitationId}/cancel",new SelfEvidence("Cancel exact invitation","TenantEmployeeSeparationService#cancelVersioned","SESSION; owner; target fence; invitation and membership CAS","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("POST /api/v1/iam/me/invitation-code",new SelfEvidence("Issue recipient code","TenantInvitationCodeService#issue","SESSION; native recipient; tenant-bound short-lived code","invitationCodeRevocationRotationExpiryAndTenantBinding")),
        Map.entry("DELETE /api/v1/iam/me/invitation-code",new SelfEvidence("Revoke recipient code","TenantInvitationCodeService#revoke","SESSION; native self","invitationCodeRevocationRotationExpiryAndTenantBinding")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/invitations/redeem-code",new SelfEvidence("Redeem recipient code","TenantInvitationCodeService#redeem -> TenantMemberEnrollmentService#invite","SESSION; owner; one-use tenant-bound code","concurrentNativeInvitationRedemptionAndAcceptanceCommitOnce")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/members",new SelfEvidence("List members","TenantMemberEnrollmentService#list","SESSION; owner; RBAC enforced","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/me/access",new SelfEvidence("Read own effective grants","MyAccessService#myEffectiveAccess","SESSION; active membership; navigation not command authority","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/me/roles",new SelfEvidence("Read own roles","MyAccessService#myFunctionalRoles","SESSION; active membership","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/members/{userId}/suspend",new SelfEvidence("Suspend member","TenantAccessStatusService#suspendMember","SESSION; owner; active member; same-state replay","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/members/{userId}/restore",new SelfEvidence("Restore member","TenantAccessStatusService#restoreMember","SESSION; owner; active target account; suspended member","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/suspend",new SelfEvidence("Suspend tenant","TenantAccessStatusService#suspendTenant","SESSION; owner; active workspace; repeat while suspended denied","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/restore",new SelfEvidence("Restore tenant","TenantAccessStatusService#restoreTenant","SESSION; owner; suspended workspace recovery; active replay","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/readiness/prepare",new SelfEvidence("Prepare tenant","TenantReadinessService#prepare","SESSION; owner; key and currency initialization","organizationLifecycleAndCurrencyPolicyUseNativeAdmission")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/roles",new SelfEvidence("List roles","VerifiedTenantRoleCommands#listRoles -> TenantRoleService","SESSION; owner; tenant-scoped role; nondelegable management/worker permissions","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/roles",new SelfEvidence("Create role","VerifiedTenantRoleCommands#createRole -> TenantRoleService","SESSION; owner; tenant-scoped role; nondelegable management/worker permissions","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("PUT /api/v1/tenants/{tenantId}/iam/roles/{roleId}/active",new SelfEvidence("Activate/deactivate role","VerifiedTenantRoleCommands#activateRole -> TenantRoleService","SESSION; owner; tenant-scoped role; nondelegable management/worker permissions","enterpriseVersionedInvitationAndDomainAdmission")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions",new SelfEvidence("List grants","VerifiedTenantRoleCommands#listGrants -> TenantRoleService","SESSION; owner; tenant-scoped role; nondelegable management/worker permissions","OPEN")),
        Map.entry("PUT /api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions/{permission}",new SelfEvidence("Grant permission","VerifiedTenantRoleCommands#grant -> TenantRoleService","SESSION; owner; tenant-scoped role; nondelegable management/worker permissions","recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions")),
        Map.entry("DELETE /api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions/{permission}",new SelfEvidence("Revoke permission","VerifiedTenantRoleCommands#revoke -> TenantRoleService","SESSION; owner; tenant-scoped role; nondelegable management/worker permissions","recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/roles/assignments",new SelfEvidence("List assignments","VerifiedTenantRoleCommands#listAssignments -> TenantRoleService","SESSION; owner; tenant-scoped role; nondelegable management/worker permissions","OPEN")),
        Map.entry("PUT /api/v1/tenants/{tenantId}/iam/roles/{roleId}/members/{userId}",new SelfEvidence("Assign role","VerifiedTenantRoleCommands#assign -> TenantRoleService","SESSION; owner; tenant-scoped role; nondelegable management/worker permissions","recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions")),
        Map.entry("DELETE /api/v1/tenants/{tenantId}/iam/roles/{roleId}/members/{userId}",new SelfEvidence("Unassign role","VerifiedTenantRoleCommands#unassign -> TenantRoleService","SESSION; owner; tenant-scoped role; nondelegable management/worker permissions","OPEN")),
        Map.entry("PUT /api/v1/tenants/{tenantId}/iam/roles/{roleId}/own-working-role",new SelfEvidence("Owner working role opt-in","VerifiedTenantRoleCommands#assignOwnWorkingRole -> TenantRoleService","SESSION; owner; tenant-scoped role; nondelegable management/worker permissions","suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("DELETE /api/v1/tenants/{tenantId}/iam/roles/{roleId}/own-working-role",new SelfEvidence("Owner working role opt-out","VerifiedTenantRoleCommands#unassignOwnWorkingRole -> TenantRoleService","SESSION; owner; tenant-scoped role; nondelegable management/worker permissions","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/members/{userId}/personnel",new SelfEvidence("Tenant personnel get","TenantEmployeeDirectory#get","SESSION; owner; tenant-local encrypted personnel; no global PII","organizationLifecycleAndCurrencyPolicyUseNativeAdmission")),
        Map.entry("PUT /api/v1/tenants/{tenantId}/iam/members/{userId}/personnel",new SelfEvidence("Tenant personnel save","TenantEmployeeDirectory#save","SESSION; owner; tenant-local encrypted personnel; no global PII","organizationLifecycleAndCurrencyPolicyUseNativeAdmission")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/members/search",new SelfEvidence("Tenant personnel search","TenantEmployeeDirectory#search","SESSION; owner; tenant-local encrypted personnel; no global PII","organizationLifecycleAndCurrencyPolicyUseNativeAdmission")),
        Map.entry("PUT /api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff/{userId}",new SelfEvidence("Warehouse scope assign","WarehouseStaffScopeService#assign","SESSION; owner; warehouse and tenant member; no functional grant","OPEN")),
        Map.entry("DELETE /api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff/{userId}",new SelfEvidence("Warehouse scope revoke","WarehouseStaffScopeService#revoke","SESSION; owner; warehouse and tenant member; no functional grant","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/employees/{userId}/manager",new SelfEvidence("Reporting line GET","ReportingHierarchyService#get","SESSION; owner; direct line; version and cycle checks; no implicit grant","suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("PUT /api/v1/tenants/{tenantId}/employees/{userId}/manager",new SelfEvidence("Reporting line PUT","ReportingHierarchyService#setManager","SESSION; owner; direct line; version and cycle checks; no implicit grant","suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("DELETE /api/v1/tenants/{tenantId}/employees/{userId}/manager",new SelfEvidence("Reporting line DELETE","ReportingHierarchyService#setManager","SESSION; owner; direct line; version and cycle checks; no implicit grant","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/members/search",new SelfEvidence("Management members","IamManagementQueryService#members","SESSION; owner; tenant scoped projection","organizationLifecycleAndCurrencyPolicyUseNativeAdmission")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/members/{userId}",new SelfEvidence("Management member","IamManagementQueryService#member","SESSION; TENANT_RBAC_MANAGE; target membership","organizationLifecycleAndCurrencyPolicyUseNativeAdmission")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/members/{userId}/effective-access",new SelfEvidence("Management memberAccess","IamManagementQueryService#memberAccess","SESSION; TENANT_RBAC_MANAGE; target membership","recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/roles/page",new SelfEvidence("Management roles","IamManagementQueryService#roles","SESSION; owner; tenant scoped projection","recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/roles/assignments/page",new SelfEvidence("Management assignments","IamManagementQueryService#assignments","SESSION; owner; tenant scoped projection","recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/management-audit",new SelfEvidence("Management managementAudit","IamManagementQueryService#managementAudit","SESSION; owner; tenant scoped projection","recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/members/{userId}/warehouse-scopes",new SelfEvidence("Management scopes","IamManagementQueryService#scopes","SESSION; owner; tenant scoped projection","organizationLifecycleAndCurrencyPolicyUseNativeAdmission")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff",new SelfEvidence("Management scopes","IamManagementQueryService#scopes","SESSION; owner; tenant scoped projection","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/audit-events",new SelfEvidence("Management audit","IamManagementQueryService#audit","SESSION; owner; tenant scoped projection","OPEN")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/members/{userId}/offboard",new SelfEvidence("Offboard member","TenantEmployeeSeparationService#offboard","SESSION; owner; membership CAS; revoke roles/scopes; preserve owner facts","readyPickerOffboardingAndRehireUseNativeHttp")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/members/{userId}/rehire",new SelfEvidence("Rehire member","TenantMemberEnrollmentService#rehire","SESSION; owner; recovery clear; requestId and membership CAS; new invitation","readyPickerOffboardingAndRehireUseNativeHttp")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/members/{userId}/offboarding",new SelfEvidence("Review outstanding responsibility","EmployeeResponsibilityRecoveryService#review","SESSION; owner; target membership; CRM/TASKS/QR probes","readyPickerOffboardingAndRehireUseNativeHttp")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/responsibility/tasks",new SelfEvidence("List unavailable assignee tasks","TaskService#ownerUnavailableAssigneeTasks","SESSION; owner recovery; domain grants; unavailable assignee","suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/stop",new SelfEvidence("Stop unavailable work","TaskService#stopUnavailableAssigneeWork","SESSION; owner recovery; domain grants; expected assignee/version/requestKey","suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/requeue",new SelfEvidence("Requeue unavailable work","TaskService#ownerRequeueForRecovery","SESSION; owner recovery; domain grants; version/requestKey","suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("PUT /api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/assignee",new SelfEvidence("Reassign unavailable work","TaskService#ownerAssignForRecovery","SESSION; owner recovery; domain grants; target eligibility/version/requestKey","suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/ownership-transfers",new SelfEvidence("Request ownership transfer","TenantOwnershipTransferService#requestTransfer","SESSION; owner; target membership","recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions")),
        Map.entry("POST /api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}/accept",new SelfEvidence("Accept ownership transfer","TenantOwnershipTransferService#acceptTransfer","SESSION; designated successor; participant locks","recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions")),
        Map.entry("DELETE /api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}",new SelfEvidence("Cancel ownership transfer","TenantOwnershipTransferService#cancelTransfer","SESSION; participant admission","OPEN")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/ownership-transfers/current",new SelfEvidence("List current transfers","IamManagementQueryService#ownership","SESSION; participant/owner projection","organizationLifecycleAndCurrencyPolicyUseNativeAdmission")),
        Map.entry("GET /api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}",new SelfEvidence("Read transfer","IamManagementQueryService#ownership","SESSION; participant/owner projection","recipientCodeEnrollmentEffectiveAccessAndOwnershipUseRealNativeSessions")));
    private static final Set<String> IAM_RATE_LIMITED=Set.of(
        "POST /api/v1/iam/auth/login",
        "POST /api/v1/iam/auth/registrations",
        "POST /api/v1/iam/auth/registrations/verify",
        "POST /api/v1/iam/auth/password-reset-requests",
        "POST /api/v1/iam/auth/password-reset-confirmations",
        "POST /api/v1/iam/me/password/change",
        "POST /api/v1/iam/me/email-change-requests",
        "POST /api/v1/iam/me/email-change-confirmations");
    private static final Set<String> IAM_LIFECYCLE_CONFLICT=Set.of(
        "POST /api/v1/tenants/{tenantId}/iam/invitations",
        "POST /api/v1/tenants/{tenantId}/iam/invitations/versioned",
        "POST /api/v1/tenants/{tenantId}/iam/invitations/accept",
        "POST /api/v1/tenants/{tenantId}/iam/invitations/{invitationId}/accept",
        "POST /api/v1/tenants/{tenantId}/iam/invitations/{invitationId}/cancel",
        "POST /api/v1/tenants/{tenantId}/iam/members/{userId}/offboard",
        "POST /api/v1/tenants/{tenantId}/iam/members/{userId}/rehire",
        "PUT /api/v1/iam/me/profile",
        "POST /api/v1/tenants/{tenantId}/iam/members/{userId}/suspend",
        "POST /api/v1/tenants/{tenantId}/iam/members/{userId}/restore",
        "POST /api/v1/tenants/{tenantId}/iam/invitations/redeem-code");
    private static void iamProblem(Map<String,Object> responses,String status,String description){
        responses.putIfAbsent(status,obj("description",description,
            "content",obj("application/problem+json",obj("schema",obj("$ref",REF+"Problem")))));
    }
    private static void retryAfter(Map<String,Object> responses,String status){
        map(map(responses.get(status)).computeIfAbsent("headers",h->obj()))
            .put("Retry-After",obj("schema",obj("type","string","const","60")));
    }

    private static String name(String first,String second,String fallback){
        return !first.isEmpty()?first:!second.isEmpty()?second:fallback;
    }
    private static void addHeader(List<Map<String,Object>> params,String name,Map<String,Object> schema){
        if(params.stream().noneMatch(p->"header".equals(p.get("in"))&&name.equalsIgnoreCase((String)p.get("name"))))
            params.add(obj("name",name,"in","header","required",true,"schema",schema));
    }

    // Explicit reviewed nullable response fields; do not infer nullability for
    // unrelated response records or relax manually reviewed OpenAPI.
    private static boolean analyticalNullableResponse(Class<?> type,String name){
        if(type==kz.rm.intelligence.AuthorizedAnalyticalReadService.Result.class)
            return Set.of("value","currency","generation","proof").contains(name);
        if(type==kz.rm.intelligence.AuthorizedAnalyticalReadService.Query.class)
            return Set.of("region","group","sku","currency").contains(name);
        if(type==kz.rm.intelligence.BusinessConclusionService.Policy.class)
            return Set.of("anomalyVersion","sigmaMultiplier","maxBaselineCv").contains(name);
        if(type==kz.rm.intelligence.BusinessConclusionService.Measure.class)
            return name.equals("currency");
        if(type==kz.rm.crm.CustomerIntelligenceController.Overview.class)
            return name.equals("buyerLink");
        return false;
    }

    private static Map<String,Object> schema(ResolvableType t,boolean request,Set<String> gaps,Set<String> active){
        Class<?> c=t.resolve(Object.class);
        if(c==String.class||c==Character.class||c==char.class)return obj("type","string");
        if(c==UUID.class)return obj("type","string","format","uuid");
        if(c==Instant.class||c==OffsetDateTime.class||c==ZonedDateTime.class)return obj("type","string","format","date-time");
        if(c==LocalDate.class)return obj("type","string","format","date");
        if(c==LocalDateTime.class||c==LocalTime.class||c==Duration.class)return obj("type","string","x-rm-java-type",c.getSimpleName());
        if(c==boolean.class||c==Boolean.class)return obj("type","boolean");
        if(c==long.class||c==Long.class)return request?obj("type","integer","format","int64","minimum",Long.MIN_VALUE,"maximum",Long.MAX_VALUE):obj("type","integer","format","int64");
        if(c==int.class||c==Integer.class||c==short.class||c==Short.class||c==byte.class||c==Byte.class)
            return request?obj("type","integer","format","int32","minimum",Integer.MIN_VALUE,"maximum",Integer.MAX_VALUE):obj("type","integer","format","int32");
        if(c==BigInteger.class)return obj("type","integer");
        if(c==BigDecimal.class||c==Double.class||c==double.class||c==Float.class||c==float.class)return obj("type","number");
        if(c.isEnum())return obj("type","string","enum",Arrays.stream(c.getEnumConstants()).map(x->((Enum<?>)x).name()).toList());
        if(c==byte[].class)return obj("type","string","contentEncoding","base64");
        if(c.isArray())return obj("type","array","items",schema(t.getComponentType(),request,gaps,active));
        if(Collection.class.isAssignableFrom(c)){
            var result=obj("type","array","items",schema(t.as(Collection.class).getGeneric(0),request,gaps,active));
            if(Set.class.isAssignableFrom(c))result.put("uniqueItems",true);
            return result;
        }
        if(Optional.class.isAssignableFrom(c)){
            return obj("anyOf",List.of(schema(t.getGeneric(0),request,gaps,active),obj("type","null")));
        }
        if(Map.class.isAssignableFrom(c)){
            gaps.add("Map wire shape/key semantics: "+t);
            return obj("type","object","additionalProperties",schema(t.as(Map.class).getGeneric(1),request,gaps,active));
        }
        if(!c.isRecord()){
            gaps.add("Unsupported non-record wire type: "+t);
            return obj("x-rm-unresolved-java-type",t.toString());
        }
        String marker=t.toString();
        if(active.size()>=12||!active.add(marker)){
            gaps.add("Recursive or deeply nested type: "+marker);
            return obj("x-rm-unresolved-java-type",marker);
        }
        try{
            var props=new TreeMap<String,Object>();
            var required=new TreeSet<String>();
            for(var component:c.getRecordComponents()){
                var accessor=component.getAccessor();
                var ignore=accessor.getAnnotation(JsonIgnore.class);
                if(ignore!=null&&ignore.value())continue;
                var json=accessor.getAnnotation(JsonProperty.class);
                if(json!=null&&(request&&json.access()==JsonProperty.Access.READ_ONLY||
                        !request&&json.access()==JsonProperty.Access.WRITE_ONLY))continue;
                String name=json!=null&&!json.value().isEmpty()?json.value():component.getName();
                var value=schema(ResolvableType.forType(component.getGenericType(),t),request,gaps,active);
                if(request){
                    constraints(value,accessor,gaps);
                    boolean nonNull=accessor.isAnnotationPresent(NotNull.class)||accessor.isAnnotationPresent(NotBlank.class)||
                        accessor.isAnnotationPresent(NotEmpty.class)||json!=null&&json.required();
                    if(nonNull)required.add(name);
                    if(component.getType()==java.util.List.class&&"array".equals(value.get("type"))){
                        value.merge("maxItems",100,(a,b)->Math.min(((Number)a).intValue(),100));
                        // Native preflight rejects null elements in every admitted list, even
                        // where a DTO does not repeat @NotNull on its generic argument.
                        value.put("x-rm-null-elements","REJECT");
                        if(component.getAnnotatedType() instanceof java.lang.reflect.AnnotatedParameterizedType listType){
                            var itemType=listType.getAnnotatedActualTypeArguments()[0];
                            constraints(map(value.get("items")),itemType,gaps);
                        }
                    }
                    // Native preflight accepts explicit null for nonprimitive fields; Bean Validation decides requiredness.
                    if(!nonNull&&!component.getType().isPrimitive())
                        value=obj("anyOf",List.of(value,obj("type","null")));
                    if(component.getType().isPrimitive())gaps.add("Primitive omission/default semantics: "+name);
                }
                if(!request&&analyticalNullableResponse(c,name))
                    value=obj("anyOf",List.of(value,obj("type","null")));
                if(!request&&c==kz.rm.intelligence.BusinessConclusionService.Conclusion.class&&name.equals("decisionEligibility"))
                    value.put("const","BLOCKED");
                require(props.put(name,value)==null,"Duplicate JSON property "+c.getName()+" "+name);
            }
            var result=obj("type","object","properties",props);
            if(request)result.put("additionalProperties",false);
            if(!required.isEmpty())result.put("required",List.copyOf(required));
            return result;
        }finally{active.remove(marker);}
    }

    private static void constraints(Map<String,Object> schema,AnnotatedElement element,Set<String> gaps){
        var size=element.getAnnotation(Size.class);
        String type=Objects.toString(schema.get("type"),"");
        if(size!=null){
            String suffix=switch(type){case "string"->"Length";case "array"->"Items";case "object"->"Properties";default->"";};
            if(!suffix.isEmpty()){
                schema.put("min"+suffix,size.min());
                if(size.max()!=Integer.MAX_VALUE)schema.put("max"+suffix,size.max());
            }
        }
        if(element.isAnnotationPresent(NotBlank.class)&&type.equals("string")){
            schema.merge("minLength",1,(a,b)->Math.max(((Number)a).intValue(),1));
            schema.put("pattern","\\S");
        }
        if(element.isAnnotationPresent(NotEmpty.class)){
            String k=switch(type){case "string"->"minLength";case "array"->"minItems";case "object"->"minProperties";default->"";};
            if(!k.isEmpty())schema.merge(k,1,(a,b)->Math.max(((Number)a).intValue(),1));
        }
        if(element.isAnnotationPresent(Email.class))schema.put("format","email");
        var pattern=element.getAnnotation(jakarta.validation.constraints.Pattern.class);
        if(pattern!=null){
            schema.put("x-rm-java-pattern",pattern.regexp());
            if(pattern.flags().length>0)schema.put("x-rm-java-pattern-flags",Arrays.stream(pattern.flags()).map(Enum::name).toList());
            if(pattern.flags().length==0&&PORTABLE_PATTERNS.contains(pattern.regexp())){
                String portable="^(?:"+pattern.regexp()+")$(?![\\s\\S])";
                if(schema.containsKey("pattern"))schema.put("allOf",List.of(obj("pattern",portable)));
                else schema.put("pattern",portable);
            }else gaps.add("Java regex requires ECMA-262 compatibility review");
        }
        if(type.equals("boolean")){
            if(element.isAnnotationPresent(AssertTrue.class))schema.put("const",true);
            if(element.isAnnotationPresent(AssertFalse.class))schema.put("const",false);
        }
        var min=element.getAnnotation(Min.class);if(min!=null)schema.put("minimum",min.value());
        var max=element.getAnnotation(Max.class);if(max!=null)schema.put("maximum",max.value());
        var dmin=element.getAnnotation(DecimalMin.class);if(dmin!=null)schema.put(dmin.inclusive()?"minimum":"exclusiveMinimum",new BigDecimal(dmin.value()));
        var dmax=element.getAnnotation(DecimalMax.class);if(dmax!=null)schema.put(dmax.inclusive()?"maximum":"exclusiveMaximum",new BigDecimal(dmax.value()));
        if(element.isAnnotationPresent(Positive.class))schema.put("exclusiveMinimum",0);
        if(element.isAnnotationPresent(PositiveOrZero.class))schema.put("minimum",0);
        if(element.isAnnotationPresent(Negative.class))schema.put("exclusiveMaximum",0);
        if(element.isAnnotationPresent(NegativeOrZero.class))schema.put("maximum",0);
        var digits=element.getAnnotation(Digits.class);
        if(digits!=null){
            schema.put("x-rm-digits",obj("integer",digits.integer(),"fraction",digits.fraction()));
            if("number".equals(type)&&digits.integer()>=0&&digits.fraction()>=0){
                BigDecimal bound=BigDecimal.TEN.pow(digits.integer());
                schema.put("multipleOf",BigDecimal.ONE.scaleByPowerOfTen(-digits.fraction()));
                schema.put("exclusiveMaximum",bound);
                if(!schema.containsKey("minimum")&&!schema.containsKey("exclusiveMinimum"))
                    schema.put("exclusiveMinimum",bound.negate());
            }
            gaps.add("Decimal lexical scale and numeric coercion require review");
        }
    }

    /** Compare field/type inventory only; requiredness, validation, nullability and actual
     * Jackson behavior still require full contract review. Do not promote candidates here. */
    private static void compareCandidateShape(Map<String,Object> declared,Map<String,Object> inferred,
            Map<String,Object> definitions,String label,Set<String> differences){
        var m=crmUnwrap(declared);
        var i=crmUnwrap(inferred);
        if(m.get("$ref") instanceof String ref){
            require(ref.startsWith(REF),"Unsupported candidate schema reference");
            m=crmUnwrap(map(definitions.get(ref.substring(REF.length()))));
        }
        if(i.containsKey("x-rm-unresolved-java-type")){differences.add(label+":UNRESOLVED_TYPE");return;}
        if(!Objects.equals(m.get("type"),i.get("type"))){differences.add(label+":TYPE");return;}
        if(i.containsKey("format")&&!Objects.equals(m.get("format"),i.get("format")))differences.add(label+":FORMAT");
        if(i.containsKey("enum")&&!Objects.equals(m.get("enum"),i.get("enum")))differences.add(label+":ENUM");
        if(i.containsKey("properties")){
            if(!m.containsKey("properties")){differences.add(label+":FIELDS");return;}
            var mp=map(m.get("properties"));var ip=map(i.get("properties"));
            if(!mp.keySet().equals(ip.keySet()))differences.add(label+":FIELDS");
            for(String name:ip.keySet())if(mp.containsKey(name))
                compareCandidateShape(map(mp.get(name)),map(ip.get(name)),definitions,label+"."+name,differences);
        }
        if(i.containsKey("items")){
            if(!m.containsKey("items"))differences.add(label+":ITEMS");
            else compareCandidateShape(map(m.get("items")),map(i.get("items")),definitions,label+"[]",differences);
        }
    }

    private static Set<String> taskBindingKeys(Map<String,Object> operation){
        var keys=new TreeSet<String>();
        for(Object value:(List<?>)operation.get("parameters")){
            var p=map(value);
            if(Set.of("path","query").contains(p.get("in")))
                require(keys.add(p.get("in")+" "+p.get("name")+" "+p.get("required")),"Duplicate Tasks binding");
        }
        return keys;
    }

    private static boolean reviewedMetric(String key){
        return Set.of("POST /api/v1/tenants/{tenantId}/intelligence/metrics/query",
            "POST /api/v1/tenants/{tenantId}/intelligence/metrics/window",
            "POST /api/v1/tenants/{tenantId}/intelligence/metrics/dashboard").contains(key);
    }
    private static Object expandReviewedRefs(Object node,Map<String,Object> definitions,Set<String> active){
        if(node instanceof Map<?,?>){
            var source=map(node);
            if(source.get("$ref") instanceof String ref){
                require(ref.startsWith(REF)&&source.size()==1,"Unsupported reviewed analytical reference "+ref);
                String name=ref.substring(REF.length());
                require(definitions.containsKey(name)&&active.add(name),"Missing or cyclic analytical schema "+name);
                try{return expandReviewedRefs(definitions.get(name),definitions,active);}
                finally{active.remove(name);}
            }
            var result=new LinkedHashMap<String,Object>();
            source.forEach((k,value)->result.put(k,expandReviewedRefs(value,definitions,active)));
            return result;
        }
        if(node instanceof List<?> values)
            return values.stream().map(value->expandReviewedRefs(value,definitions,active)).toList();
        return node;
    }

    private static void verifyCrmContract(String key,Map<String,Object> manual,Map<String,Object> inferred){
        require(crmParameterKeys(manual).equals(crmParameterKeys(inferred)),"CRM parameter drift "+key);
        require(manual.containsKey("requestBody")==inferred.containsKey("requestBody"),"CRM body drift "+key);
        if(manual.containsKey("requestBody")){
            var m=map(manual.get("requestBody"));var i=map(inferred.get("requestBody"));
            require(Objects.equals(m.get("required"),i.get("required")),"CRM body required drift "+key);
            verifyCrmShape(crmJsonSchema(m),crmJsonSchema(i),key+" request",true);
        }
        var m=map(manual.get("responses"));var i=map(inferred.get("responses"));
        var success=i.keySet().stream().filter(k->k.startsWith("2")).findFirst().orElseThrow();
        require(m.containsKey(success),"CRM success status drift "+key);
        var mr=map(m.get(success));var ir=map(i.get(success));
        require(mr.containsKey("content")==ir.containsKey("content"),"CRM response body drift "+key);
        if(ir.containsKey("content"))verifyCrmShape(crmJsonSchema(mr),crmJsonSchema(ir),key+" response",false);
        for(String status:List.of("400","401","403","503","default")){
            require(m.containsKey(status),"Reviewed problem response missing "+key+" "+status);
            require(map(map(m.get(status)).get("content")).containsKey("application/problem+json"),"Reviewed problem media missing "+key+" "+status);
        }
        if(EMPTY_404.contains(key))require(!map(m.get("404")).containsKey("content"),"CRM absent link must have empty 404");
    }
    private static Set<String> crmParameterKeys(Map<String,Object> op){
        var keys=new TreeSet<String>();
        for(Object p:(List<?>)op.get("parameters")){
            var parameter=map(p);
            require(keys.add(parameter.get("in")+" "+parameter.get("name")+" "+parameter.get("required")),"Duplicate CRM parameter");
        }
        return keys;
    }
    private static Map<String,Object> crmJsonSchema(Map<String,Object> node){
        return map(map(map(node.get("content")).get("application/json")).get("schema"));
    }
    private static Map<String,Object> crmUnwrap(Map<String,Object> schema){
        if(schema.get("anyOf") instanceof List<?> alternatives)
            return alternatives.stream().map(NativeOpenApiQualificationExport::map)
                .filter(s->!"null".equals(s.get("type"))).findFirst().orElseThrow();
        return schema;
    }
    private static void verifyCrmShape(Map<String,Object> manual,Map<String,Object> inferred,String label,boolean request){
        var m=crmUnwrap(manual);var i=crmUnwrap(inferred);
        require(Objects.equals(m.get("type"),i.get("type")),"CRM wire type drift "+label);
        if(i.containsKey("enum"))require(Objects.equals(m.get("enum"),i.get("enum")),"CRM enum drift "+label);
        if(i.containsKey("format"))require(Objects.equals(m.get("format"),i.get("format")),"CRM format drift "+label);
        if(i.containsKey("properties")){
            var mp=map(m.get("properties"));var ip=map(i.get("properties"));
            require(mp.keySet().equals(ip.keySet()),"CRM record field drift "+label);
            if(request)require(new HashSet<>((List<?>)m.getOrDefault("required",List.of())).equals(
                new HashSet<>((List<?>)i.getOrDefault("required",List.of()))),"CRM required field drift "+label);
            for(String name:ip.keySet())verifyCrmShape(map(mp.get(name)),map(ip.get(name)),label+"."+name,request);
        }
        if(i.containsKey("items"))verifyCrmShape(map(m.get("items")),map(i.get("items")),label+"[]",request);
    }

    private static void validateRefs(Object node,Set<String> schemas){
        if(node instanceof Map<?,?> m){
            if(m.containsKey("$ref")){
                String ref=(String)m.get("$ref");
                require(ref.startsWith(REF)&&schemas.contains(ref.substring(REF.length())),"Unresolved schema "+ref);
            }
            for(Object child:m.values())validateRefs(child,schemas);
        }else if(node instanceof Collection<?> c)for(Object child:c)validateRefs(child,schemas);
    }
}
