package kz.rm.validation;

import java.net.IDN;
import java.util.Locale;

/** Existing IAM identity canonicalization, independent of cryptography. */
public final class EmailValidator {
    private EmailValidator() {}
    public static String normalizeIam(String email) {
        if (email==null || email.length()>320 || email.indexOf('\n')>=0 || email.indexOf('\r')>=0)
            throw new IllegalArgumentException("Valid email required");
        String trimmed=email.trim();
        int at=trimmed.lastIndexOf('@');
        if(at<=0 || at==trimmed.length()-1 || trimmed.indexOf('@')!=at)
            throw new IllegalArgumentException("Valid email required");
        String local=trimmed.substring(0,at);
        String domain=IDN.toASCII(trimmed.substring(at+1),IDN.USE_STD3_ASCII_RULES);
        if(local.length()>64 || domain.length()>253 || !local.matches("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+")
                || !domain.contains(".") || domain.startsWith(".") || domain.endsWith("."))
            throw new IllegalArgumentException("Valid email required");
        return (local+"@"+domain).toLowerCase(Locale.ROOT);
    }

}
