package pt.glsmanagement.platform.shipment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Entity
@Table(name = "shipments")
class Shipment {
    @jakarta.persistence.Version private long revision;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name="edit_request",columnDefinition="jsonb") private ShipmentRequest editRequest;
    @Id private UUID id;
    @Column(name = "shipment_number", nullable = false, unique = true, length = 40) private String shipmentNumber;
    @Column(name = "external_reference", nullable = false, unique = true, length = 80) private String externalReference;
    @Column(name = "customer_id", nullable = false) private UUID customerId;
    @Column(name = "customer_code", nullable = false, length = 6) private String customerCode;
    @Column(name = "customer_name", nullable = false, length = 200) private String customerName;
    @Column(name = "recipient_id", nullable = false) private UUID recipientId;
    @Column(name = "recipient_code", length = 30) private String recipientCode;
    @Column(name = "recipient_designation", nullable = false, length = 200) private String recipientDesignation;
    @Column(name = "recipient_address", nullable = false, length = 500) private String recipientAddress;
    @Column(name = "recipient_postal_code", nullable = false, length = 20) private String recipientPostalCode;
    @Column(name = "recipient_locality", nullable = false, length = 120) private String recipientLocality;
    @Column(name = "recipient_country", nullable = false, length = 2) private String recipientCountry;
    @Column(name = "pricing_plan_id", nullable = false) private UUID pricingPlanId;
    @Column(name = "pricing_plan_code", nullable = false, length = 40) private String pricingPlanCode;
    @Column(name = "pricing_plan_version", nullable = false) private int pricingPlanVersion;
    @Column(name = "pricing_route_id") private UUID pricingRouteId;
    @Column(name = "route_code", nullable = false, length = 60) private String routeCode;
    @Column(name = "route_designation", nullable = false, length = 160) private String routeDesignation;
    @Column(name = "shipment_date", nullable = false) private LocalDate shipmentDate;
    @Column(name = "due_date", nullable = false) private LocalDate dueDate;
    @Column(name = "parcel_count", nullable = false) private int parcelCount;
    @Column(name = "actual_weight_kg", nullable = false, columnDefinition="numeric") private BigDecimal actualWeightKg;
    @Column(name = "volumetric_weight_kg", nullable = false, columnDefinition="numeric") private BigDecimal volumetricWeightKg;
    @Column(name = "chargeable_weight_kg", nullable = false, columnDefinition="numeric") private BigDecimal chargeableWeightKg;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name="weight_pieces",columnDefinition="jsonb") private java.util.List<ShipmentRequest.Piece> weightPieces;
    @Column(name = "length_cm", columnDefinition="numeric") private BigDecimal lengthCm;
    @Column(name = "width_cm", columnDefinition="numeric") private BigDecimal widthCm;
    @Column(name = "height_cm", columnDefinition="numeric") private BigDecimal heightCm;
    @Column(name = "base_price", nullable = false, precision = 12, scale = 2) private BigDecimal basePrice;
    @Column(name = "fuel_surcharge", nullable = false, precision = 12, scale = 2) private BigDecimal fuelSurcharge;
    @Column(nullable = false, precision = 12, scale = 2) private BigDecimal subtotal;
    @Column(nullable = false, precision = 12, scale = 2) private BigDecimal vat;
    @Column(nullable = false, precision = 12, scale = 2) private BigDecimal total;
    @Column(nullable = false, length = 3) private String currency;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name="price_breakdown",columnDefinition="jsonb") private com.fasterxml.jackson.databind.JsonNode priceBreakdown;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name="form_details",columnDefinition="jsonb") private com.fasterxml.jackson.databind.JsonNode formDetails;
    @Enumerated(EnumType.STRING) @Column(name = "shipment_status", nullable = false, length = 20) private ShipmentStatus shipmentStatus;
    @Enumerated(EnumType.STRING) @Column(name = "payment_status", nullable = false, length = 20) private PaymentStatus paymentStatus;
    @Column(name = "paid_at") private OffsetDateTime paidAt;
    @Column(name = "created_at", nullable = false) private OffsetDateTime createdAt;
    @Column(name = "created_by", nullable = false, length = 120) private String createdBy;

    protected Shipment() {}

    static Shipment create(String number, CustomerSnapshot customer, RecipientSnapshot recipient,
                           ShipmentRequest request, PricingQuote quote, String actor) {
        var shipment = new Shipment();
        shipment.id = UUID.randomUUID();
        shipment.shipmentNumber = number;
        shipment.externalReference = "LOCAL-" + number;
        shipment.customerId = request.customerId();
        shipment.customerCode = customer.code();
        shipment.customerName = customer.name();
        shipment.recipientId = recipient.id();
        shipment.recipientCode = recipient.code();
        shipment.recipientDesignation = recipient.designation();
        shipment.recipientAddress = recipient.address();
        shipment.recipientPostalCode = recipient.postalCode();
        shipment.recipientLocality = recipient.locality();
        shipment.recipientCountry = recipient.country();
        shipment.pricingPlanId = quote.planId();
        shipment.pricingPlanCode = quote.planCode();
        shipment.pricingPlanVersion = quote.planVersion();
        shipment.pricingRouteId = quote.routeId();
        shipment.routeCode = quote.routeCode();
        shipment.routeDesignation = quote.routeDesignation();
        shipment.shipmentDate = request.shipmentDate();
        shipment.dueDate = request.dueDate() == null ? request.shipmentDate().plusDays(30) : request.dueDate();
        shipment.parcelCount = request.parcelCount();
        shipment.actualWeightKg = quote.actualWeightKg();
        shipment.weightPieces = request.pieces()==null?null:java.util.List.copyOf(request.pieces());
        shipment.volumetricWeightKg = quote.volumetricWeightKg();
        shipment.chargeableWeightKg = quote.chargeableWeightKg();
        shipment.lengthCm = request.lengthCm();
        shipment.widthCm = request.widthCm();
        shipment.heightCm = request.heightCm();
        shipment.basePrice = quote.basePrice();
        shipment.fuelSurcharge = quote.fuelSurcharge();
        shipment.subtotal = quote.subtotal();
        shipment.vat = quote.vat();
        shipment.total = quote.total();
        shipment.currency = quote.currency();
        shipment.priceBreakdown = quote.breakdown()==null?null:quote.breakdown().deepCopy();
        shipment.formDetails = request.formDetails()==null?null:request.formDetails().deepCopy();
        shipment.shipmentStatus = ShipmentStatus.CREATED;
        shipment.paymentStatus = request.paymentStatus();
        shipment.createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        shipment.createdBy = actor;
        shipment.paidAt = request.paymentStatus() == PaymentStatus.PAID ? shipment.createdAt : null;
        shipment.editRequest = request;
        return shipment;
    }

    long revision(){return revision;}
    ShipmentRequest editRequest(){return editRequest;}
    boolean editable(){return shipmentStatus==ShipmentStatus.CREATED && paymentStatus==PaymentStatus.PENDING;}
    void notes(ShipmentController.Notes notes,com.fasterxml.jackson.databind.ObjectMapper mapper) {
        var json=formDetails!=null&&formDetails.isObject()?(com.fasterxml.jackson.databind.node.ObjectNode)formDetails.deepCopy():mapper.createObjectNode();
        json.put("driverName",notes.driverName());json.put("vehicleRegistration",notes.vehicleRegistration());
        json.put("deliveryNotes",notes.deliveryNotes());json.put("internalNotes",notes.internalNotes());formDetails=json;
        if(editRequest!=null){
            var request=(com.fasterxml.jackson.databind.node.ObjectNode)mapper.valueToTree(editRequest);
            request.set("formDetails",json);
            editRequest=mapper.convertValue(request,ShipmentRequest.class);
        }
    }
    void replace(Shipment replacement) {
        // Preserve identity, lifecycle and original attribution. Only editable data is copied.
        customerId=replacement.customerId; customerCode=replacement.customerCode; customerName=replacement.customerName;
        recipientId=replacement.recipientId;recipientCode=replacement.recipientCode;
        recipientDesignation=replacement.recipientDesignation;recipientAddress=replacement.recipientAddress;
        recipientPostalCode=replacement.recipientPostalCode;recipientLocality=replacement.recipientLocality;recipientCountry=replacement.recipientCountry;
        pricingPlanId=replacement.pricingPlanId;pricingPlanCode=replacement.pricingPlanCode;pricingPlanVersion=replacement.pricingPlanVersion;
        pricingRouteId=replacement.pricingRouteId;routeCode=replacement.routeCode;routeDesignation=replacement.routeDesignation;
        shipmentDate=replacement.shipmentDate;dueDate=replacement.dueDate;
        parcelCount=replacement.parcelCount;actualWeightKg=replacement.actualWeightKg;volumetricWeightKg=replacement.volumetricWeightKg;
        chargeableWeightKg=replacement.chargeableWeightKg;weightPieces=replacement.weightPieces;
        lengthCm=replacement.lengthCm;widthCm=replacement.widthCm;heightCm=replacement.heightCm;
        basePrice=replacement.basePrice;fuelSurcharge=replacement.fuelSurcharge;subtotal=replacement.subtotal;vat=replacement.vat;total=replacement.total;
        currency=replacement.currency;priceBreakdown=replacement.priceBreakdown;formDetails=replacement.formDetails;editRequest=replacement.editRequest;
    }

    UUID id() { return id; }
    String shipmentNumber() { return shipmentNumber; }
    String externalReference() { return externalReference; }
    UUID customerId() { return customerId; }
    String customerCode() { return customerCode; }
    String customerName() { return customerName; }
    UUID recipientId() { return recipientId; }
    String recipientCode() { return recipientCode; }
    String recipientDesignation() { return recipientDesignation; }
    String recipientAddress() { return recipientAddress; }
    String recipientPostalCode() { return recipientPostalCode; }
    String recipientLocality() { return recipientLocality; }
    String recipientCountry() { return recipientCountry; }
    UUID pricingPlanId() { return pricingPlanId; }
    String pricingPlanCode() { return pricingPlanCode; }
    int pricingPlanVersion() { return pricingPlanVersion; }
    String routeCode() { return routeCode; }
    String routeDesignation() { return routeDesignation; }
    LocalDate shipmentDate() { return shipmentDate; }
    LocalDate dueDate() { return dueDate; }
    int parcelCount() { return parcelCount; }
    BigDecimal actualWeightKg() { return actualWeightKg; }
    BigDecimal volumetricWeightKg() { return volumetricWeightKg; }
    BigDecimal chargeableWeightKg() { return chargeableWeightKg; }
    BigDecimal basePrice() { return basePrice; }
    BigDecimal fuelSurcharge() { return fuelSurcharge; }
    BigDecimal subtotal() { return subtotal; }
    BigDecimal vat() { return vat; }
    BigDecimal total() { return total; }
    String currency() { return currency; }
    com.fasterxml.jackson.databind.JsonNode priceBreakdown() { return priceBreakdown; }
    com.fasterxml.jackson.databind.JsonNode formDetails() { return formDetails; }
    ShipmentStatus shipmentStatus() { return shipmentStatus; }
    PaymentStatus paymentStatus() { return paymentStatus; }
    OffsetDateTime paidAt() { return paidAt; }
    OffsetDateTime createdAt() { return createdAt; }
    String createdBy() { return createdBy; }

    record CustomerSnapshot(String code, String name) {}
    record RecipientSnapshot(UUID id, String code, String designation, String address,
                             String postalCode, String locality, String country) {}
    record PricingQuote(UUID planId, String planCode, int planVersion, UUID routeId, String routeCode,
                        String routeDesignation, String destinationCountry, BigDecimal actualWeightKg,
                        BigDecimal volumetricWeightKg, BigDecimal chargeableWeightKg, BigDecimal basePrice,
                        BigDecimal fuelSurcharge, BigDecimal subtotal, BigDecimal vat, BigDecimal total,
                        String currency,com.fasterxml.jackson.databind.JsonNode breakdown) {
        PricingQuote(UUID planId,String planCode,int planVersion,UUID routeId,String routeCode,String routeDesignation,
                String destinationCountry,BigDecimal actualWeightKg,BigDecimal volumetricWeightKg,BigDecimal chargeableWeightKg,
                BigDecimal basePrice,BigDecimal fuelSurcharge,BigDecimal subtotal,BigDecimal vat,BigDecimal total,String currency) {
            this(planId,planCode,planVersion,routeId,routeCode,routeDesignation,destinationCountry,actualWeightKg,volumetricWeightKg,
                    chargeableWeightKg,basePrice,fuelSurcharge,subtotal,vat,total,currency,null);
        }
    }
}
