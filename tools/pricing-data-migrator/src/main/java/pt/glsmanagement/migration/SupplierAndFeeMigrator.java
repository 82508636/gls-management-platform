package pt.glsmanagement.migration;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Offline copy only. Never changes the source and never switches application traffic. */
public final class SupplierAndFeeMigrator {
    private static final List<String> SUPPLIER_TABLES = List.of(
            "supplier_categories", "suppliers", "supplier_addresses", "supplier_certificates",
            "supplier_certificate_history", "supplier_invoices", "supplier_payments",
            "supplier_payment_allocations", "supplier_documents", "supplier_edit_history");
    private SupplierAndFeeMigrator() { }

    public static void main(String[] args) throws Exception {
        Map<String, String> env = System.getenv();
        if (!"true".equals(env.get("LTFT_SOURCE_WRITES_STOPPED"))
                || !"true".equals(env.get("LTFT_DESTINATION_WRITES_STOPPED")))
            throw new IllegalStateException("Stop source and destination writes before migration.");
        String sourceUrl = required(env, "LTFT_SOURCE_JDBC_URL");
        String supplierUrl = required(env, "LTFT_SUPPLIER_JDBC_URL");
        String pricingUrl = required(env, "LTFT_PRICING_JDBC_URL");
        String ledgerMode = env.getOrDefault("LTFT_LEGACY_LEDGER_TRANSFER", "");
        if (!ledgerMode.isEmpty() && !"EXPIRED_RESERVATIONS".equals(ledgerMode))
            throw new IllegalArgumentException("Unsupported legacy ledger transfer mode.");
        boolean copyLedger = "EXPIRED_RESERVATIONS".equals(ledgerMode);
        if (copyLedger && (!"true".equals(env.get("LTFT_ACK_PSEUDONYMIZED_LEDGER"))
                || !"true".equals(env.get("LTFT_ACK_SERVICE_CLOCKS_SYNCED"))))
            throw new IllegalArgumentException("Legacy reservations contain pseudonymized metadata and require verified service clock synchronization; explicit acknowledgements are required.");
        if (sourceUrl.equals(supplierUrl) || sourceUrl.equals(pricingUrl) || supplierUrl.equals(pricingUrl))
            throw new IllegalArgumentException("Source, supplier and pricing databases must be distinct.");
        try (Connection source = connect(env, "LTFT_SOURCE");
             Connection supplier = connect(env, "LTFT_SUPPLIER");
             Connection pricing = connect(env, "LTFT_PRICING")) {
            verifyDistinctDatabases(source, supplier, pricing);
            if (copyLedger) LegacyOperationLedgerMigrator.verifyClocks(source, supplier, pricing);
            for (Connection db : List.of(source, supplier, pricing)) {
                // All source tables are locked before the first data query.
                // READ COMMITTED avoids a stale snapshot taken while waiting
                // for a concurrent writer to release one of those locks.
                db.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                db.setAutoCommit(false);
                execute(db, "SET LOCAL lock_timeout = '5s'");
            }
            // Prevent new table writes until both copies finish. The separate
            // maintenance-window check is still required: sequence nextval and
            // application traffic are not stopped by these table locks.
            for (String table : SUPPLIER_TABLES) execute(source, "LOCK TABLE " + table + " IN SHARE MODE");
            execute(source, "LOCK TABLE additional_fees IN SHARE MODE");
            // Never migrate business data without preserving every reservation.
            // With explicit opt-in, only expired replay windows can be copied as
            // permanent tombstones; no prior response bodies leave the catalogue.
            execute(source, "LOCK TABLE request_operations IN SHARE MODE");
            if (!copyLedger && count(source, "request_operations") != 0)
                throw new SQLException("Source idempotency ledger is not empty; migration blocked until its records can be transferred safely.");
            if (copyLedger) LegacyOperationLedgerMigrator.verifySource(source);
            // Hold both ledger locks and check both destinations before the
            // first business commit: known conflicts must never create a
            // preventable partial migration.
            LegacyOperationLedgerMigrator.lockTarget(supplier);
            LegacyOperationLedgerMigrator.lockTarget(pricing);
            // The new supplier service must not have previously handled writes;
            // a partial copy is handled by the dedicated recovery procedure.
            if (count(supplier, "request_operations") != 0)
                throw new SQLException("Supplier destination idempotency ledger is not empty; migration blocked.");
            if (copyLedger) {
                LegacyOperationLedgerMigrator.verifyNoCollisions(source, supplier);
                LegacyOperationLedgerMigrator.verifyNoCollisions(source, pricing);
            }
            // Pricing can legitimately contain unrelated operations; they are
            // preserved and never overwritten, even when no merge is requested.
            if (count(pricing, "additional_fees") != 0)
                throw new SQLException("Fee target must be empty; supplier copy was not started.");
            // Separate transactions are deliberate: never imply distributed atomicity.
            migrateSuppliers(source, supplier, copyLedger);
            try {
                migrateFees(source, pricing, copyLedger);
            } catch (SQLException failure) {
                throw new SQLException("Supplier copy may be committed but fee copy failed; do not switch traffic. Reconcile both targets before retrying.", failure);
            }
            source.rollback();
            System.out.println("MIGRATION_COPIED_AND_VERIFIED: traffic not switched; source unchanged.");
        }
    }

