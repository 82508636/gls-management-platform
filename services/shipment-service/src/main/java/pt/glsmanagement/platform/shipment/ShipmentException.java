package pt.glsmanagement.platform.shipment;

class ShipmentException extends RuntimeException {
    enum Reason { NOT_FOUND, INVALID_DATA, CUSTOMER_UNAVAILABLE, PRICING_UNAVAILABLE, CUSTOMER_PRICING_INVALID, INELIGIBLE_DESTINATION, INVALID_WEIGHT, INVALID_CALCULATION, CONFLICT }
    private final Reason reason;

    private ShipmentException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    static ShipmentException notFound() { return new ShipmentException(Reason.NOT_FOUND); }
    private ShipmentException(String message) { super(message); this.reason=Reason.INVALID_WEIGHT; }
    static ShipmentException weightInvalid(String message) { return new ShipmentException(message); }
    private ShipmentException(Reason reason,String message){super(message);this.reason=reason;}
    static ShipmentException calculationInvalid(String message){return new ShipmentException(Reason.INVALID_CALCULATION,message);}
    static ShipmentException conflict(String message){return new ShipmentException(Reason.CONFLICT,message);}
    static ShipmentException invalidData() { return new ShipmentException(Reason.INVALID_DATA); }
    static ShipmentException customerUnavailable() { return new ShipmentException(Reason.CUSTOMER_UNAVAILABLE); }
    static ShipmentException pricingUnavailable() { return new ShipmentException(Reason.PRICING_UNAVAILABLE); }
    static ShipmentException customerPricingInvalid() { return new ShipmentException(Reason.CUSTOMER_PRICING_INVALID); }
    static ShipmentException ineligibleDestination() { return new ShipmentException(Reason.INELIGIBLE_DESTINATION); }
    Reason reason() { return reason; }
}
