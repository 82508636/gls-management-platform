package pt.glsmanagement.platform.shipment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record ShipmentRequest(
        @NotNull UUID customerId,
        UUID pricingPlanId,
        @NotBlank @Size(max = 60) String routeCode,
        @NotNull LocalDate shipmentDate,
        LocalDate dueDate,
        @Min(1) int parcelCount,
        @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal actualWeightKg,
        @DecimalMin(value = "0", inclusive = false) BigDecimal lengthCm,
        @DecimalMin(value = "0", inclusive = false) BigDecimal widthCm,
        @DecimalMin(value = "0", inclusive = false) BigDecimal heightCm,
        @NotNull @Valid RecipientRegistration recipient,
        @NotNull PaymentStatus paymentStatus,
        @Size(max=200) java.util.List<@Valid Piece> pieces,
        @Valid FeeInputs feeInputs,
        @Valid ExpectedPrice expectedPrice,
        com.fasterxml.jackson.databind.JsonNode formDetails
) {
    public record ExpectedPrice(@NotNull UUID planId, int planVersion, @NotNull BigDecimal subtotal,
            @NotNull BigDecimal vat, @NotNull BigDecimal total, @NotBlank String currency) {}
    public ShipmentRequest(UUID customerId,UUID pricingPlanId,String routeCode,LocalDate shipmentDate,LocalDate dueDate,
                           int parcelCount,BigDecimal actualWeightKg,BigDecimal lengthCm,BigDecimal widthCm,BigDecimal heightCm,
                           RecipientRegistration recipient,PaymentStatus paymentStatus,java.util.List<Piece> pieces,FeeInputs feeInputs) {
        this(customerId,pricingPlanId,routeCode,shipmentDate,dueDate,parcelCount,actualWeightKg,lengthCm,widthCm,heightCm,recipient,paymentStatus,pieces,feeInputs,null,null);
    }
    public record FeeInputs(@DecimalMin("0") @jakarta.validation.constraints.DecimalMax("99999999") BigDecimal codAmount,
            @DecimalMin("0") @jakarta.validation.constraints.DecimalMax("99999999") BigDecimal enteredQuantity,boolean returnShipment,UUID supplierId) {}
    public ShipmentRequest(UUID customerId,UUID pricingPlanId,String routeCode,LocalDate shipmentDate,LocalDate dueDate,
                           int parcelCount,BigDecimal actualWeightKg,BigDecimal lengthCm,BigDecimal widthCm,BigDecimal heightCm,
                           RecipientRegistration recipient,PaymentStatus paymentStatus,java.util.List<Piece> pieces) {
        this(customerId,pricingPlanId,routeCode,shipmentDate,dueDate,parcelCount,actualWeightKg,lengthCm,widthCm,heightCm,recipient,paymentStatus,pieces,null);
    }
    public record Piece(@Min(1) int quantity, String packageType,
                        @NotNull @DecimalMin(value="0",inclusive=false) BigDecimal weightKg,
                        @DecimalMin(value="0",inclusive=false) BigDecimal lengthCm,
                        @DecimalMin(value="0",inclusive=false) BigDecimal widthCm,
                        @DecimalMin(value="0",inclusive=false) BigDecimal heightCm) {}
    public ShipmentRequest(UUID customerId,UUID pricingPlanId,String routeCode,LocalDate shipmentDate,LocalDate dueDate,
                           int parcelCount,BigDecimal actualWeightKg,BigDecimal lengthCm,BigDecimal widthCm,BigDecimal heightCm,
                           RecipientRegistration recipient,PaymentStatus paymentStatus) {
        this(customerId,pricingPlanId,routeCode,shipmentDate,dueDate,parcelCount,actualWeightKg,lengthCm,widthCm,heightCm,recipient,paymentStatus,null);
    }
}
