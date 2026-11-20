package pt.glsmanagement.platform.pricing;

import java.math.BigDecimal;
import java.util.UUID;

public record PricingQuote(
        UUID planId,
        String planCode,
        int planVersion,
        UUID routeId,
        String routeCode,
        String routeDesignation,
        String destinationCountry,
        BigDecimal actualWeightKg,
        BigDecimal volumetricWeightKg,
        BigDecimal chargeableWeightKg,
        BigDecimal basePrice,
        BigDecimal fuelSurcharge,
        BigDecimal subtotal,
        BigDecimal vat,
        BigDecimal total,
        String currency,
        PriceBreakdown breakdown
) {
    public PricingQuote(UUID planId,String planCode,int planVersion,UUID routeId,String routeCode,
            String routeDesignation,String destinationCountry,BigDecimal actualWeightKg,BigDecimal volumetricWeightKg,
            BigDecimal chargeableWeightKg,BigDecimal basePrice,BigDecimal fuelSurcharge,BigDecimal subtotal,
            BigDecimal vat,BigDecimal total,String currency) {
        this(planId,planCode,planVersion,routeId,routeCode,routeDesignation,destinationCountry,actualWeightKg,
                volumetricWeightKg,chargeableWeightKg,basePrice,fuelSurcharge,subtotal,vat,total,currency,null);
    }
}

