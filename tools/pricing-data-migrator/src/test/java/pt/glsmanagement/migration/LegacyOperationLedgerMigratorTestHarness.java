package pt.glsmanagement.migration;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/** Runs only against the network-isolated, disposable fixture database. */
public final class LegacyOperationLedgerMigratorTestHarness {
    private LegacyOperationLedgerMigratorTestHarness() { }
    public static void main(String[] args) throws Exception {
        String base = System.getenv("LTFT_TEST_DB_URL");
        if (!"jdbc:postgresql://127.0.0.1:5432/ledger_audit".equals(base))
            throw new IllegalStateException("Only the disposable fixture database is accepted.");
        String user = System.getenv("LTFT_TEST_DB_USER"), password = System.getenv("LTFT_TEST_DB_PASSWORD");
        try (Connection admin = DriverManager.getConnection(base, user, password)) {
            exec(admin, "CREATE SCHEMA ledger_source; CREATE SCHEMA ledger_target");
            String schema = "(owner_id varchar(64) not null, operation_key varchar(100) not null, "
                    + "fingerprint varchar(64) not null, permissions varchar(64) not null, state varchar(16) not null, "
                    + "created_at timestamptz not null, response_status integer, content_type varchar(200), "
                    + "location text, response_body bytea, primary key(owner_id,operation_key))";
            exec(admin, "CREATE TABLE ledger_source.request_operations " + schema);
            exec(admin, "CREATE TABLE ledger_target.request_operations " + schema);
            exec(admin, "CREATE TABLE ledger_target.business_effect (value integer)");
            exec(admin, "INSERT INTO ledger_source.request_operations VALUES "
                    + "('owner','completed','fp1','permissions','COMPLETE',now()-interval '25 hours',201,'application/json','/private',decode('001122','hex')),"
                    + "('owner','pending','fp2','permissions','PENDING',now()-interval '20 minutes',NULL,NULL,NULL,NULL),"
                    + "('owner','unknown','fp3','permissions','UNKNOWN',now(),NULL,NULL,NULL,NULL),"
                    + "('owner','expired','fp4','permissions','EXPIRED',now(),NULL,NULL,NULL,NULL)");
        }
        try (Connection source = DriverManager.getConnection(base + "?currentSchema=ledger_source", user, password);
             Connection target = DriverManager.getConnection(base + "?currentSchema=ledger_target", user, password);
             Connection competitor = DriverManager.getConnection(base + "?currentSchema=ledger_target", user, password);
             Connection sourceCompetitor = DriverManager.getConnection(base + "?currentSchema=ledger_source", user, password)) {
            LegacyOperationLedgerMigrator.verifyClocks(source, target);
            source.setAutoCommit(false); target.setAutoCommit(false);
            LegacyOperationLedgerMigrator.verifySource(source);
            for (String values : new String[]{
                    "('owner','recent-complete','fp','permissions','COMPLETE',now())",
                    "('owner','recent-pending','fp','permissions','PENDING',now())",
                    "('owner','future','fp','permissions','EXPIRED',now()+interval '2 minutes')",
                    "('owner','invalid','fp','permissions','INVALID',now())"}) {
                exec(source, "INSERT INTO request_operations(owner_id,operation_key,fingerprint,permissions,state,created_at) VALUES " + values);
                expectFailure(() -> LegacyOperationLedgerMigrator.verifySource(source), "Unsafe source must be rejected");
                exec(source, "DELETE FROM request_operations WHERE operation_key IN ('recent-complete','recent-pending','future','invalid')");
            }
            source.commit();
            expectFailure(() -> LegacyOperationLedgerMigrator.copy(source, target), "An unlocked source ledger must be rejected");
            target.rollback();
            exec(source, "LOCK TABLE request_operations IN SHARE MODE");
            LegacyOperationLedgerMigrator.verifySource(source);
            exec(sourceCompetitor, "SET lock_timeout='1s'");
            expectFailure(() -> exec(sourceCompetitor, "INSERT INTO request_operations(owner_id,operation_key,fingerprint,permissions,state,created_at) VALUES ('other','blocked','f','p','UNKNOWN',now())"), "Source lock must prevent new writes");

            exec(target, "INSERT INTO request_operations(owner_id,operation_key,fingerprint,permissions,state,created_at) VALUES ('owner','completed','existing','permissions','UNKNOWN',now())");
            target.commit();
            LegacyOperationLedgerMigrator.lockTarget(target);
            expectFailure(() -> LegacyOperationLedgerMigrator.verifyNoCollisions(source, target), "Collision preflight must fail closed");
            exec(target, "INSERT INTO business_effect VALUES (1)");
            expectFailure(() -> LegacyOperationLedgerMigrator.copy(source, target), "Collision must fail closed");
            target.rollback();
            check(count(target, "SELECT count(*) FROM business_effect") == 0, "Business copy must roll back on ledger collision");
            check(count(target, "SELECT count(*) FROM request_operations WHERE fingerprint='existing'") == 1, "Existing reservation must not be overwritten");
            exec(target, "DELETE FROM request_operations");
            exec(target, "INSERT INTO request_operations VALUES ('pricing-owner','unrelated','pricing-fp','pricing-permissions','COMPLETE',now(),201,'application/json','/pricing',decode('1234','hex'))");
            target.commit();

            exec(target, "INSERT INTO business_effect VALUES (1)");
            LegacyOperationLedgerMigrator.lockTarget(target);
            LegacyOperationLedgerMigrator.verifyNoCollisions(source, target);
            LegacyOperationLedgerMigrator.copy(source, target);
            exec(competitor, "SET lock_timeout='1s'");
            expectFailure(() -> exec(competitor, "INSERT INTO request_operations(owner_id,operation_key,fingerprint,permissions,state,created_at) VALUES ('other','blocked','f','p','UNKNOWN',now())"), "Destination lock must prevent competing reservations");
            target.commit();
            check(count(target, "SELECT count(*) FROM request_operations WHERE state='EXPIRED' AND response_status IS NULL AND content_type IS NULL AND location IS NULL AND response_body IS NULL") == 4, "Only permanent tombstones may be copied");
            check(count(target, "SELECT count(*) FROM request_operations WHERE owner_id='pricing-owner' AND operation_key='unrelated' AND state='COMPLETE' AND response_status=201 AND response_body=decode('1234','hex')") == 1, "Preexisting pricing reservation and response must be preserved");
            check(count(target, "SELECT count(*) FROM business_effect") == 1, "Business and reservations must commit together");
            check(count(source, "SELECT count(*) FROM request_operations WHERE operation_key='completed' AND response_body IS NOT NULL") == 1, "Source must be unchanged");
            LegacyOperationLedgerMigrator.verifyCopied(source, target);
            exec(target, "UPDATE request_operations SET fingerprint='tampered' WHERE owner_id='owner' AND operation_key='completed'");
            expectFailure(() -> LegacyOperationLedgerMigrator.verifyCopied(source, target), "Changed reservation must be detected");
            target.rollback();
            expectFailure(() -> LegacyOperationLedgerMigrator.copy(source, target), "A repeated transfer must reject collisions");
            target.rollback(); source.rollback();
        }
        System.out.println("PASS: janelas, timestamps futuros, estados, colisões, locks e transações do ledger.");
    }
    @FunctionalInterface private interface SqlAction { void run() throws SQLException; }
    private static void expectFailure(SqlAction action, String message) throws SQLException {
        try { action.run(); } catch (SQLException expected) { return; }
        throw new SQLException(message);
    }
    private static void check(boolean condition, String message) throws SQLException { if (!condition) throw new SQLException(message); }
    private static void exec(Connection db, String sql) throws SQLException { try (var q = db.createStatement()) { q.execute(sql); } }
    private static long count(Connection db, String sql) throws SQLException { try (var q = db.createStatement(); var r = q.executeQuery(sql)) { r.next(); return r.getLong(1); } }
}
