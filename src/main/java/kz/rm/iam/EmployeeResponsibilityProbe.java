package kz.rm.iam;

import java.util.UUID;

/** Canonical domain-owned read of unresolved assignments. Caller holds exclusive
 * workspace fence; implementations must not acquire conflicting account locks.
 * No snapshot receipt or cached result may authorize rehire. */
public interface EmployeeResponsibilityProbe {
    enum Domain { CRM, TASKS, QR }
    Domain domain();
    long unresolved(UUID tenant, UUID user);
}
