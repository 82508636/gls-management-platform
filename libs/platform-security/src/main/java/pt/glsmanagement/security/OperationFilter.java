package pt.glsmanagement.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

public final class OperationFilter extends OncePerRequestFilter {
    private static final int LIMIT = 2 * 1024 * 1024;
    private final OperationLedger ledger;
    private final LegacyReservationGuard legacyGuard;
    private final AtomicLong nextPurge = new AtomicLong();
    public OperationFilter(OperationLedger ledger) { this(ledger, null); }
    public OperationFilter(OperationLedger ledger, LegacyReservationGuard legacyGuard) { this.ledger = ledger; this.legacyGuard = legacyGuard; }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String key = request.getHeader("Idempotency-Key");
        if (!Set.of("POST", "PUT", "PATCH", "DELETE").contains(request.getMethod()) || key == null) {
            chain.doFilter(request, response); return;
        }
        if (!key.matches("[a-zA-Z0-9_-]{16,100}")) { message(response, 400, "INVALID", "Chave de operação inválida."); return; }
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof JwtAuthenticationToken jwt) || !auth.isAuthenticated()) {
            message(response, 401, "DENIED", "É necessário iniciar sessão."); return;
        }
        if (legacyGuard != null) {
            try {
                if (legacyGuard.exists(key, jwt.getToken().getTokenValue())) {
                    message(response, 409, "UNKNOWN", "Operação antiga por confirmar. Consulte a lista antes de efetuar outra operação."); return;
                }
            } catch (RuntimeException unavailable) {
                message(response, 503, "UNAVAILABLE", "Não foi possível confirmar a operação antiga. A gravação está bloqueada."); return;
            }
        }
        boolean multipart = request.getContentType() != null && request.getContentType().startsWith("multipart/form-data");
        byte[] body = multipart ? new byte[0] : request.getInputStream().readNBytes(LIMIT + 1);
        if (body.length > LIMIT) { message(response, 413, "INVALID", "Pedido demasiado grande."); return; }
        String bodyHash=digest(body), contentType=request.getContentType();
        if (multipart) {
            StringBuilder parts=new StringBuilder();long total=0;
            for (Part part : request.getParts()) {
                total+=part.getSize();
                if(total>LIMIT) { message(response,413,"INVALID","Pedido demasiado grande.");return; }
                try(var input=part.getInputStream()) {
                    parts.append(part.getName()).append('\n').append(part.getSubmittedFileName()).append('\n')
                        .append(part.getContentType()).append('\n').append(digest(input.readAllBytes())).append('\n');
                }
            }
            bodyHash=digest(parts.toString().getBytes(StandardCharsets.UTF_8));contentType="multipart/form-data";
        }
        String owner = digest((jwt.getToken().getIssuer() + "\n" + jwt.getName()).getBytes(StandardCharsets.UTF_8));
        String permissions = digest(auth.getAuthorities().stream().map(Object::toString).sorted().reduce("", (a,b) -> a + "\n" + b).getBytes(StandardCharsets.UTF_8));
        String fingerprint = digest((request.getMethod()+"\n"+request.getRequestURI()+"?"+request.getQueryString()+"\n"+contentType+"\n"+bodyHash).getBytes(StandardCharsets.UTF_8));
        boolean statusOnly = "true".equals(request.getHeader("Idempotency-Status"));
        try {
            long now = System.currentTimeMillis(), due = nextPurge.get();
            if (now > due && nextPurge.compareAndSet(due, now + 3600000)) ledger.purgeBodies();
            if (statusOnly || !ledger.reserve(owner, key, fingerprint, permissions)) {
                replay(response, ledger.find(owner, key), fingerprint, permissions); return;
            }
        } catch (RuntimeException unavailable) {
            // No business dispatch if the durable reservation cannot be confirmed.
            message(response, 503, "UNAVAILABLE", "Não foi possível confirmar a operação. A verificar automaticamente."); return;
        }
        var captured = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(multipart ? request : new BufferedRequest(request, body), captured);
            if (captured.getStatus() >= 500 || captured.getContentSize() > LIMIT) {
                ledger.uncertain(owner, key);
                captured.setHeader("X-Operation-State", "UNKNOWN");
            } else {
                ledger.complete(owner, key, captured.getStatus(), captured.getContentType(), captured.getHeader("Location"), captured.getContentAsByteArray());
                captured.setHeader("X-Operation-State", "COMPLETE");
            }
            captured.copyBodyToResponse();
        } catch (Exception failure) {
            try { ledger.uncertain(owner, key); } catch (RuntimeException ignored) { /* Reservation remains PENDING, never reusable. */ }
            if (!response.isCommitted()) {
                response.resetBuffer();
                message(response, 409, "UNKNOWN", "Resultado por confirmar. A operação não será reenviada para evitar duplicados.");
            }
        }
    }
    private void replay(HttpServletResponse response, OperationLedger.Entry entry, String fingerprint, String permissions) throws IOException {
        if (entry == null) { message(response, 404, "ABSENT", "Operação ainda não recebida."); return; }
        if (!entry.permissions().equals(permissions)) { message(response, 403, "DENIED", "As permissões foram alteradas."); return; }
        if (!entry.fingerprint().equals(fingerprint)) { message(response, 409, "CONFLICT", "A chave já pertence a outra operação."); return; }
        if ("COMPLETE".equals(entry.state()) && entry.created().isAfter(Instant.now().minusSeconds(86400))) {
            response.setStatus(entry.status());
            response.setHeader("X-Operation-State", "COMPLETE");
            if (entry.contentType() != null) response.setContentType(entry.contentType());
            if (entry.location() != null) response.setHeader("Location", entry.location());
            response.getOutputStream().write(entry.body()); return;
        }
        if ("PENDING".equals(entry.state()) && entry.created().isAfter(Instant.now().minusSeconds(120))) {
            response.setHeader("Retry-After", "2");
            message(response, 202, "PENDING", "A confirmar o resultado da operação."); return;
        }
        message(response, 409, "UNKNOWN", "Resultado por confirmar. A operação não será reenviada para evitar duplicados.");
    }
    private static void message(HttpServletResponse response, int status, String state, String message) throws IOException {
        response.setStatus(status); response.setHeader("X-Operation-State", state);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"message\":\"" + message + "\"}");
    }
    private static String digest(byte[] value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static final class BufferedRequest extends HttpServletRequestWrapper {
        private final byte[] body;
        BufferedRequest(HttpServletRequest request, byte[] body) { super(request); this.body=body; }
        @Override public ServletInputStream getInputStream() {
            var input=new ByteArrayInputStream(body);
            return new ServletInputStream() {
                public int read() { return input.read(); }
                public boolean isFinished() { return input.available()==0; }
                public boolean isReady() { return true; }
                public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("Synchronous JSON API"); }
            };
        }
        @Override public BufferedReader getReader() { return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8)); }
    }
}
