package kz.rm.intelligence;

/** Expected report job lifecycle conflicts, never generic internal failures. */
public final class ReportJobConflict extends IllegalStateException {
    public enum Code { REPORT_RETRY_NOT_ALLOWED }
    private final Code code;
    public ReportJobConflict(Code code){super(code.name());this.code=code;}
    public Code code(){return code;}
}
