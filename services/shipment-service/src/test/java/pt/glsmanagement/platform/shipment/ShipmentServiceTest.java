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
    @Test void recipientAddressesStayScopedToEachCustomerAndDifferentAddressesRemainVisible(){
        var firstCustomer=UUID.randomUUID();var secondCustomer=UUID.randomUUID();var recipient=UUID.randomUUID();
        var first=mock(Shipment.class);var second=mock(Shipment.class);var other=mock(Shipment.class);
        for(var shipment:java.util.List.of(first,second,other)){
            when(shipment.recipientId()).thenReturn(recipient);
            when(shipment.recipientPostalCode()).thenReturn("4620-675");
            when(shipment.recipientLocality()).thenReturn("Lousada");
            when(shipment.recipientCountry()).thenReturn("PT");
            when(shipment.recipientDesignation()).thenReturn("Destinatário");
            when(shipment.shipmentDate()).thenReturn(LocalDate.of(2026,10,29));
        }
        when(first.recipientAddress()).thenReturn("Rua A");when(second.recipientAddress()).thenReturn("Rua B");when(other.recipientAddress()).thenReturn("Rua privada de outro cliente");
        when(repository.findByCustomerIdOrderByShipmentDateDescCreatedAtDesc(firstCustomer)).thenReturn(java.util.List.of(first,second));
        when(repository.findByCustomerIdOrderByShipmentDateDescCreatedAtDesc(secondCustomer)).thenReturn(java.util.List.of(other));
        assertThat(service.customerRecipients(firstCustomer)).extracting(CustomerRecipientResponse::address).containsExactly("Rua A","Rua B");
        assertThat(service.customerRecipients(secondCustomer)).extracting(CustomerRecipientResponse::address).containsExactly("Rua privada de outro cliente");
    }
    @Test void recipientsAreScopedToCustomerAndRepeatedAddressesAreCollapsed(){
        var customerId=UUID.randomUUID();var recipientId=UUID.randomUUID();
        var newest=mock(Shipment.class);var older=mock(Shipment.class);
        for(var shipment:java.util.List.of(newest,older)){
            when(shipment.recipientId()).thenReturn(recipientId);
            when(shipment.recipientAddress()).thenReturn("Rua A");
            when(shipment.recipientPostalCode()).thenReturn("4620-675");
            when(shipment.recipientLocality()).thenReturn("Lousada");
            when(shipment.recipientCountry()).thenReturn("PT");
            when(shipment.recipientDesignation()).thenReturn("Destinatário");
        }
        when(newest.shipmentDate()).thenReturn(LocalDate.of(2026,10,29));
        when(older.shipmentDate()).thenReturn(LocalDate.of(2026,10,20));
        when(repository.findByCustomerIdOrderByShipmentDateDescCreatedAtDesc(customerId)).thenReturn(java.util.List.of(newest,older));
        var result=service.customerRecipients(customerId);
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().lastUsed()).isEqualTo(LocalDate.of(2026,10,29));
        verify(customers).customer(customerId);
        verify(repository).findByCustomerIdOrderByShipmentDateDescCreatedAtDesc(customerId);
    }
    @org.junit.jupiter.api.BeforeEach void collectionDependencies(){
        org.springframework.test.util.ReflectionTestUtils.setField(service,"collectionLink",mock(CollectionLink.class));
    }
    @Test void rejectsStaleEditsBeforeRemoteCalls(){
        var stored=storedShipment();
        when(repository.findById(stored.id())).thenReturn(java.util.Optional.of(stored));
        assertThatThrownBy(()->service.update(stored.id(),1,request("PT"),"admin")).hasMessageContaining("outro utilizador");
        verify(pricing,never()).quote(any());verify(customers,never()).register(any());
    }
    @Test void rejectsEditingClosedAndPaidShipments(){
        var stored=storedShipment();
        when(repository.findById(stored.id())).thenReturn(java.util.Optional.of(stored));
        for(var status:java.util.List.of(ShipmentStatus.IN_TRANSIT,ShipmentStatus.DELIVERED,ShipmentStatus.CANCELLED)){
            org.springframework.test.util.ReflectionTestUtils.setField(stored,"shipmentStatus",status);
            assertThatThrownBy(()->service.update(stored.id(),0,request("PT"),"admin")).hasMessageContaining("ainda por pagar");
        }
        org.springframework.test.util.ReflectionTestUtils.setField(stored,"shipmentStatus",ShipmentStatus.CREATED);
        org.springframework.test.util.ReflectionTestUtils.setField(stored,"paymentStatus",PaymentStatus.PAID);
        assertThatThrownBy(()->service.notes(stored.id(),new ShipmentController.Notes(0L,null,null,"note",null),"admin")).hasMessageContaining("ainda por pagar");
        verify(pricing,never()).quote(any());
    }
    @Test void notesPreservePriceIdentityAndRecordAttribution(){
        var stored=storedShipment();
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        var history=mock(ShipmentHistoryRepository.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"mapper",mapper);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"history",history);
        when(repository.findById(stored.id())).thenReturn(java.util.Optional.of(stored));
        org.mockito.Mockito.doAnswer(i->{org.springframework.test.util.ReflectionTestUtils.setField(stored,"revision",1L);return null;}).when(repository).flush();
        var result=service.notes(stored.id(),new ShipmentController.Notes(0L,"Motorista",null,"Entrega","Interna"),"operador");
        assertThat(result.shipmentNumber()).isEqualTo("TEST");
        assertThat(result.createdBy()).isEqualTo("criador");
        assertThat(result.total()).isEqualByComparingTo(quote("PT").total());
        assertThat(result.formDetails().path("internalNotes").asText()).isEqualTo("Interna");
        assertThat(result.editRequest().formDetails().path("internalNotes").asText()).isEqualTo("Interna");
        var capture=org.mockito.ArgumentCaptor.forClass(ShipmentHistory.class);verify(history).save(capture.capture());
        assertThat(capture.getValue().changedBy).isEqualTo("operador");
        assertThat(capture.getValue().changedAt).isNotNull();
        assertThat(capture.getValue().revision).isEqualTo(1);
        verify(pricing,never()).quote(any());verify(numbers,never()).next(any());
    }
    private Shipment storedShipment(){
        return Shipment.create("TEST",new Shipment.CustomerSnapshot("100001","Cliente"),
            new Shipment.RecipientSnapshot(UUID.randomUUID(),"DEST","Destino","Rua","4700-000","Braga","PT"),request("PT"),quote("PT"),"criador");
    }
    @Test void clampsAnEmptyPageUsingTheFilteredCount(){
        var empty=new org.springframework.data.domain.PageImpl<Shipment>(java.util.List.of(),org.springframework.data.domain.PageRequest.of(2,25),26);
        var last=new org.springframework.data.domain.PageImpl<Shipment>(java.util.List.of(storedShipment()),org.springframework.data.domain.PageRequest.of(1,25),26);
        when(repository.findAll(any(org.springframework.data.jpa.domain.Specification.class),any(org.springframework.data.domain.Pageable.class))).thenReturn(empty,last);
        var result=service.list(2,25,"needle",ShipmentStatus.CREATED);
        assertThat(result.page()).isEqualTo(1);assertThat(result.totalElements()).isEqualTo(26);assertThat(result.content()).hasSize(1);
        var specs=org.mockito.ArgumentCaptor.forClass(org.springframework.data.jpa.domain.Specification.class);
        var pages=org.mockito.ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);
        verify(repository,org.mockito.Mockito.times(2)).findAll(specs.capture(),pages.capture());
        assertThat(specs.getAllValues().get(0)).isSameAs(specs.getAllValues().get(1));
        assertThat(pages.getAllValues().get(1).getPageNumber()).isEqualTo(1);
    }
    @Test void changedPreviewIsRejectedBeforeSideEffects(){
        var base=request("PT");var current=quote("PT");
        var request=new ShipmentRequest(base.customerId(),base.pricingPlanId(),base.routeCode(),base.shipmentDate(),base.dueDate(),base.parcelCount(),base.actualWeightKg(),base.lengthCm(),base.widthCm(),base.heightCm(),base.recipient(),base.paymentStatus(),null,null,
            new ShipmentRequest.ExpectedPrice(current.planId(),current.planVersion(),current.subtotal(),current.vat(),new BigDecimal("11"),current.currency()),null);
        when(pricing.quote(request)).thenReturn(current);
        assertThatThrownBy(()->service.create(request,"admin")).hasMessageContaining("preço foi alterado");
        verify(customers,never()).register(any());verify(repository,never()).save(any());verify(numbers,never()).next(any());
    }
    @Test void matchingPreviewAndFormDetailsArePreserved(){
        var base=request("PT");var current=quote("PT");
        var details=new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("notes","Entregar na receção");
        var request=new ShipmentRequest(base.customerId(),base.pricingPlanId(),base.routeCode(),base.shipmentDate(),base.dueDate(),base.parcelCount(),base.actualWeightKg(),base.lengthCm(),base.widthCm(),base.heightCm(),base.recipient(),base.paymentStatus(),null,null,
            new ShipmentRequest.ExpectedPrice(current.planId(),current.planVersion(),current.subtotal(),current.vat(),current.total(),current.currency()),details);
        when(customers.customer(request.customerId())).thenReturn(new Shipment.CustomerSnapshot("100001","Cliente"));
        when(pricing.quote(request)).thenReturn(current);
        when(customers.register(request.recipient())).thenReturn(new Shipment.RecipientSnapshot(UUID.randomUUID(),"D","Destino","Rua","4700-000","Braga","PT"));
        when(numbers.next(any())).thenReturn("TEST");when(repository.save(any())).thenAnswer(i->i.getArgument(0));
        var result=service.create(request,"admin");details.put("notes","alterado");
        assertThat(result.total()).isEqualByComparingTo(current.total());
        assertThat(result.subtotal()).isEqualByComparingTo(current.subtotal());
        assertThat(result.formDetails().get("notes").asText()).isEqualTo("Entregar na receção");
    }
    @Test void weightRejectionAtSaveDoesNotCreateRecipientOrShipment(){
        var request=request("PT");
        when(pricing.quote(request)).thenThrow(ShipmentException.weightInvalid("Peso líquido total excede o máximo do serviço."));
        assertThatThrownBy(()->service.create(request,"admin")).hasMessageContaining("Peso líquido total");
        verify(repository,never()).save(any());verify(customers,never()).register(any());verify(numbers,never()).next(any());
    }
    @Test void eligibilityIsRecheckedAtSaveAndRejectionHasNoPersistenceSideEffects(){
        var request=request("ES");
        when(pricing.quote(request)).thenThrow(ShipmentException.ineligibleDestination());
        assertThatThrownBy(()->service.create(request,"admin")).isInstanceOf(ShipmentException.class).hasMessage("INELIGIBLE_DESTINATION");
        verify(pricing).quote(request);
        verify(customers,never()).register(any());
        verify(repository,never()).save(any());
        verify(numbers,never()).next(any());
    }
    @Test
    void paginatesAndBoundsListRequests() {
        when(repository.findAll(any(org.springframework.data.jpa.domain.Specification.class),any(org.springframework.data.domain.Pageable.class)))
            .thenReturn(org.springframework.data.domain.Page.empty());
        var result=service.list(-1,500,"texto",ShipmentStatus.CREATED);
        var page=org.mockito.ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);
        verify(repository).findAll(any(org.springframework.data.jpa.domain.Specification.class),page.capture());
        assertThat(page.getValue().getPageNumber()).isZero();
        assertThat(page.getValue().getPageSize()).isEqualTo(50);
        assertThat(result.content()).isEmpty();
        assertThatThrownBy(()->service.list(0,25,"x".repeat(201),null)).isInstanceOf(ShipmentException.class);
    }
    private final ShipmentRepository repository = mock(ShipmentRepository.class);
    private final ShipmentNumberGenerator numbers = mock(ShipmentNumberGenerator.class);
    private final RemoteCustomerService customers = mock(RemoteCustomerService.class);
    private final RemotePricingService pricing = mock(RemotePricingService.class);
    private final ShipmentService service = new ShipmentService(repository, numbers, customers, pricing);

    @Test
    void createsShipmentUsingOnlyTheOwningMicroservices() {
        var initial = request("PT");
        var request = new ShipmentRequest(initial.customerId(),null,initial.routeCode(),initial.shipmentDate(),initial.dueDate(),initial.parcelCount(),initial.actualWeightKg(),initial.lengthCm(),initial.widthCm(),initial.heightCm(),initial.recipient(),initial.paymentStatus());
        when(customers.customer(request.customerId())).thenReturn(new Shipment.CustomerSnapshot("100001", "Cliente"));
        var applied=quote("PT");
        when(pricing.quote(request)).thenReturn(applied);
        when(customers.register(request.recipient())).thenReturn(new Shipment.RecipientSnapshot(
                UUID.randomUUID(), "DEST-1", "Destino", "Rua 1", "4700-000", "Braga", "PT"));
        when(numbers.next(request.shipmentDate())).thenReturn("LTFT-2026-000001");
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.create(request, "operador");

        assertThat(result.shipmentNumber()).isEqualTo("LTFT-2026-000001");
        assertThat(result.customerCode()).isEqualTo("100001");
        assertThat(result.total()).isEqualByComparingTo("12.30");
        assertThat(result.totalCosts()).isEqualByComparingTo("0");
        assertThat(result.gain()).isEqualByComparingTo("10");
        assertThat(result.costsStatus()).isEqualTo("TEMPORARY_ZERO");
        var serialized=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().valueToTree(result);
        assertThat(serialized.path("gain").decimalValue()).isEqualByComparingTo("10");
        assertThat(serialized.path("totalCosts").decimalValue()).isEqualByComparingTo("0");
        assertThat(result.pricingPlanId()).isEqualTo(applied.planId());
        assertThat(result.pricingPlanCode()).isEqualTo(applied.planCode());
        assertThat(result.pricingPlanVersion()).isEqualTo(applied.planVersion());
        verify(repository).save(any());
    }

    @Test
    void existingShipmentKeepsItsRecordedPriceAfterTariffChanges() {
        var request = request("PT");
        var original = quote("PT");
        var shipment = Shipment.create("US03-SNAPSHOT", new Shipment.CustomerSnapshot("100001", "Cliente"),
                new Shipment.RecipientSnapshot(UUID.randomUUID(), "DEST", "Destino", "Rua", "4700-000", "Braga", "PT"),
                request, original, "admin");
        var changed = new Shipment.PricingQuote(original.planId(), original.planCode(), original.planVersion(),
                original.routeId(), original.routeCode(), original.routeDesignation(), original.destinationCountry(),
                original.actualWeightKg(), original.volumetricWeightKg(), original.chargeableWeightKg(),
                new BigDecimal("20"), BigDecimal.ZERO, new BigDecimal("20"), new BigDecimal("4.60"), new BigDecimal("24.60"), "EUR");
        when(pricing.quote(request)).thenReturn(changed);
        assertThat(pricing.quote(request).total()).isEqualByComparingTo("24.60");
        assertThat(ShipmentResponse.from(shipment).total()).isEqualByComparingTo("12.30");
        assertThat(ShipmentResponse.from(shipment).basePrice()).isEqualByComparingTo("10");
        assertThat(ShipmentResponse.from(shipment).gain()).isEqualByComparingTo("10");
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
