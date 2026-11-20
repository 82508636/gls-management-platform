package pt.glsmanagement.platform.pricing;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class ShipmentWeightTest {
 static BigDecimal n(String value){return value==null?null:new BigDecimal(value);}
 static ShipmentWeight.Rules rules(String divisor,String step){return new ShipmentWeight.Rules(new ShipmentWeight.Pricing(n(divisor),n(step)),new ShipmentWeight.Limits(List.of(),null,null,null,null),new ShipmentWeight.Definitions(false));}
 static ShipmentWeight.Piece piece(int qty,String weight,String l,String w,String h){return new ShipmentWeight.Piece(qty,"BOX",n(weight),n(l),n(w),n(h));}
 @Test void exampleAndQuantity(){
  var result=ShipmentWeight.calculate(n("1"),1,List.of(piece(1,"1","42","30","6")),rules("6000",null));
  assertThat(result.actual()).isEqualByComparingTo("1");assertThat(result.volumetric()).isEqualByComparingTo("1.26");assertThat(result.chargeable()).isEqualByComparingTo("1.26");
  var doubled=ShipmentWeight.calculate(n("2"),2,List.of(piece(2,"1","42","30","6")),rules("6000",null));
  assertThat(doubled.volumetric()).isEqualByComparingTo("2.52");assertThat(doubled.chargeable()).isEqualByComparingTo("2.52");
 }
 @Test void largestTotalNotSumOfLargestPerPiece(){
  var result=ShipmentWeight.calculate(n("11"),2,List.of(piece(1,"10",null,null,null),piece(1,"1","42","30","6")),rules("6000",null));
  assertThat(result.chargeable()).isEqualByComparingTo("11");
 }
 @Test void noDimensionsOrNoFactorUsesRealWeight(){
  assertThat(ShipmentWeight.calculate(n("2.123456"),1,List.of(),rules("6000",null)).chargeable()).isEqualByComparingTo("2.123456");
  assertThat(ShipmentWeight.calculate(n("1"),1,List.of(piece(1,"1","42","30","6")),rules(null,null)).volumetric()).isZero();
 }
 @Test void onlyConfiguredRoundingApplies(){
  assertThat(ShipmentWeight.calculate(n("1"),1,List.of(piece(1,"1","42","30","6")),rules("6000","0.5")).chargeable()).isEqualByComparingTo("1.5");
 }
 @Test void rejectsPartialDimensionsNegativeWeightsAndInconsistentTotals(){
  for(var pieces:List.of(List.of(piece(1,"1","42",null,"6")),List.of(piece(0,"1",null,null,null)),List.of(piece(1,"-1",null,null,null)),List.of(piece(2,"1",null,null,null))))
   assertThatThrownBy(()->ShipmentWeight.calculate(n("1"),1,pieces,rules("6000",null))).isInstanceOf(PricingException.class).extracting(e->((PricingException)e).reason()).isEqualTo(PricingException.Reason.INVALID_WEIGHT);
 }
 @Test void requiresDimensionsAndValidatesAllConfiguredLimits(){
  var limit=new ShipmentWeight.PackageLimit("BOX",n("2"),n("42"),n("30"),n("6"),n("78"));
  var r=new ShipmentWeight.Rules(new ShipmentWeight.Pricing(n("6000"),null),new ShipmentWeight.Limits(List.of(limit),1,2,n("1"),n("3")),new ShipmentWeight.Definitions(true));
  assertThat(ShipmentWeight.calculate(n("1"),1,List.of(piece(1,"1","42","30","6")),r).chargeable()).isEqualByComparingTo("1.26");
  for(var pieces:List.of(List.of(piece(1,"1",null,null,null)),List.of(piece(1,"1","43","30","6")),List.of(piece(1,"3","42","30","6")),List.of(piece(3,"1","42","30","6")))) {
   var count=pieces.getFirst().quantity();var actual=pieces.getFirst().weightKg().multiply(BigDecimal.valueOf(count));
   assertThatThrownBy(()->ShipmentWeight.calculate(actual,count,pieces,r)).isInstanceOf(PricingException.class);
  }
  assertThatThrownBy(()->ShipmentWeight.calculate(n("1"),1,List.of(),r)).hasMessageContaining("mercadoria");
 }
 @Test void exactFractionSelectsCorrectBracketWithoutImplicitRounding(){
  var id=UUID.randomUUID();var grid=new ServicePrices.Grid(0,List.of(new ServicePrices.Row(n("0.333333333333"),Map.of(id,n("1"))),new ServicePrices.Row(n("1"),Map.of(id,n("2")))),Map.of(id,n("1")),n("1"));
  var weight=ShipmentWeight.calculate(n("0.1"),1,List.of(piece(1,"0.1","1","1","1")),rules("3",null));
  assertThat(ServicePrices.base(grid,id,weight)).isEqualByComparingTo("2");
 }
 @Test void nullOrInvalidConfigurationNeverInventsFactor(){
  assertThatThrownBy(()->ShipmentWeight.calculate(n("1"),1,List.of(),null)).isInstanceOf(PricingException.class);
  assertThatThrownBy(()->ShipmentWeight.calculate(n("1"),1,List.of(),rules("0",null))).isInstanceOf(PricingException.class);
 }
}
