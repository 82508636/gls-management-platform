package pt.glsmanagement.platform.shipment;
import org.junit.jupiter.api.Test;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

class CollectionValidationTest {
    CollectionDtos.Data data(LocalTime from,LocalTime to,int parcels,BigDecimal weight){
        return new CollectionDtos.Data(UUID.randomUUID(),LocalDate.now(),from,to,"Contacto","900000000","Rua de teste","1000-001","Lisboa","PT",parcels,weight,"");
    }
    @Test void validatesOptionalTimeWindow(){
        assertThatCode(()->data(null,null,1,BigDecimal.ONE).validate()).doesNotThrowAnyException();
        assertThatThrownBy(()->data(LocalTime.NOON,null,1,BigDecimal.ONE).validate()).isInstanceOf(ShipmentException.class);
        assertThatThrownBy(()->data(LocalTime.NOON,LocalTime.of(11,0),1,BigDecimal.ONE).validate()).isInstanceOf(ShipmentException.class);
    }
    @Test void requiresPositiveParcelCountWeightAndVersion(){
        try(var factory=Validation.buildDefaultValidatorFactory()){
            var validator=factory.getValidator();
            assertThat(validator.validate(data(null,null,0,BigDecimal.ZERO))).hasSize(2);
            assertThat(validator.validate(new CollectionDtos.StateChange(null,CollectionDtos.Status.COLLECTED))).isNotEmpty();
        }
        assertThat(CollectionService.terminal(CollectionDtos.Status.COLLECTED)).isTrue();
        assertThat(CollectionService.terminal(CollectionDtos.Status.CANCELLED)).isTrue();
        assertThat(CollectionService.terminal(CollectionDtos.Status.SCHEDULED)).isFalse();
    }
    @Test void validatesFilterRangesAndEscapesWildcards(){
        assertThat(ShipmentFilter.pattern("A_%!")).isEqualTo("%a!_!%!!%");
        assertThatThrownBy(()->new ShipmentFilter("",null,null,LocalDate.of(2026,2,2),LocalDate.of(2026,1,1),null,null,null,null,null,null,null,null,null,false).validate()).isInstanceOf(ShipmentException.class);
    }
}
