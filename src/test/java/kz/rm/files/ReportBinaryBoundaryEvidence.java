package kz.rm.files;

import kz.rm.iam.NativeSessionService;
import kz.rm.iam.TenantAuthorization;
import kz.rm.intelligence.TrustedReportFile;
import org.springframework.context.ApplicationContext;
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
        byte[] expected;
        try(var in=report.open()){expected=in.readAllBytes();}
        when(port.openPlainReport(any(),anyString(),eq(false))).thenAnswer(inv->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            throw new FileNotFoundException("QUALIFICATION_MISSING");
        });
        assertThrows(IOException.class,()->access.downloadNative(sessions,token,report.tenant(),report.instance()));
        byte[] corrupt=expected.clone();corrupt[0]^=1;
        doReturn(new ByteArrayInputStream(corrupt)).when(port).openPlainReport(any(),anyString(),eq(false));
        assertThrows(IOException.class,()->access.downloadNative(sessions,token,report.tenant(),report.instance()));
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
    }
}
