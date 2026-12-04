package kz.rm.onboard;

import org.springframework.jdbc.core.JdbcTemplate;
import kz.rm.iam.TenantAuthorization.ProductPreviewFence;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import static kz.rm.onboard.ProductPreviewPlan.*;

/** Dormant technical persistence; only candidate tables, never owner DML. */
final class ProductPreviewRepository {
    record Context(UUID id,UUID tenant,UUID actor,String locale,Instant expiresAt){}
    private final JdbcTemplate jdbc;
    ProductPreviewRepository(JdbcTemplate jdbc){this.jdbc=Objects.requireNonNull(jdbc);}
    void requireTx(){
        if(!TransactionSynchronizationManager.isActualTransactionActive()
                ||TransactionSynchronizationManager.isCurrentTransactionReadOnly())
            throw new IllegalStateException("PREVIEW_OWNING_TRANSACTION_REQUIRED");
        if(!"read committed".equalsIgnoreCase(jdbc.queryForObject("SHOW transaction_isolation",String.class)))
            throw new IllegalStateException("PREVIEW_READ_COMMITTED_REQUIRED");
    }
    Instant now(){requireTx();return Objects.requireNonNull(jdbc.queryForObject("SELECT clock_timestamp()",Timestamp.class)).toInstant();}
    Context issue(UUID tenant,UUID actor,String locale,ProductPreviewFence lifecycle){
        Instant now=now();var c=new Context(UUID.randomUUID(),tenant,actor,locale,now.plusSeconds(86400));
        jdbc.update("""
            INSERT INTO crm.onboard_template_context_r1b(id,tenant_id,actor_id,locale,created_at,expires_at,
                membership_id,membership_version,account_version)
            VALUES (?,?,?,?,?,?,?,?,?)
            """,c.id(),tenant,actor,locale,Timestamp.from(now),Timestamp.from(c.expiresAt()),lifecycle.membershipId(),lifecycle.membershipVersion(),lifecycle.accountVersion());
        return c;
    }
    Context context(UUID tenant,UUID actor,UUID id,ProductPreviewFence lifecycle){
        requireTx();
        var c=jdbc.query("""
            SELECT id,tenant_id,actor_id,locale,expires_at
            FROM crm.onboard_template_context_r1b
            WHERE id=? AND tenant_id=? AND actor_id=? AND expires_at>clock_timestamp()
              AND membership_id=? AND membership_version=? AND account_version=? FOR KEY SHARE
            """,rs->rs.next()?new Context(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                    rs.getObject(3,UUID.class),rs.getString(4),rs.getTimestamp(5).toInstant()):null,id,tenant,actor,lifecycle.membershipId(),lifecycle.membershipVersion(),lifecycle.accountVersion());
        if(c==null)throw new SecurityException("Template context unavailable");
        return c;
    }
    Preview insert(Payload p,UUID parent){
        requireTx();
        UUID id=UUID.randomUUID(),preview=p.ready()?UUID.randomUUID():null;
        String key=p.ready()?"pi-"+UUID.randomUUID():null;
        State state=p.ready()?State.READY:State.INVALID;
        byte[] payload=encode(p);String digest=hash(payload);
        if(payload.length>2*1024*1024)throw new IllegalArgumentException("PREVIEW_PAYLOAD_LIMIT");
        String warning=warningDigest(p);
        jdbc.update("""
            INSERT INTO crm.onboard_validation_r1b(id,tenant_id,actor_id,context_id,parent_id,state,generation,
                preview_id,request_key,payload,payload_digest,warnings_digest,created_at,expires_at)
            VALUES (?,?,?,?,?,?,1,?,?,?,?,?,?,?)
            """,id,p.tenant(),p.actor(),p.contextId(),parent,state.name(),preview,key,payload,digest,warning,
                Timestamp.from(p.createdAt()),Timestamp.from(p.expiresAt()));
        return new Preview(id,preview,key,p.ready()?digest:null,p.ready()?warning:null,1,state,p);
    }
    Preview get(UUID tenant,UUID actor,UUID id,boolean lock){
        requireTx();
        var p=jdbc.query("""
            SELECT id,preview_id,request_key,payload_digest,warnings_digest,generation,state,payload,
                   context_id,created_at,expires_at
            FROM crm.onboard_validation_r1b
            WHERE id=? AND tenant_id=? AND actor_id=?
            """+(lock?" FOR UPDATE":""),rs->{
                if(!rs.next())return null;
                byte[] bytes=rs.getBytes(8);Payload payload=decode(bytes);
                String digest=rs.getString(4),warnings=rs.getString(5);
                if(!digest.equals(hash(bytes))||!digest.equals(digest(payload))||!warnings.equals(warningDigest(payload))
                    ||!tenant.equals(payload.tenant())||!actor.equals(payload.actor())
                    ||!rs.getObject(9,UUID.class).equals(payload.contextId())
                    ||!rs.getTimestamp(10).toInstant().equals(payload.createdAt())
                    ||!rs.getTimestamp(11).toInstant().equals(payload.expiresAt()))
                    throw new IllegalStateException("PREVIEW_INTEGRITY");
                State state=State.valueOf(rs.getString(7));boolean ready=state==State.READY;
                if(ready&&!payload.ready())throw new IllegalStateException("PREVIEW_INTEGRITY");
                return new Preview(rs.getObject(1,UUID.class),ready?rs.getObject(2,UUID.class):null,
                    ready?rs.getString(3):null,ready?digest:null,ready?warnings:null,rs.getLong(6),state,payload);
            },id,tenant,actor);
        if(p==null)throw new SecurityException("Validation unavailable");
        return p;
    }
    Preview transition(Preview locked,State state){
        requireTx();
        if(locked.state()!=State.READY&&locked.state()!=State.INVALID)throw new IllegalStateException("PREVIEW_TERMINAL");
        if(state!=State.CANCELED&&state!=State.EXPIRED&&state!=State.SUPERSEDED&&state!=State.COMMITTED)throw new IllegalArgumentException("PREVIEW_TRANSITION");
        if(state==State.COMMITTED&&locked.state()!=State.READY)throw new IllegalStateException("PREVIEW_TRANSITION");
        Payload p=locked.payload();
        int changed=jdbc.update("""
            UPDATE crm.onboard_validation_r1b SET state=?,generation=generation+1
            WHERE id=? AND tenant_id=? AND actor_id=? AND state=? AND generation=?
            """,state.name(),locked.validationId(),p.tenant(),p.actor(),locked.state().name(),locked.generation());
        if(changed!=1)throw new IllegalStateException("PREVIEW_CHANGED");
        return get(p.tenant(),p.actor(),locked.validationId(),false);
    }

    boolean documentExists(UUID tenant,UUID warehouse,String document){
        requireTx();
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM crm.onboard_document_r1c
            WHERE tenant_id=? AND warehouse_id=? AND document_ref=?)
            """,Boolean.class,tenant,warehouse,document));
    }

}
