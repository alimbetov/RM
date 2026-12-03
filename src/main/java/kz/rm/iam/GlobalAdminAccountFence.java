package kz.rm.iam;

import java.util.TreeSet;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Shared lock protocol for global administrative writers. No authority is granted here. */
final class GlobalAdminAccountFence {
    private GlobalAdminAccountFence() {}
    static void lockParticipants(JdbcTemplate jdbc,UUID actor,UUID target) {
        if(actor==null)throw new SecurityException("Verified administrator required");
        var ids=new TreeSet<UUID>();
        ids.add(actor);
        if(target!=null)ids.add(target);
        for(UUID id:ids)jdbc.query("SELECT id FROM public.iam_user_account WHERE id=? FOR UPDATE",
            (org.springframework.jdbc.core.ResultSetExtractor<Boolean>)rs->rs.next(),id);
    }
    static void lockGuard(JdbcTemplate jdbc) {
        Integer locked=jdbc.queryForObject("SELECT id FROM public.iam_global_admin_guard WHERE id=1 FOR UPDATE",Integer.class);
        if(locked==null||locked!=1)throw new SecurityException("Global administration guard unavailable");
    }
}
