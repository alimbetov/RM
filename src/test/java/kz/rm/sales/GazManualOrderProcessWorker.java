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
    public static void main(String[] args)throws Exception{
        if(args.length!=3||!java.util.Set.of("CREATE_HALT","REPLAY").contains(args[0]))
            throw new IllegalArgumentException("Invalid GAZ process mode");
        String mode=args[0];
        UUID tenant=UUID.fromString(args[1]);
        UUID expected="-".equals(args[2])?null:UUID.fromString(args[2]);
        if(("REPLAY".equals(mode))!=(expected!=null))throw new IllegalArgumentException("Invalid GAZ process expectation");
        String token,body;
        try(var input=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8))){
            token=input.readLine();body=input.readLine();
        }
        if(token==null||body==null||!token.matches("[A-Za-z0-9_-]{43}")||body.length()>65536)
            throw new IllegalArgumentException("Invalid GAZ process input");
        try(var app=new SpringApplicationBuilder(RmApplication.class)
            .web(WebApplicationType.SERVLET).profiles("test")
            .run("--server.port=-1","--rm.security.native.qualification-enabled=true",
                "--rm.security.native.origin=https://rm.example.test")){
            var jdbc=app.getBean(JdbcTemplate.class);
            var request=new tools.jackson.databind.ObjectMapper().readValue(body,SalesOrderController.ManualOrderRequest.class);
            var result=app.getBean(NativeManualOrderCheckout.class).create(token,tenant,request.customerId(),
                request.contactId(),request.expectedContactVersion(),request.requestKey(),request.lines().stream()
                    .map(line->new NativeManualOrderCheckout.Line(line.offerId(),line.quantity(),line.expectedOfferVersion())).toList());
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
