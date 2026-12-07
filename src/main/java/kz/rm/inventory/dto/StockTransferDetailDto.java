package kz.rm.inventory.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Immutable posted transfer and its two original stock movement snapshots. */
public record StockTransferDetailDto(UUID id, UUID tenantId, UUID sourceLocationId,
        UUID targetLocationId, UUID itemId, BigDecimal quantity, UUID postedBy,
        Instant postedAt, String status, InventoryMovementDto transferOut,
        InventoryMovementDto transferIn) {
    public static StockTransferDetailDto of(StockTransferDto header,
            InventoryMovementDto out, InventoryMovementDto in) {
        return new StockTransferDetailDto(header.id(), header.tenantId(),
                header.sourceLocationId(), header.targetLocationId(), header.itemId(),
                header.quantity(), header.postedBy(), header.postedAt(), "POSTED", out, in);
    }
}
