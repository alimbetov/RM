package kz.rm.cache;

import java.io.*;
import java.sql.*;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** Test-only process. No web server, no credentials in arguments or output. */
public final class PerfCachePeer {
    record Key(UUID tenant,long version){}
    public static void main(String[] args)throws Exception{
        String table=args[0];
        if(!table.matches("public\\.rm_perf_cache_[a-f0-9]{32}"))throw new IllegalArgumentException("fixture table");
        var ticker=new AtomicLong();
        var cache=new LocalDomainCacheFactory(Duration.ofSeconds(1),16).<Key,String>metadata(ticker::get);
        try(var db=DriverManager.getConnection(System.getenv("PERF_DB_URL"),System.getenv("PERF_DB_USER"),System.getenv("PERF_DB_PASSWORD"));
            var in=new BufferedReader(new InputStreamReader(System.in))){
            System.out.println("READY "+ProcessHandle.current().pid());System.out.flush();
            for(String line;(line=in.readLine())!=null;){
                if(line.equals("STOP"))return;
                if(line.equals("EXPIRE")){ticker.addAndGet(Duration.ofSeconds(2).toNanos());System.out.println("OK");System.out.flush();continue;}
                var parts=line.split(" ");
                var key=new Key(UUID.fromString(parts[0]),Long.parseLong(parts[1]));
                String value=cache.get(key,()->{
                    try(var ps=db.prepareStatement("SELECT label FROM "+table+" WHERE tenant_id=? AND version=?")){
                        ps.setObject(1,key.tenant());ps.setLong(2,key.version());
                        try(var rs=ps.executeQuery()){return rs.next()?rs.getString(1):null;}
                    }catch(SQLException e){throw new IllegalStateException("Peer DB read failed",e);}
                });
                System.out.println(value==null?"MISSING":value);System.out.flush();
            }
        }
    }
}
