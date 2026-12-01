package kz.rm.validation;

import java.text.Normalizer;

/** Shared Unicode safety rules for display text, never passwords or opaque secrets. */
public final class SafeTextValidator {
    private SafeTextValidator() {}
    public static void requireSafe(String value) {
        if(value==null)return;
        for(int i=0;i<value.length();) {
            int cp=value.codePointAt(i);
            if((cp>=0xD800 && cp<=0xDFFF) || Character.isISOControl(cp)
                    || cp==0x061C || cp==0x200E || cp==0x200F
                    || (cp>=0x202A && cp<=0x202E) || (cp>=0x2066 && cp<=0x2069))
                throw new IllegalArgumentException("Invalid Unicode text");
            i+=Character.charCount(cp);
        }
    }
    /** Preserves Organization's normalized code-point length policy. */
    public static String normalized(String source,int maxCodePoints,boolean required,String field) {
        if(source==null) {
            if(required)throw new IllegalArgumentException(field+" required");
            return null;
        }
        requireSafe(source);
        String result=Normalizer.normalize(source.strip(),Normalizer.Form.NFC);
        if(result.isBlank()) {
            if(required)throw new IllegalArgumentException(field+" required");
            return null;
        }
        if(result.codePointCount(0,result.length())>maxCodePoints)
            throw new IllegalArgumentException(field+" exceeds "+maxCodePoints+" codepoints");
        return result;
    }
}
