package pt.glsmanagement.platform.customer;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class CustomerCodeGenerator {
    private final JdbcTemplate jdbc;

    CustomerCodeGenerator(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    String next(String agency) {
        if (!"LTFT".equals(agency)) throw new IllegalArgumentException("Unsupported agency");
        var value = jdbc.queryForObject("""
                UPDATE customer_code_counters
                SET next_number = next_number + 1
                WHERE agency = ? AND next_number <= 999999
                RETURNING next_number - 1
                """, Integer.class, agency);
        if (value == null || value > 999_999) throw new IllegalStateException("Customer code range exhausted");
        return String.format(java.util.Locale.ROOT, "%06d", value);
    }
}
