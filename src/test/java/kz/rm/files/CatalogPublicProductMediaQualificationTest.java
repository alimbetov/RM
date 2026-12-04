package kz.rm.files;

import kz.rm.iam.*;
import kz.rm.storefront.PublishedOfferQrService;
import kz.rm.storefront.PublishedOfferCardQuery;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** QR-02A: real local FILES storage with a synthetic AV verdict; this suite
 * alone does NOT qualify real ClamAV, RustFS, web transport or actual phones. */
@SpringBootTest
@Import({CatalogPublicProductMediaQualificationTest.MockScannerConfiguration.class,kz.rm.tasks.PerfSqlProbeConfig.class})
@TestPropertySource(properties={
    "rm.security.public-storefront.qualification-enabled=true",
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
class CatalogPublicProductMediaQualificationTest {
    @TestConfiguration
    static class MockScannerConfiguration {
        @Bean @Primary FileScanPort syntheticProductImageScanner() {
            return new FileScanPort() {
                @Override public Verdict scan(String stagingKey) {return Verdict.CLEAN;}
            };
        }
    }

    @Autowired UserAccountRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired JdbcTemplate jdbc;
    @Autowired AuthenticatedFilesCommands files;
    @Autowired FileUploadCompletionService complete;
    @Autowired CatalogPublicProductMedia media;
    @Autowired FileMetadataService metadata;
    @Autowired FileStoragePort storage;
    @Autowired CatalogPublicMediaPolicy policy;
    @Autowired NativeSessionService sessions;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired javax.sql.DataSource dataSource;
    @Autowired PublishedOfferQrService qr;
    @Autowired PublishedOfferCardQuery cards;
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
        UUID item=UUID.randomUUID(),store=UUID.randomUUID(),offer=UUID.randomUUID();
        jdbc.update("""
                INSERT INTO crm.cat_item(tenant_id,id,sku,kind,source_locale,state,created_at)
                VALUES (?,?,?,?,'ru','PUBLISHED',CURRENT_TIMESTAMP)
                """,tenant,item,"IMG-"+UUID.randomUUID(),kind);
        jdbc.update("""
                INSERT INTO crm.cat_item_i18n
                 (tenant_id,item_id,locale,name,description)
                VALUES (?,?,'ru','Camera','Public camera description')
                """,tenant,item);
        jdbc.update("""
                INSERT INTO crm.store_front(tenant_id,id,slug,state,created_at)
                VALUES (?,?,?,'PUBLISHED',CURRENT_TIMESTAMP)
                """,tenant,store,"media-"+UUID.randomUUID());
        jdbc.update("""
                INSERT INTO crm.store_offer
                 (tenant_id,id,title,unit_price,currency,state,catalog_item_id,row_version)
                VALUES (?,?,'Camera Offer',900,'KZT','PUBLISHED',?,0)
                """,tenant,offer,item);
        String publicOffer=qr.issueOrGet(staff,tenant,offer,0,
                "QRIMG_"+UUID.randomUUID().toString().replace("-","")).publicRef();
        return new Fixture(tenant,staff,item,offer,publicOffer,uploader);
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
        return intent.fileId();
    }

    private void postgres17()throws Exception{
        try(var c=dataSource.getConnection()){
            boolean pg="PostgreSQL".equals(c.getMetaData().getDatabaseProductName());
            if(Boolean.getBoolean("rm.w3.q1.required")){
                assertThat(pg).isTrue();
                assertThat(c.getMetaData().getDatabaseMajorVersion()).isEqualTo(17);
            }else org.junit.jupiter.api.Assumptions.assumeTrue(pg,"PostgreSQL concurrency evidence");
        }
    }
    private long version(Fixture f){
        return jdbc.queryForObject("SELECT gallery_version FROM crm.cat_item WHERE tenant_id=? AND id=?",Long.class,f.tenant(),f.item());
    }
    private int receipts(Fixture f,String key){
        return jdbc.queryForObject("SELECT count(*) FROM crm.file_gallery_command_receipt WHERE tenant_id=? AND item_id=? AND request_key=?",
            Integer.class,f.tenant(),f.item(),key);
    }
    private CatalogPublicProductMedia.Gallery twoImages(Fixture f)throws Exception{
        UUID source=upload(f,jpeg(),"image/jpeg");
        media.publishSanitized(f.staff(),f.tenant(),f.item(),source,0,"Q1_FIRST_"+UUID.randomUUID(),true);
        media.publishSanitized(f.staff(),f.tenant(),f.item(),source,1,"Q1_SECOND_"+UUID.randomUUID(),true);
        return policy.gallery(f.staff(),f.tenant(),f.item());
    }
    private static void await(java.util.concurrent.CountDownLatch latch){
        try{assertThat(latch.await(25,java.util.concurrent.TimeUnit.SECONDS)).isTrue();}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new AssertionError(interrupted);}
    }
    private int pid(){return jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class);}
    private void observeWait(int holder,int waiter,java.util.concurrent.Future<?> work)throws Exception{
        assertThat(waiter).isNotEqualTo(holder);
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        boolean blocked=false;
        while(System.nanoTime()<deadline){
            blocked=Boolean.TRUE.equals(jdbc.queryForObject("SELECT CAST(? AS integer)=ANY(pg_blocking_pids(?))",Boolean.class,holder,waiter));
            if(blocked||work.isDone())break;
            Thread.sleep(20);
        }
        assertThat(blocked).as("actual PostgreSQL blocking edge").isTrue();
        System.out.printf("W3-Q1 blocking holder=%d waiter=%d%n",holder,waiter);
    }

    @Test void perfPublicCardGalleryUsesOneProjection()throws Exception{
        var f=setup();
        try(var trace=kz.rm.tasks.RadarSqlProbe.capture(false)){
            assertThat(cards.findPublished(f.offerRef(),"ru").images()).isEmpty();
            assertThat(trace.relationStatements("crm.store_offer")).isEqualTo(1);
        }
        twoImages(f);
        try(var trace=kz.rm.tasks.RadarSqlProbe.capture(false)){
            assertThat(cards.findPublished(f.offerRef(),"ru").images()).hasSize(2);
            assertThat(trace.relationStatements("crm.store_offer")).isEqualTo(1);
            assertThat(trace.relationStatements("crm.cat_item")).isEqualTo(1);
            System.out.printf("PERF-R53D public-card images=2 total=%d%n",trace.executions());
        }
    }

    @Test void w3q1ConcurrentIdenticalReorderCommitsOneReceipt()throws Exception{
        qualifyReorderRace(false);
    }
    @Test void w3q1RollbackReleasesRevisionAndReceiptForWaitingWriter()throws Exception{
        qualifyReorderRace(true);
    }
    private void qualifyReorderRace(boolean rollback)throws Exception{
        postgres17();
        var f=setup();var before=twoImages(f);long version=version(f);
        var order=java.util.List.of(before.images().get(1).id(),before.images().get(0).id());
        String firstKey="Q1_FIRST_"+UUID.randomUUID();
        String nextKey=rollback?"Q1_NEXT_"+UUID.randomUUID():firstKey;
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        var applied=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var holder=new java.util.concurrent.CompletableFuture<Integer>();
        var waiter=new java.util.concurrent.CompletableFuture<Integer>();
        var seconds=java.util.concurrent.TimeUnit.SECONDS;
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            try{
                var first=pool.submit(()->tx.execute(status->{
                    holder.complete(pid());
                    var result=policy.reorderGallery(f.staff(),f.tenant(),f.item(),order,before.revision(),firstKey);
                    assertThat(receipts(f,firstKey)).isEqualTo(1);
                    assertThat(version(f)).isEqualTo(version+1);
                    applied.countDown();await(release);
                    if(rollback)status.setRollbackOnly();
                    return result;
                }));
                await(applied);
                assertThat(cards.findPublished(f.offerRef(),"ru").images().getFirst().publicRef())
                    .isEqualTo(before.images().getFirst().publicRef());
                var second=pool.submit(()->tx.execute(status->{
                    waiter.complete(pid());
                    return policy.reorderGallery(f.staff(),f.tenant(),f.item(),order,before.revision(),nextKey);
                }));
                observeWait(holder.get(5,seconds),waiter.get(5,seconds),second);
                release.countDown();
                var result=first.get(20,seconds);
                var committed=second.get(20,seconds);
                assertThat(committed).isEqualTo(result);
                assertThat(policy.gallery(f.staff(),f.tenant(),f.item())).isEqualTo(committed);
                assertThat(committed.mainImageId()).isEqualTo(order.getFirst());
                assertThat(receipts(f,firstKey)).isEqualTo(rollback?0:1);
                assertThat(receipts(f,nextKey)).isEqualTo(1);
                assertThat(version(f)).isEqualTo(version+1);
                assertThat(cards.findPublished(f.offerRef(),"ru").images().getFirst().publicRef())
                    .isEqualTo(committed.images().getFirst().publicRef());
                assertThatThrownBy(()->policy.reorderGallery(f.staff(),f.tenant(),f.item(),
                    order.reversed(),before.revision(),nextKey)).hasMessage("GALLERY_REQUEST_KEY_USED");
                var restored=policy.reorderGallery(f.staff(),f.tenant(),f.item(),order.reversed(),
                    committed.revision(),"Q1_RESTORE_"+UUID.randomUUID());
                assertThat(restored.revision()).isNotEqualTo(before.revision());
                assertThatThrownBy(()->policy.reorderGallery(f.staff(),f.tenant(),f.item(),order,
                    before.revision(),"Q1_STALE_"+UUID.randomUUID())).hasMessage("GALLERY_STALE_REVISION");
            }finally{release.countDown();}
        }
    }

    @Test void w3q1PublicVisibilityChangesOnlyAtCommit()throws Exception{
        postgres17();
        var f=setup();var gallery=twoImages(f);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        var applied=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var seconds=java.util.concurrent.TimeUnit.SECONDS;
        try(var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
            try{
                var hidden=pool.submit(()->tx.executeWithoutResult(status->{
                    jdbc.update("UPDATE crm.store_front SET state='PAUSED' WHERE tenant_id=?",f.tenant());
                    applied.countDown();await(release);
                }));
                await(applied);
                assertThat(cards.findPublished(f.offerRef(),"ru").images()).hasSize(2);
                assertThat(media.readPublished(gallery.images().getFirst().publicRef())).isNotEmpty();
                release.countDown();hidden.get(20,seconds);
                assertThatThrownBy(()->cards.findPublished(f.offerRef(),"ru")).hasMessage("QR_UNAVAILABLE");
                assertThatThrownBy(()->media.readPublished(gallery.images().getFirst().publicRef())).hasMessage("PUBLIC_MEDIA_UNAVAILABLE");
            }finally{release.countDown();}
        }
    }

    @Test void revokeDuringBinaryIoNeverEmitsPreviouslyAdmittedBytes() throws Exception {
        var f=setup();
        var image=media.publishSanitized(f.staff(),f.tenant(),f.item(),upload(f,jpeg(),"image/jpeg"),0,
            "REVOKE_IO_"+UUID.randomUUID().toString().replace("-",""),true);
        var boundary=org.mockito.Mockito.mock(FileStoragePort.class);
        org.mockito.Mockito.doAnswer(call->{
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            storage.streamVerified(call.getArgument(0),call.getArgument(1),call.getArgument(2),call.getArgument(3));
            media.revoke(f.staff(),f.tenant(),image.publicRef());
            return null;
        }).when(boundary).streamVerified(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any());
        var reader=new CatalogPublicProductMedia(policy,boundary,metadata,complete,sessions);
        var sink=new ByteArrayOutputStream();
        assertThatThrownBy(()->reader.copyPublished(image.publicRef(),sink)).hasMessage("PUBLIC_MEDIA_UNAVAILABLE");
        assertThat(sink.size()).isZero();
        assertThat(cards.findPublished(f.offerRef(),"ru").images()).isEmpty();
    }

    @Test void corruptBinaryQuarantinesAdmittedDerivativeAndEmitsNothing() throws Exception {
        var f=setup();
        var image=media.publishSanitized(f.staff(),f.tenant(),f.item(),upload(f,jpeg(),"image/jpeg"),0,
            "CORRUPT_IO_"+UUID.randomUUID().toString().replace("-",""),true);
        var boundary=org.mockito.Mockito.mock(FileStoragePort.class);
        org.mockito.Mockito.doAnswer(call->{
            var buffer=new ByteArrayOutputStream();
            storage.streamVerified(call.getArgument(0),call.getArgument(1),call.getArgument(2),buffer);
            byte[] bytes=buffer.toByteArray();bytes[0]^=1;
            ((java.io.OutputStream)call.getArgument(3)).write(bytes);
            return null;
        }).when(boundary).streamVerified(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any());
        var reader=new CatalogPublicProductMedia(policy,boundary,metadata,complete,sessions);
        var sink=new ByteArrayOutputStream();
        assertThatThrownBy(()->reader.copyPublished(image.publicRef(),sink)).isInstanceOf(IOException.class);
        assertThat(sink.size()).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT f.state FROM crm.file_object f JOIN crm.file_catalog_public_variant v
            ON v.tenant_id=f.tenant_id AND v.derivative_file_id=f.id
            WHERE v.public_ref=?
            """,String.class,image.publicRef())).isEqualTo("REJECTED");
        assertThat(cards.findPublished(f.offerRef(),"ru").images()).isEmpty();
    }

    @Test void publicHttpContractHidesRevokedAndUnprovenImages() throws Exception {
        var f=setup("SERVICE");UUID source=upload(f,jpeg(),"image/jpeg");
        var image=media.publishSanitized(f.staff(),f.tenant(),f.item(),source,0,
            "HTTP_PUBLIC_"+UUID.randomUUID().toString().replace("-",""),true);
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(web).addFilters(security).build();
        String offerPath="/api/v1/public/storefront/offers/"+f.offerRef();
        String imagePath="/api/v1/public/storefront/images/"+image.publicRef();
        var card=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(offerPath).secure(true))
            .andReturn().getResponse();
        assertThat(card.getStatus()).isEqualTo(200);
        assertThat(card.getHeader("Cache-Control")).isEqualTo("no-store");
        var json=new tools.jackson.databind.ObjectMapper().readTree(card.getContentAsString());
        assertThat(json.path("itemKind").asText()).isEqualTo("SERVICE");
        assertThat(json.path("checkoutAllowed").asBoolean()).isFalse();
        assertThat(json.path("images").size()).isEqualTo(1);
        assertThat(json.path("images").get(0).path("publicRef").asText()).isEqualTo(image.publicRef());
        assertThat(card.getContentAsString()).doesNotContain(f.tenant().toString(),source.toString(),"storageKey","sha256");
        var binary=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(imagePath).secure(true))
            .andReturn().getResponse();
        assertThat(binary.getStatus()).isEqualTo(200);
        assertThat(binary.getContentType()).isEqualTo("image/png");
        assertThat(binary.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(binary.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(ImageIO.read(new ByteArrayInputStream(binary.getContentAsByteArray())).getWidth()).isEqualTo(4);

        // Simulate historical provenance, without deleting the retained variant.
        UUID derived=jdbc.queryForObject("SELECT derivative_file_id FROM crm.file_catalog_public_variant WHERE tenant_id=? AND public_ref=?",UUID.class,f.tenant(),image.publicRef());
        jdbc.update("UPDATE crm.file_object SET request_key=? WHERE tenant_id=? AND id=?",
            "QRIMG_"+UUID.randomUUID().toString().replace("-",""),f.tenant(),derived);
        assertThat(cards.findPublished(f.offerRef(),"ru").images()).isEmpty();
        var denied=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(imagePath).secure(true))
            .andReturn().getResponse();
        assertThat(denied.getStatus()).isEqualTo(404);
        assertThat(denied.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(new tools.jackson.databind.ObjectMapper().readTree(denied.getContentAsString()).path("code").asText())
            .isEqualTo("PUBLIC_PUBLICATION_UNAVAILABLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_catalog_public_variant WHERE tenant_id=? AND public_ref=?",Integer.class,f.tenant(),image.publicRef())).isEqualTo(1);
        jdbc.update("UPDATE crm.store_front SET state='PAUSED' WHERE tenant_id=?",f.tenant());
        var hidden=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(offerPath).secure(true))
            .andReturn().getResponse();
        assertThat(hidden.getStatus()).isEqualTo(404);
        assertThat(new tools.jackson.databind.ObjectMapper().readTree(hidden.getContentAsString()).path("code").asText())
            .isEqualTo("PUBLIC_PUBLICATION_UNAVAILABLE");
    }

    @Test void fasPublicHttpImageFollowsQrRotationAndMediaRevocation() throws Exception {
        var f=setup();UUID source=upload(f,jpeg(),"image/jpeg");
        var image=media.publishSanitized(f.staff(),f.tenant(),f.item(),source,0,
            "FAS_PUBLIC_"+UUID.randomUUID().toString().replace("-",""),true);
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(web).addFilters(security).build();
        String firstPath="/api/v1/public/storefront/offers/"+f.offerRef();
        String imagePath="/api/v1/public/storefront/images/"+image.publicRef();
        var get=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(imagePath).secure(true);
        var before=mvc.perform(get).andReturn().getResponse();
        assertThat(before.getStatus()).isEqualTo(200);
        assertThat(before.getContentType()).isEqualTo("image/png");
        var first=qr.reprint(f.staff(),f.tenant(),f.offer());
        qr.revoke(f.staff(),f.tenant(),f.offer(),first.generation(),first.rowVersion(),
            "FAS_REVOKE_"+UUID.randomUUID());
        for(String endpoint:java.util.List.of(firstPath,imagePath)){
            var denied=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(endpoint).secure(true))
                .andReturn().getResponse();
            assertThat(denied.getStatus()).isEqualTo(404);
            assertThat(denied.getContentType()).startsWith("application/problem+json");
            assertThat(denied.getHeader("Cache-Control")).isEqualTo("no-store");
        }
        var next=qr.reissue(f.staff(),f.tenant(),f.offer(),first.generation(),0,
            "FAS_REISSUE_"+UUID.randomUUID());
        String nextPath="/api/v1/public/storefront/offers/"+next.publicRef();
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(firstPath).secure(true))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        var restored=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(imagePath).secure(true))
            .andReturn().getResponse();
        assertThat(restored.getStatus()).isEqualTo(200);
        assertThat(restored.getContentAsByteArray()).isEqualTo(before.getContentAsByteArray());
        media.revoke(f.staff(),f.tenant(),image.publicRef());
        var denied=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(imagePath).secure(true))
            .andReturn().getResponse();
        assertThat(denied.getStatus()).isEqualTo(404);
        assertThat(denied.getContentType()).startsWith("application/problem+json");
        var card=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(nextPath).secure(true))
            .andReturn().getResponse();
        assertThat(card.getStatus()).isEqualTo(200);
        assertThat(new tools.jackson.databind.ObjectMapper().readTree(card.getContentAsString()).path("images").size()).isZero();
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_catalog_public_variant WHERE tenant_id=? AND public_ref=?",
            String.class,f.tenant(),image.publicRef())).isEqualTo("REVOKED");
    }

    @Test void qr02aApprovedDerivativeIsPublicPNGButOriginalStaysPrivate() throws Exception {
        var f=setup();UUID source=upload(f,jpeg(),"image/jpeg");
        String key="IMG_"+UUID.randomUUID().toString().replace("-","");
        var image=media.publishSanitized(f.staff(),f.tenant(),f.item(),source,0,key,true);
        assertThat(image.mimeType()).isEqualTo("image/png");
        assertThat(image.width()).isEqualTo(4);
        assertThat(image.height()).isEqualTo(3);
        assertThat(media.listPublished(f.offerRef(),20)).containsExactly(image);
        var card=cards.findPublished(f.offerRef(),"ru");
        assertThat(card.title()).isEqualTo("Camera");
        var binary=new ByteArrayOutputStream();
        assertThat(media.copyPublished(image.publicRef(),binary)).isEqualTo(binary.size());
        byte[] png=binary.toByteArray();
        assertThat(png[0]).isEqualTo((byte)0x89);
        assertThat(png[1]).isEqualTo((byte)'P');
        assertThat(ImageIO.read(new ByteArrayInputStream(png)).getWidth()).isEqualTo(4);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_attachment
                WHERE tenant_id=? AND owner_type='CATALOG_ITEM' AND owner_id=?
                  AND purpose='PUBLIC_PRODUCT_IMAGE' AND detached_at IS NULL
                """,Integer.class,f.tenant(),f.item())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_attachment
                WHERE tenant_id=? AND file_id=?
                """,Integer.class,f.tenant(),source)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_catalog_public_variant v
                JOIN crm.file_object f
                  ON f.tenant_id=v.tenant_id AND f.id=v.derivative_file_id
                WHERE v.tenant_id=? AND v.item_id=? AND f.mime_type='image/png'
                  AND f.scan_status='CLEAN' AND f.state='AVAILABLE'
                  AND f.content_class='INTERNAL' AND v.sanitizer_version='PNG_R1'
                """,Integer.class,f.tenant(),f.item())).isEqualTo(1);
    }

    @Test void qr02aSellerMustExplicitlyApproveAndNeverPublishCrmAttachment() throws Exception {
        var f=setup();UUID source=upload(f,jpeg(),"image/jpeg");
        String key="IMG_"+UUID.randomUUID().toString().replace("-","");
        assertThatThrownBy(()->media.publishSanitized(f.staff(),f.tenant(),f.item(),
                source,0,key,false)).isInstanceOf(SecurityException.class);
        assertThat(media.listPublished(f.offerRef(),20)).isEmpty();
        jdbc.update("""
                INSERT INTO crm.file_attachment
                 (tenant_id,id,file_id,owner_type,owner_id,purpose,created_at,created_by)
                VALUES (?,?,?,'CRM_CUSTOMER',?,'PHOTO',CURRENT_TIMESTAMP,?)
                """,f.tenant(),UUID.randomUUID(),source,UUID.randomUUID(),f.ownerId());
        assertThatThrownBy(()->media.publishSanitized(f.staff(),f.tenant(),f.item(),
                source,0,key,true)).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_catalog_public_variant
                WHERE tenant_id=? AND item_id=?
                """,Integer.class,f.tenant(),f.item())).isZero();
    }

    @Test void qr02aRevocationAndSellerPauseImmediatelyBlockNewPublicReads() throws Exception {
        var f=setup();UUID source=upload(f,jpeg(),"image/jpeg");
        var image=media.publishSanitized(f.staff(),f.tenant(),f.item(),source,1,
                "IMG_"+UUID.randomUUID().toString().replace("-",""),true);
        jdbc.update("""
                UPDATE crm.store_offer SET state='HIDDEN',row_version=row_version+1
                WHERE tenant_id=? AND id=?
                """,f.tenant(),f.offer());
        assertThat(media.listPublished(f.offerRef(),20)).isEmpty();
        assertThatThrownBy(()->media.copyPublished(image.publicRef(),
                new ByteArrayOutputStream())).hasMessage("PUBLIC_MEDIA_UNAVAILABLE");
        jdbc.update("""
                UPDATE crm.store_offer SET state='PUBLISHED',row_version=row_version+1
                WHERE tenant_id=? AND id=?
                """,f.tenant(),f.offer());
        media.revoke(f.staff(),f.tenant(),image.publicRef());
        assertThat(media.listPublished(f.offerRef(),20)).isEmpty();
        assertThatThrownBy(()->media.copyPublished(image.publicRef(),
                new ByteArrayOutputStream())).hasMessage("PUBLIC_MEDIA_UNAVAILABLE");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_attachment
                WHERE tenant_id=? AND owner_type='CATALOG_ITEM' AND detached_at IS NULL
                """,Integer.class,f.tenant())).isZero();
    }

    @Test void qr02aSameRequestReplaysAndDifferentImageCannotOccupySameSlot() throws Exception {
        var f=setup();UUID source=upload(f,jpeg(),"image/jpeg");
        String key="IMG_"+UUID.randomUUID().toString().replace("-","");
        var first=media.publishSanitized(f.staff(),f.tenant(),f.item(),source,0,key,true);
        assertThat(media.publishSanitized(f.staff(),f.tenant(),f.item(),
                source,0,key,true)).isEqualTo(first);
        UUID another=upload(f,jpeg(),"image/jpeg");
        assertThatThrownBy(()->media.publishSanitized(f.staff(),f.tenant(),f.item(),
                another,0,key,true)).hasMessage("PUBLIC_MEDIA_IDEMPOTENCY_CONFLICT");
        assertThatThrownBy(()->media.publishSanitized(f.staff(),f.tenant(),f.item(),
                another,0,"IMG_"+UUID.randomUUID().toString().replace("-",""),true))
                .hasMessage("PUBLIC_MEDIA_SLOT_OCCUPIED");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_catalog_public_variant
                WHERE tenant_id=? AND item_id=?
                """,Integer.class,f.tenant(),f.item())).isEqualTo(1);
    }

    @Test void galleryDerivativeNamespaceIsNotAUserUploadCapability() throws Exception {
        var f=setup();
        UUID original=upload(f,jpeg(),"image/jpeg");
        String key="MEDIA_RESERVED_TEST";
        String derivedKey=CatalogPublicProductMedia.derivativeKey(f.tenant(),f.staff().userId(),f.item(),original,0,key);
        assertThatThrownBy(()->files.begin(f.staff(),f.tenant(),"image/png",64,derivedKey))
            .isInstanceOf(IllegalArgumentException.class);
        var reserved=metadata.beginDerivative(f.staff().userId(),f.tenant(),64,derivedKey);
        assertThatThrownBy(()->complete.acceptAndComplete(f.staff(),f.tenant(),reserved.fileId(),new ByteArrayInputStream(new byte[64])))
            .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",String.class,f.tenant(),reserved.fileId()))
            .isEqualTo("STAGED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_storage WHERE tenant_id=? AND file_id=?",Integer.class,f.tenant(),reserved.fileId())).isZero();
        assertThatThrownBy(()->metadata.ownStaged(f.staff().userId(),f.tenant(),reserved.fileId()))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void serviceMediaFollowsOfferStoreAndQrVisibility() throws Exception {
        var f=setup("SERVICE");
        UUID original=upload(f,jpeg(),"image/jpeg");
        var image=media.publishSanitized(f.staff(),f.tenant(),f.item(),original,0,
            "SERVICE_MEDIA_"+UUID.randomUUID().toString().replace("-",""),true);
        var card=cards.findPublished(f.offerRef(),"ru");
        assertThat(card.itemKind()).isEqualTo("SERVICE");
        assertThat(card.checkoutAllowed()).isFalse();
        assertThat(card.images()).containsExactly(image);
        var bytes=new ByteArrayOutputStream();
        assertThat(media.copyPublished(image.publicRef(),bytes)).isPositive();
        jdbc.update("UPDATE crm.store_front SET state='PAUSED' WHERE tenant_id=?",f.tenant());
        assertThatThrownBy(()->cards.findPublished(f.offerRef(),"ru")).hasMessage("QR_UNAVAILABLE");
        assertThat(media.listPublished(f.offerRef(),20)).isEmpty();
        var denied=new ByteArrayOutputStream();
        assertThatThrownBy(()->media.copyPublished(image.publicRef(),denied)).hasMessage("PUBLIC_MEDIA_UNAVAILABLE");
        assertThat(denied.size()).isZero();
    }

    @Test void qr02aForeignTenantAndUnavailableOriginalFailClosed() throws Exception {
        var a=setup();var b=setup();UUID source=upload(a,jpeg(),"image/jpeg");
        assertThatThrownBy(()->media.publishSanitized(b.staff(),b.tenant(),b.item(),
                source,0,"IMG_"+UUID.randomUUID().toString().replace("-",""),true))
                .isInstanceOf(SecurityException.class);
        jdbc.update("""
                UPDATE crm.file_object SET scan_status='ERROR'
                WHERE tenant_id=? AND id=?
                """,a.tenant(),source);
        assertThatThrownBy(()->media.publishSanitized(a.staff(),a.tenant(),a.item(),
                source,0,"IMG_"+UUID.randomUUID().toString().replace("-",""),true))
                .isInstanceOf(SecurityException.class);
        assertThat(media.listPublished(a.offerRef(),20)).isEmpty();
    }
}