    static void migrateSuppliers(Connection source, Connection target, boolean copyLedger) throws SQLException {
        target.setAutoCommit(false);
        try {
            lock(target, 59110801L);
            if (copyLedger) LegacyOperationLedgerMigrator.copy(source, target);
            for (String table : SUPPLIER_TABLES) if (!table.equals("supplier_categories") && count(target, table) != 0)
                throw new SQLException("Supplier target must be empty: " + table);
            // The destination Flyway schema creates default categories with fresh IDs.
            // Replace only untouched generated defaults, never real target data.
            try (var q = target.createStatement(); var rows = q.executeQuery("SELECT count(*) FROM supplier_categories WHERE created_by <> 'migration:V4' OR updated_by <> 'migration:V4' OR version <> 0")) {
                rows.next();
                if (rows.getLong(1) != 0) throw new SQLException("Supplier target contains modified categories.");
            }
            execute(target, "DELETE FROM supplier_categories WHERE created_by='migration:V4' AND updated_by='migration:V4' AND version=0");
            // These named triggers create history during import; transactional DDL
            // guarantees automatic restoration if any statement fails.
            execute(target, "ALTER TABLE supplier_addresses DISABLE TRIGGER supplier_address_history_trigger");
            execute(target, "ALTER TABLE supplier_certificates DISABLE TRIGGER supplier_certificate_history_trigger");
            for (String table : SUPPLIER_TABLES) copyAndVerify(source, target, table);
            copySequence(source, target, "supplier_code_seq");
            copySequence(source, target, "supplier_edit_history_id_seq");
            execute(target, "ALTER TABLE supplier_addresses ENABLE TRIGGER supplier_address_history_trigger");
            execute(target, "ALTER TABLE supplier_certificates ENABLE TRIGGER supplier_certificate_history_trigger");
            target.commit();
        } catch (Exception failure) {
            target.rollback();
            if (failure instanceof SQLException sql) throw sql;
            throw new SQLException("Supplier copy failed", failure);
        }
    }

    static void migrateFees(Connection source, Connection target) throws SQLException {
        migrateFees(source, target, false);
    }

    static void migrateFees(Connection source, Connection target, boolean copyLedger) throws SQLException {
        target.setAutoCommit(false);
        try {
            lock(target, 59110802L);
            if (copyLedger) LegacyOperationLedgerMigrator.copy(source, target);
            if (count(target, "additional_fees") != 0) throw new SQLException("Fee target must be empty.");
            copyAndVerify(source, target, "additional_fees");
            target.commit();
        } catch (Exception failure) {
            target.rollback();
            if (failure instanceof SQLException sql) throw sql;
            throw new SQLException("Fee copy failed; supplier copy may already be committed. Do not switch traffic.", failure);
        }
    }

