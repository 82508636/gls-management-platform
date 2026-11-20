package pt.glsmanagement.security;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.Instant;
import java.util.List;

/** Durable at-most-once dispatch. Reservations NEVER expire or get reused.
 * Deliberately independent of business transactions: an uncertain external side
 * effect must not be executed a second time after a rollback or process crash. */
public final class OperationLedger {
    private final JdbcTemplate jdbc;
    public OperationLedger(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Entry(String fingerprint, String permissions, String state, Integer status,
                        String contentType, String location, byte[] body, Instant created) {}

    public boolean reserve(String owner, String key, String fingerprint, String permissions) {
        try {
            jdbc.update("INSERT INTO request_operations (owner_id, operation_key, fingerprint, permissions, state, created_at) VALUES (?, ?, ?, ?, 'PENDING', CURRENT_TIMESTAMP)",
                    owner, key, fingerprint, permissions);
            return true;
        } catch (DuplicateKeyException duplicate) { return false; }
    }
    public Entry find(String owner, String key) {
        List<Entry> entries = jdbc.query("SELECT * FROM request_operations WHERE owner_id=? AND operation_key=?",
                (rs, n) -> new Entry(rs.getString("fingerprint"), rs.getString("permissions"), rs.getString("state"),
                        (Integer) rs.getObject("response_status"), rs.getString("content_type"), rs.getString("location"),
                        rs.getBytes("response_body"), rs.getTimestamp("created_at").toInstant()), owner, key);
        return entries.isEmpty() ? null : entries.getFirst();
    }
    public void complete(String owner, String key, int status, String contentType, String location, byte[] body) {
        jdbc.update("UPDATE request_operations SET state='COMPLETE', response_status=?, content_type=?, location=?, response_body=? WHERE owner_id=? AND operation_key=? AND state='PENDING'",
                status, contentType, location, body, owner, key);
    }
    public void uncertain(String owner, String key) {
        jdbc.update("UPDATE request_operations SET state='UNKNOWN' WHERE owner_id=? AND operation_key=? AND state='PENDING'", owner, key);
    }
    public void purgeBodies() {
        // Keep a permanent small tombstone, not personal data/response bodies.
        jdbc.update("UPDATE request_operations SET state='EXPIRED', response_body=NULL, location=NULL, content_type=NULL WHERE state='COMPLETE' AND created_at < ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(86400)));
    }
}
