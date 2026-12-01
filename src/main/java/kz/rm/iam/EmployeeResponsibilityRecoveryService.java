package kz.rm.iam;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Recovery eligibility, not a domain mutation. All counts are read under the
 * same exclusive workspace fence used by owner membership mutations. */
@Service
public class EmployeeResponsibilityRecoveryService {
    private final TenantRoleService roles;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final Map<EmployeeResponsibilityProbe.Domain,EmployeeResponsibilityProbe> probes;
    public EmployeeResponsibilityRecoveryService(TenantRoleService roles,List<EmployeeResponsibilityProbe> installed,org.springframework.jdbc.core.JdbcTemplate jdbc){
        this.roles=roles;
        this.jdbc=jdbc;
        var map=new EnumMap<EmployeeResponsibilityProbe.Domain,EmployeeResponsibilityProbe>(EmployeeResponsibilityProbe.Domain.class);
        for(var probe:installed)if(map.putIfAbsent(probe.domain(),probe)!=null)
            throw new IllegalStateException("Duplicate responsibility domain");
        if(map.size()!=EmployeeResponsibilityProbe.Domain.values().length)
            throw new IllegalStateException("Incomplete responsibility domain inventory");
        probes=Map.copyOf(map);
    }
    public record Summary(UUID userId,Map<EmployeeResponsibilityProbe.Domain,Long> pending,boolean clear){}
    @Transactional
    public Summary review(VerifiedActor owner,UUID tenant,UUID user){
        if(owner==null||tenant==null||user==null)throw new SecurityException("Verified owner required");
        roles.lockAndAuthorizeWithTarget(owner.userId(),tenant,user);
        owner.userId();
        if(!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM public.iam_org_membership m JOIN public.iam_workspace w
              ON w.organization_id=m.organization_id WHERE w.id=? AND m.user_id=?)
            """,Boolean.class,tenant,user)))throw new SecurityException("Tenant membership required");
        return underFence(tenant,user);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public Summary underFence(UUID tenant,UUID user){
        var counts=new EnumMap<EmployeeResponsibilityProbe.Domain,Long>(EmployeeResponsibilityProbe.Domain.class);
        for(var domain:EmployeeResponsibilityProbe.Domain.values()){
            long count=probes.get(domain).unresolved(tenant,user);
            if(count<0)throw new IllegalStateException("Invalid responsibility count");
            counts.put(domain,count);
        }
        return new Summary(user,Map.copyOf(counts),counts.values().stream().allMatch(n->n==0));
    }
}
