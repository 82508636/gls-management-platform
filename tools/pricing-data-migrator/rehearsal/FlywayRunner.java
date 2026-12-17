import org.flywaydb.core.Flyway;

/** Runs only against the PostgreSQL instance in the disposable network namespace. */
public final class FlywayRunner {
    public static void main(String[] args) {
        String database = System.getenv("LTFT_REHEARSAL_DATABASE");
        if (!"supplier_rehearsal".equals(database) && !"catalog_rehearsal".equals(database)
                && !"pricing_rehearsal".equals(database)) {
            throw new IllegalArgumentException("Invalid disposable database.");
        }
        Flyway.configure().dataSource("jdbc:postgresql://127.0.0.1:5432/" + database, "postgres", "")
                .locations("filesystem:/migrations").load().migrate();
    }
}
