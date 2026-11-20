package pt.glsmanagement.platform.shipment;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Versioned operational form; financial values remain authoritative in the pricing service. */
public record ShipmentFormDetails(
        @Min(2) @Max(2) int version,
        @Size(max=100) String reference, @Size(max=100) String reference2,
        LocalDate deliveryDate, UUID supplierId,
        @Size(max=200) String driverName, @Size(max=30) String vehicleRegistration,
        @DecimalMin("0") @DecimalMax("99999999") BigDecimal kilometres,
        @Pattern(regexp="CLIENT") String postage,
        boolean noPickup, boolean returnShipment,
        @Valid Place pickup, @NotNull @Valid Place delivery, @Size(max=30) String deliveryTaxNumber,
        @NotNull @Size(max=200) List<@NotNull @Valid Goods> goods,
        @NotNull @Size(max=100) List<@NotNull @Valid Expense> expenses,
        @Size(max=4000) String deliveryNotes, @Size(max=4000) String internalNotes,
        @Email @Size(max=254) String notificationEmail,
        @Pattern(regexp="[+0-9 ()-]{5,30}") String notificationPhone
) {
    public record Place(@Size(max=200) String designation,
            @Size(max=200) String contactName,@Size(max=30) String taxNumber,
            @Size(max=500) String address,@Size(max=20) String postalCode,
            @Size(max=120) String locality,@Pattern(regexp="|[A-Za-z]{2}") String country,
            @Size(max=50) String phone,@NotBlank @Size(max=30) String operationalCentre) {}
    public record Goods(@NotBlank @Size(max=500) String description, @NotNull @Valid ShipmentRequest.Piece piece) {}
    public record Expense(@NotNull LocalDate date,@NotBlank @Size(max=500) String description,
            UUID supplierId,@NotNull @DecimalMin("0") @Digits(integer=10,fraction=2) BigDecimal subtotal) {}

    static ShipmentFormDetails validate(ShipmentRequest request,ObjectMapper mapper,jakarta.validation.Validator validator) {
        try {
            var json=request.formDetails();
            if(json==null||!json.isObject()||json.toString().length()>65536)throw ShipmentException.invalidData();
            var details=mapper.treeToValue(json,ShipmentFormDetails.class);
            if(!validator.validate(details).isEmpty()||request.expectedPrice()==null)throw ShipmentException.invalidData();
            if(!details.noPickup()&&details.pickup()==null)throw ShipmentException.invalidData();
            if(!details.noPickup()){
                var p=details.pickup();
                if(blank(p.designation())||blank(p.address())||blank(p.postalCode())||blank(p.locality())||blank(p.country()))throw ShipmentException.invalidData();
            }
            if(details.deliveryDate()!=null&&details.deliveryDate().isBefore(request.shipmentDate()))throw ShipmentException.invalidData();
            var delivery=details.delivery();var recipient=request.recipient();
            if(!java.util.Objects.equals(delivery.designation(),recipient.designation())
                    ||!java.util.Objects.equals(delivery.address(),recipient.address())
                    ||!java.util.Objects.equals(delivery.postalCode(),recipient.postalCode())
                    ||!java.util.Objects.equals(delivery.locality(),recipient.locality())
                    ||delivery.country()==null||!delivery.country().equalsIgnoreCase(recipient.country())
                    ||!java.util.Objects.equals(delivery.contactName(),recipient.contactName())
                    ||!java.util.Objects.equals(delivery.phone(),recipient.phone()))throw ShipmentException.invalidData();
            var pieces=request.pieces()==null?List.<ShipmentRequest.Piece>of():request.pieces();
            if(details.goods().size()!=pieces.size())throw ShipmentException.invalidData();
            for(int i=0;i<pieces.size();i++){
                var a=details.goods().get(i).piece();var b=pieces.get(i);
                if(a.quantity()!=b.quantity()||!java.util.Objects.equals(a.packageType(),b.packageType())
                        ||!same(a.weightKg(),b.weightKg())||!same(a.lengthCm(),b.lengthCm())
                        ||!same(a.widthCm(),b.widthCm())||!same(a.heightCm(),b.heightCm()))throw ShipmentException.invalidData();
            }
            var fee=request.feeInputs();
            if(!java.util.Objects.equals(details.supplierId(),fee==null?null:fee.supplierId())
                    ||details.returnShipment()!=(fee!=null&&fee.returnShipment()))throw ShipmentException.invalidData();
            return details;
        } catch(com.fasterxml.jackson.core.JsonProcessingException|IllegalArgumentException e){throw ShipmentException.invalidData();}
    }
    private static boolean same(BigDecimal a,BigDecimal b){return a==null?b==null:b!=null&&a.compareTo(b)==0;}
    private static boolean blank(String value){return value==null||value.isBlank();}
}
