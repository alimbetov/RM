package kz.rm.inventory;

/** Expected availability conflict; other inventory invariant failures remain internal errors. */
public final class InventoryReservationConflict extends IllegalStateException {
    public InventoryReservationConflict() {
        super("Insufficient available inventory");
    }

    public String code() {
        return "INSUFFICIENT_AVAILABLE_INVENTORY";
    }
}
