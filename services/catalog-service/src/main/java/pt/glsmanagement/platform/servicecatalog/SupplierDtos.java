package pt.glsmanagement.platform.servicecatalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

public final class SupplierDtos {
    private SupplierDtos() {}
    public enum Agency { LTFT01, LTFT02 }
    public enum VatRegime { NORMAL, EXEMPT, REVERSE_CHARGE }
    public enum Payment { IMMEDIATE, DAYS_15, DAYS_30, DAYS_60, DAYS_90 }
    public record Address(@NotBlank @Pattern(regexp="[A-Z]{2}") String country,
                          @Size(max=300) String street, @Size(max=20) String postalCode,
                          @Size(max=120) String locality) {}
    public record Request(@NotBlank @Size(max=100) String shortName, @NotNull UUID categoryId,
            boolean carrier, boolean freightForwarder, boolean active,
            @NotBlank @Size(max=200) String company,
            @NotNull @Valid Address billingAddress, @Size(max=32) String vatNumber,
            @Size(max=200) String legalName, @Size(max=120) String responsible,
            @NotNull Agency billingAgency,
            @DecimalMin("0") @DecimalMax("100") @Digits(integer=3,fraction=2) BigDecimal withholding,
            @NotNull VatRegime vatRegime,
            @Email @Size(max=200) String billingEmail, @Email @Size(max=200) String trafficEmail,
            @Size(max=30) String phone, @Size(max=30) String mobile,
            @NotNull @Valid Address shippingAddress, @NotNull Payment payment,
            @Size(max=42) String iban, @Size(max=11) String swift,
            @NotNull @Size(min=1,max=2) Set<@NotNull Agency> authorizedAgencies,
            @NotBlank @Pattern(regexp="pt-PT|en|es|fr") String language,
            @Size(max=4000) String notes, @PositiveOrZero Long version) {}
    public record Response(UUID id, long code, Request data, long version,
            OffsetDateTime createdAt, String createdBy, OffsetDateTime updatedAt, String updatedBy) {}
    public record CategoryRequest(@NotBlank @Size(max=100) String designation, boolean active,
                                  @PositiveOrZero Long version,
                                  @Pattern(regexp="#[0-9a-fA-F]{6}") String color) {
        public CategoryRequest(String designation, boolean active, Long version) { this(designation, active, version, null); }
    }
    public record CategoryResponse(UUID id, String designation, boolean active, long version,
            OffsetDateTime createdAt, String createdBy, OffsetDateTime updatedAt, String updatedBy, String color) {}
}
