package pt.glsmanagement.platform.servicecatalog;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.util.*;
import static pt.glsmanagement.platform.servicecatalog.AdditionalFeeDtos.*;

@Service
@Transactional
class AdditionalFeeService {
    private final AdditionalFeeRepository fees;
    private final RestClient catalog;
    private final RestClient suppliers;

    AdditionalFeeService(AdditionalFeeRepository fees,
            @Value("${CATALOG_SERVICE_URL:http://localhost:8085}") String catalogUrl,
            @Value("${SUPPLIER_SERVICE_URL:http://localhost:8088}") String supplierUrl) {
        this.fees=fees;
        var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(2000);factory.setReadTimeout(5000);
        this.catalog=RestClient.builder().baseUrl(catalogUrl).requestFactory(factory).build();
        this.suppliers=RestClient.builder().baseUrl(supplierUrl).requestFactory(factory).build();
    }
    @Transactional(readOnly=true) List<Response> list(){return fees.findAllByOrderByDisplayOrderAscCodeAsc().stream().map(AdditionalFee::response).toList();}
    @Transactional(readOnly=true) Response get(UUID id){return find(id).response();}
    Response create(Request request,String actor){var input=normalize(request);validate(input);if(fees.existsByCode(input.code()))throw duplicate();return fees.saveAndFlush(AdditionalFee.create(input,actor)).response();}
    Response update(UUID id,Request request,String actor){var fee=find(id);if(request.version()==null||request.version()!=fee.version)throw duplicate();var input=normalize(request);validate(input);if(fees.existsByCodeAndIdNot(input.code(),id))throw duplicate();fee.update(input,actor);return fees.saveAndFlush(fee).response();}
    private AdditionalFee find(UUID id){return fees.findById(id).orElseThrow(()->new OperationalCatalogException(OperationalCatalogException.Reason.NOT_FOUND));}
    private static OperationalCatalogException duplicate(){return new OperationalCatalogException(OperationalCatalogException.Reason.DUPLICATE);}
    private static void require(boolean valid){if(!valid)throw new OperationalCatalogException(OperationalCatalogException.Reason.INVALID_CONFIGURATION);}
    private JsonNode get(RestClient client,String path){
        var auth=SecurityContextHolder.getContext().getAuthentication();
        if(!(auth instanceof JwtAuthenticationToken jwt))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        try {var result=client.get().uri(path).headers(h->h.setBearerAuth(jwt.getToken().getTokenValue())).retrieve().body(JsonNode.class);if(result==null)throw new IllegalStateException();return result;}
        catch(org.springframework.web.client.RestClientResponseException e){if(e.getStatusCode().value()==404)throw new OperationalCatalogException(OperationalCatalogException.Reason.INVALID_CONFIGURATION);throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível validar as referências da taxa.");}
        catch(org.springframework.web.client.RestClientException|IllegalStateException e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível validar as referências da taxa.");}
    }
    void validate(Request request){
        Set<String> selectors=new HashSet<>();Set<UUID> zones=new HashSet<>();Set<UUID> services=new HashSet<>();Set<UUID> carriers=new HashSet<>();
        for(var rule:request.priceRules()){
            require(rule.supplier()==null||rule.supplierId()==null);
            if(rule.supplierId()!=null)carriers.add(rule.supplierId());
            require(selectors.add(rule.serviceId()+"|"+rule.supplier()+"|"+rule.supplierId()+"|"+rule.billingZoneId()));
            if(rule.serviceId()!=null)services.add(rule.serviceId());if(rule.billingZoneId()!=null)zones.add(rule.billingZoneId());
            require(rule.minPrice()==null||rule.maxPrice()==null||rule.minPrice().compareTo(rule.maxPrice())<=0);
            require(rule.discountUnit()!=Unit.PERCENT||rule.discount()==null||rule.discount().compareTo(new BigDecimal("100"))<=0);
        }
        for(var condition:request.conditions())switch(condition.field()){
            case DESTINATION_COUNTRY->{require(condition.operator()==Operator.EQ||condition.operator()==Operator.NE);require(condition.value().matches("[A-Za-z]{2}"));}
            case DESTINATION_ZONE->{require(condition.operator()==Operator.EQ||condition.operator()==Operator.NE);try{zones.add(UUID.fromString(condition.value()));}catch(IllegalArgumentException e){require(false);}}
            default->{try{require(new BigDecimal(condition.value()).signum()>=0);}catch(NumberFormatException e){require(false);}}
        };
        for(UUID id:services)require(get(catalog,"/api/catalog-service/operational-services/"+id).path("identity").path("active").asBoolean(false));
        if(!zones.isEmpty()){
            JsonNode rows=get(catalog,"/api/billing/zones?active=true");require(rows.isArray());Set<String> active=new HashSet<>();rows.forEach(row->{if(row.path("active").asBoolean(false))active.add(row.path("id").asText());});
            for(UUID id:zones)require(active.contains(id.toString()));
        }
        for(UUID id:carriers)require(get(suppliers,"/api/supplier-service/carriers/"+id).asBoolean(false));
        require(request.quickMenus().stream().map(QuickMenu::context).distinct().count()==request.quickMenus().size());
    }
    private Request normalize(Request r){return new Request(r.code().trim().toUpperCase(Locale.ROOT),r.internalName().trim(),r.customerName().trim(),r.feeType(),r.vat(),r.active(),r.displayOrder(),List.copyOf(r.priceRules()),r.conditionMatch(),List.copyOf(r.conditions()),r.shortName()==null?null:r.shortName().trim(),r.billingArticle()==null?null:r.billingArticle().trim(),List.copyOf(r.quickMenus()),r.customerSpecificPrice(),null);}
}
