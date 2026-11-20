package pt.glsmanagement.platform.pricing;

class PricingException extends RuntimeException {
    enum Reason { NOT_FOUND, DUPLICATE, INVALID_STATE, INVALID_CONFIGURATION, OUT_OF_RANGE, CUSTOMER_PLAN_MISSING, CUSTOMER_PLAN_UNAVAILABLE, CUSTOMER_PLAN_MISMATCH, INELIGIBLE_DESTINATION, INVALID_WEIGHT, INVALID_CALCULATION }
    private final Reason reason;
    private PricingException(Reason reason) { this.reason = reason; }
    private PricingException(Reason reason,String message) { super(message); this.reason=reason; }
    static PricingException weightInvalid(String message) { return new PricingException(Reason.INVALID_WEIGHT,message); }
    static PricingException calculationInvalid(String message) { return new PricingException(Reason.INVALID_CALCULATION,message); }
    Reason reason() { return reason; }
    static PricingException notFound() { return new PricingException(Reason.NOT_FOUND); }
    static PricingException duplicate() { return new PricingException(Reason.DUPLICATE); }
    static PricingException invalidState() { return new PricingException(Reason.INVALID_STATE); }
    static PricingException invalidConfiguration() { return new PricingException(Reason.INVALID_CONFIGURATION); }
    static PricingException outOfRange() { return new PricingException(Reason.OUT_OF_RANGE); }
    static PricingException customerPlanMissing() { return new PricingException(Reason.CUSTOMER_PLAN_MISSING); }
    static PricingException customerPlanUnavailable() { return new PricingException(Reason.CUSTOMER_PLAN_UNAVAILABLE); }
    static PricingException customerPlanMismatch() { return new PricingException(Reason.CUSTOMER_PLAN_MISMATCH); }
    static PricingException ineligibleDestination() { return new PricingException(Reason.INELIGIBLE_DESTINATION); }
}
