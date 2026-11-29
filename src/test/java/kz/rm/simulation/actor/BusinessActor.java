package kz.rm.simulation.actor;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Scenario metadata, never an IAM grant. */
public record BusinessActor(String alias, UUID userId, Kind kind, Set<UUID> tenants) {
    public enum Kind { OWNER, MANAGER, ADMIN, SELLER, WAREHOUSE, PICKER, HANDOVER, CRM, ANALYST, BUYER, SYSTEM }
    public BusinessActor {
        if (Objects.requireNonNull(alias).isBlank()) throw new IllegalArgumentException("blank alias");
        Objects.requireNonNull(userId);
        Objects.requireNonNull(kind);
        tenants = Set.copyOf(tenants);
        if (tenants.isEmpty()) throw new IllegalArgumentException("scenario tenant required");
    }
}
