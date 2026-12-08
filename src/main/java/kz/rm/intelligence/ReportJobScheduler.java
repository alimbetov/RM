package kz.rm.intelligence;

import kz.rm.files.ReportFilePublicationGate;
import kz.rm.files.TrustedReportUpload;
import kz.rm.iam.ReportWorkerAdmission;
import kz.rm.iam.ReportingServiceActorResolver;
import tools.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;

/** Explicitly gated single-tenant candidate worker. One in-flight job per pod,
 * no in-memory work queue and no stored user credentials. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name="rm.reporting.worker.scheduler-enabled",havingValue="true")
class ReportJobScheduler {
    private static final Logger log=LoggerFactory.getLogger(ReportJobScheduler.class);
    private final ReportWorkerAdmission admission;
    private final ReportJobWorker worker;
    private final TrustedReportUpload upload;
    private final ReportingServiceActorResolver resolver;
    private final ObjectMapper mapper;
    private final UUID tenant;
    private final URI endpoint;
    private final String client,secret;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    private final ThreadPoolExecutor executor=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,
        new SynchronousQueue<>(),r->{var t=new Thread(r,"rm-report-worker");t.setDaemon(true);return t;});
    private UUID cursor;
    ReportJobScheduler(ReportWorkerAdmission admission,AuthorizedAnalyticalReadService reader,JdbcTemplate jdbc,
        PlatformTransactionManager manager,ReportFilePublicationGate gate,TrustedReportUpload upload,
        ReportingServiceActorResolver resolver,ObjectMapper mapper,
        @Value("${rm.reporting.worker.runtime-admitted:false}") boolean admitted,
        @Value("${rm.reporting.worker.tenant-id}") String tenant,
        @Value("${rm.reporting.worker.token-uri}") String endpoint,
        @Value("${rm.reporting.worker.client-id}") String client,
        @Value("${rm.reporting.worker.client-secret}") String secret){
        if(!admitted||client.isBlank()||secret.isBlank())throw new IllegalArgumentException("REPORT_WORKER_ADMISSION_REQUIRED");
        this.admission=admission;this.worker=new ReportJobWorker(admission,reader,jdbc,manager,new ReportPublicationLifecycle(jdbc,gate,manager));
        this.upload=upload;this.resolver=resolver;this.mapper=mapper;this.tenant=UUID.fromString(tenant);
        this.endpoint=URI.create(endpoint);this.client=client;this.secret=secret;
        if(!"https".equalsIgnoreCase(this.endpoint.getScheme())||this.endpoint.getHost()==null||
            this.endpoint.getUserInfo()!=null||this.endpoint.getFragment()!=null)
            throw new IllegalArgumentException("REPORT_WORKER_TOKEN_HTTPS_REQUIRED");
    }
    @Scheduled(fixedDelay=60000,initialDelayString="#{T(java.util.concurrent.ThreadLocalRandom).current().nextLong(1000,10001)}")
    public void tick(){
        try{executor.execute(this::boundedStep);}catch(RejectedExecutionException ignored){/* busy or stopped */}
    }
    private void boundedStep(){
        try{
            var principal=resolver.resolve(token());
            var candidates=admission.candidates(principal,tenant,cursor,1);
            if(candidates.isEmpty()){cursor=null;return;}
            cursor=candidates.getFirst();
            worker.execute(principal,tenant,cursor,upload);
        }catch(Exception error){
            // Never log credentials, query params, report contents or exception messages.
            log.warn("RM report worker step failed tenant={} type={}",tenant,error.getClass().getSimpleName());
        }
    }
    @PreDestroy void stop(){
        executor.shutdown();
        // Never release a live database lease or interrupt in-flight publication.
        try{if(!executor.awaitTermination(10,TimeUnit.SECONDS))log.warn("RM report worker lease recovery applies");}
        catch(InterruptedException ex){Thread.currentThread().interrupt();}
    }
    private static String encode(String s){return URLEncoder.encode(s,StandardCharsets.UTF_8);}
    private static HttpResponse.BodySubscriber<byte[]> boundedBody(){
        var delegate=HttpResponse.BodySubscribers.ofByteArray();
        return new HttpResponse.BodySubscriber<byte[]>(){
            private java.util.concurrent.Flow.Subscription subscription;
            private long received;
            private boolean failed;
            public java.util.concurrent.CompletionStage<byte[]> getBody(){return delegate.getBody();}
            public void onSubscribe(java.util.concurrent.Flow.Subscription s){subscription=s;delegate.onSubscribe(s);}
            public void onNext(List<java.nio.ByteBuffer> buffers){
                if(failed)return;
                for(var buffer:buffers)received+=buffer.remaining();
                if(received>65536){
                    failed=true;subscription.cancel();delegate.onError(new java.io.IOException("REPORT_WORKER_TOKEN_RESPONSE_LIMIT"));
                }else delegate.onNext(buffers);
            }
            public void onError(Throwable error){if(!failed)delegate.onError(error);}
            public void onComplete(){if(!failed)delegate.onComplete();}
        };
    }
    private String token(){
        try{
            var request=HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(10))
                .header("Content-Type","application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials&client_id="+encode(client)+"&client_secret="+encode(secret))).build();
            var response=http.send(request,info->boundedBody());
            // Explicit temporary provider pressure/outage uses the existing
            // durable retry budget. Authorization failures remain fail-closed.
            if(response.statusCode()==429||response.statusCode()==503)
                throw new IllegalStateException("REPORT_WORKER_TOKEN_UNAVAILABLE");
            if(response.statusCode()!=200||response.body().length>65536)throw new IllegalStateException("REPORT_WORKER_TOKEN_RESPONSE");
            var root=mapper.readTree(response.body());
            if(root==null||!root.isObject())throw new IllegalStateException("REPORT_WORKER_TOKEN_RESPONSE");
            var node=root.path("access_token");
            if(!node.isString())throw new IllegalStateException("REPORT_WORKER_TOKEN_RESPONSE");
            var token=node.asString();
            if(token.isBlank()||token.length()>16384)throw new IllegalStateException("REPORT_WORKER_TOKEN_RESPONSE");
            return token;
        }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException("REPORT_WORKER_TOKEN_INTERRUPTED");}
         catch(java.io.IOException ex){throw new IllegalStateException("REPORT_WORKER_TOKEN_TRANSPORT");}
    }
}
