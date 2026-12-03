package kz.rm.iam;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.beans.factory.annotation.Value;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.util.Base64;

/** Distributed fixed-window attempt admission. Counters commit before business work;
 * rejected/failed authentication cannot roll them back. No forwarded IP trust.
 * Fixed bucket storage bounds attacker-driven cardinality; collisions can deny
 * legitimate traffic. This is a conservative qualification default.
 */
@Service
public class NativeAuthRateLimiter {
    private final JdbcTemplate jdbc;
    private final String secret;
    public NativeAuthRateLimiter(JdbcTemplate jdbc,
            @Value("${RM_IAM_NATIVE_RATE_KEY_BASE64:}") String secret) {
        this.jdbc=jdbc;this.secret=secret;
    }
    public enum Operation { LOGIN, REGISTER, REGISTRATION_CONFIRM, RESET_REQUEST, RESET_CONFIRM,
        PASSWORD_CHANGE, EMAIL_CHANGE_REQUEST, EMAIL_CHANGE_CONFIRM }
    private record Counter(long window,int attempts) {}

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public boolean acquire(Operation operation,String remoteAddress,String subject) {
        if(operation==null || remoteAddress==null || remoteAddress.isBlank()
                || remoteAddress.length()>128 || subject==null || subject.length()>512)
            return false;
        int source=bucket("source:"+remoteAddress);
        // Do not partition by operation: one mailbox/proof shares its budget.
        int identity=bucket("subject:"+subject);
        // Lock in fixed GLOBAL -> SOURCE -> SUBJECT order. Use DB clock after
        // acquiring locks; a transaction waiting across a boundary uses the new minute.
        Counter global=lock("GLOBAL",0);
        Counter ip=lock("SOURCE",source);
        Counter target=lock("SUBJECT",identity);
        // PostgreSQL CURRENT_TIMESTAMP is fixed at transaction start. Read the
        // actual database clock after the lock wait; H2 is the smoke-test dialect.
        String product=jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>)
                connection->connection.getMetaData().getDatabaseProductName());
        String clockSql=switch(product) {
            case "PostgreSQL" -> "SELECT clock_timestamp()";
            case "H2" -> "SELECT CURRENT_TIMESTAMP";
            default -> throw new IllegalStateException("Unsupported authentication rate database");
        };
        java.sql.Timestamp dbNow=jdbc.queryForObject(clockSql,java.sql.Timestamp.class);
        long window=Math.max(dbNow.toInstant().getEpochSecond()/60,
                Math.max(global.window(),Math.max(ip.window(),target.window())));
        if(count(global,window)>=600 || count(ip,window)>=30 || count(target,window)>=5)
            return false;
        increment("GLOBAL",0,global,window);
        increment("SOURCE",source,ip,window);
        increment("SUBJECT",identity,target,window);
        return true;
    }
    private Counter lock(String scope,int bucket) {
        Counter c=jdbc.query("""
            SELECT window_start,attempts FROM public.iam_native_auth_rate
            WHERE scope=? AND bucket=? FOR UPDATE
            """,rs->rs.next()?new Counter(rs.getLong(1),rs.getInt(2)):null,scope,bucket);
        if(c==null)throw new IllegalStateException("Authentication rate state unavailable");
        return c;
    }
    private int count(Counter c,long window){return c.window()==window?c.attempts():0;}
    private void increment(String scope,int bucket,Counter c,long window) {
        if(jdbc.update("""
            UPDATE public.iam_native_auth_rate SET window_start=?,attempts=?
            WHERE scope=? AND bucket=?
            """,window,count(c,window)+1,scope,bucket)!=1)
            throw new IllegalStateException("Authentication rate state unavailable");
    }
    private int bucket(String input) {
        try {
            byte[] key=Base64.getDecoder().decode(secret);
            if(key.length!=32)throw new IllegalStateException("Authentication rate key unavailable");
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key,"HmacSHA256"));
            return ByteBuffer.wrap(mac.doFinal(("rm:iam:rate:v1:"+input)
                    .getBytes(StandardCharsets.UTF_8))).getInt() & 4095;
        } catch(Exception ex){throw new IllegalStateException("Authentication rate key unavailable",ex);}
    }
}
