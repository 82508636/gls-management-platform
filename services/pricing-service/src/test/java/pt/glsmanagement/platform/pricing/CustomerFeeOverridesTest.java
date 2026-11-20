package pt.glsmanagement.platform.pricing;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CustomerFeeOverridesTest {
    private final AutomaticFee.Rule rule = new AutomaticFee.Rule(null, null, null, new BigDecimal("7"),
            "PERCENT", "SHIPMENT", BigDecimal.ONE, null, "EUR", null, null, null, "AUTO", null);
    private final AutomaticFee.Fee fee = new AutomaticFee.Fee(UUID.randomUUID(),
            new AutomaticFee.Configuration("FUEL", "Combustível", "FUEL", "AUTO", true,
                    List.of(rule), "ALL", List.of()), 1);

    @Test void changesOnlyTheSelectedRuleWithoutMutatingTheGeneralFee() {
        var changed = CustomerFeeOverrides.apply(fee, Map.of(CustomerFeeOverrides.RuleKey.of(rule), new BigDecimal("5")));
        assertThat(changed.configuration().priceRules().getFirst().price()).isEqualByComparingTo("5");
        assertThat(fee.configuration().priceRules().getFirst().price()).isEqualByComparingTo("7");
        assertThat(CustomerFeeOverrides.apply(fee, Map.of())).isSameAs(fee);
    }

    @Test void rejectsNegativeOverrides() {
        assertThatThrownBy(() -> CustomerFeeOverrides.apply(fee,
                Map.of(CustomerFeeOverrides.RuleKey.of(rule), new BigDecimal("-1"))))
                .hasMessageContaining("inválido");
    }

    @Test void personalisedPercentageChangesTheFeeWithoutChangingOtherCustomers() {
        var personalised = CustomerFeeOverrides.apply(fee, Map.of(CustomerFeeOverrides.RuleKey.of(rule), new BigDecimal("5")));
        var weight = new ShipmentWeight.Result(new BigDecimal("2"), BigDecimal.ZERO, new BigDecimal("2"), BigDecimal.ONE);
        var context = new AutomaticFee.Context(UUID.randomUUID(), "PT", java.util.Set.of(), null, 1, weight, List.of(), null);
        assertThat(AutomaticFee.calculate(personalised,context,new BigDecimal("100"),new BigDecimal("23")).amount()).isEqualByComparingTo("5");
        assertThat(AutomaticFee.calculate(fee,context,new BigDecimal("100"),new BigDecimal("23")).amount()).isEqualByComparingTo("7");
    }
}
