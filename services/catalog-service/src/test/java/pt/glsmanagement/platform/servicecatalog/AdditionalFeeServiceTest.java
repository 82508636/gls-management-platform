package pt.glsmanagement.platform.servicecatalog;

import org.junit.jupiter.api.Test;
import jakarta.validation.Validation;
import pt.glsmanagement.platform.billing.BillingZoneLookup;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import static pt.glsmanagement.platform.servicecatalog.AdditionalFeeDtos.*;

class AdditionalFeeServiceTest {
    final AdditionalFeeRepository repository=mock(AdditionalFeeRepository.class);
    final OperationalServiceRepository services=mock(OperationalServiceRepository.class);
    final BillingZoneLookup zones=mock(BillingZoneLookup.class);
    final AdditionalFeeService service=new AdditionalFeeService(repository,services,zones);
    static PriceRule rule(UUID service, Supplier supplier, UUID zone) {
        return new PriceRule(service,supplier,zone,new BigDecimal("6.25"),Unit.EUR,Calculation.VOLUME,
                BigDecimal.ONE,null,Unit.EUR,null,null,null,Vat.AUTO);
    }
    static Request request(List<PriceRule> rules, List<Condition> conditions, Long version) {
        return new Request("fee_1","Taxa interna","Taxa para cliente",FeeType.OTHER,Vat.AUTO,true,1,
                rules,Match.ALL,conditions,"Taxa","ART1",Arrays.stream(QuickContext.values())
                .map(context->new QuickMenu(context,false,InputType.CHECKBOX,"")).toList(),true,version);
    }
    @Test void wildcardsArePersistedWithoutExpandingCurrentCatalogues() {
        when(repository.saveAndFlush(any())).thenAnswer(call->call.getArgument(0));
        var result=service.create(request(List.of(rule(null,null,null)),List.of(),null),"admin");
        assertThat(result.configuration().code()).isEqualTo("FEE_1");
        assertThat(result.configuration().priceRules().getFirst().serviceId()).isNull();
        assertThat(result.configuration().priceRules().getFirst().supplier()).isNull();
        assertThat(result.configuration().priceRules().getFirst().billingZoneId()).isNull();
        assertThat(result.createdBy()).isEqualTo("admin");
        assertThat(result.createdAt()).isNotNull();
        verifyNoInteractions(services,zones);
    }
    @Test void validatesSpecificServicesSuppliersAndZones() {
        var id=UUID.randomUUID(); var zone=UUID.randomUUID();
        var operational=mock(OperationalService.class); when(operational.active()).thenReturn(true);
        when(services.findById(id)).thenReturn(Optional.of(operational));
        when(zones.allActive(Set.of(zone))).thenReturn(true);
        assertThatCode(()->service.validate(request(List.of(rule(id,Supplier.GLS_TAIPAS,zone),rule(id,Supplier.GLS_FAFE,zone)),List.of(),null)))
                .doesNotThrowAnyException();
        when(zones.allActive(Set.of(zone))).thenReturn(false);
        assertThatThrownBy(()->service.validate(request(List.of(rule(id,Supplier.GLS_FAFE,zone)),List.of(),null)))
                .isInstanceOf(OperationalCatalogException.class);
    }
    @Test void rejectsUnknownServiceAndDuplicateSelectors() {
        assertThatThrownBy(()->service.validate(request(List.of(rule(UUID.randomUUID(),null,null)),List.of(),null)))
                .isInstanceOf(OperationalCatalogException.class);
        assertThatThrownBy(()->service.validate(request(List.of(rule(null,null,null),rule(null,null,null)),List.of(),null)))
                .isInstanceOf(OperationalCatalogException.class);
    }
    @Test void rejectsInvertedBoundsAndDiscountOver100Percent() {
        var r=new PriceRule(null,null,null,BigDecimal.ONE,Unit.EUR,Calculation.SHIPMENT,BigDecimal.ONE,
                new BigDecimal("101"),Unit.PERCENT,null,BigDecimal.TEN,BigDecimal.ONE,Vat.AUTO);
        var invertedRule=r;
        assertThatThrownBy(()->service.validate(request(List.of(invertedRule),List.of(),null))).isInstanceOf(OperationalCatalogException.class);
        r=new PriceRule(null,null,null,BigDecimal.ONE,Unit.EUR,Calculation.SHIPMENT,BigDecimal.ONE,
                new BigDecimal("101"),Unit.PERCENT,null,null,null,Vat.AUTO);
        var discountRule=r;
        assertThatThrownBy(()->service.validate(request(List.of(discountRule),List.of(),null))).isInstanceOf(OperationalCatalogException.class);
    }
    @Test void rejectsInvalidAutomaticConditions() {
        for(var c:List.of(new Condition(Field.WEIGHT_KG,Operator.GT,"abc"),new Condition(Field.DESTINATION_COUNTRY,Operator.GT,"PT"),
                new Condition(Field.DESTINATION_ZONE,Operator.EQ,"bad-id"))) {
            assertThatThrownBy(()->service.validate(request(List.of(rule(null,null,null)),List.of(c),null)))
                    .isInstanceOf(OperationalCatalogException.class);
        }
    }
    @Test void preventsLostUpdatesAndDuplicateCodes() {
        var r=request(List.of(rule(null,null,null)),List.of(),null);
        var entity=AdditionalFee.create(r,"original"); entity.version=3;
        when(repository.findById(entity.id)).thenReturn(Optional.of(entity));
        assertThatThrownBy(()->service.update(entity.id,r,"other")).isInstanceOf(OperationalCatalogException.class);
        when(repository.existsByCode("FEE_1")).thenReturn(true);
        assertThatThrownBy(()->service.create(r,"other")).isInstanceOf(OperationalCatalogException.class);
        verify(repository,never()).saveAndFlush(any());
    }
    @Test void beanValidationRejectsNegativeAmountsAndZeroMultiplier() {
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            var invalid=new PriceRule(null,null,null,new BigDecimal("-1"),Unit.EUR,Calculation.SHIPMENT,
                    BigDecimal.ZERO,null,Unit.EUR,null,null,null,Vat.AUTO);
            var violations=factory.getValidator().validate(request(List.of(invalid),List.of(),null));
            assertThat(violations).hasSize(2);
        }
    }
}
