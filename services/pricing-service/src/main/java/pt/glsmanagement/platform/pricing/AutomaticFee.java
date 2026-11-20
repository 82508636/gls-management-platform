package pt.glsmanagement.platform.pricing;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.*;
import java.util.*;

/** Applies one external fee. Percentages use transport before taxes; units use ceiling blocks. */
final class AutomaticFee {
    @JsonIgnoreProperties(ignoreUnknown=true)
    record Fee(UUID id, Configuration configuration, long version) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    record Configuration(String code,String customerName,String feeType,String vat,boolean active,
            List<Rule> priceRules,String conditionMatch,List<Condition> conditions) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    record Rule(UUID serviceId,String supplier,UUID billingZoneId,BigDecimal price,String priceUnit,
            String calculation,BigDecimal every,BigDecimal discount,String discountUnit,
            BigDecimal basePrice,BigDecimal minPrice,BigDecimal maxPrice,String vat,UUID supplierId) {
        Rule(UUID serviceId,String supplier,UUID billingZoneId,BigDecimal price,String priceUnit,String calculation,
                BigDecimal every,BigDecimal discount,String discountUnit,BigDecimal basePrice,BigDecimal minPrice,BigDecimal maxPrice,String vat){this(serviceId,supplier,billingZoneId,price,priceUnit,calculation,every,discount,discountUnit,basePrice,minPrice,maxPrice,vat,null);}
    }
    record Condition(String field,String operator,String value) {}
    record Inputs(BigDecimal codAmount,BigDecimal enteredQuantity,boolean returnShipment,UUID supplierId) {
        Inputs(BigDecimal cod,BigDecimal quantity,boolean returned){this(cod,quantity,returned,null);}
    }
    record Context(UUID serviceId,String country,Set<UUID> zones,String carrier,int volumes,
            ShipmentWeight.Result weight,List<ShipmentWeight.Piece> pieces,Inputs inputs) {
        BigDecimal measure(String field) {
            return switch(field) {
                case "SHIPMENT" -> BigDecimal.ONE;
                case "WEIGHT_KG" -> weight.chargeable();
                case "VOLUME", "VOLUME_COUNT" -> BigDecimal.valueOf(volumes);
                case "COD_AMOUNT" -> inputs==null||inputs.codAmount()==null?BigDecimal.ZERO:inputs.codAmount();
                case "ENTERED_QUANTITY" -> {
                    if(inputs==null||inputs.enteredQuantity()==null)throw invalid("Indique a quantidade para a taxa adicional.");
                    yield inputs.enteredQuantity();
                }
                case "CUBIC_METRE", "LONGEST_SIDE_CM" -> {
                    if(pieces==null||pieces.isEmpty()||pieces.stream().anyMatch(p->p.lengthCm()==null||p.widthCm()==null||p.heightCm()==null))
                        throw invalid("A taxa adicional exige as dimensões de todos os volumes.");
                    if(field.equals("CUBIC_METRE"))yield pieces.stream().map(p->p.lengthCm().multiply(p.widthCm()).multiply(p.heightCm()).multiply(BigDecimal.valueOf(p.quantity())).movePointLeft(6)).reduce(BigDecimal.ZERO,BigDecimal::add);
                    yield pieces.stream().map(p->p.lengthCm().max(p.widthCm()).max(p.heightCm())).max(BigDecimal::compareTo).orElseThrow();
                }
                default -> throw invalid("Unidade de cálculo da taxa desconhecida.");
            };
        }
    }
    record Applied(Fee fee,BigDecimal amount,BigDecimal vatPercent,BigDecimal vat) {}
    static Applied calculate(Fee fee,Context context,BigDecimal transport,BigDecimal defaultVat) {
        if(fee==null||!fee.configuration().active())return null;
        var c=fee.configuration();
        if("COD".equals(c.feeType())&&context.measure("COD_AMOUNT").signum()==0)return null;
        if("RETURN".equals(c.feeType())&&(context.inputs()==null||!context.inputs().returnShipment()))return null;
        var conditions=c.conditions()==null?List.<Condition>of():c.conditions();
        // Evaluate every condition: unavailable dimensions must not silently become false/zero.
        var matches=conditions.stream().map(condition->matches(condition,context)).toList();
        if(!matches.isEmpty()&&("ANY".equals(c.conditionMatch())?matches.stream().noneMatch(Boolean::booleanValue):matches.stream().anyMatch(v->!v)))return null;
        if(c.priceRules()==null||c.priceRules().isEmpty())throw invalid("A taxa associada não tem preço configurado.");
        var candidates=c.priceRules().stream().filter(r->r.serviceId()==null||r.serviceId().equals(context.serviceId()))
                .filter(r->r.billingZoneId()==null||context.zones().contains(r.billingZoneId())).toList();
        var supplier=context.inputs()==null?null:context.inputs().supplierId();
        if(supplier==null&&candidates.stream().anyMatch(r->r.supplierId()!=null))throw invalid("Selecione o fornecedor transportador para calcular a taxa.");
        candidates=candidates.stream().filter(r->r.supplierId()==null||r.supplierId().equals(supplier)).toList();
        if(context.carrier()==null&&candidates.stream().anyMatch(r->r.supplier()!=null))
            throw invalid("A taxa tem regras por fornecedor. Configure o transportador do serviço antes de calcular.");
        candidates=candidates.stream().filter(r->r.supplier()==null||r.supplier().equals(context.carrier())).toList();
        if(candidates.isEmpty())throw invalid("A taxa em vigor não tem preço para este serviço/destino/fornecedor.");
        int specificity=candidates.stream().mapToInt(AutomaticFee::specificity).max().orElseThrow();
        var best=candidates.stream().filter(r->specificity(r)==specificity).toList();
        if(best.size()!=1)throw invalid("Existem regras de taxa igualmente específicas. Corrija a configuração antes de calcular.");
        var r=best.getFirst();
        if(r.price()==null||r.price().signum()<0||r.every()==null||r.every().signum()<=0)throw invalid("Preço ou unidade da taxa não configurados.");
        BigDecimal blocks;
        if("WEIGHT_KG".equals(r.calculation()))blocks=context.weight().extraSteps(BigDecimal.ZERO,r.every());
        else blocks=context.measure(r.calculation()).divide(r.every(),0,RoundingMode.CEILING);
        if(blocks.signum()<0)throw invalid("A quantidade da taxa não pode ser negativa.");
        var unit=switch(r.priceUnit()) {case "EUR" -> r.price();case "PERCENT" -> transport.multiply(r.price()).movePointLeft(2);default -> throw invalid("Unidade de preço da taxa inválida.");};
        var amount=unit.multiply(blocks).add(r.basePrice()==null?BigDecimal.ZERO:r.basePrice());
        if(r.discount()!=null)amount=amount.subtract("PERCENT".equals(r.discountUnit())?amount.multiply(r.discount()).movePointLeft(2):r.discount());
        amount=amount.max(BigDecimal.ZERO);
        if(r.minPrice()!=null)amount=amount.max(r.minPrice());
        if(r.maxPrice()!=null)amount=amount.min(r.maxPrice());
        amount=money(amount);
        var vat=vatPercent(!"AUTO".equals(c.vat())?c.vat():r.vat(),defaultVat);
        return new Applied(fee,amount,vat,money(amount.multiply(vat).movePointLeft(2)));
    }
    static BigDecimal vatPercent(String mode,BigDecimal fallback) {
        return switch(mode==null?"AUTO":mode) {
            case "AUTO", "STANDARD" -> fallback;
            case "ZERO", "EXEMPT" -> BigDecimal.ZERO;
            case "VAT_23" -> new BigDecimal("23");case "VAT_13" -> new BigDecimal("13");case "VAT_6" -> new BigDecimal("6");
            default -> throw invalid("Regra de IVA desconhecida.");
        };
    }
    private static int specificity(Rule r){return (r.serviceId()==null?0:1)+(r.supplier()==null&&r.supplierId()==null?0:1)+(r.billingZoneId()==null?0:1);}
    private static boolean matches(Condition c,Context context) {
        int comparison;
        if("DESTINATION_COUNTRY".equals(c.field()))comparison=context.country().compareToIgnoreCase(c.value());
        else if("DESTINATION_ZONE".equals(c.field()))comparison=context.zones().contains(UUID.fromString(c.value()))?0:1;
        else if("WEIGHT_KG".equals(c.field()))comparison=context.weight().compareTo(new BigDecimal(c.value()));
        else comparison=context.measure(c.field()).compareTo(new BigDecimal(c.value()));
        return switch(c.operator()){case "EQ"->comparison==0;case "NE"->comparison!=0;case "GT"->comparison>0;case "GE"->comparison>=0;case "LT"->comparison<0;case "LE"->comparison<=0;default->throw invalid("Condição de taxa inválida.");};
    }
    static BigDecimal money(BigDecimal value){return value.setScale(2,RoundingMode.HALF_UP);}
    static PricingException invalid(String message){return PricingException.calculationInvalid(message);}
}
