package pt.glsmanagement.observability;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;

/** Diagnostic identifier only: never an authentication or authorization credential. */
public final class CorrelationId {
    public static final String HEADER = "X-Correlation-ID";
    public static final String MDC_KEY = "traceId";
    public static final String ATTRIBUTE = CorrelationId.class.getName();
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._:-]{1,100}");
    private CorrelationId() { }

    public static String resolve(List<String> values) {
        return values != null && values.size() == 1 && valid(values.getFirst())
                ? values.getFirst() : UUID.randomUUID().toString();
    }

    public static boolean valid(String value) { return value != null && SAFE.matcher(value).matches(); }

    public static String current() {
        String value = MDC.get(MDC_KEY);
        return valid(value) ? value : null;
    }

    public static String method(String method) {
        return List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS").contains(method)
                ? method : "OTHER";
    }
}
