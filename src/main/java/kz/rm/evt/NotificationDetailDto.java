package kz.rm.evt;

import java.time.Instant;
import java.util.UUID;

/** Detail-only navigation metadata. Target is an identity, never an access token or URL. */
public record NotificationDetailDto(UUID id,UUID rule,long revision,UUID event,String plainText,
        Instant createdAt,Instant readAt,Target target) {
    public enum TargetType { SALES_ORDER }
    public record Target(TargetType type,UUID id) {}
}
