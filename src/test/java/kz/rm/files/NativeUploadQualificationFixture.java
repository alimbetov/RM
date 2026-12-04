package kz.rm.files;

import kz.rm.iam.NativeSessionService;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Test-only CLEAN scanner, never installed as an application bean. */
public final class NativeUploadQualificationFixture {
    private NativeUploadQualificationFixture(){}
    private static final ThreadLocal<FileScanPort.Verdict> HTTP_VERDICT=
        ThreadLocal.withInitial(()->FileScanPort.Verdict.CLEAN);
    public static AutoCloseable httpScannerInfected(){
        HTTP_VERDICT.set(FileScanPort.Verdict.INFECTED);
        return HTTP_VERDICT::remove;
    }
    public static AutoCloseable httpScannerError(){
        HTTP_VERDICT.set(FileScanPort.Verdict.ERROR);
        return HTTP_VERDICT::remove;
    }
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    public static class CleanScannerConfig {
        @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="rm.avatar.http.clean-fixture",havingValue="true")
        FileScanPort avatarQualificationScanner(){return key->{
            if(TransactionSynchronizationManager.isActualTransactionActive())
                throw new AssertionError("Binary scan held an application transaction");
            return HTTP_VERDICT.get();
        };}
    }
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
        return galleryWithCleanScanner(context,()->{});
    }
    public static CatalogPublicProductMedia galleryWithCleanScanner(ApplicationContext context,Runnable duringScan){
        return new CatalogPublicProductMedia(context.getBean(CatalogPublicMediaPolicy.class),
            context.getBean(FileStoragePort.class),context.getBean(FileMetadataService.class),
            withCleanScanner(context,duringScan),context.getBean(NativeSessionService.class));
    }
    public static NativeBinaryReads readsAfterStorage(ApplicationContext context,Runnable afterRead)throws java.io.IOException{
        var real=context.getBean(FileStoragePort.class);
        var boundary=org.mockito.Mockito.mock(FileStoragePort.class,org.mockito.AdditionalAnswers.delegatesTo(real));
        org.mockito.Mockito.doAnswer(call->{
            if(TransactionSynchronizationManager.isActualTransactionActive())
                throw new AssertionError("Read IO held a transaction");
            real.streamVerified(call.getArgument(0),call.getArgument(1),call.getArgument(2),call.getArgument(3));
            afterRead.run();return null;
        }).when(boundary).streamVerified(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any());
        return new NativeBinaryReads(context.getBean(NativeSessionService.class),context.getBean(EnterpriseMediaLibrary.class),
            context.getBean(FileAttachmentService.class),boundary,context.getBean(FileMetadataService.class),
            context.getBean(JdbcTemplate.class));
    }
    public static MediaFileLifecycle deletionBeforeStorage(ApplicationContext context,Runnable beforeList)throws java.io.IOException{
        var real=context.getBean(FileStoragePort.class);
        var boundary=org.mockito.Mockito.mock(FileStoragePort.class,org.mockito.AdditionalAnswers.delegatesTo(real));
        org.mockito.Mockito.doAnswer(call->{
            if(TransactionSynchronizationManager.isActualTransactionActive())
                throw new AssertionError("Delete IO held a transaction");
            beforeList.run();
            return real.listKeys(call.getArgument(0),call.getArgument(1));
        }).when(boundary).listKeys(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any());
        return new MediaFileLifecycle(context.getBean(JdbcTemplate.class),context.getBean(kz.rm.iam.TenantAuthorization.class),
            context.getBean(NativeSessionService.class),boundary,
            context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
    }
    /** Read-only test probe; keeps the internal storage port inside its package. */
    public static StorageProbe storageProbe(ApplicationContext context){
        return new StorageProbe(context.getBean(FileStoragePort.class));
    }
    public static final class StorageProbe {
        private final FileStoragePort storage;
        private StorageProbe(FileStoragePort storage){this.storage=storage;}
        public boolean matches(String key,long size,String sha256)throws java.io.IOException{
            return storage.matches(key,size,sha256);
        }
        public boolean exists(String key)throws java.io.IOException{
            return storage.exists(key);
        }
        public java.util.List<String> listKeys(java.util.UUID tenant,java.util.UUID file)throws java.io.IOException{
            return storage.listKeys(tenant,file);
        }
    }
}
