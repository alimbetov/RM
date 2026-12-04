package kz.rm.inventory;

/** Missing and cross-tenant run IDs are indistinguishable at the HTTP boundary. */
public final class InventoryReconciliationNotFoundException extends IllegalArgumentException {
    public InventoryReconciliationNotFoundException(){super("Run not found in tenant");}
}
