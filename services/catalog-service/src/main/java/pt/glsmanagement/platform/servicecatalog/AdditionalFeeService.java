package pt.glsmanagement.platform.servicecatalog;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.glsmanagement.platform.billing.BillingZoneLookup;
import java.math.BigDecimal;
import java.util.*;
import static pt.glsmanagement.platform.servicecatalog.AdditionalFeeDtos.*;

@Service
@Transactional
class AdditionalFeeService {
    private final AdditionalFeeRepository fees;
    private final OperationalServiceRepository services;
    private final BillingZoneLookup zones;
    private final SupplierRepository suppliers;
    AdditionalFeeService(AdditionalFeeRepository fees, OperationalServiceRepository services, BillingZoneLookup zones) {
        this(fees,services,zones,null);
    }
    @org.springframework.beans.factory.annotation.Autowired
    AdditionalFeeService(AdditionalFeeRepository fees, OperationalServiceRepository services, BillingZoneLookup zones,SupplierRepository suppliers) {
        this.fees=fees;this.services=services;this.zones=zones;this.suppliers=suppliers;
    }
    @Transactional(readOnly=true)
    List<Response> list() { return fees.findAllByOrderByDisplayOrderAscCodeAsc().stream().map(AdditionalFee::response).toList(); }
    @Transactional(readOnly=true)
    Response get(UUID id) { return find(id).response(); }
    Response create(Request request, String actor) {
        var normalized = normalize(request);
        validate(normalized);
        if (fees.existsByCode(normalized.code())) throw duplicate();
        return fees.saveAndFlush(AdditionalFee.create(normalized, actor)).response();
    }
    Response update(UUID id, Request request, String actor) {
        var fee = find(id);
        if (request.version()==null || request.version()!=fee.version) throw duplicate();
        var normalized = normalize(request);
        validate(normalized);
        if (fees.existsByCodeAndIdNot(normalized.code(), id)) throw duplicate();
        fee.update(normalized, actor);
        return fees.saveAndFlush(fee).response();
    }
    private AdditionalFee find(UUID id) {
        return fees.findById(id).orElseThrow(() -> new OperationalCatalogException(OperationalCatalogException.Reason.NOT_FOUND));
    }
    private static OperationalCatalogException duplicate() {
        return new OperationalCatalogException(OperationalCatalogException.Reason.DUPLICATE);
    }
    private static void require(boolean valid) {
        if (!valid) throw new OperationalCatalogException(OperationalCatalogException.Reason.INVALID_CONFIGURATION);
    }
    void validate(Request request) {
        Set<String> selectors = new HashSet<>();
        Set<UUID> zoneIds = new HashSet<>();
        Set<UUID> serviceIds = new HashSet<>();
        for (var rule : request.priceRules()) {
            require(rule.supplier()==null||rule.supplierId()==null);
            if(rule.supplierId()!=null)require(suppliers!=null&&suppliers.findById(rule.supplierId()).map(s->s.data.active()&&s.data.carrier()).orElse(false));
            require(selectors.add(rule.serviceId()+"|"+rule.supplier()+"|"+rule.supplierId()+"|"+rule.billingZoneId()));
            if (rule.serviceId()!=null) serviceIds.add(rule.serviceId());
            if (rule.billingZoneId()!=null) zoneIds.add(rule.billingZoneId());
            require(rule.minPrice()==null || rule.maxPrice()==null || rule.minPrice().compareTo(rule.maxPrice())<=0);
            require(rule.discountUnit()!=Unit.PERCENT || rule.discount()==null || rule.discount().compareTo(new BigDecimal("100"))<=0);
        }
        for (var id : serviceIds) require(services.findById(id).map(OperationalService::active).orElse(false));
        for (var condition : request.conditions()) {
            switch (condition.field()) {
                case DESTINATION_COUNTRY -> {
                    require(condition.operator()==Operator.EQ || condition.operator()==Operator.NE);
                    require(condition.value().matches("[A-Za-z]{2}"));
                }
                case DESTINATION_ZONE -> {
                    require(condition.operator()==Operator.EQ || condition.operator()==Operator.NE);
                    try { zoneIds.add(UUID.fromString(condition.value())); }
                    catch (IllegalArgumentException e) { require(false); }
                }
                default -> {
                    try { require(new BigDecimal(condition.value()).signum()>=0); }
                    catch (NumberFormatException e) { require(false); }
                }
            }
        }
        require(zoneIds.isEmpty() || zones.allActive(zoneIds));
        require(request.quickMenus().stream().map(QuickMenu::context).distinct().count()==request.quickMenus().size());
    }
    private Request normalize(Request r) {
        return new Request(r.code().trim().toUpperCase(Locale.ROOT), r.internalName().trim(), r.customerName().trim(),
                r.feeType(), r.vat(), r.active(), r.displayOrder(), List.copyOf(r.priceRules()), r.conditionMatch(),
                List.copyOf(r.conditions()), r.shortName()==null?null:r.shortName().trim(),
                r.billingArticle()==null?null:r.billingArticle().trim(), List.copyOf(r.quickMenus()), r.customerSpecificPrice(), null);
    }
}
