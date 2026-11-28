package kz.rm.inventory;

import kz.rm.inventory.dto.StockBalanceDto;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** Pure I01 calculation. Inputs are not IAM permits or proof of owner admission.
 * No bean, persistence, scheduling or delivery. Live adapter must establish
 * quantity basis, visibility, freshness and source/policy ordering first.
 */
final class InventorySignalEvaluator {
    private InventorySignalEvaluator() {}
    enum Severity { NORMAL, WARNING, CRITICAL }
    enum Quality { READY, UNKNOWN, STALE, NOT_CONFIGURED, OUT_OF_SCOPE }
    enum Reason { EVALUATED, NO_POLICY, NO_OBSERVATION, SOURCE_NOT_READY, BASIS_MISMATCH, INVALID_BALANCE }

    record Basis(UUID tenant, UUID item, String unitCode, long revision) {
        Basis {
            Objects.requireNonNull(tenant); Objects.requireNonNull(item);
            if(unitCode==null || unitCode.isBlank() || unitCode.length()>64 || !unitCode.equals(unitCode.strip()) || revision<1)
                throw new IllegalArgumentException("I01_INVALID_BASIS");
        }
    }
    record Policy(Basis basis, UUID location, BigDecimal critical, BigDecimal warning, BigDecimal recovery) {
        Policy {
            Objects.requireNonNull(basis); Objects.requireNonNull(location);
            if(!quantity(critical)||!quantity(warning)||!quantity(recovery)||
               critical.compareTo(warning)>=0||warning.compareTo(recovery)>=0)
                throw new IllegalArgumentException("I01_INVALID_THRESHOLDS");
        }
    }
    record Observation(StockBalanceDto balance, Basis basis, Quality quality) {
        Observation { Objects.requireNonNull(quality); }
    }
    record Result(Severity severity, Quality quality, BigDecimal available, boolean transition, Reason reason) {}

    static Result evaluate(Policy policy, Observation observation, Severity previous) {
        if(policy==null)return blocked(previous,Quality.NOT_CONFIGURED,Reason.NO_POLICY);
        if(observation==null)return blocked(previous,Quality.UNKNOWN,Reason.NO_OBSERVATION);
        var b=observation.balance();
        var basis=observation.basis();
        if(b!=null && (!policy.basis().tenant().equals(b.tenantId())||!policy.basis().item().equals(b.itemId())||
                !policy.location().equals(b.locationId())))throw new IllegalArgumentException("I01_SCOPE_MISMATCH");
        if(basis!=null && (!policy.basis().tenant().equals(basis.tenant())||!policy.basis().item().equals(basis.item())))
            throw new IllegalArgumentException("I01_SCOPE_MISMATCH");
        if(observation.quality()!=Quality.READY)return blocked(previous,observation.quality(),Reason.SOURCE_NOT_READY);
        if(b==null)return blocked(previous,Quality.UNKNOWN,Reason.NO_OBSERVATION);
        if(!policy.basis().equals(basis))return blocked(previous,Quality.UNKNOWN,Reason.BASIS_MISMATCH);
        if(b.rowVersion()<0||!quantity(b.onHand())||!quantity(b.reserved())||!quantity(b.available())||
                b.reserved().compareTo(b.onHand())>0||b.onHand().subtract(b.reserved()).compareTo(b.available())!=0)
            return blocked(previous,Quality.UNKNOWN,Reason.INVALID_BALANCE);
        BigDecimal available=b.onHand().subtract(b.reserved());
        Severity next;
        if(available.compareTo(policy.recovery())>=0)next=Severity.NORMAL;
        else if(available.compareTo(policy.critical())<=0)next=Severity.CRITICAL;
        else if(previous==Severity.CRITICAL && available.compareTo(policy.warning())<=0)next=Severity.CRITICAL;
        else if(available.compareTo(policy.warning())<=0||previous==Severity.WARNING||previous==Severity.CRITICAL)next=Severity.WARNING;
        else next=Severity.NORMAL;
        return new Result(next,Quality.READY,available,previous==null?next!=Severity.NORMAL:previous!=next,Reason.EVALUATED);
    }

    private static Result blocked(Severity previous, Quality quality, Reason reason) {
        return new Result(previous,quality,null,false,reason);
    }
    // Match the existing NUMERIC(19,4) position contract without rounding.
    private static boolean quantity(BigDecimal value) {
        if(value==null||value.signum()<0)return false;
        BigDecimal v=value.stripTrailingZeros();
        return v.scale()<=4 && (long)v.precision()-v.scale()<=15;
    }
}
