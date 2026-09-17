package pt.glsmanagement.platform.shipment;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShipmentServiceTest {
    private final ShipmentRepository repository = mock(ShipmentRepository.class);
    private final ShipmentNumberGenerator numbers = mock(ShipmentNumberGenerator.class);
    private final RemoteCustomerService customers = mock(RemoteCustomerService.class);
    private final RemotePricingService pricing = mock(RemotePricingService.class);
    private final ShipmentService service = new ShipmentService(repository, numbers, customers, pricing);

    @Test
    void createsShipmentUsingOnlyTheOwningMicroservices() {
        var request = request("PT");
        when(customers.customer(request.customerId())).thenReturn(new Shipment.CustomerSnapshot("100001", "Cliente"));
        when(pricing.quote(request)).thenReturn(quote("PT"));
        when(customers.register(request.recipient())).thenReturn(new Shipment.RecipientSnapshot(
                UUID.randomUUID(), "DEST-1", "Destino", "Rua 1", "4700-000", "Braga", "PT"));
        when(numbers.next(request.shipmentDate())).thenReturn("LTFT-2026-000001");
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.create(request, "operador");

        assertThat(result.shipmentNumber()).isEqualTo("LTFT-2026-000001");
        assertThat(result.customerCode()).isEqualTo("100001");
        assertThat(result.total()).isEqualByComparingTo("12.30");
        verify(repository).save(any());
    }

    @Test
    void rejectsRecipientOutsideTheQuotedDestinationBeforeRegisteringIt() {
        var request = request("ES");
        when(customers.customer(request.customerId())).thenReturn(new Shipment.CustomerSnapshot("100001", "Cliente"));
        when(pricing.quote(request)).thenReturn(quote("PT"));

        assertThatThrownBy(() -> service.create(request, "operador"))
                .isInstanceOf(ShipmentException.class)
                .hasMessage("INVALID_DATA");
        verify(customers, never()).register(any());
        verify(repository, never()).save(any());
    }

    @Test
    void rejectsDueDateBeforeShipmentDate() {
        var base = request("PT");
        var invalid = new ShipmentRequest(base.customerId(), base.pricingPlanId(), base.routeCode(),
                base.shipmentDate(), base.shipmentDate().minusDays(1), base.parcelCount(), base.actualWeightKg(),
                base.lengthCm(), base.widthCm(), base.heightCm(), base.recipient(), base.paymentStatus());

        assertThatThrownBy(() -> service.create(invalid, "operador"))
                .isInstanceOf(ShipmentException.class)
                .hasMessage("INVALID_DATA");
        verify(customers, never()).customer(any());
    }

    private static ShipmentRequest request(String country) {
        return new ShipmentRequest(UUID.randomUUID(), UUID.randomUUID(), "PT-CONT", LocalDate.of(2026, 9, 8),
                null, 1, new BigDecimal("2.5"), new BigDecimal("20"), new BigDecimal("10"),
                new BigDecimal("5"), new RecipientRegistration("DEST-1", "Destino", "Pessoa", "Rua 1",
                "4700-000", "Braga", country, "destino@example.test", "253000000", "910000000"),
                PaymentStatus.PENDING);
    }

    private static Shipment.PricingQuote quote(String country) {
        return new Shipment.PricingQuote(UUID.randomUUID(), "PLAN", 1, UUID.randomUUID(), "PT-CONT",
                "Portugal Continental", country, new BigDecimal("2.5"), BigDecimal.ZERO,
                new BigDecimal("2.5"), new BigDecimal("10"), BigDecimal.ZERO, new BigDecimal("10"),
                new BigDecimal("2.30"), new BigDecimal("12.30"), "EUR");
    }
}
