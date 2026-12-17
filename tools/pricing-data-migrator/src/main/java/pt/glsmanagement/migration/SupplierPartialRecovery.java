package pt.glsmanagement.migration;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Offline recovery only: verifies a previously copied supplier database before copying fees. */
public final class SupplierPartialRecovery {
    private static final List<String> SUPPLIER_TABLES = List.of(
            "supplier_categories", "suppliers", "supplier_addresses", "supplier_certificates",
            "supplier_certificate_history", "supplier_invoices", "supplier_payments",
            "supplier_payment_allocations", "supplier_documents", "supplier_edit_history");
    private SupplierPartialRecovery() { }

    public static void main(String[] args) throws Exception {
        Map<String, String> env = System.getenv();
        if (!"true".equals(env.get("LTFT_SOURCE_WRITES_STOPPED")) ||
                !"true".equals(env.get("LTFT_DESTINATION_WRITES_STOPPED")))
            throw new IllegalStateException("Stop source and destination writers before offline recovery.");
        String ledgerMode = env.getOrDefault("LTFT_LEGACY_LEDGER_TRANSFER", "");
        if (!ledgerMode.isEmpty() && !"EXPIRED_RESERVATIONS".equals(ledgerMode))
            throw new IllegalArgumentException("Unsupported legacy ledger transfer mode.");
        boolean copyLedger = "EXPIRED_RESERVATIONS".equals(ledgerMode);
        if (copyLedger && (!"true".equals(env.get("LTFT_ACK_PSEUDONYMIZED_LEDGER")) ||
                !"true".equals(env.get("LTFT_ACK_SERVICE_CLOCKS_SYNCED"))))
            throw new IllegalArgumentException("Legacy reservations and synchronized service clocks require explicit acknowledgements.");
        try (Connection source = connect(env, "LTFT_SOURCE");
             Connection supplier = connect(env, "LTFT_SUPPLIER");
             Connection pricing = connect(env, "LTFT_PRICING")) {
            requireDistinct(source, supplier, pricing);
            if (copyLedger) LegacyOperationLedgerMigrator.verifyClocks(source, supplier, pricing);
            for (Connection db : List.of(source, supplier, pricing)) {
                // Take each read snapshot after the corresponding table locks;
                // an earlier repeatable-read snapshot could miss a commit made
                // while this process was still acquiring the locks.
                db.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                db.setAutoCommit(false);
                execute(db, "SET LOCAL lock_timeout = '10s'");
            }
            // The acknowledgements above are essential: locks do not stop sequence
            // nextval or old services writing after this process has returned.
            for (String table : SUPPLIER_TABLES) execute(source, "LOCK TABLE " + table + " IN SHARE MODE");
            execute(source, "LOCK TABLE additional_fees IN SHARE MODE");
            execute(source, "LOCK TABLE request_operations IN SHARE MODE");
            // Match the initial migrator's ledger-before-advisory lock order.
            LegacyOperationLedgerMigrator.lockTarget(supplier);
            LegacyOperationLedgerMigrator.lockTarget(pricing);
            advisoryLock(supplier, 59110801L);
            for (String table : SUPPLIER_TABLES) execute(supplier, "LOCK TABLE " + table + " IN SHARE MODE");
            advisoryLock(pricing, 59110802L);
            execute(pricing, "LOCK TABLE additional_fees IN SHARE ROW EXCLUSIVE MODE");

            if (copyLedger) {
                LegacyOperationLedgerMigrator.verifySource(source);
                if (count(source, "request_operations") != count(supplier, "request_operations"))
                    throw new SQLException("Supplier reservation count differs; recovery blocked.");
                LegacyOperationLedgerMigrator.verifyCopied(source, supplier);
            } else {
                for (Connection db : List.of(source, supplier, pricing))
                    if (count(db, "request_operations") != 0)
                        throw new SQLException("Idempotency ledger is not empty; recovery blocked.");
            }
            for (String table : SUPPLIER_TABLES) verifyEqual(source, supplier, table);
            verifySequence(source, supplier, "supplier_code_seq");
            verifySequence(source, supplier, "supplier_edit_history_id_seq");
            verifyTriggers(source, supplier);
            verifySchema(source, pricing, "additional_fees");

            long sourceFees = count(source, "additional_fees"), targetFees = count(pricing, "additional_fees");
            if (targetFees == 0 && sourceFees != 0) {
                if (copyLedger) LegacyOperationLedgerMigrator.verifyNoCollisions(source, pricing);
                // Reservations and fees commit together; pre-existing unrelated
                // pricing reservations are retained unchanged.
                SupplierAndFeeMigrator.migrateFees(source, pricing, copyLedger);
            } else {
                verifyEqual(source, pricing, "additional_fees");
                boolean reservationsAlreadyCopied = true;
                if (copyLedger) {
                    try { LegacyOperationLedgerMigrator.verifyCopied(source, pricing); }
                    catch (SQLException missingOrConflicting) { reservationsAlreadyCopied = false; }
                }
                if (!reservationsAlreadyCopied && sourceFees == 0) {
                    // Zero fees cannot tell us whether the destination commit
                    // happened. Copy only if no legacy key is present at all.
                    LegacyOperationLedgerMigrator.verifyNoCollisions(source, pricing);
                    SupplierAndFeeMigrator.migrateFees(source, pricing, true);
                } else if (!reservationsAlreadyCopied) {
                    throw new SQLException("Pricing reservations differ; recovery blocked.");
                } else pricing.rollback();
            }
            // Verify again after commit; source and supplier remain locked. This
            // is not permission to start writers or to switch the gateway.
            verifyEqual(source, pricing, "additional_fees");
            if (copyLedger) LegacyOperationLedgerMigrator.verifyCopied(source, pricing);
            pricing.rollback();
            supplier.rollback();
            source.rollback();
            System.out.println("RECOVERY_VERIFIED: supplier data matched; fees reconciled; traffic not switched.");
        }
    }