    private static void copyAndVerify(Connection source, Connection target, String table) throws SQLException {
        List<String> columns = columns(source, table);
        if (!columns.equals(columns(target, table))) throw new SQLException("Schema mismatch: " + table);
        String names = String.join(",", columns.stream().map(name -> "\"" + name + "\"").toList());
        String placeholders = String.join(",", java.util.Collections.nCopies(columns.size(), "?"));
        try (PreparedStatement select = source.prepareStatement("SELECT " + names + " FROM " + table);
             PreparedStatement insert = target.prepareStatement("INSERT INTO " + table + " (" + names + ") VALUES (" + placeholders + ")")) {
            select.setFetchSize(50);
            try (ResultSet rows = select.executeQuery()) {
                int pending = 0;
                while (rows.next()) {
                    for (int i = 1; i <= columns.size(); i++) insert.setObject(i, rows.getObject(i));
                    insert.addBatch();
                    if (++pending == 50) { insert.executeBatch(); pending = 0; }
                }
                if (pending > 0) insert.executeBatch();
            }
        }
        if (count(source, table) != count(target, table) || !hashes(source, table).equals(hashes(target, table)))
            throw new SQLException("Data verification failed: " + table);
        System.out.println("VERIFIED " + table + " rows=" + count(target, table));
    }

    private static List<String> columns(Connection db, String table) throws SQLException {
        List<String> result = new ArrayList<>();
        try (PreparedStatement q = db.prepareStatement("SELECT column_name FROM information_schema.columns WHERE table_schema='public' AND table_name=? ORDER BY ordinal_position")) {
            q.setString(1, table);
            try (ResultSet rows = q.executeQuery()) { while (rows.next()) result.add(rows.getString(1)); }
        }
        if (result.isEmpty()) throw new SQLException("Missing table: " + table);
        return result;
    }

    private static List<String> hashes(Connection db, String table) throws SQLException {
        List<String> hashes = new ArrayList<>();
        try (var q = db.createStatement(); var rows = q.executeQuery("SELECT md5(row_to_json(t)::text) FROM " + table + " t ORDER BY 1")) {
            while (rows.next()) hashes.add(rows.getString(1));
        }
        return hashes;
    }

    private static long count(Connection db, String table) throws SQLException {
        try (var q = db.createStatement(); var rows = q.executeQuery("SELECT count(*) FROM " + table)) { rows.next(); return rows.getLong(1); }
    }

    private static void copySequence(Connection source, Connection target, String sequence) throws SQLException {
        try (var q = source.createStatement(); var row = q.executeQuery("SELECT last_value, is_called FROM " + sequence)) {
            row.next();
            try (var set = target.prepareStatement("SELECT setval(?::regclass, ?, ?)")) {
                set.setString(1, sequence); set.setLong(2, row.getLong(1)); set.setBoolean(3, row.getBoolean(2)); set.execute();
            }
        }
    }

    private static void lock(Connection db, long key) throws SQLException {
        try (var q = db.prepareStatement("SELECT pg_advisory_xact_lock(?)")) { q.setLong(1, key); q.execute(); }
    }
    private static void execute(Connection db, String sql) throws SQLException { try (var q = db.createStatement()) { q.execute(sql); } }
    private static String required(Map<String,String> env, String name) {
        String value = env.get(name); if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + name); return value;
    }
    private static Connection connect(Map<String,String> env, String prefix) throws SQLException {
        return DriverManager.getConnection(required(env, prefix + "_JDBC_URL"), required(env, prefix + "_USER"), required(env, prefix + "_PASSWORD"));
    }
    private static void verifyDistinctDatabases(Connection... dbs) throws SQLException {
        var identities = new java.util.HashSet<String>();
        for (Connection db : dbs) try (var q = db.createStatement(); var row = q.executeQuery("SELECT inet_server_addr()::text, inet_server_port(), current_database()")) {
            row.next(); String id = row.getString(1) + ":" + row.getInt(2) + "/" + row.getString(3);
            if (!identities.add(id)) throw new SQLException("Connections identify the same database.");
        }
    }
}
