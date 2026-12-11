package kz.rm.files;

import kz.rm.iam.*;
import kz.rm.storefront.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.time.Instant;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real PostgreSQL, RustFS and clamd. Seller uses owner services with a synthetic
 * verified principal and seeded catalog; anonymous HTTP uses actual MVC filters.
 * Does not claim a browser or Native seller HTTP upload was exercised here. */
@SpringBootTest(properties={
    "rm.url.scheme=https",
    "rm.url.hostname=media-rm.example.test",
    "rm.url.port=443",
    "rm.url.context-path=",
    "rm.security.public-storefront.qualification-enabled=true",
    "rm.files.clamav.enabled=true",
    "rm.files.clamav.host=127.0.0.1",
    "rm.files.clamav.port=3310",
    "rm.files.rustfs.enabled=true",
    "rm.files.encrypted-local.enabled=false",
    "rm.files.rustfs.endpoint=${RM_RUSTFS_E2E_ENDPOINT:http://127.0.0.1:9000}",
    "rm.files.rustfs.bucket=${RM_RUSTFS_E2E_BUCKET:rm-files-e2e}",
    "rm.files.rustfs.access-key=${RM_RUSTFS_E2E_ACCESS:rm-rustfs-ci}",
    "rm.files.rustfs.secret-key=${RM_RUSTFS_E2E_SECRET:rm-rustfs-ci-only-secret}",
    "rm.files.rustfs.region=us-east-1",
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
@EnabledIfEnvironmentVariable(named="RM_CLAMAV_LIVE_E2E",matches="true")
class StorefrontRealMediaInfrastructureE2ETest {
    @Autowired UserAccountRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired JdbcTemplate jdbc;
    @Autowired AuthenticatedFilesCommands files;
    @Autowired FileUploadCompletionService complete;
    @Autowired CatalogPublicProductMedia media;
    @Autowired FileStoragePort storage;
    @Autowired FileScanPort scanner;
    @Autowired javax.sql.DataSource dataSource;
    @Autowired PublishedOfferQrService qr;
    @Autowired StorefrontManagementService storefronts;
    @Autowired StorefrontOfferService offers;
    @Autowired org.springframework.web.context.WebApplicationContext web;
    @Autowired @org.springframework.beans.factory.annotation.Qualifier("springSecurityFilterChain") jakarta.servlet.Filter security;

    private record Fixture(UUID tenant,VerifiedActor staff,UUID item,UUID offer,
                           String offerRef,UUID ownerId) {}

    private VerifiedActor verified(UUID user) {
        String sub=jdbc.queryForObject("""
                SELECT external_subject FROM public.iam_user_account WHERE id=?
                """,String.class,user);
        JwtDecoder decoder=token->Jwt.withTokenValue(token).header("alg","RS256")
                .subject(sub).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600)).build();
        return new OidcActorResolver(decoder,users).resolve("synthetic-files-qr");
    }
    private Fixture setup(){return setup("PRODUCT");}
    private Fixture setup(String kind) {
        var org=organizations.saveAndFlush(new OrganizationEntity(
                UUID.randomUUID(),"Image Seller LLC","Image Seller","KZ"));
        UUID tenant=workspaces.saveAndFlush(
                WorkspaceEntity.organization(UUID.randomUUID(),org.getId())).getId();
        UUID owner=users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),"image-owner-"+UUID.randomUUID(),"Owner")).getId();
        UUID uploader=users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),"image-uploader-"+UUID.randomUUID(),"Seller")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(),org.getId(),owner,OrganizationMembershipEntity.Role.OWNER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(),org.getId(),uploader,OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",tenant);
        var admin=verified(owner);
        var role=roles.createRole(admin,tenant,
                "IMAGE_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
                "FILES product media");
        for(DomainPermission perm: new DomainPermission[]{
                DomainPermission.FILES_UPLOAD,DomainPermission.FILES_READ,
                DomainPermission.FILES_ATTACH,DomainPermission.FILES_DETACH,
                DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_READ,DomainPermission.STOREFRONT_OFFER_MANAGE,
                DomainPermission.STOREFRONT_OFFER_PUBLISH})
            roles.grant(admin,tenant,role.id(),perm);
        roles.assign(admin,tenant,uploader,role.id());
        roles.enable(admin,tenant);
        var staff=verified(uploader);
        UUID item=UUID.randomUUID();
        jdbc.update("""
                INSERT INTO crm.cat_item(tenant_id,id,sku,kind,source_locale,state,created_at)
                VALUES (?,?,?,?,'ru','PUBLISHED',CURRENT_TIMESTAMP)
                """,tenant,item,"IMG-"+UUID.randomUUID(),kind);
        jdbc.update("""
                INSERT INTO crm.cat_item_i18n
                 (tenant_id,item_id,locale,name,description)
                VALUES (?,?,'ru','Camera','Public camera description')
                """,tenant,item);
        var store=storefronts.createDraft(staff,tenant,"media-"+UUID.randomUUID());
        storefronts.publish(staff,tenant,store.id(),store.rowVersion());
        var draft=offers.createDisplayDraft(staff,tenant,item,"Camera Offer",new java.math.BigDecimal("900"),"KZT");
        var offer=offers.publish(staff,tenant,draft.id(),draft.rowVersion());
        String publicOffer=qr.issueOrGet(staff,tenant,offer.id(),offer.rowVersion(),
                "QRIMG_"+UUID.randomUUID().toString().replace("-","")).publicRef();
        return new Fixture(tenant,staff,item,offer.id(),publicOffer,uploader);
    }

    private static byte[] jpeg() throws IOException {
        BufferedImage img=new BufferedImage(4,3,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<3;y++)for(int x=0;x<4;x++)
            img.setRGB(x,y,0x123400+x*200+y*500);
        var out=new ByteArrayOutputStream();
        if(!ImageIO.write(img,"jpeg",out))throw new IOException("JPEG writer unavailable");
        return out.toByteArray();
    }
    private UUID upload(Fixture f,byte[] bytes,String mime) throws IOException {
        var intent=files.begin(f.staff(),f.tenant(),mime,bytes.length,
                "img-"+UUID.randomUUID());
        var result=complete.acceptAndComplete(f.staff(),f.tenant(),intent.fileId(),
                new ByteArrayInputStream(bytes));
        assertThat(result.state()).isEqualTo("AVAILABLE");
        assertThat(result.scanStatus()).isEqualTo("CLEAN");
        return intent.fileId();
    }


    private record Stored(String key,String hash,long size){}
    private Stored cleanRustFs(Fixture f,UUID file){
        return jdbc.query("""
            SELECT s.provider,s.storage_key,o.sha256,o.size_bytes,o.scan_status,o.state
            FROM crm.file_storage s JOIN crm.file_object o
              ON o.tenant_id=s.tenant_id AND o.id=s.file_id
            WHERE s.tenant_id=? AND s.file_id=? AND s.state='ACTIVE'
            """,rs->{
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("RUSTFS");
                assertThat(rs.getString(5)).isEqualTo("CLEAN");
                assertThat(rs.getString(6)).isEqualTo("AVAILABLE");
                var row=new Stored(rs.getString(2),rs.getString(3),rs.getLong(4));
                assertThat(rs.next()).isFalse();
                return row;
            },f.tenant(),file);
    }

    @Test void realStorefrontMediaUsesClamdRustFsAndPublicHttp() throws Exception {
        try(var c=dataSource.getConnection()){
            assertThat(c.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
            assertThat(c.getMetaData().getDatabaseMajorVersion()).isEqualTo(17);
        }
        assertThat(scanner).isInstanceOf(ClamAvFileScanner.class);
        assertThat(storage).isInstanceOf(SwitchableFileStorage.class);
        var f=setup();byte[] original=jpeg();UUID source=upload(f,original,"image/jpeg");
        Stored src=cleanRustFs(f,source);
        assertThat(storage.matches(src.key(),src.size(),src.hash())).isTrue();
        var image=media.publishSanitized(f.staff(),f.tenant(),f.item(),source,0,
            "FAS_REAL_"+UUID.randomUUID(),true);
        UUID derivative=jdbc.queryForObject("""
            SELECT derivative_file_id FROM crm.file_catalog_public_variant
            WHERE tenant_id=? AND public_ref=? AND state='ACTIVE'
            """,UUID.class,f.tenant(),image.publicRef());
        assertThat(derivative).isNotNull().isNotEqualTo(source);
        Stored dst=cleanRustFs(f,derivative);
        assertThat(storage.matches(dst.key(),dst.size(),dst.hash())).isTrue();
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(web).addFilters(security).build();
        var business=web.getBean(kz.rm.url.BusinessUrlResolver.class);
        var fileUrls=web.getBean(kz.rm.url.FileUrlResolver.class);
        var offerPath=business.offer(f.offerRef());
        var imagePath=fileUrls.publicImage(image.publicRef());
        mvc.perform(get(offerPath).secure(true)).andExpect(status().isOk())
            .andExpect(jsonPath("$.images[0].publicRef").value(image.publicRef()))
            .andExpect(header().string("Cache-Control","no-store"))
            .andExpect(result->assertThat(result.getResponse().getHeaders("Link"))
                .contains("<"+offerPath+">; rel=\"canonical\"","<"+imagePath+">; rel=\"preview\""));
        byte[] bytes=mvc.perform(get(imagePath).secure(true)).andExpect(status().isOk())
            .andExpect(content().contentType("image/png"))
            .andExpect(header().string("Cache-Control","no-store"))
            .andExpect(header().string("X-Content-Type-Options","nosniff"))
            .andReturn().getResponse().getContentAsByteArray();
        assertThat(bytes.length).isEqualTo(dst.size());
        assertThat(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)))
            .isEqualTo(dst.hash());
        assertThat(bytes).isNotEqualTo(original);
        var decoded=ImageIO.read(new ByteArrayInputStream(bytes));
        assertThat(decoded.getWidth()).isEqualTo(4);
        assertThat(decoded.getHeight()).isEqualTo(3);
        mvc.perform(get(fileUrls.publicImage(source.toString().replace("-",""))).secure(true))
            .andExpect(status().isNotFound());
        media.revoke(f.staff(),f.tenant(),image.publicRef());
        mvc.perform(get(imagePath).secure(true)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("PUBLIC_PUBLICATION_UNAVAILABLE"))
            .andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get(offerPath).secure(true)).andExpect(status().isOk())
            .andExpect(jsonPath("$.images").isEmpty());
        // Revocation is a publication change, not destruction of the retained original.
        assertThat(storage.matches(src.key(),src.size(),src.hash())).isTrue();
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_catalog_public_variant WHERE tenant_id=? AND public_ref=?",
            String.class,f.tenant(),image.publicRef())).isEqualTo("REVOKED");
        // Only the dedicated CI ingress continuation consumes this checkpoint.
        // Keep the original FAS revocation scenario intact and seed a distinct active publication.
        if("true".equals(System.getenv("RM_URL_MIGRATION_SEED"))){
            assertThat(System.getenv("GITHUB_ACTIONS")).isEqualTo("true");
            String exactSha=System.getenv("GITHUB_SHA");
            assertThat(exactSha).matches("[0-9a-f]{40}");
            var retained=setup();
            UUID retainedSource=upload(retained,jpeg(),"image/jpeg");
            var retainedImage=media.publishSanitized(retained.staff(),retained.tenant(),retained.item(),
                retainedSource,0,"URL_MIG_"+UUID.randomUUID(),true);
            UUID retainedDerivative=jdbc.queryForObject("""
                SELECT derivative_file_id FROM crm.file_catalog_public_variant
                WHERE tenant_id=? AND public_ref=? AND state='ACTIVE'
                """,UUID.class,retained.tenant(),retainedImage.publicRef());
            assertThat(retainedDerivative).isNotNull().isNotEqualTo(retainedSource);
            Stored retainedBytes=cleanRustFs(retained,retainedDerivative);
            assertThat(storage.matches(retainedBytes.key(),retainedBytes.size(),retainedBytes.hash())).isTrue();
            var checkpoint=java.nio.file.Path.of("target/rm-url-migration-fixture.json");
            // Separate owner-only transient credentials; never publish as evidence.
            var credentials=java.nio.file.Path.of("target/rm-url-native-credentials.json");
            var identity=new java.util.LinkedHashMap<String,String>();
            for(String kind:java.util.List.of("owner","outsider")){
                String email="tls-"+UUID.randomUUID()+"@example.kz";
                String password=UUID.randomUUID().toString()+UUID.randomUUID();
                NativeTlsIdentityFixture.register(web.getBean(EmailIdentityService.class),
                    web.getBean(EmailIdentityCrypto.class),jdbc,email,password);
                identity.put(kind+"Email",email);
                identity.put(kind+"Password",password);
            }
            java.nio.file.Files.createFile(credentials,java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
            java.nio.file.Files.writeString(credentials,new tools.jackson.databind.ObjectMapper().writeValueAsString(identity));
            // Public checkpoint contains no credentials, tokens or private bytes.
            java.nio.file.Files.writeString(checkpoint,new tools.jackson.databind.ObjectMapper().writeValueAsString(
                java.util.Map.of("sha",exactSha,"offerRef",retained.offerRef(),
                    "imageRef",retainedImage.publicRef(),"revokedRef",image.publicRef(),
                    "imageSha256",retainedBytes.hash(),"imageSize",retainedBytes.size(),
                    "tenantId",retained.tenant().toString(),"fileId",retainedSource.toString())),
                java.nio.file.StandardOpenOption.CREATE_NEW);
        }

    }
}