    private static void verifyEqual(Connection source, Connection target, String table) throws SQLException {
        verifySchema(source, target, table);
        if (count(source, table) != count(target, table)) throw new SQLException("Row count differs: " + table);
        String sql = "SELECT encode(sha256(convert_to(row_to_json(t)::text,'UTF8')),'hex') FROM " + table + " t ORDER BY 1";
        try (var a = source.createStatement(); var b = target.createStatement();
             var left = a.executeQuery(sql); var right = b.executeQuery(sql)) {
            while (left.next()) {
                if (!right.next() || !left.getString(1).equals(right.getString(1)))
                    throw new SQLException("Row contents differ: " + table);
            }
            if (right.next()) throw new SQLException("Row contents differ: " + table);
        }
    }

    private static void verifySchema(Connection source, Connection target, String table) throws SQLException {
        if (!columns(source, table).equals(columns(target, table))) throw new SQLException("Schema differs: " + table);
    }

    private static List<String> columns(Connection db, String table) throws SQLException {
        var result = new ArrayList<String>();
        try (var q = db.prepareStatement("SELECT column_name, data_type, udt_schema, udt_name, is_nullable FROM information_schema.columns WHERE table_schema='public' AND table_name=? ORDER BY ordinal_position")) {
            q.setString(1, table);
            try (var rows = q.executeQuery()) {
                while (rows.next()) result.add(String.join("|", rows.getString(1), rows.getString(2), rows.getString(3), rows.getString(4), rows.getString(5)));
            }
        }
        if (result.isEmpty()) throw new SQLException("Missing table: " + table);
        return result;
    }

    private static void verifySequence(Connection source, Connection target, String sequence) throws SQLException {
        String sql = "SELECT last_value, is_called FROM " + sequence;
        try (var a = source.createStatement(); var b = target.createStatement();
             var left = a.executeQuery(sql); var right = b.executeQuery(sql)) {
            if (!left.next() || !right.next() || left.getLong(1) != right.getLong(1) || left.getBoolean(2) != right.getBoolean(2))
                throw new SQLException("Sequence differs: " + sequence);
        }
        String config = "SELECT increment_by, min_value, max_value, cache_size, cycle FROM pg_sequences WHERE schemaname='public' AND sequencename=?";
        try (var a = source.prepareStatement(config); var b = target.prepareStatement(config)) {
            a.setString(1, sequence); b.setString(1, sequence);
            try (var left = a.executeQuery(); var right = b.executeQuery()) {
                if (!left.next() || !right.next()) throw new SQLException("Missing sequence: " + sequence);
                for (int i = 1; i <= 5; i++) if (!left.getString(i).equals(right.getString(i)))
                    throw new SQLException("Sequence configuration differs: " + sequence);
            }
        }
    }

    private static void verifyTriggers(Connection source, Connection target) throws SQLException {
        var left = triggerDefinitions(source);
        var right = triggerDefinitions(target);
        if (left.size() != 3 || !left.equals(right))
            throw new SQLException("Supplier audit triggers are missing, disabled or differ.");
    }

    private static List<String> triggerDefinitions(Connection db) throws SQLException {
        var result = new ArrayList<String>();
        String sql = "SELECT c.relname,t.tgname,pg_get_triggerdef(t.oid,true),pg_get_functiondef(t.tgfoid) " +
                "FROM pg_trigger t JOIN pg_class c ON c.oid=t.tgrelid JOIN pg_namespace n ON n.oid=c.relnamespace " +
                "WHERE n.nspname='public' AND NOT t.tgisinternal AND t.tgenabled='O' AND " +
                "((c.relname='suppliers' AND t.tgname='supplier_edit_history_trigger') OR " +
                "(c.relname='supplier_addresses' AND t.tgname='supplier_address_history_trigger') OR " +
                "(c.relname='supplier_certificates' AND t.tgname='supplier_certificate_history_trigger')) ORDER BY c.relname,t.tgname";
        try (var q = db.createStatement(); var rows = q.executeQuery(sql)) {
            while (rows.next()) result.add(String.join("\n", rows.getString(1), rows.getString(2), rows.getString(3), rows.getString(4)));
        }
        return result;
    }

    private static long count(Connection db, String table) throws SQLException {
        try (var q = db.createStatement(); var rows = q.executeQuery("SELECT count(*) FROM " + table)) { rows.next(); return rows.getLong(1); }
    }
    private static void execute(Connection db, String sql) throws SQLException { try (var q = db.createStatement()) { q.execute(sql); } }
    private static void advisoryLock(Connection db, long key) throws SQLException {
        try (var q = db.prepareStatement("SELECT pg_advisory_xact_lock(?)")) { q.setLong(1, key); q.execute(); }
    }
    private static String required(Map<String, String> env, String name) {
        String value = env.get(name); if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + name); return value;
    }
    private static Connection connect(Map<String, String> env, String prefix) throws SQLException {
        return DriverManager.getConnection(required(env, prefix + "_JDBC_URL"), required(env, prefix + "_USER"), required(env, prefix + "_PASSWORD"));
    }
    private static void requireDistinct(Connection... dbs) throws SQLException {
        var identities = new HashSet<String>();
        for (Connection db : dbs) try (var q = db.createStatement(); var row = q.executeQuery("SELECT inet_server_addr()::text, inet_server_port(), current_database()")) {
            row.next();
            if (!identities.add(row.getString(1) + ":" + row.getInt(2) + "/" + row.getString(3)))
                throw new SQLException("Connections identify the same database.");
        }
    }
}
