package pt.glsmanagement.platform.pricing;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class AutomaticFeeTest {
    final UUID service=UUID.randomUUID();
    BigDecimal n(String s){return new BigDecimal(s);}
    AutomaticFee.Rule rule(String price,String unit,String calculation,String every,String vat){return new AutomaticFee.Rule(null,null,null,n(price),unit,calculation,n(every),null,"EUR",null,null,null,vat);}
    AutomaticFee.Fee fee(List<AutomaticFee.Rule> rules,List<AutomaticFee.Condition> conditions){return new AutomaticFee.Fee(UUID.randomUUID(),new AutomaticFee.Configuration("F","Taxa","FUEL","AUTO",true,rules,"ALL",conditions),3);}
    AutomaticFee.Context context(){return new AutomaticFee.Context(service,"PT",Set.of(),null,1,new ShipmentWeight.Result(n("6"),BigDecimal.ZERO,n("6"),BigDecimal.ONE),List.of(),null);}
    @Test void sixKgUsesTenKgBracketButTwoFiveKgFeeBlocks(){
        var grid=new ServicePrices.Grid(0,List.of(new ServicePrices.Row(n("5"),Map.of(service,n("5"))),new ServicePrices.Row(n("10"),Map.of(service,n("8")))),Map.of(service,n("2")),n("5"));
        assertThat(ServicePrices.base(grid,service,n("6"))).isEqualByComparingTo("8");
        assertThat(ServicePrices.base(grid,service,n("16"))).isEqualByComparingTo("12");
        var result=AutomaticFee.calculate(fee(List.of(rule("2","EUR","WEIGHT_KG","5","AUTO")),List.of()),context(),n("8"),n("23"));
        assertThat(result.amount()).isEqualByComparingTo("4");assertThat(result.vat()).isEqualByComparingTo("0.92");
    }
    @Test void percentUsesTransportAndFeeCanHaveDifferentVat(){
        var result=AutomaticFee.calculate(fee(List.of(rule("7","PERCENT","SHIPMENT","1","VAT_6")),List.of()),context(),n("2.06"),n("23"));
        assertThat(result.amount()).isEqualByComparingTo("0.14");assertThat(result.vatPercent()).isEqualByComparingTo("6");assertThat(result.vat()).isEqualByComparingTo("0.01");
    }
    @Test void unsatisfiedConditionsDoNotApplyAndMissingDimensionsFail(){
        var rule=rule("1","EUR","SHIPMENT","1","AUTO");
        assertThat(AutomaticFee.calculate(fee(List.of(rule),List.of(new AutomaticFee.Condition("DESTINATION_COUNTRY","EQ","ES"))),context(),n("10"),n("23"))).isNull();
        assertThatThrownBy(()->AutomaticFee.calculate(fee(List.of(rule),List.of(new AutomaticFee.Condition("LONGEST_SIDE_CM","GT","50"))),context(),n("10"),n("23"))).hasMessageContaining("dimensões");
    }
    @Test void neverSelectsAnAmbiguousRuleOrInventsEnteredQuantity(){
        var r=rule("1","EUR","SHIPMENT","1","AUTO");
        assertThatThrownBy(()->AutomaticFee.calculate(fee(List.of(r,r),List.of()),context(),n("10"),n("23"))).hasMessageContaining("igualmente específicas");
        assertThatThrownBy(()->AutomaticFee.calculate(fee(List.of(rule("1","EUR","ENTERED_QUANTITY","1","AUTO")),List.of()),context(),n("10"),n("23"))).hasMessageContaining("quantidade");
    }
    @Test void zeroIsExplicitAndNegativeQuantitiesCannotReduceThePrice(){
        assertThat(AutomaticFee.calculate(fee(List.of(rule("0","EUR","SHIPMENT","1","AUTO")),List.of()),context(),n("10"),n("23")).amount()).isZero();
        var c=context();var negative=new AutomaticFee.Context(c.serviceId(),c.country(),c.zones(),c.carrier(),c.volumes(),c.weight(),c.pieces(),new AutomaticFee.Inputs(null,n("-1"),false));
        assertThatThrownBy(()->AutomaticFee.calculate(fee(List.of(rule("1","EUR","ENTERED_QUANTITY","1","AUTO")),List.of()),negative,n("10"),n("23"))).hasMessageContaining("negativa");
    }
}
