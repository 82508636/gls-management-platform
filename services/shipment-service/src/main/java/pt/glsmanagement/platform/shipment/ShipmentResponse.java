package pt.glsmanagement.platform.shipment;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ShipmentResponse(
        UUID id, String shipmentNumber, String externalReference,
        UUID customerId, String customerCode, String customerName,
        UUID recipientId, String recipientCode, String recipientDesignation,
        String recipientAddress, String recipientPostalCode, String recipientLocality, String recipientCountry,
        UUID pricingPlanId, String pricingPlanCode, int pricingPlanVersion,
        String routeCode, String routeDesignation, LocalDate shipmentDate, LocalDate dueDate, int parcelCount,
        BigDecimal actualWeightKg, BigDecimal volumetricWeightKg, BigDecimal chargeableWeightKg,
        BigDecimal basePrice, BigDecimal fuelSurcharge, BigDecimal subtotal, BigDecimal vat, BigDecimal total,
        String currency, ShipmentStatus shipmentStatus, PaymentStatus paymentStatus,
        OffsetDateTime paidAt, OffsetDateTime createdAt, String createdBy,
        com.fasterxml.jackson.databind.JsonNode priceBreakdown,
        com.fasterxml.jackson.databind.JsonNode formDetails,
        long revision, ShipmentRequest editRequest, boolean editable
) {
    // Temporary business rule: costs are explicitly fixed at zero, not inferred from missing expenses.
    @com.fasterxml.jackson.annotation.JsonProperty("totalCosts")
    public BigDecimal totalCosts() { return new BigDecimal("0.00"); }
    @com.fasterxml.jackson.annotation.JsonProperty("gain")
    public BigDecimal gain() { return basePrice == null ? null : basePrice.subtract(totalCosts()); }
    @com.fasterxml.jackson.annotation.JsonProperty("costsStatus")
    public String costsStatus() { return "TEMPORARY_ZERO"; }
    static ShipmentResponse from(Shipment shipment) {
        return new ShipmentResponse(shipment.id(), shipment.shipmentNumber(), shipment.externalReference(),
                shipment.customerId(), shipment.customerCode(), shipment.customerName(), shipment.recipientId(),
                shipment.recipientCode(), shipment.recipientDesignation(), shipment.recipientAddress(),
                shipment.recipientPostalCode(), shipment.recipientLocality(), shipment.recipientCountry(),
                shipment.pricingPlanId(), shipment.pricingPlanCode(), shipment.pricingPlanVersion(),
                shipment.routeCode(), shipment.routeDesignation(), shipment.shipmentDate(), shipment.dueDate(),
                shipment.parcelCount(), shipment.actualWeightKg(), shipment.volumetricWeightKg(),
                shipment.chargeableWeightKg(), shipment.basePrice(), shipment.fuelSurcharge(), shipment.subtotal(),
                shipment.vat(), shipment.total(), shipment.currency(), shipment.shipmentStatus(),
                shipment.paymentStatus(), shipment.paidAt(), shipment.createdAt(), shipment.createdBy(),shipment.priceBreakdown(),shipment.formDetails(),
                shipment.revision(),shipment.editRequest(),shipment.editable());
    }
}
