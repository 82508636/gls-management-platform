package pt.glsmanagement.observability;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.concurrent.TimeoutException;

/** Classifies transport failures without inspecting potentially sensitive exception messages. */
public final class DependencyFailureClassifier {
    private DependencyFailureClassifier() { }

    public static boolean isTimeout(Throwable failure) {
        var visited = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        for (int depth = 0; failure != null && depth < 32 && visited.add(failure); depth++) {
            if (failure instanceof SocketTimeoutException || failure instanceof HttpTimeoutException
                    || failure instanceof TimeoutException) return true;
            // Keep the shared library independent of Netty. Reactor's timeout operator uses TimeoutException.
            String type = failure.getClass().getName();
            if (type.equals("io.netty.handler.timeout.ReadTimeoutException")
                    || type.equals("io.netty.handler.timeout.WriteTimeoutException")
                    || type.equals("io.netty.channel.ConnectTimeoutException")) return true;
            failure = failure.getCause();
        }
        return false;
    }
}
