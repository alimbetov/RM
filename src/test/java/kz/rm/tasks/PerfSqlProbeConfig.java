package kz.rm.tasks;

@org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
public class PerfSqlProbeConfig {
    @org.springframework.context.annotation.Bean
    static org.springframework.beans.factory.config.BeanPostProcessor perfProbeDataSource(){
        return new org.springframework.beans.factory.config.BeanPostProcessor(){
            @Override public Object postProcessAfterInitialization(Object bean,String name){
                if("dataSource".equals(name)&&bean instanceof javax.sql.DataSource ds)
                    return new RadarSqlProbe.Wrapped(ds);
                return bean;
            }
        };
    }
}
