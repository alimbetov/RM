package kz.rm.evt;

import kz.rm.url.ApiRoutes;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.http.BusinessHttpPage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

/** Qualification transport; EVT availability is a separate fail-closed gate. */
@RestController
@RequestMapping(ApiRoutes.NOTIFICATIONS)
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class NativeNotificationController {
    private final NativeSessionService sessions;
    private final ObjectProvider<NotificationInboxService> inbox;
    public NativeNotificationController(NativeSessionService sessions,ObjectProvider<NotificationInboxService> inbox){
        this.sessions=sessions;this.inbox=inbox;
    }
    private NotificationInboxService service(){
        var result=inbox.getIfAvailable();
        if(result==null)throw new SecurityException("EVT_INBOX_UNAVAILABLE");
        return result;
    }
    @GetMapping
    public BusinessHttpPage<NotificationInboxService.Item> list(HttpServletRequest request,@PathVariable UUID tenantId,
        @RequestParam(defaultValue="false") boolean unreadOnly,
        @RequestParam(defaultValue="0") @Min(0) @Max(10000) int page,
        @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),a->service().nativeList(a,tenantId,unreadOnly,page,size));
    }
    @GetMapping("/unread-count")
    public NotificationInboxService.Unread unread(HttpServletRequest request,@PathVariable UUID tenantId){
        return sessions.withActor(NativeSessionCookie.require(request),a->service().nativeUnread(a,tenantId));
    }
    @GetMapping(ApiRoutes.NOTIFICATION_DETAIL)
    public NotificationDetailDto detail(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID notificationId){
        return sessions.withActor(NativeSessionCookie.require(request),a->service().nativeDetail(a,tenantId,notificationId));
    }
    @PostMapping("/{notificationId}/read")
    public NotificationInboxService.Acknowledgement read(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID notificationId){
        return sessions.withActor(NativeSessionCookie.require(request),a->service().nativeMarkRead(a,tenantId,notificationId));
    }
}
