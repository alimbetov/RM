package kz.rm.architecture;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestBody;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class RmHttpValidationArchitectureQualificationTest {
    @Test void nativeCommandBodiesRequireValidationAndExplicitCas() throws Exception {
        var controllers=List.of(
            kz.rm.iam.IamAuthController.class,kz.rm.iam.IamProfileController.class,
            kz.rm.iam.IamTenantController.class,kz.rm.iam.IamRoleController.class,
            kz.rm.iam.IamMemberController.class,kz.rm.iam.IamOwnershipController.class,
            kz.rm.organization.OrganizationLocationController.class,
            kz.rm.organization.OrganizationCurrencyPolicyController.class,
            kz.rm.crm.CrmCustomerController.class,kz.rm.crm.CrmContactController.class,
            kz.rm.crm.CrmCategoryController.class,kz.rm.crm.CrmContractController.class,
            kz.rm.crm.CrmInteractionController.class);
        int bodies=0;
        for(var type:controllers)for(var method:type.getDeclaredMethods())for(var p:method.getParameters()){
            if(!p.isAnnotationPresent(RequestBody.class))continue;
            bodies++;
            assertThat(p.isAnnotationPresent(Valid.class)).as(method.toString()).isTrue();
            assertThat(p.getType().isRecord()).as("Dedicated input record: "+method).isTrue();
            assertThat(p.getType().isAnnotationPresent(jakarta.persistence.Entity.class)).isFalse();
            for(var field:p.getType().getDeclaredFields())if(field.getName().equals("expectedVersion")){
                assertThat(field.getType()).isEqualTo(Long.class);
                assertThat(field.isAnnotationPresent(NotNull.class)).isTrue();
                assertThat(field.isAnnotationPresent(PositiveOrZero.class)).isTrue();
            }
        }
        assertThat(bodies).isGreaterThan(30);
    }
}
