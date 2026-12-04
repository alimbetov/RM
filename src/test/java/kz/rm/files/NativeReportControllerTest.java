package kz.rm.files;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import jakarta.servlet.http.Cookie;
import kz.rm.iam.NativeSessionService;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeReportControllerTest {
    @Test void directAccessUsesExistingSessionAndReturnsOnlySafeMetadataAndBytes()throws Exception{
        var sessions=mock(NativeSessionService.class);
        var access=mock(PublishedReportAccess.class);
        var controller=new NativeReportController(sessions,access);
        var request=new MockHttpServletRequest();
        String token="A".repeat(43);
        request.setCookies(new Cookie("__Host-rm-session",token));
        UUID tenant=UUID.randomUUID(),instance=UUID.randomUUID();
        var item=new PublishedReportAccess.Item(instance,"RM-R02","XLSX",OffsetDateTime.now(),3,"a".repeat(64));
        when(access.listNative(sessions,token,tenant,null,null,50)).thenReturn(new PublishedReportAccess.Page(List.of(item),null));
        when(access.detailNative(sessions,token,tenant,instance)).thenReturn(Optional.of(item));
        when(access.downloadNative(sessions,token,tenant,instance)).thenReturn(new PublishedReportAccess.Download(item,new byte[]{1,2,3}));
        assertEquals(instance,controller.reports(request,tenant,null,null,null,50).items().getFirst().instanceId());
        assertEquals(instance,controller.report(request,tenant,instance).instanceId());
        assertEquals(instance,controller.readyReports(request,tenant,null,null,null,50).signals().getFirst().target().instanceId());
        var response=controller.content(request,tenant,instance);
        assertArrayEquals(new byte[]{1,2,3},response.getBody());
        assertEquals("no-store",response.getHeaders().getCacheControl());
        assertEquals("nosniff",response.getHeaders().getFirst("X-Content-Type-Options"));
        assertThrows(IllegalArgumentException.class,()->controller.reports(request,tenant,null,OffsetDateTime.now(),null,50));
        when(access.detailNative(sessions,token,tenant,instance)).thenReturn(Optional.empty());
        assertThrows(SecurityException.class,()->controller.report(request,tenant,instance));
        assertThrows(SecurityException.class,()->controller.report(new MockHttpServletRequest(),tenant,instance));
    }
}
