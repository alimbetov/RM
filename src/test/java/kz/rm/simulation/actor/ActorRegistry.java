package kz.rm.simulation.actor;

import kz.rm.iam.VerifiedActor;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Resolve a fresh test credential for every action; never retain a permission decision. */
public final class ActorRegistry {
    private record Binding(BusinessActor actor, Supplier<VerifiedActor> credential) {}
    public record Context(BusinessActor actor, UUID tenant, VerifiedActor credential) {}
    private final Map<String, Binding> bindings = new HashMap<>();

    public void register(BusinessActor actor, Supplier<VerifiedActor> credential) {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(credential);
        if (actor.kind() == BusinessActor.Kind.BUYER || actor.kind() == BusinessActor.Kind.SYSTEM)
            throw new IllegalArgumentException("Dedicated credential adapter required");
        if (bindings.putIfAbsent(actor.alias(), new Binding(actor, credential)) != null)
            throw new IllegalArgumentException("duplicate actor alias");
    }

    public Context resolve(String alias, UUID tenant) {
        var binding = bindings.get(alias);
        if (binding == null || tenant == null || !binding.actor().tenants().contains(tenant))
            throw new SecurityException("Actor outside declared scenario scope");
        var credential = binding.credential().get();
        if (credential == null || !binding.actor().userId().equals(credential.userId()))
            throw new SecurityException("Credential identity mismatch");
        return new Context(binding.actor(), tenant, credential);
    }
}
