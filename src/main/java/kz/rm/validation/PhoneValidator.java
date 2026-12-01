package kz.rm.validation;

/** Existing IAM E.164 policy. CRM free-format phone is not an IAM identity. */
public final class PhoneValidator {
    private PhoneValidator() {}
    public static String normalizeIamE164(String phone) {
        if(phone==null||phone.isBlank())return null;
        String normalized=phone.strip();
        if(!normalized.matches("\\+[1-9][0-9]{6,14}"))
            throw new IllegalArgumentException("Valid E.164 phone required");
        return normalized;
    }
}
