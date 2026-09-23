package pt.glsmanagement.platform.servicecatalog;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigInteger;
import java.time.*;
import java.util.*;
import static pt.glsmanagement.platform.servicecatalog.SupplierDtos.*;

@Service @Transactional
class SupplierService {
    private final SupplierRepository suppliers;
    private final SupplierCategoryRepository categories;
    SupplierService(SupplierRepository suppliers, SupplierCategoryRepository categories) { this.suppliers=suppliers; this.categories=categories; }
    @Transactional(readOnly=true) List<Response> list() { return suppliers.findAllByOrderByCodeAsc().stream().map(SupplierRecord::response).toList(); }
    @Transactional(readOnly=true) Response get(UUID id) { return find(id).response(); }
    private SupplierRecord find(UUID id) { return suppliers.findById(id).orElseThrow(()->new OperationalCatalogException(OperationalCatalogException.Reason.NOT_FOUND)); }
    Response create(Request request,String actor) {
        var normalized=normalize(request); validate(normalized,null);
        var supplier=new SupplierRecord(); supplier.id=UUID.randomUUID(); supplier.code=suppliers.nextCode();
        supplier.createdAt=OffsetDateTime.now(ZoneOffset.UTC); supplier.createdBy=actor;
        supplier.update(normalized,actor); return suppliers.saveAndFlush(supplier).response();
    }
    Response update(UUID id,Request request,String actor) {
        var supplier=find(id); checkVersion(request.version(),supplier.version);
        var normalized=normalize(request); validate(normalized,supplier.categoryId);
        supplier.update(normalized,actor); return suppliers.saveAndFlush(supplier).response();
    }
    @Transactional(readOnly=true) List<CategoryResponse> categories() { return categories.findAllByOrderByDesignationAsc().stream().map(SupplierCategory::response).toList(); }
    CategoryResponse saveCategory(UUID id,CategoryRequest request,String actor) {
        var category=id==null?new SupplierCategory():categories.findById(id).orElseThrow(()->new OperationalCatalogException(OperationalCatalogException.Reason.NOT_FOUND));
        if(id==null) { category.id=UUID.randomUUID(); category.createdAt=OffsetDateTime.now(ZoneOffset.UTC); category.createdBy=actor; }
        else checkVersion(request.version(),category.version);
        category.designation=request.designation().trim(); category.active=request.active();
        if(request.color()!=null) category.color=request.color().toLowerCase(Locale.ROOT);
        category.updatedAt=OffsetDateTime.now(ZoneOffset.UTC); category.updatedBy=actor;
        return categories.saveAndFlush(category).response();
    }
    private void validate(Request r,UUID oldCategory) {
        var category=categories.findById(r.categoryId()).orElseThrow(()->new OperationalCatalogException(OperationalCatalogException.Reason.INVALID_CONFIGURATION));
        require(category.active || category.id.equals(oldCategory));
        require(r.authorizedAgencies().contains(r.billingAgency()));
        require(r.vatNumber().isEmpty() || r.vatNumber().matches("[A-Z0-9]{2,32}"));
        if(r.billingAddress().country().equals("PT") && !r.vatNumber().isEmpty()) require(validPortugueseVat(r.vatNumber()));
        require(r.iban().isEmpty() || validIban(r.iban()));
        require(r.swift().isEmpty() || r.swift().matches("[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?"));
    }
    static boolean validPortugueseVat(String value) {
        if(!value.matches("[1235689][0-9]{8}")) return false;
        int sum=0; for(int i=0;i<8;i++) sum+=(value.charAt(i)-'0')*(9-i);
        int check=11-sum%11; return value.charAt(8)-'0'==(check>=10?0:check);
    }
    static boolean validIban(String value) {
        if(!value.matches("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}")) return false;
        if(value.startsWith("PT") && value.length()!=25) return false;
        var rotated=value.substring(4)+value.substring(0,4); var digits=new StringBuilder();
        for(char c:rotated.toCharArray()) { if(Character.isDigit(c)) digits.append(c); else digits.append(c-'A'+10); }
        return new BigInteger(digits.toString()).mod(BigInteger.valueOf(97)).intValue()==1;
    }
    static Request normalize(Request r) {
        String vat=compact(r.vatNumber()); if(vat.startsWith(r.billingAddress().country())) vat=vat.substring(2);
        return new Request(trim(r.shortName()),r.categoryId(),r.carrier(),r.freightForwarder(),r.active(),trim(r.company()),address(r.billingAddress()),vat,trim(r.legalName()),trim(r.responsible()),r.billingAgency(),r.withholding(),r.vatRegime(),trim(r.billingEmail()),trim(r.trafficEmail()),trim(r.phone()),trim(r.mobile()),address(r.shippingAddress()),r.payment(),compact(r.iban()),compact(r.swift()),Set.copyOf(r.authorizedAgencies()),r.language(),trim(r.notes()),null);
    }
    private static Address address(Address a) { return new Address(a.country(),trim(a.street()),trim(a.postalCode()),trim(a.locality())); }
    private static String trim(String value) { return value==null?"":value.trim(); }
    private static String compact(String value) { return trim(value).replaceAll("\\s+","").toUpperCase(Locale.ROOT); }
    private static void require(boolean valid) { if(!valid) throw new OperationalCatalogException(OperationalCatalogException.Reason.INVALID_CONFIGURATION); }
    private static void checkVersion(Long expected,long actual) { if(expected==null || expected!=actual) throw new OperationalCatalogException(OperationalCatalogException.Reason.DUPLICATE); }
}
