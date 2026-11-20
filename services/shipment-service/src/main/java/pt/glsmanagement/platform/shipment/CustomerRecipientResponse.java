package pt.glsmanagement.platform.shipment;

import java.time.LocalDate;

public record CustomerRecipientResponse(String code, String designation, String address,
        String postalCode, String locality, String country, LocalDate lastUsed,
        String sourceKey, boolean hidden, long revision) {}
