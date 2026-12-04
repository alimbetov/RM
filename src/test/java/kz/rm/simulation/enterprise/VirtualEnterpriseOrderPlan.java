package kz.rm.simulation.enterprise;

import kz.rm.simulation.engine.SimulationEngine;
import kz.rm.simulation.enterprise.VirtualEnterpriseCatalog.Profile;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.function.Consumer;

/** Reproducible order schedule for simulation fixtures. Dates represent planned business dates. */
public record VirtualEnterpriseOrderPlan(Mode mode, LocalDate start, long seed) {

    public static final long DEFAULT_SEED = 16_080_365L;

    public enum Mode {
        SMOKE(7, 800),
        STANDARD(90, 16_000),
        FULL_YEAR(365, 80_000);

        private final int days;
        private final int orders;

        Mode(int days, int orders) {
            this.days = days;
            this.orders = orders;
        }

        public int days() {
            return days;
        }

        public int orders() {
            return orders;
        }
    }

    public record Order(String enterpriseId, int ordinal, LocalDate date) {}

    public VirtualEnterpriseOrderPlan {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(start, "start");
    }

    public void schedule(SimulationEngine engine, Consumer<Order> executeOrder) {
        Objects.requireNonNull(executeOrder, "executeOrder");
        var zone = engine.clock().getZone();
        for (Order order : orders()) {
            engine.schedule(order.date().atStartOfDay(zone).toInstant(),
                    order.enterpriseId() + "/order/" + order.ordinal(),
                    () -> executeOrder.accept(order));
        }
    }

    public List<Order> orders() {
        List<Profile> profiles = VirtualEnterpriseCatalog.profiles();
        int totalWeight = profiles.stream().mapToInt(Profile::orderWeight).sum();
        List<Order> orders = new ArrayList<>(mode.orders());
        Random random = new Random(seed);
        LocalDate[] dates = new LocalDate[mode.days()];
        Arrays.setAll(dates, day -> start.plusDays(day));
        int cumulativeWeight = 0;
        for (Profile profile : profiles) {
            // Allocate by cumulative weight so rounding preserves the exact mode total.
            int previousQuota = mode.orders() * cumulativeWeight / totalWeight;
            cumulativeWeight += profile.orderWeight();
            int quota = mode.orders() * cumulativeWeight / totalWeight - previousQuota;

            int[] dayThresholds = new int[dates.length];
            int totalDemand = 0;
            for (int day = 0; day < dates.length; day++) {
                totalDemand += profile.demand().weight(dates[day].getMonthValue());
                dayThresholds[day] = totalDemand;
            }

            for (int ordinal = 1; ordinal <= quota; ordinal++) {
                int draw = random.nextInt(totalDemand) + 1;
                int position = Arrays.binarySearch(dayThresholds, draw);
                int day = position >= 0 ? position : -position - 1;
                orders.add(new Order(profile.id(), ordinal, dates[day]));
            }
        }
        orders.sort(Comparator.comparing(Order::date)
                .thenComparing(Order::enterpriseId)
                .thenComparingInt(Order::ordinal));
        return List.copyOf(orders);
    }
}
