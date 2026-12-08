package kz.rm.evt;

import kz.rm.RmApplication;
import kz.rm.iam.*;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.UUID;

/** Test-only independent JVM. Reuses real EVT service and signed actor admission.
 * The test-only admission proxy registers a beforeCommit callback in the actual
 * REQUIRES_NEW transaction, not an unrelated outer transaction. */
public final class EvtCrashWorker {
    private EvtCrashWorker(){}
    public static void main(String[] args) throws Exception {
        String mode=args[0];
        UUID tenant=UUID.fromString(args[1]), intent=UUID.fromString(args[2]), operator=UUID.fromString(args[3]);
        try(var context=new SpringApplicationBuilder(RmApplication.class)
                .web(WebApplicationType.SERVLET).profiles("test")
                .initializers(ctx->{
                    if(mode.endsWith("_PRE")){
                        ctx.addBeanFactoryPostProcessor(factory->factory.addBeanPostProcessor(
                            new org.springframework.beans.factory.config.BeanPostProcessor(){
                                @Override public Object postProcessAfterInitialization(Object bean,String name){
                                    if(!(bean instanceof EvtPreviewAdmission admission))return bean;
                                    var proxy=new org.springframework.aop.framework.ProxyFactory(admission);
                                    proxy.setProxyTargetClass(true);
                                    proxy.addAdvice((org.aopalliance.intercept.MethodInterceptor) invocation->{
                                        Object result=invocation.proceed();
                                        if(invocation.getMethod().getName().equals("simulationRecipientCurrent")){
                                            if(!Boolean.TRUE.equals(result)||!TransactionSynchronizationManager.isActualTransactionActive())
                                                throw new AssertionError("Missing eligible transactional recipient");
                                            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                                                @Override public void beforeCommit(boolean readOnly){
                                                    var jdbc=ctx.getBean(JdbcTemplate.class);
                                                    String expected=mode.startsWith("CLAIM")?"LEASED":"SIMULATED";
                                                    String history=mode.startsWith("CLAIM")?"CLAIMED":"ACCEPTED";
                                                    if(!expected.equals(jdbc.queryForObject("SELECT state FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?",String.class,tenant,intent))
                                                        ||!history.equals(jdbc.queryForObject("SELECT result FROM crm.evt_delivery_attempt WHERE tenant_id=? AND intent_id=? AND attempt_no=1",String.class,tenant,intent)))
                                                        throw new AssertionError("Expected uncommitted EVT state");
                                                    Runtime.getRuntime().halt(mode.startsWith("CLAIM")?81:83);
                                                }
                                            });
                                        }
                                        return result;
                                    });
                                    return proxy.getProxy();
                                }
                            }));
                    }
                }).run("--server.port=-1")){
            var jdbc=context.getBean(JdbcTemplate.class);
            try(var issuer=new JourneySignedActorFixture()){
                var actor=issuer.resolve(jdbc,context.getBean(UserAccountRepository.class),operator);
                var simulation=context.getBean(EvtSimulationService.class);
                if(mode.equals("CLAIM_EMPTY")){
                    if(simulation.claim(actor,tenant).isPresent())throw new AssertionError("Unexpected claim after restart");
                    return;
                }
                if(mode.startsWith("CLAIM")){
                    var claim=simulation.claim(actor,tenant).orElseThrow();
                    if(!intent.equals(claim.intent()))throw new AssertionError("Unexpected intent");
                    if(mode.equals("CLAIM_POST"))Runtime.getRuntime().halt(82);
                    if(mode.equals("CLAIM_RECOVER")){
                        if(!simulation.complete(actor,tenant,claim,EvtSimulationService.Result.ACCEPTED))throw new AssertionError("Recovery completion failed");
                        return;
                    }
                }else{
                    var claim=new EvtSimulationService.Claim(tenant,intent,UUID.fromString(args[4]),Integer.parseInt(args[5]));
                    var result=switch(mode){
                        case "RETRY_POST" -> EvtSimulationService.Result.RETRYABLE;
                        case "UNKNOWN_POST" -> EvtSimulationService.Result.UNKNOWN;
                        default -> EvtSimulationService.Result.ACCEPTED;
                    };
                    boolean changed=simulation.complete(actor,tenant,claim,result);
                    if(mode.equals("COMPLETE_REPLAY")){
                        if(changed)throw new AssertionError("Duplicate completion");
                        return;
                    }
                    if(!changed)throw new AssertionError("Completion failed");
                    if(mode.equals("COMPLETE_POST"))Runtime.getRuntime().halt(84);
                    if(mode.equals("RETRY_POST"))Runtime.getRuntime().halt(85);
                    if(mode.equals("UNKNOWN_POST"))Runtime.getRuntime().halt(86);
                    if(mode.equals("COMPLETE_RECOVER"))return;
                }
                throw new AssertionError("Expected crash boundary not reached");
            }
        }
    }
}
