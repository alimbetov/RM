package kz.rm.crm;

/** Tenant-qualified absence, never a global existence probe. */
public final class CrmNotFoundException extends IllegalArgumentException {
    public enum Code { CUSTOMER_NOT_FOUND, CONTACT_NOT_FOUND, CATEGORY_NOT_FOUND, CONTRACT_NOT_FOUND, INTERACTION_NOT_FOUND }
    private final Code code;
    public CrmNotFoundException(Code code,String message){super(message);this.code=code;}
    public Code code(){return code;}
}
