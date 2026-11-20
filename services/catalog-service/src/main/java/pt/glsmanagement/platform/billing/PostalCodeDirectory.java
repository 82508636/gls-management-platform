package pt.glsmanagement.platform.billing;

import java.util.Locale;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;

/** Reference data is deliberately distinct from commercial zone configuration. */
@Component
class PostalCodeDirectory {
    private final JdbcTemplate jdbc;
    private final boolean strictEnabled;
    PostalCodeDirectory(JdbcTemplate jdbc, @Value("${LTFT_POSTAL_DIRECTORY_STRICT_ENABLED:false}") boolean strictEnabled) { this.jdbc = jdbc; this.strictEnabled = strictEnabled; }

    BillingZoneDtos.PostalPrefixValidation validatePrefix(String country, String postalCode) {
        String c = country == null ? "" : country.trim().toUpperCase(Locale.ROOT);
        String code = postalCode == null ? "" : postalCode.trim();
        if (!List.of("PT", "ES", "GB", "IE", "NL", "MT").contains(c))
            return new BillingZoneDtos.PostalPrefixValidation(c, null, "UNSUPPORTED_COUNTRY");
        if ((c.equals("PT") || c.equals("ES")) && !validIberianFormat(c, code))
            return new BillingZoneDtos.PostalPrefixValidation(c, null, "INVALID_FORMAT");
        if (c.equals("PT") || c.equals("ES")) {
            String prefix = code.substring(0, c.equals("PT") ? 4 : 2);
            boolean exists = Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM postal_code_reference WHERE country=? AND postal_code>=? AND postal_code<?)",
                    Boolean.class, c, prefix, prefix + ":"));
            return new BillingZoneDtos.PostalPrefixValidation(c, prefix, exists ? "CONFIRMED_PREFIX" : "UNKNOWN_PREFIX");
        }
        // An unrecognised form is not declared invalid: countries may have special codes.
        String compact = code.toUpperCase(Locale.ROOT).replace(" ", "");
        boolean recognized = switch (c) {
            case "NL" -> compact.matches("[0-9]{4}[A-Z]{2}");
            case "IE" -> compact.matches("(?:[A-Z][0-9]{2}|D6W)[A-Z0-9]{4}");
            case "MT" -> compact.matches("[A-Z]{3}[0-9]{4}");
            case "GB" -> compact.equals("GIR0AA") || compact.matches("[A-Z]{1,2}[0-9][A-Z0-9]?[0-9][A-Z]{2}");
            default -> false;
        };
        if (!recognized) return new BillingZoneDtos.PostalPrefixValidation(c, null, "FORMAT_UNCONFIRMED");
        String prefix = switch (c) {
            case "NL" -> compact.substring(0, 4);
            case "IE", "MT" -> compact.substring(0, 3);
            default -> compact.substring(0, compact.length() - 3);
        };
        boolean exists = Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM european_postal_reference WHERE country=? AND postal_code=?)",
                Boolean.class, c, prefix));
        return new BillingZoneDtos.PostalPrefixValidation(c, prefix, exists ? "CONFIRMED_PREFIX" : "UNKNOWN_PREFIX");
    }

    static boolean validIberianFormat(String country, String postalCode) {
        String c = country.trim().toUpperCase(Locale.ROOT);
        String code = postalCode.trim();
        return switch (c) {
            case "PT" -> code.matches("[0-9]{4}(?:-?[0-9]{3})");
            case "ES" -> code.matches("[0-9]{5}");
            default -> true;
        };
    }

    boolean contains(String country, String postalCode) {
        if (!strictEnabled) return true;
        String c = country.trim().toUpperCase(Locale.ROOT);
        if (!c.equals("PT") && !c.equals("ES")) return true;
        String code = postalCode.trim().replaceAll("[\\s-]", "");
        if (c.equals("PT")) {
            if (!code.matches("[0-9]{7}")) return false;
            code = code.substring(0,4) + "-" + code.substring(4);
        } else if (!code.matches("[0-9]{5}")) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM postal_code_reference WHERE country=? AND postal_code=?)",
                Boolean.class, c, code));
    }

    boolean europeanContains(String country, String postalCode) {
        String c = country.trim().toUpperCase(Locale.ROOT);
        // These datasets contain prefixes/routing keys, not complete postal codes.
        if (c.equals("GB") || c.equals("NL") || c.equals("IE")) return false;
        String code = postalCode.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM european_postal_reference WHERE country=? AND regexp_replace(postal_code, '[ -]', '', 'g')=?)", Boolean.class, c, code));
    }

    boolean iberianContains(String country, String region, String postalCode) {
        String code = postalCode.trim().replaceAll("[\\s-]", "");
        if (country.equals("PT")) {
            if (!code.matches("[0-9]{7}")) return false;
            code = code.substring(0, 4) + "-" + code.substring(4);
        } else if (!country.equals("ES") || !code.matches("[0-9]{5}")) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM postal_code_reference WHERE country=? AND region=? AND postal_code=?)", Boolean.class, country, region, code));
    }

    /** Prefix presence gives regional membership, not proof of a complete code or carrier coverage. */
    boolean iberianPrefixContains(String country, String region, String postalCode) {
        String code = postalCode == null ? "" : postalCode.trim();
        if ((!country.equals("PT") && !country.equals("ES")) || !validIberianFormat(country, code)) return false;
        String prefix = code.substring(0, country.equals("PT") ? 4 : 2);
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM postal_code_reference WHERE country=? AND region=? AND postal_code>=? AND postal_code<?) AND NOT EXISTS (SELECT 1 FROM postal_code_reference WHERE country=? AND region<>? AND postal_code>=? AND postal_code<?)",
                Boolean.class, country, region, prefix, prefix + ":", country, region, prefix, prefix + ":"));
    }

    BillingZoneDtos.PostalReferencePage iberianPage(String country, String region, String search, int page) {
        int safePage = Math.max(0, Math.min(page, 100000));
        String prefix = (search == null ? "" : search.trim()).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        List<String> values = jdbc.queryForList("SELECT postal_code FROM postal_code_reference WHERE country=? AND region=? AND postal_code LIKE ? ORDER BY postal_code LIMIT 51 OFFSET ?", String.class, country, region, prefix + "%", safePage * 50);
        boolean more = values.size() > 50;
        return new BillingZoneDtos.PostalReferencePage(more ? values.subList(0, 50) : values, safePage, more, "UNVERIFIED", "PARTIAL_OR_UNKNOWN");
    }

    BillingZoneDtos.PostalReferencePage europeanPage(String country, String search, int page) {
        int safePage = Math.max(0, Math.min(page, 100000));
        String prefix = (search == null ? "" : search.trim().toUpperCase(Locale.ROOT)).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        List<String> values = jdbc.queryForList("SELECT postal_code FROM european_postal_reference WHERE country=? AND postal_code LIKE ? ORDER BY postal_code LIMIT 51 OFFSET ?", String.class, country, prefix + "%", safePage * 50);
        boolean more = values.size() > 50;
        return new BillingZoneDtos.PostalReferencePage(more ? values.subList(0, 50) : values, safePage, more, "UNVERIFIED", "PARTIAL_OR_UNKNOWN");
    }
}
