package kz.rm.iam;
final class TenantEmployeeException extends RuntimeException {
    final String code;
    TenantEmployeeException(String code){super("Personnel operation unavailable");this.code=code;}
}
