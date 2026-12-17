package pt.glsmanagement.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Conservative migration of permanent idempotency reservations only.
 * The caller must hold a SHARE lock on the source ledger, keep every writer
 * stopped, hold both target services stopped and manage the target transaction.
 * Never transfers a response, and never removes a source or target reservation.
 */
final class LegacyOperationLedgerMigrator {
    private static final int BATCH_SIZE = 50;

    private LegacyOperationLedgerMigrator() { }

    static void verifyClocks(Connection... databases) throws SQLException {
        for (Connection db : databases) {
            Instant before = Instant.now();
            Instant databaseTime;
            try (var q = db.createStatement(); var rows = q.executeQuery("SELECT clock_timestamp()")) {
                if (!rows.next()) throw new SQLException("Cannot verify database clock.");
                databaseTime = rows.getTimestamp(1).toInstant();
            }
            Instant after = Instant.now();
            if (Duration.between(before, after).compareTo(Duration.ofSeconds(30)) > 0
                    || databaseTime.isBefore(before.minusSeconds(60)) || databaseTime.isAfter(after.plusSeconds(60)))
                throw new SQLException("Database and migration host clocks differ or cannot be verified; migration blocked.");
        }
    }

    static void verifySource(Connection source) throws SQLException {
        // Ten additional minutes give a conservative margin for synchronised
        // clocks; clock synchronisation remains a prerequisite for cutover.
        String sql = """
                SELECT count(*) FROM request_operations
                 WHERE state IS NULL OR created_at IS NULL
                    OR state NOT IN ('COMPLETE', 'PENDING', 'UNKNOWN', 'EXPIRED')
                    OR created_at > CURRENT_TIMESTAMP + INTERVAL '1 minute'
                    OR (state = 'COMPLETE' AND created_at >= CURRENT_TIMESTAMP - INTERVAL '24 hours 10 minutes')
                    OR (state = 'PENDING' AND created_at >= CURRENT_TIMESTAMP - INTERVAL '12 minutes')
                """;
        try (var q = source.createStatement(); var rows = q.executeQuery(sql)) {
            rows.next();
            if (rows.getLong(1) != 0)
                throw new SQLException("Legacy ledger has active replay windows, recent pending operations or unsupported states; migration blocked.");
        }
    }

    static void copy(Connection source, Connection target) throws SQLException {
        if (source.getAutoCommit() || target.getAutoCommit())
            throw new SQLException("Ledger transfer requires caller-managed transactions.");
        requireSourceLock(source);
        verifySource(source);
        // Prevent concurrent reservations until the enclosing business copy and
        // ledger copy commit together. Conflicting existing rows are not merged.
        lockTarget(target);
        String selectSql = "SELECT owner_id, operation_key, fingerprint, permissions, created_at FROM request_operations";
        String insertSql = """
                INSERT INTO request_operations (owner_id, operation_key, fingerprint, permissions, state, created_at,
                                                response_status, content_type, location, response_body)
                VALUES (?, ?, ?, ?, 'EXPIRED', ?, NULL, NULL, NULL, NULL)
                """;
        String verifySql = """
                SELECT fingerprint, permissions, state, created_at, response_status, content_type, location, response_body
                  FROM request_operations WHERE owner_id=? AND operation_key=?
                """;
        try (PreparedStatement select = source.prepareStatement(selectSql);
             PreparedStatement insert = target.prepareStatement(insertSql);
             PreparedStatement verify = target.prepareStatement(verifySql)) {
            select.setFetchSize(BATCH_SIZE);
            try (ResultSet rows = select.executeQuery()) {
                List<Reservation> batch = new ArrayList<>();
                while (rows.next()) {
                    var reservation = new Reservation(rows.getString(1), rows.getString(2), rows.getString(3),
                            rows.getString(4), rows.getTimestamp(5));
                    if (reservation.owner == null || reservation.key == null || reservation.fingerprint == null
                            || reservation.permissions == null || reservation.created == null)
                        throw new SQLException("Legacy ledger contains incomplete reservation metadata.");
                    insert.setString(1, reservation.owner); insert.setString(2, reservation.key);
                    insert.setString(3, reservation.fingerprint); insert.setString(4, reservation.permissions);
                    insert.setTimestamp(5, reservation.created); insert.addBatch(); batch.add(reservation);
                    if (batch.size() == BATCH_SIZE) { flush(insert, verify, batch); }
                }
                if (!batch.isEmpty()) flush(insert, verify, batch);
            }
        } catch (SQLException failure) {
            // Database exceptions for duplicate keys can include identifiers;
            // never propagate those details to logs or operator output.
            throw new SQLException("Legacy reservation transfer or verification failed; destination transaction must be rolled back (SQLSTATE "
                    + failure.getSQLState() + ").", failure.getSQLState());
        }
    }

