package pt.glsmanagement.platform.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;

/** Enabled only after catalogue supplier writers have been stopped for cutover. */
@Configuration
@ConditionalOnProperty(name="ltft.catalog.freeze-supplier-writes", havingValue="true")
public class LegacySupplierProtection {
    @Bean FilterRegistrationBean<OncePerRequestFilter> freezeOldSupplierWrites() {
        var registration = new FilterRegistrationBean<OncePerRequestFilter>(new OncePerRequestFilter() {
            @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                String path=request.getRequestURI().substring(request.getContextPath().length());
                if (Set.of("POST","PUT","PATCH","DELETE").contains(request.getMethod()) &&
                        (path.equals("/api/suppliers") || path.startsWith("/api/suppliers/"))) {
                    response.setStatus(503);
                    response.setHeader("X-Operation-State", "UNAVAILABLE");
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"message\":\"Escritas antigas de fornecedores desativadas.\"}");
                    return;
                }
                chain.doFilter(request,response);
            }
        });
        registration.setOrder(-50);
        registration.addUrlPatterns("/api/*");
        return registration;
    }

    @RestController
    @ConditionalOnProperty(name="ltft.catalog.freeze-supplier-writes", havingValue="true")
    static final class LegacyReservationEndpoint {
        private final JdbcTemplate jdbc;
        LegacyReservationEndpoint(JdbcTemplate jdbc) { this.jdbc=jdbc; }
        record Result(boolean reserved) {}
        @GetMapping("/internal/legacy-supplier-reservation")
        ResponseEntity<Result> check(@RequestHeader("X-Legacy-Operation-Key") String key, JwtAuthenticationToken authentication) {
            if (!key.matches("[a-zA-Z0-9_-]{16,100}")) return ResponseEntity.badRequest().build();
            String subject=authentication.getToken().getIssuer()+"\n"+authentication.getName();
            String owner;
            try { owner=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(subject.getBytes(StandardCharsets.UTF_8))); }
            catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
            Boolean found=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM request_operations WHERE owner_id=? AND operation_key=?)", Boolean.class, owner, key);
            if (found==null) throw new IllegalStateException("Reservation state unavailable");
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Result(found));
        }
    }
}
