package kz.rm.catalog;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import java.util.Objects;
import java.util.UUID;

/** Append-only nomenclature hierarchy. A revision points to exact parent revision. */
@Service
public class CatalogGroupService {
    public record Node(UUID id,CatalogItem.Kind kind,String code,long revision,UUID parentId,String label){}
    public record Assignment(UUID itemId,long revision,UUID groupId){}
    private final JdbcTemplate jdbc;
    private final TenantAuthorization auth;
    public CatalogGroupService(JdbcTemplate jdbc,TenantAuthorization auth){this.jdbc=jdbc;this.auth=auth;}
    private void admit(VerifiedActor actor,UUID tenant){
        if(actor==null||tenant==null)throw new SecurityException("Verified actor and tenant required");
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.CATALOG_WRITE);
    }
    private void admitRead(VerifiedActor actor,UUID tenant){
        if(actor==null||tenant==null)throw new SecurityException("Verified actor and tenant required");
        auth.requireForCommand(actor.userId(),tenant,DomainPermission.CATALOG_READ);
    }

    /** Current heads or immutable historical nodes; exact parent IDs are never rewritten. */
    @Transactional
    public Page<Node> search(VerifiedActor actor,UUID tenant,CatalogItem.Kind kind,
                             boolean currentOnly,int page,int size){
        admitRead(actor,tenant);
        if(kind==null||page<0||size<1||size>100)throw new IllegalArgumentException("CAT_GROUP_INVALID_PAGE");
        record Row(Node node,long total){}
        var rows=jdbc.query("""
            WITH filtered AS (
                SELECT n.id,n.kind,n.group_code,n.revision,n.parent_id,n.label
                FROM crm.cat_group_node n
                WHERE n.tenant_id=? AND n.kind=?
                  AND (?=FALSE OR NOT EXISTS (
                    SELECT 1 FROM crm.cat_group_node newer
                    WHERE newer.tenant_id=n.tenant_id AND newer.kind=n.kind
                      AND newer.group_code=n.group_code AND newer.revision>n.revision))
            ), totals AS (SELECT count(*) AS total FROM filtered),
            page_rows AS (
                SELECT * FROM filtered ORDER BY group_code,revision DESC,id LIMIT ? OFFSET ?
            )
            SELECT p.id,p.kind,p.group_code,p.revision,p.parent_id,p.label,t.total
            FROM totals t LEFT JOIN page_rows p ON 1=1
            ORDER BY p.group_code,p.revision DESC,p.id
            """,(rs,n)->new Row(rs.getObject("id",UUID.class)==null?null:mapNode(rs),rs.getLong("total")),
            tenant,kind.name(),currentOnly,size,(long)page*size);
        return new PageImpl<>(rows.stream().map(Row::node).filter(Objects::nonNull).toList(),
            PageRequest.of(page,size),rows.isEmpty()?0L:rows.getFirst().total());
    }

    /** Bounded single-statement snapshot for an authorized product dictionary.
     * It is a read hint, not a reservation of current revisions for apply. */
    @Transactional
    public java.util.List<Node> currentProductDictionary(VerifiedActor actor,UUID tenant,int limit){
        admitRead(actor,tenant);
        if(limit<1||limit>1000)throw new IllegalArgumentException("CAT_GROUP_INVALID_DICTIONARY_LIMIT");
        var rows=jdbc.query("""
            SELECT n.id,n.kind,n.group_code,n.revision,n.parent_id,n.label
            FROM crm.cat_group_node n
            WHERE n.tenant_id=? AND n.kind='PRODUCT'
              AND NOT EXISTS (SELECT 1 FROM crm.cat_group_node newer
                  WHERE newer.tenant_id=n.tenant_id AND newer.kind=n.kind
                    AND newer.group_code=n.group_code AND newer.revision>n.revision)
            ORDER BY n.group_code,n.id LIMIT ?
            """,(rs,i)->mapNode(rs),tenant,limit+1);
        if(rows.size()>limit)throw new IllegalArgumentException("CAT_GROUP_DICTIONARY_LIMIT");
        actor.userId();
        return java.util.List.copyOf(rows);
    }

    @Transactional
    public Node getNode(VerifiedActor actor,UUID tenant,UUID groupId){
        admitRead(actor,tenant);
        Objects.requireNonNull(groupId);
        var nodes=jdbc.query("""
            SELECT id,kind,group_code,revision,parent_id,label FROM crm.cat_group_node
            WHERE tenant_id=? AND id=?
            """,(rs,n)->mapNode(rs),tenant,groupId);
        if(nodes.isEmpty())throw new IllegalArgumentException("CAT_GROUP_NOT_FOUND");
        return nodes.getFirst();
    }

    @Transactional
    public Assignment getAssignment(VerifiedActor actor,UUID tenant,UUID item,Long revision){
        admitRead(actor,tenant);
        Objects.requireNonNull(item);
        if(revision!=null&&revision<1)throw new IllegalArgumentException("CAT_ASSIGNMENT_REVISION");
        if(!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT CASE WHEN count(*)=1 THEN TRUE ELSE FALSE END FROM crm.cat_item
            WHERE tenant_id=? AND id=?
            """,Boolean.class,tenant,item)))
            throw new IllegalArgumentException("CAT_ASSIGNMENT_ITEM_NOT_FOUND");
        return readAssignment(jdbc,tenant,item,revision);
    }

    /** Internal projection; caller must already admit the tenant/item read. */
    static Assignment readAssignment(JdbcTemplate jdbc,UUID tenant,UUID item,Long revision){
        var sql="""
            SELECT item_id,revision,group_id FROM crm.cat_group_assignment
            WHERE tenant_id=? AND item_id=?
            """;
        var args=new java.util.ArrayList<Object>(java.util.List.of(tenant,item));
        if(revision!=null){sql+=" AND revision=?";args.add(revision);}
        var rows=jdbc.query(sql+" ORDER BY revision DESC LIMIT 1",
            (rs,n)->new Assignment(rs.getObject(1,UUID.class),rs.getLong(2),rs.getObject(3,UUID.class)),
            args.toArray());
        if(!rows.isEmpty())return rows.getFirst();
        if(revision!=null)throw new IllegalArgumentException("CAT_ASSIGNMENT_REVISION_NOT_FOUND");
        return new Assignment(item,0,null);
    }

    private static Node mapNode(java.sql.ResultSet rs)throws java.sql.SQLException{
        return new Node(rs.getObject("id",UUID.class),CatalogItem.Kind.valueOf(rs.getString("kind")),
            rs.getString("group_code"),rs.getLong("revision"),rs.getObject("parent_id",UUID.class),rs.getString("label"));
    }

    @Transactional
    public Node appendNode(VerifiedActor actor,UUID tenant,CatalogItem.Kind kind,String code,String label,
                           UUID parent,long expectedRevision){
        admit(actor,tenant);Objects.requireNonNull(kind);
        if(code==null||!code.matches("[A-Z0-9][A-Z0-9._/-]{0,79}")||label==null||label.isBlank()
            ||label.trim().length()>240||expectedRevision<0)
            throw new IllegalArgumentException("CAT_GROUP_INVALID");
        if(parent!=null&&!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT CASE WHEN count(*)=1 THEN TRUE ELSE FALSE END FROM crm.cat_group_node
            WHERE tenant_id=? AND id=? AND kind=?
            """,Boolean.class,tenant,parent,kind.name())))
            throw new IllegalArgumentException("CAT_GROUP_PARENT_NOT_FOUND");
        // Revision 1 is immutable and never deleted. First creation keeps the
        // existing unique-insert protocol; every later append fences this anchor.
        if(expectedRevision>0) lockGroupAnchor(tenant,kind,code,true);
        long actual=jdbc.queryForObject("""
            SELECT COALESCE(MAX(revision),0) FROM crm.cat_group_node WHERE tenant_id=? AND kind=? AND group_code=?
            """,Long.class,tenant,kind.name(),code);
        if(actual!=expectedRevision)throw new CatalogGroupConflictException(CatalogGroupConflictException.Code.CAT_GROUP_STALE_REVISION);
        // Prevent repeating a logical code in its own ancestor chain, including old revisions.
        if(parent!=null) {
            record Ancestor(String code,UUID parentId,int depth){}
            var chain=jdbc.query("""
                WITH RECURSIVE ancestors(id,group_code,parent_id,depth) AS (
                    SELECT id,group_code,parent_id,0 FROM crm.cat_group_node
                    WHERE tenant_id=? AND id=? AND kind=?
                    UNION ALL
                    SELECT n.id,n.group_code,n.parent_id,a.depth+1
                    FROM ancestors a JOIN crm.cat_group_node n ON n.id=a.parent_id
                    WHERE n.tenant_id=? AND n.kind=? AND a.depth<30
                )
                SELECT group_code,parent_id,depth FROM ancestors ORDER BY depth
                """,(rs,n)->new Ancestor(rs.getString(1),rs.getObject(2,UUID.class),rs.getInt(3)),
                tenant,parent,kind.name(),tenant,kind.name());
            if(chain.isEmpty())throw new IllegalArgumentException("CAT_GROUP_PARENT_NOT_FOUND");
            for(var ancestor:chain)
                if(code.equals(ancestor.code()))throw new IllegalArgumentException("CAT_GROUP_CYCLE");
            var last=chain.getLast();
            if(last.parentId()!=null) {
                if(last.depth()==30)throw new IllegalArgumentException("CAT_GROUP_DEPTH_LIMIT");
                throw new IllegalArgumentException("CAT_GROUP_PARENT_NOT_FOUND");
            }
        }
        var node=new Node(UUID.randomUUID(),kind,code,Math.incrementExact(actual),parent,label.trim());
        // Shared PostgreSQL workspace admission permits two writers to read
        // the same head. Only the logical revision collision is an expected conflict.
        boolean postgres=Boolean.TRUE.equals(jdbc.execute(
            (org.springframework.jdbc.core.ConnectionCallback<Boolean>) connection ->
                "PostgreSQL".equals(connection.getMetaData().getDatabaseProductName())));
        String insert="""
            INSERT INTO crm.cat_group_node(tenant_id,id,kind,group_code,revision,parent_id,label)
            VALUES (?,?,?,?,?,?,?)
            """;
        // H2 retains its existing exclusive workspace admission.
        if(postgres)insert+=" ON CONFLICT (tenant_id,kind,group_code,revision) DO NOTHING";
        int inserted=jdbc.update(insert,tenant,node.id(),kind.name(),code,node.revision(),parent,node.label());
        if(inserted==0 && postgres)
            throw new CatalogGroupConflictException(CatalogGroupConflictException.Code.CAT_GROUP_STALE_REVISION);
        if(inserted!=1)throw new IllegalStateException("Unexpected catalog group insert count");
        actor.userId();return node;
    }
    @Transactional
    public Assignment assign(VerifiedActor actor,UUID tenant,UUID item,UUID group,long expectedRevision){
        admit(actor,tenant);Objects.requireNonNull(item);Objects.requireNonNull(group);
        if(expectedRevision<0)throw new IllegalArgumentException("CAT_ASSIGNMENT_REVISION");
        String kind=jdbc.query("SELECT kind FROM crm.cat_item WHERE tenant_id=? AND id=? FOR UPDATE",
            rs->rs.next()?rs.getString(1):null,tenant,item);
        if(kind==null)throw new IllegalArgumentException("CAT_ASSIGNMENT_ITEM_NOT_FOUND");
        if(!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT CASE WHEN count(*)=1 THEN TRUE ELSE FALSE END FROM crm.cat_group_node
            WHERE tenant_id=? AND id=? AND kind=?
            """,Boolean.class,tenant,group,kind)))throw new IllegalArgumentException("CAT_ASSIGNMENT_GROUP_NOT_FOUND");
        long actual=jdbc.queryForObject("SELECT COALESCE(MAX(revision),0) FROM crm.cat_group_assignment WHERE tenant_id=? AND item_id=?",
            Long.class,tenant,item);
        if(actual!=expectedRevision)throw new CatalogGroupConflictException(CatalogGroupConflictException.Code.CAT_ASSIGNMENT_STALE_REVISION);
        var a=new Assignment(item,Math.incrementExact(actual),group);
        jdbc.update("INSERT INTO crm.cat_group_assignment(tenant_id,item_id,revision,kind,group_id) VALUES (?,?,?,?,?)",
            tenant,item,a.revision(),kind,group);
        actor.userId();return a;
    }

    private boolean postgres(){
        return Boolean.TRUE.equals(jdbc.execute(
                (org.springframework.jdbc.core.ConnectionCallback<Boolean>) connection->
                    "PostgreSQL".equals(connection.getMetaData().getDatabaseProductName())));
    }

    private void lockGroupAnchor(UUID tenant,CatalogItem.Kind kind,String code,boolean writer){
        // NO KEY UPDATE conflicts with SHARE/current-head readers but is
        // compatible with the FK KEY SHARE of immutable parent references.
        String mode=postgres()?(writer?" FOR NO KEY UPDATE":" FOR SHARE"):" FOR UPDATE";
        UUID anchor=jdbc.query("""
            SELECT id FROM crm.cat_group_node
            WHERE tenant_id=? AND kind=? AND group_code=? AND revision=1
            """+mode,rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,kind.name(),code);
        if(anchor==null)
            throw new CatalogGroupConflictException(CatalogGroupConflictException.Code.CAT_GROUP_STALE_REVISION);
    }

    /**
     * Internal application composition boundary: pre-fence exact current nodes
     * in logical key order before item/stock writes. No assignment is performed.
     * A transaction must be owned by the caller; no permission survives commit.
     * New current-only operations require READ COMMITTED (a snapshot taken
     * before waiting on an unchanged anchor is not evidence of the latest head).
     */
    @Transactional(propagation=Propagation.MANDATORY)
    public void fenceCurrentGroups(VerifiedActor actor,UUID tenant,java.util.List<UUID> groupIds){
        admit(actor,tenant);
        if(groupIds==null||groupIds.size()>1000||groupIds.stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("CAT_GROUP_INVALID_FENCE");
        if(postgres()&&!"read committed".equalsIgnoreCase(
                jdbc.queryForObject("SHOW transaction_isolation",String.class)))
            throw new IllegalStateException("CAT_GROUP_CURRENT_REQUIRES_READ_COMMITTED");
        var nodes=new java.util.ArrayList<Node>();
        for(UUID id:new java.util.LinkedHashSet<>(groupIds)){
            var node=jdbc.query("""
                SELECT id,kind,group_code,revision,parent_id,label FROM crm.cat_group_node
                WHERE tenant_id=? AND id=?
                """,rs->rs.next()?mapNode(rs):null,tenant,id);
            if(node==null)throw new IllegalArgumentException("CAT_GROUP_NOT_FOUND");
            nodes.add(node);
        }
        nodes.sort(java.util.Comparator.comparing((Node n)->n.kind().name())
                .thenComparing(Node::code).thenComparingLong(Node::revision));
        for(Node node:nodes){
            lockGroupAnchor(tenant,node.kind(),node.code(),false);
            // Separate statement after the potentially blocking anchor read.
            UUID head=jdbc.query("""
                SELECT id FROM crm.cat_group_node
                WHERE tenant_id=? AND kind=? AND group_code=?
                ORDER BY revision DESC LIMIT 1
                """,rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,node.kind().name(),node.code());
            if(!node.id().equals(head))
                throw new CatalogGroupConflictException(CatalogGroupConflictException.Code.CAT_GROUP_STALE_REVISION);
        }
        actor.userId();
    }

    /** Current-only variant; ordinary historical assign remains unchanged.
     * For multiple items callers pre-fence the full category set first. */
    @Transactional(propagation=Propagation.MANDATORY)
    public Assignment assignCurrent(VerifiedActor actor,UUID tenant,UUID item,UUID group,long expectedRevision){
        Objects.requireNonNull(group);
        fenceCurrentGroups(actor,tenant,java.util.List.of(group));
        return assign(actor,tenant,item,group,expectedRevision);
    }

}
