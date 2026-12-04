package kz.rm.intelligence;

import com.sun.net.httpserver.HttpsServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpExchange;
import kz.rm.RmApplication;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.*;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** Test-only loopback HTTPS issuer. Private TLS/JWT keys are ephemeral.
 * Trust is installed only in this child JVM, not in application defaults or CI host. */
public final class SchedulerOidcTransportWorker {
    private static final String CLIENT="rm-intraday",SECRET="scheduler-test-only",AUDIENCE="rm-service";
    private static final char[] STORE_PASSWORD="changeit".toCharArray();
    private SchedulerOidcTransportWorker(){}

    public static void main(String[] args) throws Exception {
        var keys=KeyStore.getInstance("PKCS12");
        try(var in=Files.newInputStream(Path.of(args[0]))){keys.load(in,STORE_PASSWORD);}
        var km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(keys,STORE_PASSWORD);
        var tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(keys);
        var tls=SSLContext.getInstance("TLS");tls.init(km.getKeyManagers(),tm.getTrustManagers(),null);
        SSLContext.setDefault(tls);
        HttpsURLConnection.setDefaultSSLSocketFactory(tls.getSocketFactory());
        var key=(PrivateKey)keys.getKey("scheduler",STORE_PASSWORD);
        var pub=(RSAPublicKey)keys.getCertificate("scheduler").getPublicKey();
        var issuer=HttpsServer.create(new InetSocketAddress("127.0.0.1",0),0);
        issuer.setHttpsConfigurator(new HttpsConfigurator(tls));
        String base="https://127.0.0.1:"+issuer.getAddress().getPort();
        var mode=new AtomicReference<String>("close");
        var subject=new AtomicReference<String>();
        var jwksReads=new AtomicInteger();var redirectReads=new AtomicInteger();
        var tokenRequests=new AtomicInteger();
        issuer.createContext("/jwks",e->{
            jwksReads.incrementAndGet();
            respond(e,200,"{\"keys\":[{\"kty\":\"RSA\",\"kid\":\"scheduler\",\"use\":\"sig\",\"alg\":\"RS256\",\"n\":\""
                +unsigned(pub.getModulus())+"\",\"e\":\""+unsigned(pub.getPublicExponent())+"\"}]}");
        });
        issuer.createContext("/redirect-target",e->{redirectReads.incrementAndGet();respond(e,400,"{}");});
        issuer.createContext("/token",e->{
            try(e){
                String form=new String(e.getRequestBody().readNBytes(4096),StandardCharsets.UTF_8);
                if(!"POST".equals(e.getRequestMethod())||!"application/x-www-form-urlencoded".equals(e.getRequestHeaders().getFirst("Content-Type"))
                    ||!("grant_type=client_credentials&client_id="+CLIENT+"&client_secret="+SECRET).equals(form)){
                    respond(e,400,"{}");return;
                }
                tokenRequests.incrementAndGet();
                switch(mode.get()){
                    case "close" -> {return;} // real connection closes before any response headers
                    case "oversize" -> respond(e,200,"{\"access_token\":\""+"x".repeat(70000)+"\"}");
                    case "rate-limit" -> respond(e,429,"{\"error\":\"rate_limited\"}");
                    case "unauthorized" -> respond(e,401,"{\"error\":\"invalid_client\"}");
                    case "unavailable" -> respond(e,503,"{\"error\":\"temporarily_unavailable\"}");
                    case "redirect" -> {e.getResponseHeaders().set("Location",base+"/redirect-target");respond(e,302,"{}");}
                    case "wrong-client","valid" -> {
                        try{respond(e,200,"{\"access_token\":\""+token(key,base,subject.get(),mode.get().equals("valid")?CLIENT:"wrong-client")+"\"}");}
                        catch(Exception ex){throw new java.io.IOException("synthetic signing failed",ex);}
                    }
                    default -> respond(e,400,"{}");
                }
            }
        });
        issuer.start();
        try(var ctx=new SpringApplicationBuilder(RmApplication.class).profiles("test")
            .web(WebApplicationType.SERVLET).run("--server.port=-1",
                "--rm.mvp.service-mode.enabled=true","--rm.currency.commerce-admission.enabled=true",
                "--rm.intelligence.scheduler.enabled=false","--rm.intelligence.scheduler.intraday-enabled=true",
                "--rm.intelligence.scheduler.intraday-runtime-admitted=true","--rm.intelligence.scheduler.intraday-scopes="+args[1],
                "--rm.intelligence.scheduler.service-token-uri="+base+"/token","--rm.intelligence.scheduler.service-jwks-uri="+base+"/jwks",
                "--rm.intelligence.scheduler.service-issuer="+base,"--rm.intelligence.scheduler.service-audience="+AUDIENCE,
                "--rm.intelligence.scheduler.service-client-id="+CLIENT,"--rm.intelligence.scheduler.service-client-secret="+SECRET)){
            var jdbc=ctx.getBean(JdbcTemplate.class);
            var jobs=ctx.getBean(AnalyticalJobRepository.class);
            var worker=ctx.getBean(IntradayWorker.class);
            String[] scopes=args[1].split(",");
            assertEquals(6,scopes.length);
            for(int i=0;i<scopes.length;i++){
                String[] pair=scopes[i].split("=");
                UUID tenant=UUID.fromString(pair[0]),account=UUID.fromString(pair[1].split(":")[0]);
                subject.set(jdbc.queryForObject("SELECT external_subject FROM public.iam_user_account WHERE id=?",String.class,account));
                worker.plan(tenant);
                UUID job=jdbc.queryForObject("SELECT job_id FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_type='INTRADAY'",UUID.class,tenant);
                if(i==0||i==2){
                    int attempt=0;
                    for(String fault:i==0?List.of("close","oversize"):List.of("rate-limit","unavailable")){
                        attempt++;
                        mode.set(fault);
                        var c=claim(jobs,tenant,job);
                        assertEquals(AnalyticalJobService.RunResult.RETRY,worker.run(c));
                        assertState(jdbc,tenant,job,"PENDING","TRANSIENT",false);
                        assertTrue(jobs.renew(c,300).isEmpty());
                        assertRetryDelay(jdbc,tenant,job,attempt,attempt==1?60:300);
                        // Advance only the test retry's scheduling deadline; do
                        // not rewrite attempts, state, result or failure count.
                        assertEquals(1,jdbc.update("""
                            UPDATE crm.int_analytics_job_run SET next_attempt_at=clock_timestamp()
                            WHERE tenant_id=? AND job_id=? AND status='PENDING'
                            """,tenant,job));
                    }
                    mode.set("valid");
                    var c=claim(jobs,tenant,job);
                    assertEquals(3L,c.token());
                    assertEquals(AnalyticalJobService.RunResult.COMPLETED,worker.run(c));
                    assertState(jdbc,tenant,job,"COMPLETED",null,true);
                    assertTrue(jobs.claimNext(UUID.randomUUID(),Map.of(),Set.of(tenant),1,300).isEmpty());
                }else if(i==5){
                    for(int attempt=1;attempt<=4;attempt++){
                        mode.set(attempt%2==1?"rate-limit":"unavailable");
                        var c=claim(jobs,tenant,job);
                        assertEquals(attempt,c.token());
                        assertEquals(AnalyticalJobService.RunResult.RETRY,worker.run(c));
                        assertState(jdbc,tenant,job,attempt==4?"FAILED":"PENDING","TRANSIENT",false);
                        assertRetryDelay(jdbc,tenant,job,attempt,attempt==1?60:attempt==2?300:900);
                        assertTrue(jobs.claimNext(UUID.randomUUID(),Map.of(),Set.of(tenant),1,300).isEmpty(),
                            "retry backoff or terminal fence bypassed");
                        if(attempt<4)assertEquals(1,jdbc.update("""
                            UPDATE crm.int_analytics_job_run SET next_attempt_at=clock_timestamp()
                            WHERE tenant_id=? AND job_id=? AND status='PENDING'
                            """,tenant,job));
                    }
                    mode.set("valid");
                    int before=tokenRequests.get();
                    assertTrue(jobs.claimNext(UUID.randomUUID(),Map.of(),Set.of(tenant),1,300).isEmpty());
                    assertEquals(before,tokenRequests.get(),"terminal job contacted token endpoint");
                }else{
                    mode.set(switch(i){case 1->"wrong-client";case 4->"unauthorized";default->"redirect";});
                    var c=claim(jobs,tenant,job);
                    assertEquals(AnalyticalJobService.RunResult.BLOCKED,worker.run(c));
                    assertState(jdbc,tenant,job,"BLOCKED",i==1?"POLICY_CHANGED":"EXECUTION_REJECTED",false);
                    assertTrue(jobs.claimNext(UUID.randomUUID(),Map.of(),Set.of(tenant),1,300).isEmpty());
                }
            }
            assertTrue(jwksReads.get()>0,"real JWKS endpoint was not used");
            assertTrue(tokenRequests.get()>=13,"expected actual HTTPS token requests");
            assertEquals(0,redirectReads.get(),"client followed redirect");
            System.out.println("RM_SCHEDULER_TLS_TRANSPORT_RECOVERY_MATRIX_PASS");
        }finally{issuer.stop(0);}
    }
    private static AnalyticalJobRepository.Claim claim(AnalyticalJobRepository jobs,UUID tenant,UUID job){
        var c=jobs.claimNext(UUID.randomUUID(),Map.of(),Set.of(tenant),1,300).orElseThrow();
        assertEquals(job,c.job());return c;
    }
    private static void assertState(JdbcTemplate jdbc,UUID tenant,UUID job,String status,String error,boolean ack){
        assertEquals(status,jdbc.queryForObject("SELECT status FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",String.class,tenant,job));
        assertEquals(error,jdbc.queryForObject("SELECT last_error_code FROM crm.int_analytics_job_run WHERE tenant_id=? AND job_id=?",String.class,tenant,job));
        assertEquals(ack,jdbc.queryForObject("SELECT acknowledged_at IS NOT NULL FROM crm.int_intraday_result WHERE tenant_id=? AND job_id=?",Boolean.class,tenant,job));
    }
    private static void assertRetryDelay(JdbcTemplate jdbc,UUID tenant,UUID job,int attempt,int seconds){
        assertEquals(1,jdbc.queryForObject("""
            SELECT count(*) FROM crm.int_analytics_job_run
            WHERE tenant_id=? AND job_id=? AND consecutive_failures=?
              AND lease_owner IS NULL AND lease_until IS NULL AND cluster_slot IS NULL
              AND next_attempt_at BETWEEN updated_at+make_interval(secs=>?)-interval '1 second'
                                      AND updated_at+make_interval(secs=>?)+interval '1 second'
            """,Integer.class,tenant,job,attempt,seconds,seconds));
    }
    private static String token(PrivateKey key,String issuer,String subject,String client) throws Exception {
        long now=Instant.now().getEpochSecond();
        String head="{\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"scheduler\"}";
        String body="{\"iss\":\""+issuer+"\",\"aud\":[\""+AUDIENCE+"\"],\"sub\":\""+subject+"\",\"azp\":\""+client
            +"\",\"typ\":\"Bearer\",\"iat\":"+(now-60)+",\"nbf\":"+(now-60)+",\"exp\":"+(now+600)+"}";
        String joined=b64(head.getBytes(StandardCharsets.UTF_8))+"."+b64(body.getBytes(StandardCharsets.UTF_8));
        var signer=Signature.getInstance("SHA256withRSA");signer.initSign(key);signer.update(joined.getBytes(StandardCharsets.US_ASCII));
        return joined+"."+b64(signer.sign());
    }
    private static String b64(byte[] bytes){return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);}
    private static String unsigned(java.math.BigInteger value){
        byte[] bytes=value.toByteArray();return b64(bytes[0]==0?Arrays.copyOfRange(bytes,1,bytes.length):bytes);
    }
    private static void respond(HttpExchange e,int status,String body) throws java.io.IOException{
        byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type","application/json");
        e.sendResponseHeaders(status,bytes.length);
        try(var out=e.getResponseBody()){out.write(bytes);}
        finally{e.close();}
    }
    static void run(String scopes) throws Exception{
        var dir=Files.createTempDirectory(Path.of("target"),"scheduler-oidc-");
        var store=dir.resolve("issuer.p12");
        var bin=Path.of(System.getProperty("java.home"),"bin");
        var keyLog=dir.resolve("keytool.log");
        var keygen=new ProcessBuilder(bin.resolve("keytool").toString(),"-genkeypair","-alias","scheduler","-keyalg","RSA","-keysize","2048",
            "-validity","2","-dname","CN=localhost","-ext","SAN=dns:localhost,ip:127.0.0.1","-storetype","PKCS12",
            "-keystore",store.toString(),"-storepass","changeit","-keypass","changeit","-noprompt")
            .redirectErrorStream(true).redirectOutput(keyLog.toFile()).start();
        try{
            assertTrue(keygen.waitFor(30,TimeUnit.SECONDS),"keytool timed out");
            assertEquals(0,keygen.exitValue(),()->"keytool output: "+keyLog);
        }finally{if(keygen.isAlive())keygen.destroyForcibly().waitFor();}
        var log=Files.createTempFile(Path.of("target"),"scheduler-oidc-transport-",".log");
        try{
            var child=new ProcessBuilder(bin.resolve("java").toString(),"-Xmx384m","-cp",
                System.getProperty("surefire.test.class.path",System.getProperty("java.class.path")),
                SchedulerOidcTransportWorker.class.getName(),store.toString(),scopes)
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try{
                assertTrue(child.waitFor(150,TimeUnit.SECONDS),"TLS qualification timed out: "+log);
                assertEquals(0,child.exitValue(),()->"TLS qualification child output: "+log);
            }finally{if(child.isAlive())child.destroyForcibly().waitFor();}
        }finally{Files.deleteIfExists(store);Files.deleteIfExists(keyLog);Files.deleteIfExists(dir);}
    }
}
