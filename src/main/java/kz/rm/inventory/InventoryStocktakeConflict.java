package kz.rm.inventory;

/** Expected stocktake business-state conflicts, not invariant failures. */
public final class InventoryStocktakeConflict extends IllegalStateException {
    public enum Code { STOCKTAKE_NOT_OPEN, STALE_COUNT_REVISION, STOCKTAKE_INCOMPLETE,
        RECOUNT_REQUIRED, COUNT_BELOW_RESERVED, STOCKTAKE_POSTED, STOCKTAKE_CANCELLED }
    private final Code code;
    InventoryStocktakeConflict(Code code,String diagnostic){super(diagnostic);this.code=code;}
    public Code code(){return code;}
}
