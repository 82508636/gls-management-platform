package pt.glsmanagement.platform.pricing;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** Stable identity of a fee rule; prices and mutable calculation settings are not identifiers. */
final class CustomerFeeOverrides {
    record RuleKey(UUID serviceId, String supplier, UUID supplierId, UUID billingZoneId) {
        static RuleKey of(AutomaticFee.Rule rule) {
            return new RuleKey(rule.serviceId(), rule.supplier(), rule.supplierId(), rule.billingZoneId());
        }
    }

    private CustomerFeeOverrides() {}

    static AutomaticFee.Fee apply(AutomaticFee.Fee fee, Map<RuleKey, BigDecimal> overrides) {
        if (fee == null || overrides == null || overrides.isEmpty() || fee.configuration().priceRules() == null) return fee;
        var configuration = fee.configuration();
        var rules = configuration.priceRules().stream().map(rule -> {
            var key = RuleKey.of(rule);
            if (!overrides.containsKey(key)) return rule;
            var price = overrides.get(key);
            if (price == null || price.signum() < 0 || price.compareTo(new BigDecimal("99999999")) > 0)
                throw AutomaticFee.invalid("Valor personalizado da taxa inválido.");
            return new AutomaticFee.Rule(rule.serviceId(), rule.supplier(), rule.billingZoneId(), price,
                    rule.priceUnit(), rule.calculation(), rule.every(), rule.discount(), rule.discountUnit(),
                    rule.basePrice(), rule.minPrice(), rule.maxPrice(), rule.vat(), rule.supplierId());
        }).toList();
        return new AutomaticFee.Fee(fee.id(), new AutomaticFee.Configuration(configuration.code(),
                configuration.customerName(), configuration.feeType(), configuration.vat(), configuration.active(),
                rules, configuration.conditionMatch(), configuration.conditions()), fee.version());
    }
}
