package kz.rm.organization;

/** Tenant-local location absence; compatible with existing service callers. */
public final class OrganizationNotFoundException extends IllegalArgumentException {
    public OrganizationNotFoundException(String message){super(message);}
}