    static void lockTarget(Connection target) throws SQLException {
        if (target.getAutoCommit()) throw new SQLException("Ledger locks require a caller-managed transaction.");
        try (var lock = target.createStatement()) {
            lock.execute("LOCK TABLE request_operations IN EXCLUSIVE MODE");
        }
    }

    static void verifyNoCollisions(Connection source, Connection target) throws SQLException {
        if (source.getAutoCommit() || target.getAutoCommit())
            throw new SQLException("Ledger preflight requires caller-managed transactions.");
        requireSourceLock(source);
        try (PreparedStatement select = source.prepareStatement("SELECT owner_id, operation_key FROM request_operations");
             PreparedStatement find = target.prepareStatement("SELECT 1 FROM request_operations WHERE owner_id=? AND operation_key=?")) {
            select.setFetchSize(BATCH_SIZE);
            try (ResultSet rows = select.executeQuery()) {
                while (rows.next()) {
                    find.setString(1, rows.getString(1)); find.setString(2, rows.getString(2));
                    try (ResultSet collision = find.executeQuery()) {
                        if (collision.next()) throw new SQLException("Legacy reservation collision; migration blocked.");
                    }
                }
            }
        } catch (SQLException failure) {
            throw new SQLException("Legacy reservation preflight failed; migration blocked (SQLSTATE "
                    + failure.getSQLState() + ").", failure.getSQLState());
        }
    }

    static void verifyCopied(Connection source, Connection target) throws SQLException {
        if (source.getAutoCommit() || target.getAutoCommit())
            throw new SQLException("Ledger verification requires caller-managed transactions.");
        requireSourceLock(source);
        String selectSql = "SELECT owner_id, operation_key, fingerprint, permissions, created_at FROM request_operations";
        String verifySql = "SELECT fingerprint, permissions, state, created_at, response_status, content_type, location, response_body "
                + "FROM request_operations WHERE owner_id=? AND operation_key=?";
        try (PreparedStatement select = source.prepareStatement(selectSql);
             PreparedStatement verify = target.prepareStatement(verifySql)) {
            select.setFetchSize(BATCH_SIZE);
            try (ResultSet rows = select.executeQuery()) {
                while (rows.next()) verifyReservation(verify, new Reservation(rows.getString(1), rows.getString(2),
                        rows.getString(3), rows.getString(4), rows.getTimestamp(5)));
            }
        } catch (SQLException failure) {
            throw new SQLException("Legacy reservation verification failed; recovery blocked (SQLSTATE "
                    + failure.getSQLState() + ").", failure.getSQLState());
        }
    }

    private static void flush(PreparedStatement insert, PreparedStatement verify, List<Reservation> batch) throws SQLException {
        insert.executeBatch();
        insert.clearBatch();
        for (Reservation reservation : batch) verifyReservation(verify, reservation);
        batch.clear();
    }

    private static void verifyReservation(PreparedStatement verify, Reservation reservation) throws SQLException {
        verify.setString(1, reservation.owner); verify.setString(2, reservation.key);
        try (ResultSet rows = verify.executeQuery()) {
            if (!rows.next() || !Objects.equals(rows.getString(1), reservation.fingerprint)
                    || !Objects.equals(rows.getString(2), reservation.permissions)
                    || !"EXPIRED".equals(rows.getString(3))
                    || !Objects.equals(rows.getTimestamp(4), reservation.created)
                    || rows.getObject(5) != null || rows.getString(6) != null || rows.getString(7) != null
                    || rows.getBytes(8) != null || rows.next())
                throw new SQLException("Legacy reservation verification failed.");
        }
    }

    private static void requireSourceLock(Connection source) throws SQLException {
        String sql = """
                SELECT EXISTS (SELECT 1 FROM pg_locks
                                WHERE pid=pg_backend_pid() AND granted
                                  AND relation=to_regclass('request_operations')
                                  AND mode IN ('ShareLock','ShareRowExclusiveLock','ExclusiveLock','AccessExclusiveLock'))
                """;
        try (var q = source.createStatement(); var rows = q.executeQuery(sql)) {
            if (!rows.next() || !rows.getBoolean(1))
                throw new SQLException("Source ledger is not locked against writers; migration blocked.");
        }
    }

    private record Reservation(String owner, String key, String fingerprint, String permissions, Timestamp created) { }
}
