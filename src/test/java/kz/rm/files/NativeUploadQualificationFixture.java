package kz.rm.files;

import kz.rm.iam.NativeSessionService;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Test-only CLEAN scanner, never installed as an application bean. */
public final class NativeUploadQualificationFixture {
    private NativeUploadQualificationFixture(){}
    public static FileUploadCompletionService withCleanScanner(ApplicationContext context,Runnable duringScan){
        FileScanPort scanner=key->{
            if(TransactionSynchronizationManager.isActualTransactionActive())
                throw new AssertionError("Binary scan held an application transaction");
            duringScan.run();
            return FileScanPort.Verdict.CLEAN;
        };
        return new FileUploadCompletionService(context.getBean(FileMetadataService.class),
            context.getBean(FileStoragePort.class),scanner,context.getBean(JdbcTemplate.class),
            context.getBean(NativeSessionService.class));
    }
    public static CatalogPublicProductMedia galleryWithCleanScanner(ApplicationContext context){
        return new CatalogPublicProductMedia(context.getBean(CatalogPublicMediaPolicy.class),
            context.getBean(FileStoragePort.class),context.getBean(FileMetadataService.class),
            withCleanScanner(context,()->{}),context.getBean(NativeSessionService.class));
    }
}
