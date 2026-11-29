package kz.rm.simulation.adapter.iam;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.simulation.actor.ActorRegistry;
import kz.rm.simulation.evidence.ActorActionJournal;
import kz.rm.simulation.evidence.ActorActionJournal.Outcome;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/** Test-only boundary. A command runs inside a real transaction, with fresh IAM admission. */
public final class RealIamAdapter {
    private final ActorRegistry registry;
    private final TenantAuthorization iam;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final ActorActionJournal journal;

    public RealIamAdapter(ActorRegistry registry, TenantAuthorization iam, PlatformTransactionManager manager,
                          Clock clock, ActorActionJournal journal) {
        this.registry = Objects.requireNonNull(registry);
        this.iam = Objects.requireNonNull(iam);
        this.transactions = new TransactionTemplate(manager);
        this.clock = Objects.requireNonNull(clock);
        this.journal = Objects.requireNonNull(journal);
    }

    public <T> T command(String alias, UUID tenant, DomainPermission permission, String operation,
                         Function<ActorRegistry.Context,T> action) {
        Objects.requireNonNull(permission);
        return execute(alias, tenant, operation, context -> {
            var decision = iam.requireForCommand(context.credential().userId(), tenant, permission);
            if (!decision.validForCurrentTransaction()) throw new SecurityException("Invalid transaction permit");
            return action.apply(context);
        });
    }

    /** Lifecycle commands use their own real IAM lock order and authorization. */
    public void lifecycle(String alias, UUID tenant, String operation,
                          java.util.function.Consumer<ActorRegistry.Context> action) {
        execute(alias, tenant, operation, context -> { action.accept(context); return null; });
    }

    private <T> T execute(String alias, UUID tenant, String operation, Function<ActorRegistry.Context,T> action) {
        Objects.requireNonNull(action);
        if (Objects.requireNonNull(operation).isBlank()) throw new IllegalArgumentException("blank operation");
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Simulation requires its own transaction boundary");
        var at = clock.instant();
        T result;
        try {
            result = transactions.execute(status -> {
                var context = registry.resolve(alias, tenant);
                T value = action.apply(context);
                if (status.isRollbackOnly()) throw new IllegalStateException("Simulation command rollback-only");
                return value;
            });
        } catch (SecurityException denied) {
            journal.append(at, alias, tenant, operation, Outcome.DENIED, denied.getClass().getName());
            throw denied;
        } catch (RuntimeException | Error failure) {
            journal.append(at, alias, tenant, operation, Outcome.FAILED, failure.getClass().getName());
            throw failure;
        }
        journal.append(at, alias, tenant, operation, Outcome.COMMITTED, null);
        return result;
    }
}
