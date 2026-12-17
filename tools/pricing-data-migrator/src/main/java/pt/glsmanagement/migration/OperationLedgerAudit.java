package pt.glsmanagement.migration;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;

/** Read-only aggregate diagnostics. This is never an authorization for cutover. */
public final class OperationLedgerAudit {
    private static final String COUNTS = """
            SELECT CASE WHEN state IN ('PENDING', 'COMPLETE', 'UNKNOWN', 'EXPIRED')
                        THEN state ELSE 'OTHER' END AS state_group,
                   count(*) AS entries,
                   count(*) FILTER (WHERE state = 'COMPLETE'
                       AND created_at > CURRENT_TIMESTAMP - INTERVAL '24 hours') AS within_replay_window,
                   count(*) FILTER (WHERE state = 'PENDING'
                       AND created_at > CURRENT_TIMESTAMP - INTERVAL '120 seconds') AS recent_pending,
                   count(*) FILTER (WHERE response_body IS NOT NULL) AS with_response_body
              FROM request_operations
             GROUP BY 1
             ORDER BY 1
            """;

    private OperationLedgerAudit() { }

    public static void main(String[] args) {
        try {
            if (args.length != 0) throw new IllegalArgumentException("No command-line arguments are accepted.");
            Map<String, String> env = System.getenv();
            String url = required(env, "LTFT_SOURCE_JDBC_URL");
            if (!url.startsWith("jdbc:postgresql://")) throw new IllegalArgumentException("PostgreSQL URL required.");
            try (Connection db = DriverManager.getConnection(url,
                    required(env, "LTFT_SOURCE_USER"), required(env, "LTFT_SOURCE_PASSWORD"))) {
                db.setReadOnly(true);
                db.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                db.setAutoCommit(false);
                try (var statement = db.createStatement()) {
                    statement.execute("SET TRANSACTION READ ONLY");
                    statement.execute("SET LOCAL statement_timeout = '30s'");
                    try (ResultSet rows = statement.executeQuery(COUNTS)) {
                        long total = 0;
                        System.out.println("LEDGER_AGGREGATES_BEGIN");
                        while (rows.next()) {
                            long count = rows.getLong("entries");
                            total += count;
                            System.out.printf("state=%s entries=%d within_replay_window=%d recent_pending=%d with_response_body=%d%n",
                                    rows.getString("state_group"), count, rows.getLong("within_replay_window"),
                                    rows.getLong("recent_pending"), rows.getLong("with_response_body"));
                        }
                        System.out.println("total_entries=" + total);
                        System.out.println("LEDGER_AGGREGATES_END");
                    }
                } finally {
                    db.rollback();
                }
            }
            // Even an empty snapshot is neither a guarantee against concurrent
            // writes nor a substitute for the full migration/cutover checks.
            System.out.println("NOT_AUTHORIZATION_FOR_CUTOVER: reservations must never be discarded or reused.");
        } catch (SQLException failure) {
            // SQLSTATE is a standard diagnostic code and does not contain the
            // server address, credentials, query parameters or returned data.
            System.err.println("LEDGER_AUDIT_FAILED: source query failed (SQLSTATE "
                    + failure.getSQLState() + "); no cutover is authorized.");
            System.exit(1);
        } catch (IllegalArgumentException failure) {
            // JDBC error messages can include endpoints and driver properties.
            // Do not print details, credentials, individual entries or responses.
            System.err.println("LEDGER_AUDIT_FAILED: verify the source connection and SELECT permission; no cutover is authorized.");
            System.exit(1);
        }
    }

    private static String required(Map<String, String> env, String key) {
        String value = env.get(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Required connection setting missing.");
        return value;
    }
}
