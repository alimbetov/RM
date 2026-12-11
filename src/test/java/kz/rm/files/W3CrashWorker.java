package kz.rm.files;

import kz.rm.RmApplication;
import kz.rm.iam.NativeSessionService;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Test-only independent JVM; halt intentionally skips normal shutdown. */
public final class W3CrashWorker {
    private W3CrashWorker(){}
    public static void main(String[] args)throws Exception{
        String mode=args[0];
        UUID tenant=UUID.fromString(args[1]), id=UUID.fromString(args[2]);
        String token="RECOVER".equals(mode)?null:Files.readString(Path.of(args[3])).trim();
        try(var context=new SpringApplicationBuilder(RmApplication.class)
            .web(WebApplicationType.SERVLET).profiles("test")
            .run("--server.port=-1","--rm.security.native.qualification-enabled=true",
                "--rm.url.scheme=https","--rm.url.hostname=rm.example.test","--rm.url.port=443","--rm.url.context-path=")){
            var jdbc=context.getBean(JdbcTemplate.class);
            var storage=context.getBean(FileStoragePort.class);
            var sessions=context.getBean(NativeSessionService.class);
            if(mode.startsWith("GALLERY_")){
                var media=context.getBean(CatalogPublicProductMedia.class);
                List<UUID> order=List.of(UUID.fromString(args[6]),UUID.fromString(args[7]));
                String expected=args[4],key=args[5];
                if("GALLERY_PRE".equals(mode)){
                    new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(status->{
                        var result=media.reorder(token,tenant,id,order,expected,key);
                        if(!order.getFirst().equals(result.mainImageId()))throw new AssertionError("Reorder not applied");
                        int count=jdbc.queryForObject("SELECT count(*) FROM crm.file_gallery_command_receipt WHERE tenant_id=? AND item_id=? AND request_key=?",Integer.class,tenant,id,key);
                        if(count!=1)throw new AssertionError("Missing uncommitted receipt");
                        Runtime.getRuntime().halt(71);
                    });
                }else if("GALLERY_POST".equals(mode)){
                    var result=media.reorder(token,tenant,id,order,expected,key);
                    if(!order.getFirst().equals(result.mainImageId()))throw new AssertionError("Reorder not committed");
                    Runtime.getRuntime().halt(72);
                }else throw new IllegalArgumentException("Unknown gallery mode");
            }else if("DELETE_PRE_IO".equals(mode)){
                var lifecycle=NativeUploadQualificationFixture.deletionBeforeStorage(context,()->{
                    if(!"DELETING".equals(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,tenant,id)))
                        throw new AssertionError("Missing committed deletion intent");
                    Runtime.getRuntime().halt(73);
                });
                lifecycle.delete(token,tenant,id,Long.parseLong(args[4]));
            }else if("DELETE_POST_IO".equals(mode)){
                var boundary=org.mockito.Mockito.mock(FileStoragePort.class,org.mockito.AdditionalAnswers.delegatesTo(storage));
                org.mockito.Mockito.doAnswer(call->{
                    if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
                        throw new AssertionError("Deletion IO held transaction");
                    String key=call.getArgument(0);
                    storage.delete(key);
                    if(storage.exists(key))throw new AssertionError("Blob still exists");
                    Runtime.getRuntime().halt(74);
                    return null;
                }).when(boundary).delete(org.mockito.ArgumentMatchers.anyString());
                var lifecycle=new MediaFileLifecycle(jdbc,context.getBean(kz.rm.iam.TenantAuthorization.class),sessions,
                    boundary,context.getBean(PlatformTransactionManager.class));
                lifecycle.delete(token,tenant,id,Long.parseLong(args[4]));
            }else if("RECOVER".equals(mode)){
                var recovery=context.getBean(FileRecoveryService.class);
                if(!"DELETED".equals(recovery.reconcileOne(tenant,id).outcome()))
                    throw new AssertionError("Recovery did not finish deletion");
                if(!"SKIPPED".equals(recovery.reconcileOne(tenant,id).outcome()))
                    throw new AssertionError("Deleted tombstone was not terminal");
                return;
            }else throw new IllegalArgumentException("Unknown crash mode");
            throw new AssertionError("Expected process halt was not reached");
        }
    }
}
