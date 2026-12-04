package kz.rm.validation;

/** Shared, existing contract limits. No database lookups or authorization here. */
public final class RmValidationRules {
    private RmValidationRules() {}
    public static final int NAME_MAX=200;
    public static final int ROLE_NAME_MAX=120;
    public static final int EMAIL_MAX=320;
    public static final int CRM_PHONE_MAX=50;
    public static final int CONSENT_PURPOSE_MAX=80;
    public static final int CONSENT_POLICY_MAX=40;
    public static final int CONSENT_SOURCE_MAX=100;
    public static final int PAGE_SIZE_MAX=100;
    public static final int HISTORY_LIMIT_MAX=100;
    public static final int EXPIRY_DAYS_MAX=365;
    public static final String ROLE_CODE="[A-Z][A-Z0-9_]{2,63}";
    public static final String CATEGORY_CODE="[A-Z0-9][A-Z0-9_-]{0,39}";
    public static final String CONTRACT_CODE="[A-Za-z0-9][A-Za-z0-9_./-]{0,79}";
    public static final String REQUEST_KEY="[A-Za-z0-9_-]{8,100}";
    public static final String KATO_CODE="[0-9]{9}";
    public static final String CURRENCY_CODE="[A-Z]{3}";

    public static void requirePage(int page,int size) {
        if(page<0 || size<1 || size>PAGE_SIZE_MAX)
            throw new IllegalArgumentException("Page must be nonnegative, size 1..100");
    }
    public static void requireHistoryLimit(int limit) {
        if(limit<1 || limit>HISTORY_LIMIT_MAX)
            throw new IllegalArgumentException("History limit must be 1..100");
    }
    public static void requireExpiryDays(int days) {
        if(days<0 || days>EXPIRY_DAYS_MAX)
            throw new IllegalArgumentException("warningDays must be 0..365");
    }
    public static void requireName(String name) {
        if(name==null || name.isBlank() || name.length()>NAME_MAX)
            throw new IllegalArgumentException("Invalid name");
        SafeTextValidator.requireSafe(name);
    }
    public static void requireContactFields(String name,String email,String phone) {
        requireName(name);
        if((email!=null && email.length()>EMAIL_MAX) || (phone!=null && phone.length()>CRM_PHONE_MAX))
            throw new IllegalArgumentException("Invalid contact fields");
        SafeTextValidator.requireSafe(email);
        SafeTextValidator.requireSafe(phone);
    }

    /** Exact NUMERIC(19,4) / @Digits(15,4) input bound; never round or expand
     * exponent notation. Sign and zero policy belong to the calling owner. */
    public static boolean fitsNumeric19_4(java.math.BigDecimal value) {
        return value!=null && value.scale()<=4
                && (long)value.precision()-(long)value.scale()<=15L;
    }

}
