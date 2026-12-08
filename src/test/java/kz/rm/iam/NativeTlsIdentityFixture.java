package kz.rm.iam;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Disposable CI identity preparation; never manufactures a session. */
public final class NativeTlsIdentityFixture {
    private NativeTlsIdentityFixture() {}
    public static void register(EmailIdentityService emails, EmailIdentityCrypto crypto,
            JdbcTemplate jdbc, String email, String password) {
        if (!"true".equals(System.getenv("GITHUB_ACTIONS"))
                || !"true".equals(System.getenv("RM_URL_MIGRATION_SEED")))
            throw new IllegalStateException("Disposable CI fixture required");
        emails.registerNativeEmail(email);
        record Proof(UUID id, String token) {}
        var proof=jdbc.query("""
            SELECT c.id,c.token_envelope FROM public.iam_email_verification_challenge c
            JOIN public.iam_email_identity e ON e.id=c.email_identity_id
            WHERE e.active_lookup_hmac=? AND c.purpose='NATIVE_REGISTRATION'
            """,rs->{
                if(!rs.next())throw new IllegalStateException("Missing fixture proof");
                return new Proof(rs.getObject(1,UUID.class),crypto.decrypt(rs.getBytes(2)));
            },crypto.lookup(email));
        emails.confirmNativeRegistration(proof.id(),proof.token(),password);
    }
}
