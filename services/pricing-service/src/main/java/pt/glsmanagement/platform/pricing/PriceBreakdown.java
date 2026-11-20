package pt.glsmanagement.platform.pricing;

import java.math.BigDecimal;
import java.util.UUID;

/** Immutable explanation saved with the shipment; never recomputed on historical reads. */
public record PriceBreakdown(BigDecimal bracketLimitKg, BigDecimal bracketPrice,
        BigDecimal additionalBlocks, BigDecimal additionalUnitPrice, BigDecimal additionalWeightPrice,
        UUID feeId, String feeCode, String feeName, Long feeVersion,
        BigDecimal feeAmount, BigDecimal transportVatPercent, BigDecimal feeVatPercent,
        BigDecimal transportVat, BigDecimal feeVat) {}
