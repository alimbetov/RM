package kz.rm.sales;

/** Expected preparation, pickup and reverse-picking conflicts, distinct from internal invariant failures. */
public final class PickingConflictException extends IllegalStateException {
    public enum Code {
        ORDER_VERSION_CONFLICT,
        PICK_ASSIGN_STATE_INVALID,
        PICKER_ALREADY_ASSIGNED,
        PICK_REPACK_REQUIRES_INTERRUPTED_HOLD,
        REVERSE_PICK_LINE_ALREADY_CONFIRMED,
        PICK_REPACK_STATE_INVALID,
        REPACK_RETURN_INCOMPLETE,
        PREPARATION_EXCEPTION_OPEN,
        PREPARATION_EXCEPTION_STATE_INVALID,
        PREPARATION_EXCEPTION_NOT_CURRENT,
        BUYER_CHANGE_DECISION_REQUIRED,
        REPACK_RESTART_REQUIRED,
        BUYER_CHANGE_REQUEST_REQUIRED,
        PREPARATION_IDEMPOTENCY_CONFLICT,
        ORDER_NOT_CONFIRMED,
        ORDER_NOT_PREPARING,
        PICK_LINE_ALREADY_CONFIRMED,
        PICKING_INCOMPLETE,
        ORDER_NOT_READY,
        PICKUP_PROOF_RECOVERY_REQUIRED,
        HANDOVER_IDEMPOTENCY_CONFLICT,
        ORDER_NOT_READY_OR_VERSION_CHANGED,
        ORDER_HANDOVER_VERSION_CONFLICT,
        PICKUP_CREDENTIAL_RACE,
        REVERSE_PICK_IDEMPOTENCY_CONFLICT,
        REVERSE_PICK_STATE_INVALID,
        REVERSE_PICK_INCOMPLETE
    }
    private final Code code;
    public PickingConflictException(Code code){super(code.name());this.code=code;}
    public Code code(){return code;}
}
