package pt.glsmanagement.platform.shipment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class CollectionLinkTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final ObjectMapper mapper=new ObjectMapper().findAndRegisterModules();
    private final CollectionLink link=new CollectionLink(db,mapper);
    @Test void outsideAreaPickupIsNotReplacedByDelivery() throws Exception {
        var request=mock(ShipmentRequest.class);
        when(request.formDetails()).thenReturn(mapper.readTree("""
            {"version":2,"noPickup":false,"pickup":{"designation":"Origem","address":"Madrid","postalCode":"28001","locality":"Madrid","country":"es","phone":"910000000","operationalCentre":"LTFT"},"delivery":{"country":"PT"}}
            """));
        var data=link.data(request);
        assertThat(data.country()).isEqualTo("ES");assertThat(data.postalCode()).isEqualTo("28001");
        assertThat(data.contactName()).isEqualTo("Origem");
    }
    @Test void cannotCreateWarehouseCollection() throws Exception {
        var request=mock(ShipmentRequest.class);
        when(request.formDetails()).thenReturn(mapper.readTree("{\"noPickup\":true}"));
        assertThatThrownBy(()->link.data(request)).isInstanceOf(ShipmentException.class);
    }
    @Test void finalizedCollectionPreventsShipmentChanges(){
        var id=UUID.randomUUID();
        when(db.queryForList(anyString(),eq(String.class),eq(id))).thenReturn(List.of("COLLECTED"));
        assertThatThrownBy(()->link.guard(id)).isInstanceOf(ShipmentException.class);
    }
    @Test void creationAndUpdateUseOneTransaction() throws Exception {
        assertThat(CollectionService.class.getDeclaredMethod("create",ShipmentRequest.class,String.class)
            .isAnnotationPresent(org.springframework.transaction.annotation.Transactional.class)).isTrue();
        assertThat(CollectionService.class.getDeclaredMethod("update",UUID.class,CollectionDtos.Update.class,String.class)
            .isAnnotationPresent(org.springframework.transaction.annotation.Transactional.class)).isTrue();
    }
}
