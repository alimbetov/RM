package kz.rm.security.kms;

import java.util.UUID;
import org.springframework.stereotype.Service;

/** One bounded internal tick. Durable READY state is the recovery checkpoint.
 * Not yet wired to a production scheduler: promotion must remain blocked
 * until whole-system migration and writer coverage are qualified. */
@Service
class KmsRotationLifecycleService {
    private final KmsRotationPreparationService preparation;
    private final KmsKeyPromotionService promotion;
    KmsRotationLifecycleService(KmsRotationPreparationService preparation,KmsKeyPromotionService promotion){
        this.preparation=preparation;this.promotion=promotion;
    }
    record Tick(KmsRotationPreparationService.Outcome preparation,KmsKeyPromotionService.Outcome promotion){}
    Tick advanceDue(UUID tenant){
        if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("KMS lifecycle requires standalone maintenance");
        var result=preparation.prepareDue(tenant);
        var promoted=switch(result){
            case PREPARED, ALREADY_READY -> promotion.promoteDue(tenant);
            default -> null;
        };
        return new Tick(result,promoted);
    }
}
