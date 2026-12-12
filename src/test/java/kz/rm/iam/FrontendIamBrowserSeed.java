package kz.rm.iam;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Explicit disposable browser qualification fixture only. No session or role is fabricated. */
@EnabledIfEnvironmentVariable(named="RM_FE_IAM_BROWSER_SEED", matches="true")
@ActiveProfiles("test")
@SpringBootTest(properties={"rm.security.native.qualification-enabled=true"})
class FrontendIamBrowserSeed {
    @Autowired EmailIdentityService emails;
    @Autowired EmailIdentityCrypto crypto;
    @Autowired JdbcTemplate jdbc;
    @Test void provision() throws Exception {
        if (!"true".equals(System.getenv("GITHUB_ACTIONS"))
                || !"jdbc:postgresql://localhost:5432/rm_test".equals(System.getenv("RM_TEST_DB_URL")))
            throw new IllegalStateException("Disposable local CI database required");
        String db=jdbc.queryForObject("SELECT current_database()",String.class);
        String version=jdbc.queryForObject("SHOW server_version",String.class);
        if (!"rm_test".equals(db)||version==null||!version.startsWith("17."))
            throw new IllegalStateException("PostgreSQL 17 CI database required");
        String password=System.getenv("RM_FE_IAM_PASSWORD");
        if (password==null||password.length()<24)throw new IllegalStateException("Ephemeral fixture password required");
        NativeTlsIdentityFixture.register(emails,crypto,jdbc,"frontend-owner@example.test",password);
        NativeTlsIdentityFixture.register(emails,crypto,jdbc,"frontend-employee@example.test",password);
        String kato=jdbc.queryForObject("SELECT code FROM public.ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1",String.class);
        if(kato==null||!kato.matches("[0-9]{9}"))throw new IllegalStateException("KATO fixture required");
        Files.writeString(Path.of("target/rm-fe-iam-kato.txt"),kato);
    }
}
