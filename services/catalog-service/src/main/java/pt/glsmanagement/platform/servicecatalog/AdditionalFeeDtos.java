package pt.glsmanagement.platform.servicecatalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class AdditionalFeeDtos {
    private AdditionalFeeDtos() {}
    public enum FeeType { OVERSIZE, COD, FUEL, INSURANCE, RETURN, REMOTE_AREA, OTHER }
    public enum Supplier { GLS_TAIPAS, GLS_FAFE }
    public enum Unit { EUR, PERCENT }
    public enum Calculation { ENTERED_QUANTITY, SHIPMENT, VOLUME, WEIGHT_KG, CUBIC_METRE, COD_AMOUNT }
    public enum Vat { AUTO, VAT_23, VAT_13, VAT_6, ZERO, EXEMPT }
    public enum Match { ALL, ANY }
    public enum Field { WEIGHT_KG, LONGEST_SIDE_CM, VOLUME_COUNT, COD_AMOUNT, DESTINATION_COUNTRY, DESTINATION_ZONE }
    public enum Operator { EQ, NE, GT, GE, LT, LE }
    public enum QuickContext { SHIPMENTS, COLLECTIONS, CUSTOMER_AREA }
    public enum InputType { CHECKBOX, QUANTITY }

    // Null selectors represent a wildcard, not a snapshot of today's catalogue.
    public record PriceRule(UUID serviceId, Supplier supplier, UUID billingZoneId,
            @NotNull @DecimalMin("0") @Digits(integer=10, fraction=4) BigDecimal price,
            @NotNull Unit priceUnit, @NotNull Calculation calculation,
            @NotNull @DecimalMin(value="0", inclusive=false) @Digits(integer=10, fraction=4) BigDecimal every,
            @DecimalMin("0") @Digits(integer=10, fraction=4) BigDecimal discount,
            @NotNull Unit discountUnit,
            @DecimalMin("0") @Digits(integer=10, fraction=4) BigDecimal basePrice,
            @DecimalMin("0") @Digits(integer=10, fraction=4) BigDecimal minPrice,
            @DecimalMin("0") @Digits(integer=10, fraction=4) BigDecimal maxPrice,
            @NotNull Vat vat, UUID supplierId) {
        public PriceRule(UUID serviceId,Supplier supplier,UUID billingZoneId,BigDecimal price,Unit priceUnit,
                Calculation calculation,BigDecimal every,BigDecimal discount,Unit discountUnit,BigDecimal basePrice,
                BigDecimal minPrice,BigDecimal maxPrice,Vat vat){this(serviceId,supplier,billingZoneId,price,priceUnit,calculation,every,discount,discountUnit,basePrice,minPrice,maxPrice,vat,null);}
    }
    public record Condition(@NotNull Field field, @NotNull Operator operator,
            @NotBlank @Size(max=120) String value) {}
    public record QuickMenu(@NotNull QuickContext context, boolean enabled,
            @NotNull InputType inputType, @Size(max=120) String info) {}
    public record Request(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,40}") String code,
            @NotBlank @Size(max=200) String internalName,
            @NotBlank @Size(max=200) String customerName,
            @NotNull FeeType feeType, @NotNull Vat vat, boolean active,
            @Min(0) @Max(99999) int displayOrder,
            @NotNull @Size(min=1,max=100) List<@NotNull @Valid PriceRule> priceRules,
            @NotNull Match conditionMatch,
            @NotNull @Size(max=30) List<@NotNull @Valid Condition> conditions,
            @Size(max=60) String shortName, @Size(max=120) String billingArticle,
            @NotNull @Size(min=3,max=3) List<@NotNull @Valid QuickMenu> quickMenus,
            boolean customerSpecificPrice, @PositiveOrZero Long version) {}
    public record Response(UUID id, Request configuration, long version,
            OffsetDateTime createdAt, String createdBy, OffsetDateTime updatedAt, String updatedBy) {}
}
