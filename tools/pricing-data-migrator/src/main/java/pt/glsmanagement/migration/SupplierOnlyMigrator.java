package pt.glsmanagement.migration;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

/** Offline supplier-only copy; the old operation ledger remains in the catalogue. */
public final class SupplierOnlyMigrator {
    private static final List<String> TABLES = List.of("supplier_categories", "suppliers", "supplier_addresses",
            "supplier_certificates", "supplier_certificate_history", "supplier_invoices", "supplier_payments",
            "supplier_payment_allocations", "supplier_documents", "supplier_edit_history", "request_operations");
    private SupplierOnlyMigrator() {}

    public static void main(String[] args) throws Exception {
        Map<String,String> env=System.getenv();
        for (String flag : List.of("LTFT_SOURCE_WRITES_STOPPED", "LTFT_DESTINATION_WRITES_STOPPED", "LTFT_LEGACY_GUARD_REQUIRED"))
            if (!"true".equals(env.get(flag))) throw new IllegalStateException("Required maintenance safety confirmation missing: " + flag);
        String sourceUrl=required(env,"LTFT_SOURCE_JDBC_URL"), targetUrl=required(env,"LTFT_SUPPLIER_JDBC_URL");
        if(sourceUrl.equals(targetUrl)) throw new IllegalArgumentException("Source and target must differ.");
        try(Connection source=connect(env,"LTFT_SOURCE"); Connection target=connect(env,"LTFT_SUPPLIER")) {
            if(identity(source).equals(identity(target))) throw new SQLException("Connections identify the same database.");
            for(Connection db:List.of(source,target)) {
                db.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                db.setAutoCommit(false);
                try(var statement=db.createStatement()){statement.execute("SET LOCAL lock_timeout = '5s'");}
            }
            try(var statement=source.createStatement()) {
                for(String table:TABLES) statement.execute("LOCK TABLE " + table + " IN SHARE MODE");
            }
            LegacyOperationLedgerMigrator.lockTarget(target);
            try(var statement=target.createStatement();var rows=statement.executeQuery("SELECT count(*) FROM request_operations")) {
                rows.next();if(rows.getLong(1)!=0) throw new SQLException("Supplier destination contains operation reservations.");
            }
            // Copies supplier data and verifies every table; never copies the legacy ledger or fees.
            SupplierAndFeeMigrator.migrateSuppliers(source,target,false);
            source.rollback();
            System.out.println("SUPPLIERS_COPIED_AND_VERIFIED: source unchanged; legacy ledger and fees not copied; traffic not switched.");
        }
    }
    private static String identity(Connection db) throws SQLException {
        try(var statement=db.createStatement();var rows=statement.executeQuery("SELECT inet_server_addr()::text, inet_server_port(), current_database()")) {
            rows.next();return rows.getString(1)+":"+rows.getInt(2)+"/"+rows.getString(3);
        }
    }
    private static String required(Map<String,String> env,String key) {
        String value=env.get(key);if(value==null||value.isBlank())throw new IllegalArgumentException("Missing "+key);return value;
    }
    private static Connection connect(Map<String,String> env,String prefix) throws SQLException {
        return DriverManager.getConnection(required(env,prefix+"_JDBC_URL"),required(env,prefix+"_USER"),required(env,prefix+"_PASSWORD"));
    }
}
