package kz.rm.onboard;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Actual owner effects; INITIAL_CREATE has no previous item/price/group. */
public record ProductImportReceipt(UUID id,UUID validationId,UUID previewId,String requestKey,
    String planDigest,String warningsDigest,Instant committedAt,UUID warehouse,String documentRef,
    String locale,Instant priceAt,List<Row> rows) {
    public ProductImportReceipt { rows=List.copyOf(rows); }
    public record Row(int rowNo,UUID itemId,String sku,String title,String modelCode,long itemVersion,
        UUID groupId,Long assignmentRevision,UUID priceId,BigDecimal price,
        UUID movementId,BigDecimal quantity,BigDecimal before,BigDecimal after) {}
}
