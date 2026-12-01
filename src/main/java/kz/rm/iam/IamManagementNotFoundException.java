package kz.rm.iam;
public final class IamManagementNotFoundException extends RuntimeException {
    private final String code;
    IamManagementNotFoundException(String code){super("Management object unavailable");this.code=code;}
    public String code(){return code;}
}
