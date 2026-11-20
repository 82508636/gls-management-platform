package pt.glsmanagement.platform.shipment;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.validation.Validation;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class ShipmentFormDetailsTest {
    final ObjectMapper mapper=new ObjectMapper().findAndRegisterModules();
    static jakarta.validation.ValidatorFactory factory;
    @BeforeAll static void start(){factory=Validation.buildDefaultValidatorFactory();}
    @AfterAll static void stop(){factory.close();}
    ObjectNode details()throws Exception{return (ObjectNode)mapper.readTree("""
        {"version":2,"pickup":{"designation":"Cliente","address":"Rua A","postalCode":"4700-000","locality":"Braga","country":"PT","operationalCentre":"LTFT"},
        "delivery":{"designation":"Destino","address":"Rua B","postalCode":"4620-675","locality":"Lousada","country":"PT","operationalCentre":"LTFT"},
        "goods":[],"expenses":[]}
        """);}
    ShipmentRequest request(JsonNode details){
        return new ShipmentRequest(UUID.randomUUID(),null,"S",LocalDate.of(2026,10,20),null,1,BigDecimal.ONE,null,null,null,
            new RecipientRegistration(null,"Destino",null,"Rua B","4620-675","Lousada","PT",null,null,null),PaymentStatus.PENDING,null,null,
            new ShipmentRequest.ExpectedPrice(UUID.randomUUID(),1,BigDecimal.ONE,BigDecimal.ZERO,BigDecimal.ONE,"EUR"),details);
    }
    void check(JsonNode details){ShipmentFormDetails.validate(request(details),mapper,factory.getValidator());}
    @Test void acceptsOptionalDriverVehicleAndNoExpenses()throws Exception{check(details());}
    @Test void rejectsMissingPickupAndAcceptsExplicitNoPickup()throws Exception{
        var d=details();d.remove("pickup");assertThatThrownBy(()->check(d)).isInstanceOf(ShipmentException.class);
        d.put("noPickup",true);check(d);
    }
    @Test void rejectsMissingDeliveryAndDestinationMismatch()throws Exception{
        var d=details();((ObjectNode)d.get("delivery")).put("postalCode","9999-999");
        assertThatThrownBy(()->check(d)).isInstanceOf(ShipmentException.class);
        d.remove("delivery");assertThatThrownBy(()->check(d)).isInstanceOf(ShipmentException.class);
    }
    @Test void validatesDatesExpensesAndNotes()throws Exception{
        var d=details();d.put("deliveryDate","2026-10-19");assertThatThrownBy(()->check(d)).isInstanceOf(ShipmentException.class);
        d.put("deliveryDate","2026-10-20");check(d);
        d.putArray("expenses").addObject().put("date","2026-10-20").put("description","Portagem").put("subtotal",-1);
        assertThatThrownBy(()->check(d)).isInstanceOf(ShipmentException.class);
        ((ObjectNode)d.get("expenses").get(0)).put("subtotal",0);check(d);
        d.put("internalNotes","x".repeat(4001));assertThatThrownBy(()->check(d)).isInstanceOf(ShipmentException.class);
    }
    @Test void rejectsUnmatchedGoodsAndSupplier()throws Exception{
        var d=details();d.put("supplierId",UUID.randomUUID().toString());assertThatThrownBy(()->check(d)).isInstanceOf(ShipmentException.class);
        d.remove("supplierId");d.putArray("goods").addObject().put("description","Caixa");
        assertThatThrownBy(()->check(d)).isInstanceOf(ShipmentException.class);
    }
    @Test void rejectsLegacyUnstructuredDataOnCompleteEndpoint()throws Exception{
        assertThatThrownBy(()->check(mapper.createObjectNode().put("version",1))).isInstanceOf(ShipmentException.class);
        assertThatThrownBy(()->check(null)).isInstanceOf(ShipmentException.class);
    }
}
