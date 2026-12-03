package kz.rm.security.kms;

import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Internal bounded diagnostic, never an archival permit or a consistent tenant snapshot.
 * Scope is relational ciphertext only; historical file formats are retired. */
@Service
class KmsReferenceInventory {
    private final JdbcTemplate jdbc;
    KmsReferenceInventory(JdbcTemplate jdbc){this.jdbc=jdbc;}
    record Page(Map<Long,Integer> generations,int malformed,int nullValues,UUID lastId,boolean exhausted){}
    private record Row(UUID id,byte[] bytes){}

    Page scan(UUID tenant,KmsRelationalReencryptionService.Field field,UUID after,int limit){
        if(tenant==null||field==null||limit<1||limit>100)
            throw new IllegalArgumentException("Invalid inventory request");
        String sql="SELECT "+field.id+","+field.column+" FROM "+field.table+
            " WHERE tenant_id=?"+(after==null?"":" AND "+field.id+">?")+
            " ORDER BY "+field.id+" LIMIT ?";
        Object[] args=after==null?new Object[]{tenant,limit}:new Object[]{tenant,after,limit};
        var rows=jdbc.query(sql,(rs,i)->new Row(rs.getObject(1,UUID.class),rs.getBytes(2)),args);
        Map<Long,Integer> generations=new TreeMap<>();
        int malformed=0,nulls=0;
        UUID last=after;
        for(var row:rows){
            last=row.id();
            if(row.bytes()==null){nulls++;continue;}
            try{
                long generation=EncryptedValueCodec.decode(row.bytes()).keyGeneration();
                generations.merge(generation,1,Integer::sum);
            }catch(IllegalArgumentException bad){malformed++;}
        }
        return new Page(Map.copyOf(generations),malformed,nulls,last,rows.size()<limit);
    }

}
