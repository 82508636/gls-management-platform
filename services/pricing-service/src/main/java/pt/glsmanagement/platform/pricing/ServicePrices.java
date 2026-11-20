package pt.glsmanagement.platform.pricing;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import java.math.BigDecimal;
import java.util.*;

@Service
class ServicePrices {
    @Value("${LTFT_PRICING_OWN_FEES_ENABLED:false}") private boolean ownFeesEnabled;
    @Value("${SUPPLIER_SERVICE_URL:http://localhost:8088}") private String supplierServiceUrl;
    @org.springframework.beans.factory.annotation.Autowired private org.springframework.beans.factory.ObjectProvider<CustomerFeeService> customerFeeServices;
    record Row(@NotNull @DecimalMin(value="0",inclusive=false) @DecimalMax("9999999") BigDecimal weight,
               @NotNull Map<UUID,@DecimalMin("0") @DecimalMax("99999999") BigDecimal> prices) {}
    record Grid(@Min(0) long revision,@NotEmpty @Size(max=200) List<@Valid Row> rows,
                @NotNull Map<UUID,@DecimalMin("0") @DecimalMax("99999999") BigDecimal> extraPrices,
                @NotNull @DecimalMin(value="0",inclusive=false) BigDecimal extraStepKg) {}
    record Saved(String groupId,long revision,Grid grid) {}
    record CatalogItem(UUID id,String code,String designation,String groupId,boolean active) {}
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final RestClient catalog;
    private final CustomerPricing assignments;
    record CustomerOptions(CustomerPricing.Assignment table,List<CatalogItem> services) {}
    record QuoteInput(UUID planId,@NotBlank String routeCode,@NotBlank String country,@NotBlank String postalCode,
                      @NotNull UUID customerId,@NotNull java.time.LocalDate shipmentDate,@NotNull @DecimalMin(value="0",inclusive=false) BigDecimal actualWeightKg,
                      @Min(1) Integer parcelCount, @Size(max=200) List<ShipmentWeight.Piece> pieces,
                      @Valid FeeInputs feeInputs) {
        QuoteInput(UUID planId,String routeCode,String country,String postalCode,UUID customerId,java.time.LocalDate shipmentDate,BigDecimal actualWeightKg,Integer parcelCount,List<ShipmentWeight.Piece> pieces) {
            this(planId,routeCode,country,postalCode,customerId,shipmentDate,actualWeightKg,parcelCount,pieces,null);
        }
        QuoteInput(UUID planId,String routeCode,String country,String postalCode,UUID customerId,java.time.LocalDate shipmentDate,BigDecimal actualWeightKg) {
            this(planId,routeCode,country,postalCode,customerId,shipmentDate,actualWeightKg,1,List.of());
        }
    }
    record FeeInputs(@DecimalMin("0") @DecimalMax("99999999") BigDecimal codAmount,
                     @DecimalMin("0") @DecimalMax("99999999") BigDecimal enteredQuantity,boolean returnShipment,UUID supplierId) {}
    @Transactional(readOnly=true)
    CustomerOptions options(UUID customerId,java.time.LocalDate date,String country,String postalCode){
        var planId=assignments.resolve(customerId,date,null);
        var configured=list(planId);
        var eligible=eligible(customerId,country,postalCode).stream().filter(CatalogItem::active).filter(service->configured.stream()
                .anyMatch(group->group.groupId().equals(service.groupId())&&group.grid().rows().stream().anyMatch(row->row.prices().get(service.id())!=null))).toList();
        var table=assignments.get(customerId);
        if(!planId.equals(table.planId()))throw PricingException.customerPlanMismatch();
        return new CustomerOptions(table,eligible);
    }
    private List<CatalogItem> eligible(UUID customerId,String country,String postalCode){
        if(country==null||country.isBlank()||postalCode==null||postalCode.isBlank())throw PricingException.invalidConfiguration();
        return catalog(org.springframework.web.util.UriComponentsBuilder.fromPath("/api/catalog-service/operational-services/eligible")
                .queryParam("country",country).queryParam("postalCode",postalCode).queryParam("customerId",customerId).build().encode().toUriString());
    }
    @Transactional(readOnly=true)
    PricingQuote quote(QuoteInput input){
        var planId=assignments.resolve(input.customerId(),input.shipmentDate(),input.planId());
        var service=eligible(input.customerId(),input.country(),input.postalCode()).stream().filter(CatalogItem::active).filter(s->s.code().equalsIgnoreCase(input.routeCode())).findFirst().orElseThrow(PricingException::ineligibleDestination);
        var rules=weightRules(service.id());
        var weight=ShipmentWeight.calculate(input.actualWeightKg(),input.parcelCount(),input.pieces(),rules);
        var plan=jdbc.queryForList("select code,version,currency,fuel_surcharge_percent,vat_percent from pricing_plans where id=? and status in ('DRAFT','ACTIVE') and valid_from<=? and (valid_to is null or valid_to>=?)",planId,input.shipmentDate(),input.shipmentDate());
        if(plan.isEmpty())throw PricingException.invalidState();
        var grid=list(planId).stream().filter(g->g.groupId().equals(service.groupId())).findFirst().orElseThrow(PricingException::invalidConfiguration).grid();
        var p=plan.getFirst();var base=AutomaticFee.money(base(grid,service.id(),weight));
        var bracket=grid.rows().stream().filter(r->weight.compareTo(r.weight())<=0).findFirst().orElse(grid.rows().getLast());
        var blocks=weight.compareTo(bracket.weight())>0?weight.extraSteps(bracket.weight(),grid.extraStepKg()):BigDecimal.ZERO;
        var extraUnit=grid.extraPrices().get(service.id());
        var transportVatRate=AutomaticFee.vatPercent(rules.pricing().vatMode(),(BigDecimal)p.get("vat_percent"));
        var transportVat=AutomaticFee.money(base.multiply(transportVatRate).movePointLeft(2));
        var applied=applicableFee(planId,input,service.id(),rules.pricing().forcedCarrier(),weight,base,transportVatRate);
        var feeAmount=applied==null?BigDecimal.ZERO.setScale(2):applied.amount();
        var feeVat=applied==null?BigDecimal.ZERO.setScale(2):applied.vat();
        // Round VAT once per rate, not independently per line (avoids losing a cent on small prices).
        if(applied!=null&&applied.vatPercent().compareTo(transportVatRate)==0)
            feeVat=AutomaticFee.money(base.add(feeAmount).multiply(transportVatRate).movePointLeft(2)).subtract(transportVat);
        var vat=transportVat.add(feeVat);
        var fuel=applied!=null&&"FUEL".equals(applied.fee().configuration().feeType())?feeAmount:BigDecimal.ZERO.setScale(2);
        var detail=new PriceBreakdown(bracket.weight(),AutomaticFee.money(bracket.prices().get(service.id())),blocks,extraUnit,
                base.subtract(AutomaticFee.money(bracket.prices().get(service.id()))),applied==null?null:applied.fee().id(),
                applied==null?null:applied.fee().configuration().code(),applied==null?null:applied.fee().configuration().customerName(),
                applied==null?null:applied.fee().version(),feeAmount,transportVatRate,applied==null?null:applied.vatPercent(),transportVat,feeVat);
        // Subtotal is transport before ALL fees. The legacy plan fuel percentage is intentionally ignored.
        return new PricingQuote(planId,(String)p.get("code"),(Integer)p.get("version"),service.id(),service.code(),service.designation(),input.country().toUpperCase(Locale.ROOT),weight.actual(),weight.volumetric(),weight.chargeable(),base,fuel,base,vat,base.add(feeAmount).add(vat),(String)p.get("currency"),detail);
    }
    ServicePrices(JdbcTemplate jdbc,ObjectMapper mapper,@Value("${CATALOG_SERVICE_URL:http://localhost:8085}") String url,CustomerPricing assignments){
        this.jdbc=jdbc;this.mapper=mapper;this.assignments=assignments;
        var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(2000);factory.setReadTimeout(5000);
        catalog=RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
    ShipmentWeight.Rules weightRules(UUID serviceId) {
        var auth=SecurityContextHolder.getContext().getAuthentication();
        if(!(auth instanceof JwtAuthenticationToken jwt))throw PricingException.invalidState();
        return catalog.get().uri("/api/catalog-service/operational-services/{id}",serviceId).headers(h->h.setBearerAuth(jwt.getToken().getTokenValue()))
                .retrieve().body(ShipmentWeight.Rules.class);
    }
    <T> T catalogValue(String path,Class<T> type) {
        var auth=SecurityContextHolder.getContext().getAuthentication();
        if(!(auth instanceof JwtAuthenticationToken jwt))throw PricingException.invalidState();
        var value=catalog.get().uri(path).headers(h->h.setBearerAuth(jwt.getToken().getTokenValue())).retrieve().body(type);
        if(value==null)throw PricingException.calculationInvalid("Não foi possível obter a configuração da taxa.");
        return value;
    }
    AutomaticFee.Fee fee(UUID feeId) {
        if (!ownFeesEnabled) return catalogValue("/api/catalog-service/additional-fees/"+feeId,AutomaticFee.Fee.class);
        var rows=jdbc.query("select id,configuration::text,version from additional_fees where id=?",(rs,i)->{
            try{return new AutomaticFee.Fee(rs.getObject(1,UUID.class),mapper.readValue(rs.getString(2),AutomaticFee.Configuration.class),rs.getLong(3));}
            catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException("Não foi possível ler a taxa configurada.",e);}
        },feeId);
        if(rows.isEmpty())throw PricingException.calculationInvalid("A taxa associada não foi encontrada.");
        return rows.getFirst();
    }
    boolean activeCarrier(UUID supplierId) {
        if (!ownFeesEnabled) return catalogValue("/api/catalog-service/operational-services/carriers/"+supplierId,Boolean.class);
        var auth=SecurityContextHolder.getContext().getAuthentication();
        if(!(auth instanceof JwtAuthenticationToken jwt))throw PricingException.invalidState();
        var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(2000);factory.setReadTimeout(5000);
        var result=RestClient.builder().baseUrl(supplierServiceUrl).requestFactory(factory).build().get()
                .uri("/api/supplier-service/carriers/{id}",supplierId)
                .headers(h->h.setBearerAuth(jwt.getToken().getTokenValue())).retrieve().body(Boolean.class);
        if(result==null)throw PricingException.calculationInvalid("Não foi possível validar o transportador.");
        return result;
    }
    record FeeAssignment(UUID feeId,java.time.LocalDate validFrom,java.time.LocalDate validTo,long revision) {}
    @Transactional(readOnly=true)
    FeeAssignment feeAssignment(UUID planId) {
        var rows=jdbc.query("select fee_id,valid_from,valid_to,revision from plan_fee_assignments where plan_id=?",
                (rs,i)->new FeeAssignment(rs.getObject(1,UUID.class),rs.getObject(2,java.time.LocalDate.class),rs.getObject(3,java.time.LocalDate.class),rs.getLong(4)),planId);
        return rows.isEmpty()?new FeeAssignment(null,null,null,0):rows.getFirst();
    }
    @Transactional
    FeeAssignment assignFee(UUID planId,FeeAssignment input,String actor) {
        var states=jdbc.queryForList("select status from pricing_plans where id=? for update",String.class,planId);
        if(states.isEmpty())throw PricingException.notFound();
        if("ARCHIVED".equals(states.getFirst()))throw PricingException.invalidState();
        if(input.validFrom()==null||(input.validTo()!=null&&input.validTo().isBefore(input.validFrom())))throw PricingException.calculationInvalid("Indique um período de vigência válido para a taxa.");
        if(input.feeId()!=null)fee(input.feeId());
        var before=feeAssignment(planId);
        if(before.revision()!=input.revision())throw PricingException.calculationInvalid("A associação da taxa foi alterada. Reabra a tabela antes de guardar.");
        var after=new FeeAssignment(input.feeId(),input.validFrom(),input.validTo(),input.revision()+1);
        jdbc.update("insert into plan_fee_assignments(plan_id,fee_id,valid_from,valid_to,revision,updated_by) values(?,?,?,?,?,?) on conflict(plan_id) do update set fee_id=excluded.fee_id,valid_from=excluded.valid_from,valid_to=excluded.valid_to,revision=excluded.revision,updated_by=excluded.updated_by,updated_at=now()",planId,after.feeId(),after.validFrom(),after.validTo(),after.revision(),actor);
        try {jdbc.update("insert into plan_fee_audit(plan_id,before_data,after_data,actor) values(?,?::jsonb,?::jsonb,?)",planId,mapper.writeValueAsString(before),mapper.writeValueAsString(after),actor);}
        catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
        return after;
    }
    private AutomaticFee.Applied applicableFee(UUID planId,QuoteInput input,UUID serviceId,String carrier,ShipmentWeight.Result weight,BigDecimal transport,BigDecimal vat) {
        var assignment=feeAssignment(planId);
        if(assignment.feeId()==null||input.shipmentDate().isBefore(assignment.validFrom())||(assignment.validTo()!=null&&input.shipmentDate().isAfter(assignment.validTo())))return null;
        var fee=fee(assignment.feeId());
        if(!fee.configuration().active())return null;
        if(input.customerId()!=null && customerFeeServices!=null)fee=customerFeeServices.getObject().apply(input.customerId(),fee);
        var path=org.springframework.web.util.UriComponentsBuilder.fromPath("/api/catalog-service/billing/zones/matching").queryParam("country",input.country()).queryParam("postalCode",input.postalCode()).build().encode().toUriString();
        var zones=Set.of(catalogValue(path,UUID[].class));
        var fi=input.feeInputs();
        if(fi!=null&&fi.supplierId()!=null&&!activeCarrier(fi.supplierId()))
            throw PricingException.calculationInvalid("O fornecedor selecionado não é um transportador ativo.");
        return AutomaticFee.calculate(fee,new AutomaticFee.Context(serviceId,input.country(),zones,carrier==null||carrier.isBlank()?null:carrier,
                input.parcelCount()==null?1:input.parcelCount(),weight,input.pieces(),fi==null?null:new AutomaticFee.Inputs(fi.codAmount(),fi.enteredQuantity(),fi.returnShipment(),fi.supplierId())),transport,vat);
    }
    List<CatalogItem> catalog(String path){
        var auth=SecurityContextHolder.getContext().getAuthentication();
        if(!(auth instanceof JwtAuthenticationToken jwt))throw PricingException.invalidState();
        var result=catalog.get().uri(path).headers(h->h.setBearerAuth(jwt.getToken().getTokenValue())).retrieve().body(CatalogItem[].class);
        if(result==null)throw PricingException.invalidConfiguration();
        return List.of(result);
    }
    @Transactional(readOnly=true)
    List<Saved> list(UUID planId){
        if(Boolean.FALSE.equals(jdbc.queryForObject("select exists(select 1 from pricing_plans where id=?)",Boolean.class,planId)))throw PricingException.notFound();
        return jdbc.query("select group_id,revision,data::text from service_price_groups where plan_id=? order by group_id",(rs,i)->new Saved(rs.getString(1),rs.getLong(2),read(rs.getString(3))),planId);
    }
    @Transactional
    Saved save(UUID planId,String groupId,Grid grid,String actor){
        validate(grid);
        var services=catalog("/api/catalog-service/operational-services");
        var allowed=services.stream().filter(s->s.groupId().equals(groupId)).map(CatalogItem::id).collect(java.util.stream.Collectors.toSet());
        if(allowed.isEmpty()||!allowed.containsAll(grid.extraPrices().keySet())||grid.rows().stream().anyMatch(r->!allowed.containsAll(r.prices().keySet())))throw PricingException.invalidConfiguration();
        var states=jdbc.queryForList("select status from pricing_plans where id=? for update",String.class,planId);
        if(states.isEmpty())throw PricingException.notFound();
        if(!Set.of("DRAFT","ACTIVE").contains(states.getFirst()))throw PricingException.invalidState();
        var revisions=jdbc.queryForList("select revision from service_price_groups where plan_id=? and group_id=?",Long.class,planId,groupId);
        long revision=revisions.isEmpty()?0:revisions.getFirst();
        if(revision!=grid.revision())throw PricingException.invalidState();
        var saved=new Grid(revision+1,grid.rows(),grid.extraPrices(),grid.extraStepKg());
        jdbc.update("insert into service_price_groups(plan_id,group_id,revision,data,updated_by) values (?,?,?,?::jsonb,?) on conflict(plan_id,group_id) do update set revision=excluded.revision,data=excluded.data,updated_by=excluded.updated_by,updated_at=now()",planId,groupId,revision+1,write(saved),actor);
        jdbc.update("update pricing_plans set status='ACTIVE',updated_at=now(),updated_by=? where id=?",actor,planId);
        return new Saved(groupId,revision+1,saved);
    }
    static void validate(Grid grid){
        BigDecimal previous=BigDecimal.ZERO;
        for(var row:grid.rows()){
            if(row.weight().compareTo(previous)<=0)throw PricingException.invalidConfiguration();
            previous=row.weight();
        }
    }
    static BigDecimal base(Grid grid,UUID serviceId,BigDecimal weight){
        return base(grid,serviceId,new ShipmentWeight.Result(weight,BigDecimal.ZERO,weight,BigDecimal.ONE));
    }
    static BigDecimal base(Grid grid,UUID serviceId,ShipmentWeight.Result weight){
        for(var row:grid.rows())if(weight.compareTo(row.weight())<=0){
            var value=row.prices().get(serviceId);if(value==null)throw PricingException.calculationInvalid("O escalão aplicável não tem preço configurado para este serviço.");return value;
        }
        var last=grid.rows().getLast();var price=last.prices().get(serviceId);var extra=grid.extraPrices().get(serviceId);
        if(price==null||extra==null)throw PricingException.calculationInvalid("O peso excede os escalões e não existe preço adicional configurado.");
        return price.add(weight.extraSteps(last.weight(),grid.extraStepKg()).multiply(extra));
    }
    private Grid read(String json){try{return mapper.readValue(json,Grid.class);}catch(Exception e){throw new IllegalStateException("Invalid stored price grid",e);}}
    private String write(Grid grid){try{return mapper.writeValueAsString(grid);}catch(Exception e){throw new IllegalStateException("Invalid price grid",e);}}
}
