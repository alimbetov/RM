package kz.rm.sales;

import org.springframework.jdbc.core.JdbcTemplate;
import java.util.UUID;

/** Bounded database lock stripes; claims and proof issuance have separate namespaces.
 * Acquire after source ownership/row admission and before key lookup or mutation.
 * The lock is held until the outer transaction commits or rolls back. */
final class SalesReturnRequestKeyFence {
    private SalesReturnRequestKeyFence(){}
    static void claim(JdbcTemplate jdbc,UUID tenant,String key){
        lock(jdbc,tenant,key,0);
    }
    static void proof(JdbcTemplate jdbc,UUID tenant,String key){
        lock(jdbc,tenant,key,64);
    }
    private static void lock(JdbcTemplate jdbc,UUID tenant,String key,int offset){
        int bucket=offset+Math.floorMod((tenant+":"+key).hashCode(),64);
        jdbc.queryForObject("SELECT bucket FROM crm.sales_return_request_lock WHERE bucket=? FOR UPDATE",
                Integer.class,bucket);
    }
}
