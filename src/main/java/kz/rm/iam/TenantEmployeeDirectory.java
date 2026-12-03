package kz.rm.iam;

import kz.rm.security.kms.*;
import kz.rm.validation.RmValidationRules;
import kz.rm.validation.SafeTextValidator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.*;

/** Owner-only tenant-local personnel register. Never reads global IAM profile PII.
 * Exclusive workspace fence serializes personnel changes with membership/ownership changes.
 */
@Service
@Transactional
public class TenantEmployeeDirectory {
    private final JdbcTemplate jdbc;
    private final TenantRoleService roles;
    private final TenantCryptoService crypto;
    private final kz.rm.files.AvatarProjection avatars;
    public TenantEmployeeDirectory(JdbcTemplate jdbc,TenantRoleService roles,TenantCryptoService crypto,kz.rm.files.AvatarProjection avatars){
        this.jdbc=jdbc;this.roles=roles;this.crypto=crypto;this.avatars=avatars;
    }
    public record Employee(UUID userId,String employeeNumber,String lastName,String firstName,String middleName,
                           String membershipRole,String status,long rowVersion,kz.rm.files.AvatarReference avatar){
        public Employee(UUID userId,String employeeNumber,String lastName,String firstName,String middleName,
                        String membershipRole,String status,long rowVersion){
            this(userId,employeeNumber,lastName,firstName,middleName,membershipRole,status,rowVersion,null);
        }
        Employee withAvatar(kz.rm.files.AvatarReference picture){
            return new Employee(userId,employeeNumber,lastName,firstName,middleName,membershipRole,status,rowVersion,picture);
        }
        @Override public String toString(){return "Employee[REDACTED]";}
    }
    private record Stored(UUID userId,byte[] number,byte[] last,byte[] first,byte[] middle,
                          String role,String status,long version){}
    private static final String FROM="""
        FROM iam_pii.tenant_employee_profile p
        JOIN public.iam_org_membership m ON m.organization_id=p.organization_id AND m.user_id=p.user_id
        WHERE p.tenant_id=?
        """;
    private static final String SELECT="SELECT p.user_id,p.employee_number_envelope,p.last_name_envelope,p.first_name_envelope,p.middle_name_envelope,m.role,m.status,p.row_version ";
    private static final RowMapper<Stored> MAPPER=(rs,i)->new Stored(rs.getObject(1,UUID.class),rs.getBytes(2),rs.getBytes(3),rs.getBytes(4),rs.getBytes(5),rs.getString(6),rs.getString(7),rs.getLong(8));
    private void owner(VerifiedActor actor,UUID tenant){
        if(actor==null)throw new SecurityException("Verified owner required");
        roles.lockAndAuthorize(actor.userId(),tenant);
        actor.userId();
    }
    private static String name(String value,boolean required){
        return SafeTextValidator.normalized(value,100,required,"Name");
    }
    private static String number(String value){
        if(value==null||!value.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,39}"))
            throw new IllegalArgumentException("Invalid employee number");
        return value.toUpperCase(Locale.ROOT);
    }
    private static String normalized(String value){
        return value.strip().replaceAll("(?U)\\s+"," ").toLowerCase(Locale.ROOT);
    }
    private byte[] idx(UUID tenant,String field,String value){return crypto.personnelLookup(tenant,field,value);}
    private byte[] enc(UUID tenant,UUID user,String field,String value){
        return value==null?null:EncryptedValueCodec.encode(crypto.encrypt(new CryptoContext(tenant,"IAM_EMPLOYEE",user,field),value));
    }
    private String dec(UUID tenant,UUID user,String field,byte[] value){
        return value==null?null:crypto.decrypt(new CryptoContext(tenant,"IAM_EMPLOYEE",user,field),EncryptedValueCodec.decode(value));
    }
    private static void addRead(List<TenantCryptoPort.Read> reads,UUID tenant,UUID user,String field,byte[] value){
        if(value!=null)reads.add(new TenantCryptoPort.Read(new CryptoContext(tenant,"IAM_EMPLOYEE",user,field),
                EncryptedValueCodec.decode(value)));
    }
    private Employee view(UUID tenant,Stored row){
        return new Employee(row.userId(),dec(tenant,row.userId(),"employee_number",row.number()),
                dec(tenant,row.userId(),"last_name",row.last()),dec(tenant,row.userId(),"first_name",row.first()),
                dec(tenant,row.userId(),"middle_name",row.middle()),row.role(),row.status(),row.version());
    }
    private Stored stored(UUID tenant,UUID user){
        return jdbc.query(SELECT+FROM+" AND p.user_id=?",MAPPER,tenant,user).stream().findFirst().orElse(null);
    }
    public Employee get(VerifiedActor actor,UUID tenant,UUID user){
        owner(actor,tenant);
        var row=stored(tenant,user);
        if(row==null)throw new IamManagementNotFoundException("IAM_EMPLOYEE_PROFILE_NOT_FOUND");
        return view(tenant,row).withAvatar(avatars.employees(actor,tenant,List.of(user)).get(user));
    }
    public Employee save(VerifiedActor actor,UUID tenant,UUID user,String employeeNumber,
                         String lastName,String firstName,String middleName,long expectedVersion){
        owner(actor,tenant);
        if(expectedVersion<0)throw new IllegalArgumentException("Expected version required");
        UUID organization=jdbc.query("""
            SELECT m.organization_id FROM public.iam_org_membership m
            JOIN public.iam_workspace w ON w.organization_id=m.organization_id
            WHERE w.id=? AND m.user_id=? AND m.status IN ('INVITED','ACTIVE','SUSPENDED')
            """,rs->rs.next()?rs.getObject(1,UUID.class):null,tenant,user);
        if(organization==null)throw new IamManagementNotFoundException("IAM_MEMBER_NOT_FOUND");
        String n=number(employeeNumber),last=name(lastName,true),first=name(firstName,true),middle=name(middleName,false);
        var old=stored(tenant,user);
        if((old==null?0:old.version())!=expectedVersion)throw new TenantEmployeeException("IAM_EMPLOYEE_VERSION_CONFLICT");
        byte[] numIndex=idx(tenant,"employee_number",n);
        if(Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM iam_pii.tenant_employee_profile
                WHERE tenant_id=? AND employee_number_hmac=? AND user_id<>?)
            """,Boolean.class,tenant,numIndex,user)))throw new TenantEmployeeException("IAM_EMPLOYEE_NUMBER_CONFLICT");
        byte[] ne=enc(tenant,user,"employee_number",n),le=enc(tenant,user,"last_name",last),
                fe=enc(tenant,user,"first_name",first),me=enc(tenant,user,"middle_name",middle);
        byte[] full=idx(tenant,"name",normalized(last+" "+first+(middle==null?"":" "+middle))),
                li=idx(tenant,"name",normalized(last)),fi=idx(tenant,"name",normalized(first)),
                mi=middle==null?null:idx(tenant,"name",normalized(middle));
        long next=expectedVersion+1;Timestamp now=Timestamp.from(Instant.now());
        if(old==null)jdbc.update("""
            INSERT INTO iam_pii.tenant_employee_profile(tenant_id,organization_id,user_id,
                employee_number_envelope,employee_number_hmac,last_name_envelope,first_name_envelope,
                middle_name_envelope,full_name_hmac,last_name_hmac,first_name_hmac,middle_name_hmac,row_version,updated_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,tenant,organization,user,ne,numIndex,le,fe,me,full,li,fi,mi,next,now);
        else if(jdbc.update("""
            UPDATE iam_pii.tenant_employee_profile SET employee_number_envelope=?,employee_number_hmac=?,
                last_name_envelope=?,first_name_envelope=?,middle_name_envelope=?,full_name_hmac=?,
                last_name_hmac=?,first_name_hmac=?,middle_name_hmac=?,row_version=?,updated_at=?
            WHERE tenant_id=? AND user_id=? AND row_version=?
            """,ne,numIndex,le,fe,me,full,li,fi,mi,next,now,tenant,user,expectedVersion)!=1)
            throw new TenantEmployeeException("IAM_EMPLOYEE_VERSION_CONFLICT");
        jdbc.update("""
            INSERT INTO iam_pii.tenant_employee_event(tenant_id,id,user_id,actor_user_id,action_code,row_version,occurred_at)
            VALUES (?,?,?,?,?,?,?)
            """,tenant,UUID.randomUUID(),user,actor.userId(),old==null?"CREATED":"UPDATED",next,now);
        return view(tenant,Objects.requireNonNull(stored(tenant,user))).withAvatar(avatars.employees(actor,tenant,List.of(user)).get(user));
    }
    /** Exact number, exact normalized FIO or individual name component. No fuzzy
     * or prefix indexes and no scan/decryption of nonmatching personnel rows. */
    public IamManagementQueryService.Page<Employee> search(VerifiedActor actor,UUID tenant,
            String employeeNumber,String fullName,IamManagementQueryService.MemberStatus status,
            OrganizationMembershipEntity.Role role,int page,int size){
        owner(actor,tenant);RmValidationRules.requirePage(page,size);
        String from=FROM;var args=new ArrayList<Object>();args.add(tenant);
        if(employeeNumber!=null){from+=" AND p.employee_number_hmac=?";args.add(idx(tenant,"employee_number",number(employeeNumber)));}
        if(fullName!=null){
            byte[] index=idx(tenant,"name",normalized(SafeTextValidator.normalized(fullName,302,true,"Search")));
            from+=" AND (p.full_name_hmac=? OR p.last_name_hmac=? OR p.first_name_hmac=? OR p.middle_name_hmac=?)";
            for(int i=0;i<4;i++)args.add(index);
        }
        if(status!=null){from+=" AND m.status=?";args.add(status.name());}
        if(role!=null){from+=" AND m.role=?";args.add(role.name());}
        long total=jdbc.queryForObject("SELECT count(*) "+from,Long.class,args.toArray());
        long offset=(long)page*size,pages=total/size+(total%size==0?0:1);
        if(offset>=total)return new IamManagementQueryService.Page<>(List.of(),page,size,total,pages);
        args.add(size);args.add(offset);
        var storedRows=jdbc.query(SELECT+from+" ORDER BY p.user_id LIMIT ? OFFSET ?",MAPPER,args.toArray());
        var reads=new ArrayList<TenantCryptoPort.Read>();
        for(var row:storedRows){
            addRead(reads,tenant,row.userId(),"employee_number",row.number());
            addRead(reads,tenant,row.userId(),"last_name",row.last());
            addRead(reads,tenant,row.userId(),"first_name",row.first());
            addRead(reads,tenant,row.userId(),"middle_name",row.middle());
        }
        var plaintext=crypto.decryptBatch(tenant,reads).iterator();
        var result=storedRows.stream().map(row->new Employee(row.userId(),
                row.number()==null?null:plaintext.next(),row.last()==null?null:plaintext.next(),
                row.first()==null?null:plaintext.next(),row.middle()==null?null:plaintext.next(),
                row.role(),row.status(),row.version())).toList();
        var pictures=avatars.employees(actor,tenant,result.stream().map(Employee::userId).toList());
        var enriched=result.stream().map(row->row.withAvatar(pictures.get(row.userId()))).toList();
        return new IamManagementQueryService.Page<>(enriched,page,size,total,pages);
    }
}
