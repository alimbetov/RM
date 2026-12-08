package kz.rm.onboard;

import kz.rm.RmApplication;
import kz.rm.catalog.*;
import kz.rm.iam.*;
import kz.rm.inventory.AuthenticatedInventoryCommands;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Independent qualification JVM; actual abrupt exit before/after commit.
 * Credential and confirmation are read from a private temp file, not args/logs.
 */
public final class ProductImportCrashWorker {
    public static void main(String[] args)throws Exception{
        String mode=args[0];UUID tenant=UUID.fromString(args[1]);
        var lines=Files.readAllLines(Path.of(args[2]));
        String token=lines.get(0);
        var confirmation=new AtomicProductImport.Confirmation(UUID.fromString(lines.get(1)),UUID.fromString(lines.get(2)),
            Long.parseLong(lines.get(3)),lines.get(4),lines.get(5),lines.get(6),true);
        try(var context=new SpringApplicationBuilder(RmApplication.class).web(WebApplicationType.SERVLET).profiles("test")
            .run("--server.port=-1","--rm.mvp.service-mode.enabled=true","--rm.currency.commerce-admission.enabled=true",
                "--RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                "--RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                "--RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
                "--RM_IAM_NATIVE_SESSION_KEY_BASE64=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=")){
            var sessions=context.getBean(NativeSessionService.class);
            var importer=new AtomicProductImport(context.getBean(JdbcTemplate.class),sessions,
                context.getBean(TenantAuthorization.class),context.getBean(WarehouseStaffScopeService.class),
                context.getBean(CatalogItemService.class),context.getBean(CatalogQueryService.class),
                context.getBean(CatalogGroupService.class),context.getBean(AuthenticatedInventoryCommands.class),context.getEnvironment());
            switch(mode){
                case "PRE"->sessions.withActorReadCommitted(token,actor->{
                    var result=importer.execute(actor,tenant,confirmation);
                    if(result.rows().isEmpty())throw new AssertionError("Missing uncommitted effects");
                    Runtime.getRuntime().halt(86);return null;
                });
                case "POST"->{var result=importer.apply(token,tenant,confirmation);
                    if(result.rows().isEmpty())throw new AssertionError("Missing committed effects");
                    Runtime.getRuntime().halt(87);}
                case "REPLAY"->{var result=importer.apply(token,tenant,confirmation);
                    Files.writeString(Path.of(args[3]),result.id().toString());}
                default->throw new IllegalArgumentException("Unknown worker mode");
            }
        }
    }
}
