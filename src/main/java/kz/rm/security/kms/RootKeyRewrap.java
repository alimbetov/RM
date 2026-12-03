package kz.rm.security.kms;

import java.sql.*;
import java.util.*;

/**
 * Offline operator command. All RM application/worker instances must be stopped.
 * Existing root-v1 ID and wrapping contexts remain unchanged. Never invoke from
 * a live application; no HTTP endpoint, scheduler, or secret persistence.
 */
public final class RootKeyRewrap {
    private RootKeyRewrap(){}
    public static void main(String[] args)throws SQLException{
        if(args.length!=0||!"true".equals(System.getenv("RM_KMS_OFFLINE_CONFIRMED")))
            throw new IllegalStateException("Stop all RM instances and confirm offline maintenance");
        String old=required("RM_KMS_ROOT_KEY_BASE64"),next=required("RM_KMS_NEW_ROOT_KEY_BASE64");
        validateKeys(old,next);
        try(Connection connection=DriverManager.getConnection(required("RM_KMS_MAINTENANCE_JDBC_URL"),
                required("RM_KMS_MAINTENANCE_DB_USER"),required("RM_KMS_MAINTENANCE_DB_PASSWORD"))){
            connection.setAutoCommit(false);
            try{
                int changed=rewrap(connection,new KeyWrappingService(old),new KeyWrappingService(next));
                connection.commit();
                System.out.println("ROOT_REWRAP_COMMITTED wrapped_keys="+changed);
            }catch(SQLException|RuntimeException failure){
                connection.rollback();throw failure;
            }
        }
    }
    private static String required(String name){
        String value=System.getenv(name);
        if(value==null||value.isBlank())throw new IllegalStateException("Required maintenance configuration: "+name);
        return value;
    }
    static void validateKeys(String old,String next){
        byte[] a=Base64.getDecoder().decode(old),b=Base64.getDecoder().decode(next);
        try{
            if(a.length!=32||b.length!=32||java.security.MessageDigest.isEqual(a,b))
                throw new IllegalArgumentException("Distinct 256-bit root keys required");
        }finally{Arrays.fill(a,(byte)0);Arrays.fill(b,(byte)0);}
    }
    static int rewrap(Connection connection,KeyWrappingService old,KeyWrappingService next)throws SQLException{
        if(connection.getAutoCommit()||!"PostgreSQL".equals(connection.getMetaData().getDatabaseProductName()))
            throw new IllegalStateException("Offline PostgreSQL transaction required");
        try(Statement statement=connection.createStatement()){
            statement.execute("SET LOCAL lock_timeout = '5s'");
            statement.execute("LOCK TABLE security.tenant_key, security.kms_tenant_key, security.kms_tenant_search_key, security.kms_tenant_key_archive IN ACCESS EXCLUSIVE MODE");
            try(ResultSet rows=statement.executeQuery("SELECT count(*) FROM security.tenant_key")){
                rows.next();
                if(rows.getLong(1)!=0)throw new IllegalStateException("Legacy key migration required before root rewrap");
            }
        }
        int changed=0;
        for(String slot:List.of("a","b","c")){
            String select="SELECT tenant_id,generation_"+slot+",key_"+slot+",wrapping_key_id_"+slot+
                " FROM security.kms_tenant_key WHERE status_"+slot+"<>'EMPTY' ORDER BY tenant_id";
            String update="UPDATE security.kms_tenant_key SET key_"+slot+
                "=?,row_version=row_version+1,updated_at=CURRENT_TIMESTAMP WHERE tenant_id=? AND generation_"+slot+"=? AND key_"+slot+"=?";
            changed=Math.addExact(changed,rewrapRows(connection,old,next,select,update,false));
        }
        changed=Math.addExact(changed,rewrapRows(connection,old,next,
            "SELECT tenant_id,key_generation,wrapped_key,wrapping_key_id FROM security.kms_tenant_search_key ORDER BY tenant_id",
            "UPDATE security.kms_tenant_search_key SET wrapped_key=? WHERE tenant_id=? AND key_generation=? AND wrapped_key=?",true));
        changed=Math.addExact(changed,rewrapRows(connection,old,next,
            "SELECT tenant_id,key_generation,wrapped_key,wrapping_key_id FROM security.kms_tenant_key_archive ORDER BY tenant_id,key_generation",
            "UPDATE security.kms_tenant_key_archive SET wrapped_key=? WHERE tenant_id=? AND key_generation=? AND wrapped_key=?",false));
        return changed;
    }
    private static int rewrapRows(Connection connection,KeyWrappingService old,KeyWrappingService next,
            String select,String update,boolean personnel)throws SQLException{
        int count=0;
        try(PreparedStatement query=connection.prepareStatement(select);
            PreparedStatement write=connection.prepareStatement(update)){
            query.setFetchSize(100);
            try(ResultSet rows=query.executeQuery()){
                while(rows.next()){
                    UUID tenant=rows.getObject(1,UUID.class);
                    long generation=rows.getLong(2);
                    byte[] wrapped=rows.getBytes(3);
                    if(!"root-v1".equals(rows.getString(4)))
                        throw new IllegalStateException("Unsupported root wrapping ID");
                    byte[] replacement=old.rewrap(tenant,generation,wrapped,personnel,next);
                    write.setBytes(1,replacement);write.setObject(2,tenant);write.setLong(3,generation);write.setBytes(4,wrapped);
                    if(write.executeUpdate()!=1)throw new IllegalStateException("Root rewrap CAS conflict");
                    count=Math.addExact(count,1);
                }
            }
        }
        return count;
    }
}
