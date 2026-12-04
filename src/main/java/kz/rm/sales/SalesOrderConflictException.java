package kz.rm.sales;

/** Expected order lifecycle conflict, not an internal persistence invariant failure. */
public final class SalesOrderConflictException extends IllegalStateException {
    public enum Code {
        ORDER_CONFIRM_STATE_INVALID, ORDER_CANCEL_STATE_INVALID,
        ORDER_CANCEL_REQUIRES_REVERSE_PICK, ORDER_FULFILL_STATE_INVALID,
        ORDER_FULFILL_REQUIRES_PICKUP_PROOF
    }
    private final Code code;
    public SalesOrderConflictException(Code code,String diagnostic){super(diagnostic);this.code=code;}
    public Code code(){return code;}
}
