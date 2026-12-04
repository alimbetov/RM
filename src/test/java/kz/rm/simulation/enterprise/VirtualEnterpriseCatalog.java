package kz.rm.simulation.enterprise;

import java.util.Arrays;
import java.util.List;

/** Synthetic profiles for VE-FINAL. Inventory operations apply to merchandise profiles only. */
public final class VirtualEnterpriseCatalog {

    public enum Simulation {
        SIM_01_DAILY_OPERATIONS,
        SIM_02_CUSTOMER_LIFECYCLE,
        SIM_03_SALES_AND_FULFILMENT,
        SIM_04_WORKFORCE_AND_RESPONSIBILITY,
        SIM_05_ANALYTICS_AND_REPORTING
    }

    public enum Demand {
        STABLE(100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100),
        GROWTH(45, 55, 65, 75, 85, 95, 105, 115, 125, 135, 145, 155),
        RECOVERY(125, 110, 90, 70, 50, 45, 45, 55, 70, 90, 110, 120),
        SEASONAL(65, 60, 80, 100, 120, 90, 65, 85, 150, 140, 115, 130),
        SPARSE(15, 5, 25, 5, 50, 10, 5, 60, 10, 25, 5, 35);

        private final int[] monthlyWeights;

        Demand(int... monthlyWeights) {
            this.monthlyWeights = monthlyWeights;
        }

        int weight(int month) {
            return monthlyWeights[month - 1];
        }
    }

    public record Profile(String id, String name, String focus, Demand demand,
                          int warehouses, int outlets, int employees, int customers,
                          int catalogEntries, int orderWeight) {
        public boolean hasMerchandise() {
            return warehouses > 0;
        }
    }

    public record Scenario(Profile enterprise, Simulation simulation) {}

    private static final List<Profile> PROFILES = List.of(
            new Profile("VE-01", "Grocery", "High sales frequency and stock shortages", Demand.STABLE, 3, 3, 22, 850, 420, 145),
            new Profile("VE-02", "Electronics", "FX prices and negotiations", Demand.STABLE, 2, 2, 13, 450, 280, 49),
            new Profile("VE-03", "Clothing", "Seasonality and returns", Demand.SEASONAL, 3, 3, 18, 700, 450, 76),
            new Profile("VE-04", "Auto parts", "Sparse demand and slow-moving stock", Demand.SPARSE, 3, 1, 11, 350, 720, 21),
            new Profile("VE-05", "Building materials", "Warehouse transfers and bulk orders", Demand.SEASONAL, 5, 2, 20, 400, 420, 42),
            new Profile("VE-06", "Furniture", "Long sales cycles and CRM follow-up", Demand.SPARSE, 2, 1, 10, 280, 150, 18),
            new Profile("VE-07", "Wholesale", "B2B agreements and recurring orders", Demand.STABLE, 4, 2, 19, 300, 330, 41),
            new Profile("VE-08", "Online store", "QR Commerce and concurrent orders", Demand.GROWTH, 2, 1, 13, 900, 360, 114),
            new Profile("VE-09", "Service center", "Service history and tasks", Demand.STABLE, 0, 1, 9, 450, 40, 46),
            new Profile("VE-10", "Cosmetics", "Repeat purchases and communication consent", Demand.STABLE, 2, 2, 12, 650, 260, 75),
            new Profile("VE-11", "Stationery", "Seasonal demand and ABC/XYZ", Demand.SEASONAL, 2, 2, 11, 420, 260, 58),
            new Profile("VE-12", "Home appliances", "Picking exceptions and return quarantine", Demand.STABLE, 3, 2, 14, 400, 230, 45),
            new Profile("VE-13", "Regional retail chain", "Management hierarchy and multiple warehouses", Demand.STABLE, 5, 5, 31, 650, 390, 102),
            new Profile("VE-14", "Family business", "Owner-operated workflows", Demand.STABLE, 1, 1, 3, 140, 80, 15),
            new Profile("VE-15", "Growing company", "Hiring, delegation and rising demand", Demand.GROWTH, 2, 2, 20, 750, 260, 100),
            new Profile("VE-16", "Distressed company", "Declining sales, dismissals and recovery", Demand.RECOVERY, 1, 2, 14, 310, 150, 53)
    );

    private VirtualEnterpriseCatalog() {}

    public static List<Profile> profiles() {
        return PROFILES;
    }

    public static List<Scenario> scenarios() {
        return PROFILES.stream()
                .flatMap(profile -> Arrays.stream(Simulation.values()).map(simulation -> new Scenario(profile, simulation)))
                .toList();
    }
}
