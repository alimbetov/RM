package kz.rm.inventory.dto;
import java.time.Instant;
import java.util.UUID;

/** Bounded discovery projection; lines remain in detail. */
public record InventoryStocktakeSummary(UUID id,UUID locationId,Status status,
        Instant startedAt,Instant postedAt,Instant cancelledAt,long rowVersion) {
    public enum Status { OPEN, POSTED, CANCELLED }
}
