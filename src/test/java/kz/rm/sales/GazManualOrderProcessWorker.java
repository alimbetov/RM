package kz.rm.sales;

import kz.rm.RmApplication;
import kz.rm.autoorder.NativeManualOrderCheckout;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Test-only independent native-session worker. No synthetic actor, outer
 * transaction, or persisted credential. CREATE_HALT loses the response only
 * after the real checkout composition commits. */
public final class GazManualOrderProcessWorker {
    private GazManualOrderProcessWorker(){}
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    static class CrashProbeConfig {
        @org.springframework.context.annotation.Bean
        static org.springframework.beans.factory.config.BeanPostProcessor gazCrashDataSource(){
            return new org.springframework.beans.factory.config.BeanPostProcessor(){
                @Override public Object postProcessAfterInitialization(Object bean,String name){
                    if("dataSource".equals(name)&&bean instanceof javax.sql.DataSource ds)
                        return new kz.rm.tasks.RadarSqlProbe.Wrapped(ds);
                    return bean;
                }
            };
        }
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=3||!java.util.Set.of("PRECOMMIT_HALT","CREATE_HALT","REPLAY","REPLAY_DENIED").contains(args[0]))
            throw new IllegalArgumentException("Invalid GAZ process mode");
        String mode=args[0];
        UUID tenant=UUID.fromString(args[1]);
        UUID expected="-".equals(args[2])?null:UUID.fromString(args[2]);
        if((mode.startsWith("REPLAY"))!=(expected!=null))throw new IllegalArgumentException("Invalid GAZ process expectation");
        String token,body;
        try(var input=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8))){
            token=input.readLine();body=input.readLine();
        }
        if(token==null||body==null||!token.matches("[A-Za-z0-9_-]{43}")||body.length()>65536)
            throw new IllegalArgumentException("Invalid GAZ process input");
        var builder=new SpringApplicationBuilder(RmApplication.class);
        if("PRECOMMIT_HALT".equals(mode))builder.sources(CrashProbeConfig.class);
        try(var app=builder
            .web(WebApplicationType.SERVLET).profiles("test")
            .run("--server.port=-1","--rm.security.native.qualification-enabled=true",
                "--rm.url.scheme=https","--rm.url.hostname=rm.example.test","--rm.url.port=443","--rm.url.context-path=")){
            var jdbc=app.getBean(JdbcTemplate.class);
            var request=new tools.jackson.databind.ObjectMapper().readValue(body,SalesOrderController.ManualOrderRequest.class);
            var checkout=app.getBean(NativeManualOrderCheckout.class);
            var lines=request.lines().stream()
                .map(line->new NativeManualOrderCheckout.Line(line.offerId(),line.quantity(),line.expectedOfferVersion())).toList();
            if("PRECOMMIT_HALT".equals(mode)){
                try(var probe=kz.rm.tasks.RadarSqlProbe.crashAfterManualQrInsert(tenant,request.contactId())){
                    checkout.create(token,tenant,request.customerId(),request.contactId(),request.expectedContactVersion(),request.requestKey(),lines);
                }
                throw new AssertionError("GAZ precommit boundary not reached");
            }
            if("REPLAY_DENIED".equals(mode)){
                try{
                    checkout.create(token,tenant,request.customerId(),request.contactId(),request.expectedContactVersion(),request.requestKey(),lines);
                }catch(SecurityException denied){return;}
                throw new AssertionError("GAZ revoked process replay was admitted");
            }
            var result=checkout.create(token,tenant,request.customerId(),request.contactId(),request.expectedContactVersion(),request.requestKey(),lines);
            UUID order=result.order().orderId();
            if(!"PLACED".equals(result.order().status())||order==null||(expected!=null&&!expected.equals(order)))
                throw new AssertionError("GAZ process receipt mismatch");
            if(!Integer.valueOf(1).equals(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_checkout_receipt r
                JOIN crm.sales_manual_order_origin m ON m.tenant_id=r.tenant_id AND m.order_id=r.order_id
                WHERE r.tenant_id=? AND r.order_id=? AND m.customer_id=? AND m.contact_id=?
                """,Integer.class,tenant,order,request.customerId(),request.contactId())))
                throw new AssertionError("GAZ committed receipt unavailable");
            if("CREATE_HALT".equals(mode))Runtime.getRuntime().halt(81);
        }
    }
}
