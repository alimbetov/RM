package kz.rm.files;

import kz.rm.iam.NativeSessionService;
import kz.rm.iam.TenantAuthorization;
import kz.rm.intelligence.TrustedReportFile;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import jakarta.servlet.http.Cookie;
import kz.rm.http.RmHttpErrorHandler;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.io.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real native session and PG admission; only binary port fault injection is synthetic. */
public final class ReportBinaryBoundaryEvidence {
    private ReportBinaryBoundaryEvidence(){}
    public static void verify(ApplicationContext context,String token,TrustedReportFile report,
                              Runnable revoke,Runnable grant)throws Exception{
        var sessions=context.getBean(NativeSessionService.class);
        var raw=context.getBean(FileStoragePort.class);
        var port=mock(FileStoragePort.class);
        var access=new PublishedReportAccess(context.getBean(JdbcTemplate.class),
            context.getBean(TenantAuthorization.class),new PlainReportStorage(port),
            context.getBean(PlatformTransactionManager.class));
        // Exercise the production controller and actual shared MVC advice with
        // the same real session/owner transaction and injected storage port.
        // Full application filter-chain negatives remain in ReportDispatchEvidence.
        var mvc=MockMvcBuilders.standaloneSetup(new NativeReportController(sessions,access))
            .setControllerAdvice(context.getBean(RmHttpErrorHandler.class)).build();
        var jdbc=context.getBean(JdbcTemplate.class);
        String before=publicationFingerprint(jdbc,report);
        byte[] expected;
        try(var in=report.open()){expected=in.readAllBytes();}
        when(port.openPlainReport(any(),anyString(),eq(false))).thenAnswer(inv->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            throw new FileNotFoundException("QUALIFICATION_MISSING");
        });
        assertThrows(IOException.class,()->access.downloadNative(sessions,token,report.tenant(),report.instance()));
        assertUnavailable(mvc,token,report);
        assertEquals(before,publicationFingerprint(jdbc,report));
        byte[] corrupt=expected.clone();corrupt[0]^=1;
        doReturn(new ByteArrayInputStream(corrupt)).when(port).openPlainReport(any(),anyString(),eq(false));
        assertThrows(IOException.class,()->access.downloadNative(sessions,token,report.tenant(),report.instance()));
        // The corrupt stream is consumed on each request; create a fresh stream.
        doAnswer(inv->new ByteArrayInputStream(corrupt)).when(port).openPlainReport(any(),anyString(),eq(false));
        assertUnavailable(mvc,token,report);
        assertEquals(before,publicationFingerprint(jdbc,report));
        var entered=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        doAnswer(inv->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            var ref=inv.getArgument(0,PlainReportReference.class);
            String key=inv.getArgument(1,String.class);
            byte[] bytes;
            try(var in=raw.openPlainReport(ref,key,false)){bytes=in.readAllBytes();}
            entered.countDown();
            try{if(!release.await(20,TimeUnit.SECONDS))throw new IOException("QUALIFICATION_TIMEOUT");}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
            return new ByteArrayInputStream(bytes);
        }).when(port).openPlainReport(any(),anyString(),eq(false));
        try(var pool=Executors.newSingleThreadExecutor()){
            var pending=pool.submit(()->access.downloadNative(sessions,token,report.tenant(),report.instance()));
            boolean revoked=false;
            try{
                assertTrue(entered.await(20,TimeUnit.SECONDS));
                revoke.run();revoked=true;
                release.countDown();
                var failure=assertThrows(ExecutionException.class,()->pending.get(30,TimeUnit.SECONDS));
                assertInstanceOf(SecurityException.class,failure.getCause());
            }finally{
                release.countDown();
                if(revoked)grant.run();
            }
        }
        doAnswer(inv->raw.openPlainReport(inv.getArgument(0),inv.getArgument(1),false))
            .when(port).openPlainReport(any(),anyString(),eq(false));
        assertArrayEquals(expected,access.downloadNative(sessions,token,report.tenant(),report.instance()).bytes());
        assertEquals(before,publicationFingerprint(jdbc,report));
    }

    private static String publicationFingerprint(JdbcTemplate jdbc,TrustedReportFile report){
        return jdbc.queryForObject("""
            SELECT f.state||'|'||f.scan_status||'|'||f.row_version||'|'||f.sha256||'|'||s.state
            FROM reporting.int_report_publication p
            JOIN crm.file_object f ON f.tenant_id=p.tenant_id AND f.id=p.file_id
            JOIN crm.file_storage s ON s.tenant_id=f.tenant_id AND s.file_id=f.id AND s.state='ACTIVE'
            WHERE p.tenant_id=? AND p.instance_id=?
            """,String.class,report.tenant(),report.instance());
    }

    private static void assertUnavailable(MockMvc mvc,String token,TrustedReportFile report)throws Exception{
        var response=mvc.perform(get("/api/v1/tenants/"+report.tenant()+"/reports/"+report.instance()+"/content")
            .secure(true).cookie(new Cookie("__Host-rm-session",token)))
            .andExpect(status().isServiceUnavailable())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(header().string("Cache-Control","no-store"))
            .andExpect(header().string("Retry-After","60"))
            .andExpect(header().doesNotExist("Content-Disposition"))
            .andExpect(header().doesNotExist("Link"))
            .andExpect(jsonPath("$.status").value(503))
            .andExpect(jsonPath("$.code").value("BINARY_IO_UNAVAILABLE"))
            .andReturn().getResponse();
        assertFalse(response.getContentAsString().contains("QUALIFICATION_MISSING"));
        assertFalse(response.getContentAsString().contains(token));
    }
}
