package kz.rm.iam;

import jakarta.servlet.http.Cookie;
import kz.rm.crm.*;
import kz.rm.geo.KatoReferenceNotFoundException;
import kz.rm.organization.*;
import kz.rm.sales.*;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Test-only: no synthetic exception endpoint, no production admission change. */
final class NativeRuntimeContractQualification {
    private static final String SENTINEL="contract-sentinel-private-diagnostic";
    private static final String ID="12345678-1234-4321-8123-123456789abc";
    private static final String TENANT="/api/v1/tenants/{tenantId}";
    private static final String ME="/api/v1/iam/me";
    private static final String IAM=TENANT+"/iam";
    private NativeRuntimeContractQualification(){}

    private static String materialize(String path){
        return path.replace("{publicRef}","A".repeat(32))
            .replace("{currency}","USD").replace("{purpose}","ACCOUNTING").replace("{ownerType}","CUSTOMER")
            .replace("{code}",path.contains("/packaging-catalog/")?"PACK01":"750000000")
            .replaceAll("\\{[^}]+\\}",ID);
    }
    private static Map<String,Object> variables(String path) {
        var result=new LinkedHashMap<String,Object>();
        var matcher=java.util.regex.Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]*)}").matcher(path);
        while(matcher.find()){
            String name=matcher.group(1);
            Object value=switch(name){
                case "publicRef" -> "A".repeat(32);
                case "token" -> "A".repeat(43);
                case "currency" -> "USD";
                case "purpose" -> "ACCOUNTING";
                case "ownerType" -> "CUSTOMER";
                case "code" -> path.contains("/packaging-catalog/")?"PACK01":"750000000";
                default -> ID;
            };
            result.put(name,value);
        }
        return result;
    }
    private static WebApplicationContext context(MockMvc mvc) {
        return java.util.Objects.requireNonNull(mvc.getDispatcherServlet().getWebApplicationContext());
    }
    private static String origin(MockMvc mvc) {
        return context(mvc).getBean(kz.rm.url.PublicUrlResolver.class).origin().toString();
    }
    private static MockHttpServletRequestBuilder call(MockMvc mvc,String verb,String path){
        var resolver=context(mvc).getBean(kz.rm.url.ApiOperationUrlResolver.class);
        var uri=resolver.resolve(org.springframework.web.bind.annotation.RequestMethod.valueOf(verb),path,variables(path));
        assertThat(uri.getPath()).isEqualTo(materialize(path));
        return request(HttpMethod.valueOf(verb),uri).secure(true);
    }

    /** Real application mapping, including non-native operations enabled in this context.
     * Route identity and configured origin are independent of endpoint authorization. */
    static void canonicalUrlInventory(WebApplicationContext context,MockMvc mvc,
            RequestMappingHandlerMapping mappings) throws Exception {
        var urls=context.getBean(kz.rm.url.PublicUrlResolver.class);
        var resolver=context.getBean(kz.rm.url.ApiOperationUrlResolver.class);
        var alternate=new kz.rm.url.PublicUrlResolver(new kz.rm.url.RmUrlProperties("https","migration.example.test",8443,"/rm"));
        int count=0;
        for(var entry:mappings.getHandlerMethods().entrySet()){
            for(String path:entry.getKey().getPatternValues()){
                if(!path.startsWith("/api/v1/"))continue;
                assertThat(entry.getKey().getMethodsCondition().getMethods()).as(path).isNotEmpty();
                for(var method:entry.getKey().getMethodsCondition().getMethods()){
                    var actual=resolver.resolve(method,path,variables(path));
                    String expected=materialize(path).replace("{token}","A".repeat(43));
                    // Token is a separate fixture; native paths use UUID/ref fixtures.
                    if(path.contains("{token}"))expected=materialize(path.replace("{token}","A".repeat(43)));
                    assertThat(actual.toString()).as(method+" "+path).isEqualTo(urls.baseUrl()+expected);
                    assertThat(alternate.resolve(expected).toString()).isEqualTo("https://migration.example.test:8443/rm"+expected);
                    count++;
                }
            }
        }
        assertThat(count).isGreaterThanOrEqualTo(361);
        var health=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .get(kz.rm.url.ApiRoutes.HEALTH).header("Host","untrusted.example.test")
            .header("X-Forwarded-Host","untrusted.example.test")).andReturn().getResponse();
        assertThat(health.getStatus()).isEqualTo(200);
        assertThat(health.getHeader("X-RM-Public-Base")).isEqualTo(urls.baseUrl().toString());
        assertThat(health.getHeader("X-RM-Api-Base")).isEqualTo(urls.apiBaseUrl().toString());
    }
    private static void problem(MockHttpServletResponse response,int status,String code,String label) throws Exception {
        assertThat(response.getStatus()).as(label+" status").isEqualTo(status);
        assertThat(response.getContentType()).as(label+" media").startsWith("application/problem+json");
        assertThat(response.getHeader("Cache-Control")).as(label+" cache").contains("no-store");
        var body=new ObjectMapper().readTree(response.getContentAsString());
        assertThat(body.path("status").asInt()).as(label+" body status").isEqualTo(status);
        assertThat(body.path("code").asText()).as(label+" error code").isEqualTo(code);
        assertThat(body.path("type").asText()).as(label+" type").isEqualTo(
            "urn:rm:problem:"+code.toLowerCase(Locale.ROOT).replace('_','-'));
        assertThat(body.path("title").asText()).isNotBlank();
        assertThat(body.path("detail").asText()).isEqualTo(body.path("title").asText());
        assertThat(response.getContentAsString()).doesNotContain(SENTINEL);
        if(status==429||status==503)assertThat(response.getHeader("Retry-After")).as(label).isEqualTo("60");
    }

    static void negativeAdmission(MockMvc mvc,Cookie csrf) throws Exception {
        int routes=0,session=0,unsafe=0,checks=0;
        try(var input=NativeRuntimeContractQualification.class.getResourceAsStream("/contracts/native-v1.routes")){
            assertThat(input).isNotNull();
            for(String line:new String(input.readAllBytes(),StandardCharsets.UTF_8).lines().toList()){
                String[] parts=line.split(" ");
                String verb=parts[0],path=parts[1],mode=parts[2];
                boolean write=!verb.equals("GET")&&!verb.equals("HEAD");
                routes++;
                problem(mvc.perform(call(mvc,verb,path).header("Origin","https://wrong.example.test"))
                    .andReturn().getResponse(),403,"ACCESS_DENIED",line+" wrong origin");
                checks++;
                problem(mvc.perform(call(mvc,verb,path).header("Origin",origin(mvc))
                    .header("Authorization","Bearer "+SENTINEL)).andReturn().getResponse(),
                    401,"INVALID_SESSION",line+" bearer");
                checks++;
                if(write){
                    unsafe++;
                    problem(mvc.perform(call(mvc,verb,path).header("Origin",origin(mvc)).cookie(csrf))
                        .andReturn().getResponse(),403,"ACCESS_DENIED",line+" missing CSRF header");
                    checks++;
                }
                if(mode.equals("SESSION")){
                    session++;
                    var anonymous=call(mvc,verb,path).header("Origin",origin(mvc));
                    if(write)anonymous.cookie(csrf).header("X-RM-CSRF",csrf.getValue());
                    problem(mvc.perform(anonymous).andReturn().getResponse(),
                        401,"INVALID_SESSION",line+" anonymous with valid CSRF");
                    checks++;
                }
            }
        }
        // Frozen native-v1 inventory: count all 361 independently reviewed routes,
        // including the five GAZ additions. Keep cardinality assertions explicit.
        assertThat(routes).as("Native route inventory").isEqualTo(361);
        assertThat(session).as("Session admission routes").isEqualTo(354);
        assertThat(unsafe).as("CSRF protected mutation routes").isEqualTo(197);
        assertThat(checks).as("Executed negative admission checks").isEqualTo(1273);
    }

    static void malformedRequests(MockMvc mvc,RequestMappingHandlerMapping mappings,Cookie session,Cookie csrf) throws Exception {
        int checked=0;
        for(var entry:mappings.getHandlerMethods().entrySet()){
            var handler=entry.getValue();
            if(!kz.rm.http.NativeHttpContracts.isNativeController(handler.getBeanType()))continue;
            if(Arrays.stream(handler.getMethod().getParameters()).noneMatch(
                p->p.isAnnotationPresent(org.springframework.web.bind.annotation.RequestBody.class)))continue;
            for(var method:entry.getKey().getMethodsCondition().getMethods())
                for(String path:entry.getKey().getPatternValues()){
                    String verb=method.name(),label=verb+" "+path;
                    for(String invalid:List.of("{\""+SENTINEL+"\":true}","{\"duplicate\":1,\"duplicate\":2}","{} {}")){
                        var call=call(mvc,verb,path).header("Origin",origin(mvc)).cookie(session,csrf)
                            .header("X-RM-CSRF",csrf.getValue()).contentType("application/json").content(invalid);
                        var result=mvc.perform(call).andReturn();
                        problem(result.getResponse(),400,"INVALID_REQUEST",label);
                        assertThat(result.getResolvedException()).as(label+" JSON conversion/preflight")
                            .isInstanceOf(org.springframework.http.converter.HttpMessageNotReadableException.class);
                    }
                    checked++;
                }
        }
        assertThat(checked).isPositive();
        // The runtime inventory is checked against the OpenAPI exporter separately.
    }

    private static void fields(ObjectMapper mapper,Object fixture,String... expected) throws Exception {
        var json=mapper.readTree(mapper.writeValueAsString(fixture));
        assertThat(json.isObject()).isTrue();
        var names=new TreeSet<String>();
        for(var property:json.properties())names.add(property.getKey());
        assertThat(names).as(fixture.getClass().getName()).containsExactlyInAnyOrder(expected);
    }

    static void sensitiveSerialization(WebApplicationContext context) throws Exception {
        // Use the application's configured Jackson bean, not a fresh default mapper.
        var mapper=context.getBean(ObjectMapper.class);
        UUID id=UUID.fromString(ID);
        Instant time=Instant.parse("2026-01-01T00:00:00Z");
        String proof="A".repeat(43);
        fields(mapper,new NativeSessionService.SessionView(id,time,time,time,true),
            "id","createdAt","lastActivityAt","expiresAt","current");
        fields(mapper,new GlobalUserProfileService.Profile(id,"Synthetic", "+77000000000",3),
            "userId","displayName","phoneE164","rowVersion");
        fields(mapper,new TenantEmployeeDirectory.Employee(id,"EMP01","Synthetic","Employee","Middle","MEMBER","ACTIVE",3),
            "userId","employeeNumber","lastName","firstName","middleName","membershipRole","status","rowVersion","avatar");
        fields(mapper,new EmailIdentityService.EmailVerificationStatus(true),"emailVerified");
        fields(mapper,new EmailIdentityService.EmailChangeStatus(true,false),"currentEmailVerified","pendingEmailVerified");
        fields(mapper,new TenantInvitationCodeService.ShareCode(proof,time),"token","expiresAt");
        fields(mapper,new IamAuthController.CsrfResponse("X-RM-CSRF",proof),"headerName","token");
        fields(mapper,new SalesPickupHandoverService.Issued(proof,time,1),"rawProof","expiresAt","generation");
        fields(mapper,new SalesReturnReceptionProofService.Issued(proof,time,1),"rawProof","expiresAt","generation");
        fields(mapper,new kz.rm.files.FileUploadIntent(id,"STAGED","PENDING","image/png",100),
            "fileId","state","scanStatus","mimeType","declaredSizeBytes");
        fields(mapper,new kz.rm.files.FileAttachmentSummary(id,id,id,"CRM","image/png",100,time),
            "attachmentId","fileId","customerId","purpose","mimeType","sizeBytes","createdAt");
        var period=new kz.rm.intelligence.PeriodResolver.Period(time,time.plusSeconds(86400),"UTC",1);
        var query=new kz.rm.intelligence.AuthorizedAnalyticalReadService.Query(
            kz.rm.intelligence.AuthorizedAnalyticalReadService.Metric.BOOKED_ORDERS,1,
            kz.rm.intelligence.PeriodResolver.Code.D,java.time.LocalDate.of(2026,1,1),null,null,null,List.of(),null);
        var metric=new kz.rm.intelligence.AuthorizedAnalyticalReadService.Result(query.metric(),1,period,null,
            kz.rm.intelligence.DataQuality.MISSING,kz.rm.intelligence.AuthorizedAnalyticalReadService.Route.L0,
            "NO_MATCHING_ACTIVE_GENERATION","NO_QUALIFIED_OBSERVATION","COUNT",null,null,null,0,time);
        var metricJson=mapper.readTree(mapper.writeValueAsString(metric));
        assertThat(metricJson.path("quality").asText()).isEqualTo("MISSING");
        assertThat(metricJson.path("value").isNull()||metricJson.path("value").isMissingNode()).isTrue();
        assertThat(metricJson.path("generation").isNull()||metricJson.path("generation").isMissingNode()).isTrue();
        var conclusion=new kz.rm.intelligence.BusinessConclusionService.Conclusion(2,id,id,
            new kz.rm.intelligence.BusinessConclusionService.Policy(1,BigDecimal.ONE,BigDecimal.ZERO,null,null,null),
            List.of(new kz.rm.intelligence.BusinessConclusionService.Evidence(query,List.of(metric))),List.of(),
            kz.rm.intelligence.BusinessConclusionService.DecisionEligibility.BLOCKED);
        fields(mapper,conclusion,"version","tenant","actor","policy","evidence","findings","decisionEligibility");
        var conclusionJson=mapper.readTree(mapper.writeValueAsString(conclusion));
        assertThat(conclusionJson.path("decisionEligibility").asText()).isEqualTo("BLOCKED");
        assertThat(conclusionJson.path("evidence").get(0).path("points").get(0).path("quality").asText()).isEqualTo("MISSING");
        // Wire allowlists for domain projections, not persistence entities.
        fields(mapper,new CrmCustomerService.Customer(id,id,"COMPANY","Synthetic","ZONE","750000000","ACTIVE",3,id),
            "tenantId","id","type","name","regionZoneId","katoCode","status","rowVersion","primaryCategoryId");
        fields(mapper,new CrmCustomerService.Contact(id,id,id,"Synthetic","synthetic@example.test","+77000000000","ACTIVE",3,true),
            "tenantId","id","customerId","name","email","phone","status","rowVersion","primary");
        fields(mapper,new CrmBuyerLinkService.Link(id,id,id,id,CrmBuyerLinkService.State.CONFIRMED,3),
            "tenantId","id","customerId","buyerUserId","state","rowVersion");
        fields(mapper,new CrmBuyerLinkService.BuyerOrder(id,"COMPLETED",time),"orderId","status","createdAt");
        fields(mapper,new kz.rm.sales.dto.SalesOrderDto(id,"COMPLETED",BigDecimal.TEN,"KZT",time,3),
            "id","status","totalAmount","currency","createdAt","rowVersion");
        fields(mapper,new kz.rm.inventory.dto.StockBalanceDto(id,id,id,BigDecimal.TEN,BigDecimal.ONE,new BigDecimal("9"),3),
            "tenantId","locationId","itemId","onHand","reserved","available","rowVersion");
        fields(mapper,new kz.rm.inventory.dto.InventoryMovementDto(id,id,id,id,BigDecimal.ONE,BigDecimal.ONE,BigDecimal.TEN,
            "RECEIPT","RECEIPT","RECEIPT",id,"ORDER",id,id,time),
            "id","tenantId","locationId","itemId","delta","beforeQuantity","afterQuantity","movementKind","reasonCode",
            "businessReasonCode","actorUserId","sourceType","sourceId","reservationId","recordedAt");
        var notification=new kz.rm.evt.NotificationDetailDto(id,id,1,id,"Synthetic notification",time,null,
            new kz.rm.evt.NotificationDetailDto.Target(kz.rm.evt.NotificationDetailDto.TargetType.SALES_ORDER,id));
        fields(mapper,notification,"id","rule","revision","event","plainText","createdAt","readAt","target");
        fields(mapper,notification.target(),"type","id");
        assertThat(mapper.valueToTree(notification.target()).path("type").asText()).isEqualTo("SALES_ORDER");
        var transferHeader=new kz.rm.inventory.dto.StockTransferDto(id,id,id,id,id,BigDecimal.ONE,id,time);
        var transferOut=new kz.rm.inventory.dto.InventoryMovementDto(id,id,id,id,BigDecimal.ONE.negate(),
            BigDecimal.ONE,BigDecimal.ZERO,"TRANSFER","TRANSFER_OUT",null,id,"TRANSFER",id,null,time);
        var transferIn=new kz.rm.inventory.dto.InventoryMovementDto(id,id,id,id,BigDecimal.ONE,
            BigDecimal.ZERO,BigDecimal.ONE,"TRANSFER","TRANSFER_IN",null,id,"TRANSFER",id,null,time);
        var transferDetail=kz.rm.inventory.dto.StockTransferDetailDto.of(transferHeader,transferOut,transferIn);
        fields(mapper,transferDetail,"id","tenantId","sourceLocationId","targetLocationId","itemId",
            "quantity","postedBy","postedAt","status","transferOut","transferIn");
        var transferJson=mapper.readTree(mapper.writeValueAsString(transferDetail));
        assertThat(transferJson.path("status").asText()).isEqualTo("POSTED");
        assertThat(transferJson.path("transferOut").path("reasonCode").asText()).isEqualTo("TRANSFER_OUT");
        assertThat(transferJson.path("transferIn").path("reasonCode").asText()).isEqualTo("TRANSFER_IN");
        fields(mapper,new kz.rm.organization.dto.LocationDto(id,id,OrganizationLocationEntity.Type.WAREHOUSE,
            "Synthetic","750000000","Address",OrganizationLocationEntity.Status.ACTIVE,time,time,3),
            "id","workspaceId","type","name","katoCode","addressLine","status","createdAt","updatedAt","rowVersion");
        fields(mapper,new kz.rm.fx.auto.FxAutoDraftApprovalService.Receipt(id,id,id,"a".repeat(64),"b".repeat(64),time,1),
            "approvalId","policyId","revisionId","payloadSha256","scopeSha256","expiresAt","targetCount");
        var task=new kz.rm.tasks.TaskService.Task(id,id,"Review order",id,id,kz.rm.tasks.TaskState.OPEN,time,0);
        fields(mapper,task,"tenantId","id","title","assigneeUserId","createdBy","state","dueAt","version");
        fields(mapper,new kz.rm.tasks.TaskService.Event(id,id,id,"CREATED",kz.rm.tasks.TaskState.OPEN,
            kz.rm.tasks.TaskState.OPEN,0L,1L,time,id,id,time,time,"SOURCE_CANCELLED"),
            "id","taskId","actorUserId","action","from","to","previousVersion","newVersion","occurredAt",
            "previousAssigneeUserId","nextAssigneeUserId","previousDueAt","nextDueAt","reasonCode");
        fields(mapper,new kz.rm.tasks.TaskService.QueuePage(List.of(task),id),"items","nextAfterId");
        fields(mapper,new kz.rm.tasks.TaskCrmFollowupService.Link(id,id,id,id,time),
            "tenantId","taskId","interactionId","createdBy","linkedAt");
        var pendingTask=new kz.rm.tasks.TaskCrmReconciliationService.Pending(id,kz.rm.tasks.TaskState.OPEN,id,0);
        fields(mapper,pendingTask,"taskId","state","assigneeUserId","version");
        fields(mapper,new kz.rm.tasks.TaskCrmReconciliationService.PendingPage(List.of(pendingTask),id),"items","nextAfterTaskId");
        fields(mapper,new kz.rm.tasks.TaskCalendarHttpPage.Cursor(time,id),"lastDate","lastTaskId");
        fields(mapper,new kz.rm.tasks.TaskReadModelController.OverdueCursor(time,id),"lastDueAt","lastTaskId");
        fields(mapper,new kz.rm.tasks.TaskManagementController.OverdueCursor(time,id),"afterDueAt","afterTaskId");
        fields(mapper,new kz.rm.tasks.TaskManagementController.OverduePage(time,List.of(),
            new kz.rm.tasks.TaskManagementController.OverdueCursor(time,id)),"evaluatedAt","items","nextCursor");
        var proposal=new SalesPriceProposalService.Result(id,id,id,"AGREED",2,1,
            new BigDecimal("90.0000"),1,"KZT",null,time);
        // nextActor may be null; the accessor is separately required in the serialized result.
        var json=mapper.readTree(mapper.writeValueAsString(proposal));
        assertThat(json.path("revision").asLong()).isEqualTo(2);
        assertThat(json.path("agreedRevision").asLong()).isEqualTo(1);
        var pending=new SalesPriceProposalService.Result(id,id,null,"OPEN",1,1,
            new BigDecimal("90.0000"),1,"KZT","SELLER",time);
        var pendingJson=mapper.readTree(mapper.writeValueAsString(pending));
        assertThat(pendingJson.path("agreedRevision").isNull()||pendingJson.path("agreedRevision").isMissingNode()).isTrue();
    }

    static void typedErrorMatrix(WebApplicationContext context,RequestMappingHandlerMapping mappings) throws Exception {
        var resolver=context.getBean("handlerExceptionResolver",HandlerExceptionResolver.class);
        String crm="GET "+TENANT+"/crm/customers/{id}",org="GET "+TENANT+"/organization/locations/{locationId}";
        String sales="GET "+TENANT+"/sales/orders/{orderId}",profile="GET "+ME+"/profile";
        int cases=0;
        for(var code:CrmConflictException.Code.values()){
            resolve(context,mappings,resolver,crm,new CrmConflictException(code,SENTINEL),409,code.name());cases++;
        }
        for(var code:CrmNotFoundException.Code.values()){
            resolve(context,mappings,resolver,crm,new CrmNotFoundException(code,SENTINEL),404,code.name());cases++;
        }
        for(var code:OrganizationConflictException.Code.values()){
            resolve(context,mappings,resolver,org,new OrganizationConflictException(code,SENTINEL),409,code.name());cases++;
        }
        resolve(context,mappings,resolver,org,new OrganizationNotFoundException(SENTINEL),404,"LOCATION_NOT_FOUND");cases++;
        for(var code:PickingConflictException.Code.values()){
            resolve(context,mappings,resolver,sales,new PickingConflictException(code),409,code.name());cases++;
        }
        for(var code:CommercialConflictException.Code.values()){
            resolve(context,mappings,resolver,sales,new CommercialConflictException(code),409,code.name());cases++;
        }
        for(var code:IamAccessException.Code.values()){
            int status=switch(code){
                case INVALID_CREDENTIALS,INVALID_SESSION->401;
                case INVALID_PROOF->400;
                case ACCESS_DENIED->403;
                default->409;
            };
            resolve(context,mappings,resolver,profile,new IamAccessException(code,SENTINEL),status,code.name());cases++;
        }
        for(var code:IamLifecycleException.Code.values()){
            resolve(context,mappings,resolver,profile,new IamLifecycleException(code,SENTINEL),
                code==IamLifecycleException.Code.CREDENTIAL_BUSY?503:409,code.name());cases++;
        }
        for(var code:IamProfileException.Code.values()){
            resolve(context,mappings,resolver,profile,new IamProfileException(code,SENTINEL),
                code==IamProfileException.Code.PROFILE_NOT_PROVISIONED?404:409,code.name());cases++;
        }
        resolve(context,mappings,resolver,"GET /api/v1/reference/kato/territories/{code}",
            new KatoReferenceNotFoundException(),404,"KATO_TERRITORY_NOT_FOUND");cases++;
        resolve(context,mappings,resolver,"GET "+IAM+"/members/{userId}",
            new IamManagementNotFoundException("IAM_MEMBER_NOT_FOUND"),404,"IAM_MEMBER_NOT_FOUND");cases++;
        resolve(context,mappings,resolver,"GET "+IAM+"/members/{userId}/personnel",
            new TenantEmployeeException("IAM_EMPLOYEE_VERSION_CONFLICT"),409,"IAM_EMPLOYEE_VERSION_CONFLICT");cases++;
        resolve(context,mappings,resolver,crm,new org.springframework.dao.OptimisticLockingFailureException(SENTINEL),409,"CRM_CONCURRENT_UPDATE");cases++;
        resolve(context,mappings,resolver,profile,new NativeRateLimitException(),429,"AUTH_RATE_LIMITED");cases++;
        resolve(context,mappings,resolver,profile,new IllegalArgumentException(SENTINEL),400,"INVALID_REQUEST");cases++;
        resolve(context,mappings,resolver,profile,new IllegalStateException(SENTINEL),500,"INTERNAL_ERROR");cases++;
        resolve(context,mappings,resolver,profile,new java.io.IOException(SENTINEL),503,"BINARY_IO_UNAVAILABLE");cases++;
        // Constructor is package-private: use test-only reflection to preserve the service API.
        var taskConstructor=kz.rm.tasks.TaskConflictException.class.getDeclaredConstructor(String.class);
        taskConstructor.setAccessible(true);
        for(var entry:Map.of(
            "PUT "+TENANT+"/tasks/{taskId}/assignee",List.of("TASK_REQUEST_REPLAY_CONFLICT","TASK_STALE_VERSION",
                "TASK_REASSIGN_STATE_INVALID","TASK_CONCURRENT_MODIFICATION","TASK_RECEIPT_SUPERSEDED","TASK_NO_CHANGE"),
            "PUT "+TENANT+"/tasks/{taskId}/due-at",List.of("TASK_RESCHEDULE_TERMINAL"),
            "POST "+TENANT+"/tasks/{taskId}/start",List.of("TASK_TRANSITION_INVALID"),
            "POST "+TENANT+"/tasks/{taskId}/cancel",List.of("TASK_CANCEL_TERMINAL"),
            "POST "+TENANT+"/tasks/{taskId}/archive",List.of("TASK_ARCHIVE_REQUIRES_COMPLETED"),
            "POST "+TENANT+"/iam/responsibility/tasks/{taskId}/stop",List.of("TASK_ASSIGNEE_AVAILABLE","TASK_RECOVERY_STATE_INVALID"),
            "POST "+TENANT+"/iam/responsibility/tasks/{taskId}/requeue",List.of("TASK_REQUEUE_STATE_INVALID"),
            "POST "+TENANT+"/crm/interactions/{interactionId}/tasks",List.of("TASK_CRM_INTERACTION_NOT_ACTIVE","TASK_CRM_LINK_REPLAY_CONFLICT"),
            "POST "+TENANT+"/crm/interactions/{interactionId}/tasks/{taskId}/reconcile-cancelled",List.of("TASK_CRM_SOURCE_NOT_CANCELLED")
        ).entrySet())for(String code:entry.getValue()){
            resolve(context,mappings,resolver,entry.getKey(),taskConstructor.newInstance(code),409,code);cases++;
        }
        resolve(context,mappings,resolver,"POST "+TENANT+"/crm/interactions/{interactionId}/tasks",
            new IllegalStateException(SENTINEL),500,"INTERNAL_ERROR");cases++;
        assertThat(cases).isGreaterThanOrEqualTo(100);
        var security=new MockHttpServletResponse();
        RmSecurityProblems.write(security,503,"AUTHENTICATION_UNAVAILABLE");
        problem(security,503,"AUTHENTICATION_UNAVAILABLE","security filter unavailable");
    }

    private static void resolve(WebApplicationContext context,RequestMappingHandlerMapping mappings,
                                HandlerExceptionResolver resolver,String route,Exception error,int status,String code) throws Exception {
        int split=route.indexOf(' ');
        String verb=route.substring(0,split),path=route.substring(split+1);
        HandlerMethod handler=mappings.getHandlerMethods().entrySet().stream()
            .filter(e->e.getKey().getPatternValues().contains(path)&&e.getKey().getMethodsCondition().getMethods().stream()
                .anyMatch(m->m.name().equals(verb)))
            .map(Map.Entry::getValue).filter(h->kz.rm.http.NativeHttpContracts.isNativeController(h.getBeanType()))
            .findFirst().orElseThrow(()->new AssertionError("Missing native handler "+route));
        var request=new MockHttpServletRequest(context.getServletContext(),verb,materialize(path));
        request.setSecure(true);
        request.addHeader("Accept","application/problem+json");
        var response=new MockHttpServletResponse();
        var resolved=resolver.resolveException(request,response,handler,error);
        assertThat(resolved).as(route+" "+code+" MVC resolution").isNotNull();
        problem(response,status,code,route);
    }
}
