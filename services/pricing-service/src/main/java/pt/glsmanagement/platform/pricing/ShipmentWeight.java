package pt.glsmanagement.platform.pricing;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;

/** Exact fractions are retained for bracket comparisons; decimal rendering is not a billing increment. */
final class ShipmentWeight {
    record Piece(int quantity, String packageType, BigDecimal weightKg,
                 BigDecimal lengthCm, BigDecimal widthCm, BigDecimal heightCm) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    record Rules(Pricing pricing, Limits limits, Definitions definitions) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    record Pricing(BigDecimal volumetricDivisor, BigDecimal weightRoundingStepKg,String vatMode,String forcedCarrier) {
        Pricing(BigDecimal divisor,BigDecimal step){this(divisor,step,"AUTO",null);}
    }
    @JsonIgnoreProperties(ignoreUnknown=true)
    record Definitions(boolean requiresDimensions) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    record Limits(List<PackageLimit> packageLimits, Integer totalVolumesMin, Integer totalVolumesMax,
                  BigDecimal totalWeightMinKg, BigDecimal totalWeightMaxKg) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    record PackageLimit(String packageType, BigDecimal maxWeightKg, BigDecimal maxLengthCm,
                        BigDecimal maxWidthCm, BigDecimal maxHeightCm, BigDecimal maxCombinedCm) {}
    record Result(BigDecimal actual, BigDecimal volumetric, BigDecimal numerator, BigDecimal denominator) {
        BigDecimal chargeable() { return numerator.divide(denominator, MathContext.DECIMAL128); }
        int compareTo(BigDecimal kg) { return numerator.compareTo(kg.multiply(denominator)); }
        BigDecimal extraSteps(BigDecimal last, BigDecimal step) {
            return numerator.subtract(last.multiply(denominator)).divide(step.multiply(denominator),0,RoundingMode.CEILING);
        }
    }
    static Result calculate(BigDecimal actual, Integer parcelCount, List<Piece> pieces, Rules rules) {
        if(rules==null||rules.pricing()==null||rules.limits()==null||rules.definitions()==null)
            throw PricingException.weightInvalid("Não foi possível obter as regras de peso do serviço.");
        positive(actual,"Indique um peso líquido total superior a zero.");
        int count=parcelCount==null?1:parcelCount;
        if(count<1)fail("O número de volumes deve ser um inteiro positivo.");
        var limits=rules.limits(); var divisor=rules.pricing().volumetricDivisor(); var step=rules.pricing().weightRoundingStepKg();
        if(divisor!=null)positive(divisor,"O divisor volumétrico do serviço é inválido.");
        if(step!=null)positive(step,"O incremento de arredondamento do serviço é inválido.");
        BigDecimal cubicCm=BigDecimal.ZERO;
        if(pieces!=null&&!pieces.isEmpty()) {
            if(pieces.size()>200)fail("A mercadoria excede o limite de 200 linhas.");
            long quantity=0; BigDecimal real=BigDecimal.ZERO;
            for(var piece:pieces) {
                if(piece==null||piece.quantity()<1)fail("A quantidade de cada linha deve ser um inteiro positivo.");
                quantity+=piece.quantity(); if(quantity>Integer.MAX_VALUE)fail("Quantidade de volumes inválida.");
                positive(piece.weightKg(),"Indique o peso líquido por unidade em cada linha da mercadoria.");
                real=real.add(piece.weightKg().multiply(BigDecimal.valueOf(piece.quantity())));
                boolean dimensions=piece.lengthCm()!=null||piece.widthCm()!=null||piece.heightCm()!=null;
                if(dimensions||rules.definitions().requiresDimensions()) {
                    positive(piece.lengthCm(),"Preencha comprimento, largura e altura positivos em cada volume.");
                    positive(piece.widthCm(),"Preencha comprimento, largura e altura positivos em cada volume.");
                    positive(piece.heightCm(),"Preencha comprimento, largura e altura positivos em cada volume.");
                    cubicCm=cubicCm.add(piece.lengthCm().multiply(piece.widthCm()).multiply(piece.heightCm()).multiply(BigDecimal.valueOf(piece.quantity())));
                }
                if(limits.packageLimits()!=null&&!limits.packageLimits().isEmpty()) {
                    var limit=limits.packageLimits().stream().filter(l->l.packageType().equals(piece.packageType())).findFirst()
                            .orElseThrow(()->PricingException.weightInvalid("Selecione uma embalagem permitida pelo serviço em cada linha."));
                    maximum(piece.weightKg(),limit.maxWeightKg(),"Peso por volume excede o limite do serviço.");
                    if(!dimensions&&(limit.maxLengthCm()!=null||limit.maxWidthCm()!=null||limit.maxHeightCm()!=null||limit.maxCombinedCm()!=null))
                        fail("Indique as dimensões para validar os limites da embalagem.");
                    if(dimensions) {
                        maximum(piece.lengthCm(),limit.maxLengthCm(),"Comprimento excede o limite do serviço.");
                        maximum(piece.widthCm(),limit.maxWidthCm(),"Largura excede o limite do serviço.");
                        maximum(piece.heightCm(),limit.maxHeightCm(),"Altura excede o limite do serviço.");
                        maximum(piece.lengthCm().add(piece.widthCm()).add(piece.heightCm()),limit.maxCombinedCm(),"A soma C+L+A excede o limite do serviço.");
                    }
                }
            }
            if(quantity!=count||real.compareTo(actual)!=0)fail("Os totais de volumes e peso líquido não correspondem à mercadoria.");
        } else if(rules.definitions().requiresDimensions()||(limits.packageLimits()!=null&&!limits.packageLimits().isEmpty())) {
            fail("Preencha a mercadoria para validar as dimensões e os limites por volume deste serviço.");
        }
        if(limits.totalVolumesMin()!=null&&count<limits.totalVolumesMin())fail("Número de volumes inferior ao mínimo do serviço.");
        if(limits.totalVolumesMax()!=null&&count>limits.totalVolumesMax())fail("Número de volumes excede o máximo do serviço.");
        if(limits.totalWeightMinKg()!=null&&actual.compareTo(limits.totalWeightMinKg())<0)fail("Peso líquido total inferior ao mínimo do serviço.");
        maximum(actual,limits.totalWeightMaxKg(),"Peso líquido total excede o máximo do serviço.");
        BigDecimal denominator=divisor==null?BigDecimal.ONE:divisor;
        BigDecimal volumetricNumerator=divisor==null?BigDecimal.ZERO:cubicCm;
        BigDecimal numerator=actual.multiply(denominator).max(volumetricNumerator);
        BigDecimal volumetric=volumetricNumerator.divide(denominator,MathContext.DECIMAL128);
        if(step!=null) {
            numerator=numerator.divide(denominator.multiply(step),0,RoundingMode.CEILING).multiply(step);
            denominator=BigDecimal.ONE;
        }
        return new Result(actual,volumetric,numerator,denominator);
    }
    private static void positive(BigDecimal value,String message) {
        if(value==null||value.signum()<=0||value.precision()>28||Math.abs((long)value.scale())>12)fail(message);
    }
    private static void maximum(BigDecimal value,BigDecimal max,String message) {if(max!=null&&value.compareTo(max)>0)fail(message);}
    private static void fail(String message) {throw PricingException.weightInvalid(message);}
}
