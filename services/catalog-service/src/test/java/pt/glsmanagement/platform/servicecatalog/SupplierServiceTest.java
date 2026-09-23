package pt.glsmanagement.platform.servicecatalog;

import org.junit.jupiter.api.Test;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static pt.glsmanagement.platform.servicecatalog.SupplierDtos.*;

class SupplierServiceTest {
    final SupplierRepository repository=mock(SupplierRepository.class);
    final SupplierCategoryRepository categories=mock(SupplierCategoryRepository.class);
    final SupplierService service=new SupplierService(repository,categories);
    static final UUID CATEGORY=UUID.fromString("00000000-0000-0000-0000-000000000001");
    static Request request(String vat,String iban,Set<Agency> agencies,Long version) {
        return new Request(" Transportes ",CATEGORY,true,false,true," LTFT ",new Address("PT"," Rua ","4800-001"," Fafe "),vat,"Empresa","Responsável",Agency.LTFT01,BigDecimal.ZERO,VatRegime.NORMAL,"finance@example.test","traffic@example.test","123","456",new Address("PT","Rua","4800-001","Fafe"),Payment.DAYS_30,iban,"",agencies,"pt-PT","Notas",version);
    }
    void category(boolean active) {
        var c=new SupplierCategory();c.id=CATEGORY;c.active=active;
        when(categories.findById(CATEGORY)).thenReturn(Optional.of(c));
    }
    @Test void createNormalizesFiscalAndBankDataAndAudits() {
        category(true);when(repository.nextCode()).thenReturn(107L);
        when(repository.saveAndFlush(any())).thenAnswer(call->call.getArgument(0));
        var result=service.create(request("PT 500 225 680","PT50 0002 0123 12345678901 54",Set.of(Agency.LTFT01),null),"admin");
        assertThat(result.code()).isEqualTo(107);
        assertThat(result.data().vatNumber()).isEqualTo("500225680");
        assertThat(result.data().shortName()).isEqualTo("Transportes");
        assertThat(result.data().iban()).isEqualTo("PT50000201231234567890154");
        assertThat(result.createdBy()).isEqualTo("admin");assertThat(result.updatedAt()).isNotNull();
    }
    @Test void invalidNifAndIbanAreRejected() {
        category(true);
        assertThatThrownBy(()->service.create(request("500225681","",Set.of(Agency.LTFT01),null),"admin")).isInstanceOf(OperationalCatalogException.class);
        assertThatThrownBy(()->service.create(request("500225680","PT50000201231234567890155",Set.of(Agency.LTFT01),null),"admin")).isInstanceOf(OperationalCatalogException.class);
        verify(repository,never()).saveAndFlush(any());
    }
    @Test void missingAndInactiveCategoriesAreRejectedOnCreate() {
        assertThatThrownBy(()->service.create(request("","",Set.of(Agency.LTFT01),null),"admin")).isInstanceOf(OperationalCatalogException.class);
        category(false);
        assertThatThrownBy(()->service.create(request("","",Set.of(Agency.LTFT01),null),"admin")).isInstanceOf(OperationalCatalogException.class);
    }
    @Test void billingAgencyMustBeAuthorized() {
        category(true);
        assertThatThrownBy(()->service.create(request("","",Set.of(Agency.LTFT02),null),"admin")).isInstanceOf(OperationalCatalogException.class);
    }
    @Test void updateChecksVersionAndPreservesIdentityAndCreationAudit() {
        category(false); var existing=new SupplierRecord();existing.id=UUID.randomUUID();existing.code=107;existing.categoryId=CATEGORY;existing.createdBy="original";existing.version=3;
        when(repository.findById(existing.id)).thenReturn(Optional.of(existing));when(repository.saveAndFlush(any())).thenAnswer(call->call.getArgument(0));
        assertThatThrownBy(()->service.update(existing.id,request("","",Set.of(Agency.LTFT01),2L),"admin")).isInstanceOf(OperationalCatalogException.class);
        var result=service.update(existing.id,request("","",Set.of(Agency.LTFT01),3L),"admin");
        assertThat(result.code()).isEqualTo(107);assertThat(result.createdBy()).isEqualTo("original");assertThat(result.updatedBy()).isEqualTo("admin");
    }
    @Test void validationRequiresAnAuthorizedAgency() {
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request("","",Set.of(),null))).isNotEmpty();
            assertThat(factory.getValidator().validate(request("","",Set.of(Agency.LTFT01),null))).isEmpty();
        }
    }
    @Test void categoriesHaveAuditAndConcurrentEditProtection() {
        when(categories.saveAndFlush(any())).thenAnswer(call->call.getArgument(0));
        var created=service.saveCategory(null,new CategoryRequest(" Transportadoras ",true,null,"#A45BBF"),"admin");
        assertThat(created.color()).isEqualTo("#a45bbf");
        assertThat(created.designation()).isEqualTo("Transportadoras");assertThat(created.createdBy()).isEqualTo("admin");
        var c=new SupplierCategory();c.id=created.id();c.version=2;when(categories.findById(c.id)).thenReturn(Optional.of(c));
        assertThatThrownBy(()->service.saveCategory(c.id,new CategoryRequest("Outra",false,1L),"admin")).isInstanceOf(OperationalCatalogException.class);
    }
    @Test void categoryColorMustBeHexAndIsOptionalForExistingClients() {
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            var validator=factory.getValidator();
            assertThat(validator.validate(new CategoryRequest("Teste",true,null,"red"))).isNotEmpty();
            assertThat(validator.validate(new CategoryRequest("Teste",true,null,"#12ab34"))).isEmpty();
            assertThat(validator.validate(new CategoryRequest("Teste",true,null))).isEmpty();
        }
    }
}
