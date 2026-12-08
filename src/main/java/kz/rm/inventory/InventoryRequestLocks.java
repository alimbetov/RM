package kz.rm.inventory;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collection;
import java.util.TreeSet;
import java.util.UUID;

/** Internal shared physical request-lock protocol. Same hash and 64 existing
 * global buckets as movement, transfer and stocktake; no schema or key change. */
final class InventoryRequestLocks {
    private InventoryRequestLocks(){}
    static int bucket(UUID tenant,String key){
        if(tenant==null||key==null||!key.matches("[A-Za-z0-9_-]{8,100}"))
            throw new IllegalArgumentException("Invalid inventory request key");
        try {
            return Math.floorMod(Arrays.hashCode(MessageDigest.getInstance("SHA-256")
                    .digest((tenant+":"+key).getBytes(StandardCharsets.UTF_8))),64);
        } catch(java.security.NoSuchAlgorithmException e){
            throw new IllegalStateException("SHA-256 unavailable",e);
        }
    }
    static void lock(JdbcTemplate jdbc,UUID tenant,String key){
        lockBucket(jdbc,bucket(tenant,key));
    }
    static void lockAll(JdbcTemplate jdbc,UUID tenant,Collection<String> keys){
        if(keys==null||keys.isEmpty()||keys.size()>1000)
            throw new IllegalArgumentException("Receipt request fence requires 1..1000 keys");
        var ordered=new TreeSet<Integer>();
        for(String key:keys)ordered.add(bucket(tenant,key));
        for(int bucket:ordered)lockBucket(jdbc,bucket);
    }
    private static void lockBucket(JdbcTemplate jdbc,int bucket){
        if(!TransactionSynchronizationManager.isActualTransactionActive()||
                TransactionSynchronizationManager.isCurrentTransactionReadOnly())
            throw new IllegalStateException("Writable inventory transaction required");
        jdbc.queryForObject("SELECT bucket FROM crm.inv_movement_request_lock WHERE bucket=? FOR UPDATE",
                Integer.class,bucket);
    }
}
