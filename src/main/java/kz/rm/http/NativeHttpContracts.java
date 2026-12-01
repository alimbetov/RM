package kz.rm.http;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import java.util.Arrays;

/** A single discovery rule for qualification-only native controller contracts. */
public final class NativeHttpContracts {
    private NativeHttpContracts() {}
    public static boolean isNativeController(Class<?> type) {
        var condition=type.getAnnotation(ConditionalOnProperty.class);
        return condition!=null && "true".equals(condition.havingValue())
                && (Arrays.asList(condition.name()).contains("rm.security.native.qualification-enabled")
                    || ("rm.security.native".equals(condition.prefix())
                        && Arrays.asList(condition.name()).contains("qualification-enabled")));
    }
}
