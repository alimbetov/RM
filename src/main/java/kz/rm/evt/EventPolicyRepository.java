package kz.rm.evt;

import kz.rm.intelligence.CanonicalFactKey;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import static kz.rm.evt.EventPolicyService.*;

/** PostgreSQL-only owner repository. All callers must establish IAM admission first. */
@Repository
class EventPolicyRepository {
    private final JdbcTemplate jdbc;
    EventPolicyRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}

    record Head(long revision,long version,State state) {}
    record Stored(UUID tenant,UUID rule,long revision,DraftInput input) {
        PlacedNotificationPolicy policy(){
            return new PlacedNotificationPolicy(new PlacedNotificationRule.Draft(tenant,rule,revision,
                input.conditionExpression()!=null?new PlacedNotificationRule.Typed(TypedEventCondition.compile(input.conditionExpression(),input.eventKind())):
                    input.exactOrderId()==null?new PlacedNotificationRule.AllPlaced():
                    new PlacedNotificationRule.ExactOrder(input.exactOrderId()),input.recipients(),input.eventKind()),
                PlacedNotificationPolicy.TemplateRevision.compile(tenant,rule,revision,input.body(),EventFieldCatalog.inventory(input.eventKind())));
        }
    }

    Head lock(UUID tenant,UUID rule,boolean write){
        Head head=jdbc.query("""
            SELECT current_revision,row_version,state FROM crm.evt_rule WHERE tenant_id=? AND id=?
            """+(write?" FOR UPDATE":" FOR SHARE"),rs->rs.next()?
                new Head(rs.getLong(1),rs.getLong(2),State.valueOf(rs.getString(3))):null,tenant,rule);
        if(head==null)throw new SecurityException("EVT_POLICY_NOT_FOUND");
        return head;
    }

    CanonicalFactKey.Kind binding(UUID tenant,UUID rule,long revision){
        var kind=jdbc.query("""
            SELECT event_kind FROM crm.evt_rule_revision WHERE tenant_id=? AND rule_id=? AND revision=?
            """,rs->rs.next()?CanonicalFactKey.Kind.valueOf(rs.getString(1)):null,tenant,rule,revision);
        if(kind==null)throw new SecurityException("EVT_REVISION_NOT_FOUND");
        return kind;
    }

    Stored read(UUID tenant,UUID rule,long revision){
        var recipients=Set.copyOf(jdbc.query("""
            SELECT user_id FROM crm.evt_rule_recipient WHERE tenant_id=? AND rule_id=? AND revision=?
            """,(rs,n)->rs.getObject(1,UUID.class),tenant,rule,revision));
        Stored s=jdbc.query("""
            SELECT r.exact_order_id,t.body,r.audience_count,r.condition_expression,r.condition_schema_version,
                   r.event_owner,r.event_kind,r.event_schema_version FROM crm.evt_rule_revision r
              JOIN crm.evt_template_revision t USING(tenant_id,rule_id,revision)
            WHERE r.tenant_id=? AND r.rule_id=? AND r.revision=?
            """,rs->{
                if(!rs.next())return null;
                if(rs.getInt(3)!=recipients.size())throw new IllegalStateException("EVT_AUDIENCE_CORRUPT");
                String expression=rs.getString(4);
                if(rs.getInt(5)!=(expression==null?1:2)||!( "STOCK_MOVEMENT".equals(rs.getString(7))?"INVENTORY":"SALES").equals(rs.getString(6))||
                    rs.getInt(8)!=2)
                    throw new IllegalStateException("EVT_REVISION_SCHEMA_DENIED");
                return new Stored(tenant,rule,revision,new DraftInput(rs.getObject(1,UUID.class),
                    rs.getString(2),recipients,expression,CanonicalFactKey.Kind.valueOf(rs.getString(7))));
            },tenant,rule,revision);
        if(s==null)throw new SecurityException("EVT_REVISION_NOT_FOUND");
        return s;
    }

    List<PolicySummary> list(UUID tenant,UUID afterRuleId,int limit){
        String sql="SELECT id,current_revision,row_version,state FROM crm.evt_rule WHERE tenant_id=?"
            +(afterRuleId==null?"":" AND id>?")+" ORDER BY id LIMIT ?";
        var mapper=(org.springframework.jdbc.core.RowMapper<PolicySummary>)(rs,n)->
            new PolicySummary(rs.getObject(1,UUID.class),rs.getLong(2),rs.getLong(3),State.valueOf(rs.getString(4)));
        return afterRuleId==null?jdbc.query(sql,mapper,tenant,limit):jdbc.query(sql,mapper,tenant,afterRuleId,limit);
    }

    List<PolicyEvent> history(UUID tenant,UUID rule,long afterVersion,int limit){
        return jdbc.query("""
            SELECT row_version,revision,actor_id,action_code,state FROM crm.evt_policy_event
            WHERE tenant_id=? AND rule_id=? AND row_version>? ORDER BY row_version LIMIT ?
            """,(rs,n)->new PolicyEvent(rs.getLong(1),rs.getLong(2),rs.getObject(3,UUID.class),
                rs.getString(4),State.valueOf(rs.getString(5))),tenant,rule,afterVersion,limit);
    }

    void append(UUID tenant,UUID rule,long revision,DraftInput draft){
        jdbc.update("INSERT INTO crm.evt_template_revision(tenant_id,rule_id,revision,body) VALUES(?,?,?,?)",
            tenant,rule,revision,draft.body());
        jdbc.update("""
            INSERT INTO crm.evt_rule_revision(tenant_id,rule_id,revision,exact_order_id,audience_count,condition_schema_version,condition_expression,event_kind,event_owner)
            VALUES(?,?,?,?,?,?,?,?,?)
            """,tenant,rule,revision,draft.exactOrderId(),draft.recipients().size(),
            draft.conditionExpression()==null?1:2,draft.conditionExpression(),draft.eventKind().name(),EventFieldCatalog.inventory(draft.eventKind())?"INVENTORY":"SALES");
        draft.recipients().stream().sorted().forEach(user->jdbc.update("""
            INSERT INTO crm.evt_rule_recipient(tenant_id,rule_id,revision,user_id) VALUES(?,?,?,?)
            """,tenant,rule,revision,user));
    }

    void create(UUID tenant,UUID rule){
        jdbc.update("INSERT INTO crm.evt_rule(tenant_id,id,current_revision,row_version,state) VALUES(?,?,1,0,'DRAFT')",
            tenant,rule);
    }

    void advance(UUID tenant,UUID rule,Head before,Head after){
        int n=jdbc.update("""
            UPDATE crm.evt_rule SET current_revision=?,row_version=?,state=?
            WHERE tenant_id=? AND id=? AND row_version=?
            """,after.revision(),after.version(),after.state().name(),tenant,rule,before.version());
        if(n!=1)throw new IllegalStateException("EVT_VERSION_CONFLICT");
    }

    void evidence(UUID tenant,UUID rule,Head head,UUID actor,String action){
        jdbc.update("""
            INSERT INTO crm.evt_policy_event(tenant_id,rule_id,row_version,revision,actor_id,action_code,state)
            VALUES(?,?,?,?,?,?,?)
            """,tenant,rule,head.version(),head.revision(),actor,action,head.state().name());
    }
}
