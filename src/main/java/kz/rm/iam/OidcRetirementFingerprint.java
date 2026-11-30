package kz.rm.iam;

import org.springframework.jdbc.core.JdbcTemplate;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Shared fingerprint contract. Call only inside the owning database transaction. */
final class OidcRetirementFingerprint {
    private final String issuer;
    private final byte[] key;

    OidcRetirementFingerprint(String issuer,String encodedKey) {
        if(issuer==null || !issuer.startsWith("https://"))
            throw new IllegalStateException("OIDC retirement issuer unavailable");
        this.issuer=issuer;
        try { key=Base64.getDecoder().decode(encodedKey); }
        catch(IllegalArgumentException ex) { throw new IllegalStateException("Invalid OIDC registration key"); }
        if(key.length!=32)throw new IllegalStateException("OIDC registration key must have 32 bytes");
    }

    String fingerprint(String subject) {
        return hmac("rm:iam:oidc-registration:v1\0"+issuer+"\0"+subject);
    }

    void requireIndexKey(JdbcTemplate jdbc,boolean initialize) {
        String expected=hmac("rm:iam:oidc-retirement-index-key:v1\0"+issuer);
        String current=jdbc.queryForObject("""
                SELECT key_verifier FROM public.iam_oidc_retirement_index_config WHERE id=1 FOR UPDATE
                """,String.class);
        if(current==null && initialize) {
            if(jdbc.update("""
                    UPDATE public.iam_oidc_retirement_index_config SET key_verifier=?
                    WHERE id=1 AND key_verifier IS NULL
                    """,expected)!=1)throw new IllegalStateException("OIDC index configuration conflict");
            return;
        }
        if(!expected.equals(current))throw new SecurityException("OIDC retirement index key unavailable");
    }

    void append(JdbcTemplate jdbc,UUID event,String subject,Timestamp now) {
        if(subject==null || subject.isBlank())throw new SecurityException("OIDC retirement identity unavailable");
        jdbc.update("""
                INSERT INTO public.iam_oidc_retired_subject
                (deletion_event_id,subject_fingerprint,indexed_at)
                VALUES (?,?,?)
                """,event,fingerprint(subject),now);
    }

    private String hmac(String value) {
        try {
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key,"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch(java.security.GeneralSecurityException ex) {
            throw new IllegalStateException("OIDC registration fingerprint unavailable");
        }
    }
}
