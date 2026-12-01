package kz.rm.organization;

import kz.rm.validation.RmValidationRules;

import java.text.Normalizer;

/** Narrow, shared normalization for create and full-profile update. */
final class LocationFields {
    private LocationFields() {}

    record Profile(String name, String katoCode, String addressLine) {}

    static Profile profile(String name, String katoCode, String addressLine) {
        String normalizedName = text(name, 200, true, "Location name");
        String normalizedAddress = text(addressLine, 500, false, "Location address");
        if (katoCode == null || !katoCode.matches(RmValidationRules.KATO_CODE))
            throw new IllegalArgumentException("KATO must be exactly nine ASCII digits");
        return new Profile(normalizedName, katoCode, normalizedAddress);
    }

    private static String text(String source,int limit,boolean required,String field) {
        return kz.rm.validation.SafeTextValidator.normalized(source,limit,required,field);
    }
}
