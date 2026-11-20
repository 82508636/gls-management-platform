package pt.glsmanagement.platform.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper objectMapper) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) -> writeError(
                                objectMapper, response, HttpStatus.UNAUTHORIZED,
                                "É necessário iniciar sessão para continuar."))
                        .accessDeniedHandler((request, response, exception) -> writeError(
                                objectMapper, response, HttpStatus.FORBIDDEN,
                                "Não tem permissão para realizar esta operação.")))
                .authorizeHttpRequests(authorize -> authorize
                        // This service port is internal-only in Compose; never routed by the Gateway.
                        .requestMatchers(HttpMethod.GET, "/actuator/prometheus").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/actuator/prometheus").permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/error", "/actuator/health", "/actuator/info",
                                "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/customers/*/history").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.HEAD, "/api/customers/*/history").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/customers/*/monthly-agreements", "/api/customers/*/monthly-agreements/**").hasAnyRole("ADMIN", "ACCOUNTING")
                        .requestMatchers(HttpMethod.HEAD, "/api/customers/*/monthly-agreements", "/api/customers/*/monthly-agreements/**").hasAnyRole("ADMIN", "ACCOUNTING")
                        .requestMatchers(HttpMethod.POST, "/api/customers/*/monthly-agreements").hasAnyRole("ADMIN", "ACCOUNTING")
                        .requestMatchers(HttpMethod.PUT, "/api/customers/*/monthly-agreements/*").hasAnyRole("ADMIN", "ACCOUNTING")
                        .requestMatchers(HttpMethod.GET, "/api/customers", "/api/customers/**", "/api/recipients")
                                .hasAnyRole("ADMIN", "OPERATOR", "ACCOUNTING", "FRONT_DESK")
                        .requestMatchers(HttpMethod.GET, "/api/customer-service/customers/*")
                                .hasAnyRole("ADMIN", "OPERATOR", "ACCOUNTING", "FRONT_DESK")
                        .requestMatchers(HttpMethod.HEAD, "/api/customers", "/api/customers/**", "/api/recipients")
                                .hasAnyRole("ADMIN", "OPERATOR", "ACCOUNTING", "FRONT_DESK")
                        .requestMatchers(HttpMethod.POST, "/api/vat-validations")
                                .hasAnyRole("ADMIN", "OPERATOR", "FRONT_DESK")
                        .requestMatchers(HttpMethod.POST, "/internal/v1/customers/existence", "/internal/v1/customer-service/customers/existence").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/internal/v1/customers/*/shipment-snapshot", "/internal/v1/customer-service/customers/*/shipment-snapshot")
                                .hasAnyRole("ADMIN", "OPERATOR", "ACCOUNTING", "FRONT_DESK")
                        .requestMatchers(HttpMethod.POST, "/internal/v1/recipients/register", "/internal/v1/customer-service/recipients/register")
                                .hasAnyRole("ADMIN", "OPERATOR", "FRONT_DESK")
                        .requestMatchers(HttpMethod.POST, "/api/customers")
                                .hasAnyRole("ADMIN", "OPERATOR", "FRONT_DESK")
                        .requestMatchers(HttpMethod.PUT, "/api/customers/**")
                                .hasAnyRole("ADMIN", "OPERATOR", "FRONT_DESK")
                        .requestMatchers(HttpMethod.PATCH, "/api/customers/*/status").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/customers/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/recipients/*").hasRole("ADMIN")
                        .requestMatchers("/api/recipients", "/api/recipients/**").denyAll()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(
                        jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
                .build();
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new KeycloakRealmRoleConverter());
        return converter;
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins:http://localhost:5173}") String allowedOrigins) {
        var configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(Arrays.stream(allowedOrigins.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).toList());
        configuration.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "Idempotency-Status"));
        configuration.setExposedHeaders(List.of("X-Operation-State", "Retry-After", "Location"));
        configuration.setMaxAge(3600L);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    private static void writeError(
            ObjectMapper objectMapper, HttpServletResponse response, HttpStatus status, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setCharacterEncoding("UTF-8");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), Map.of(
                "timestamp", OffsetDateTime.now(ZoneOffset.UTC),
                "status", status.value(), "message", message));
    }

    static final class KeycloakRealmRoleConverter implements Converter<Jwt, Collection<GrantedAuthority>> {
        @Override
        public Collection<GrantedAuthority> convert(Jwt jwt) {
            Object claim = jwt.getClaim("realm_access");
            if (!(claim instanceof Map<?, ?> realmAccess)
                    || !(realmAccess.get("roles") instanceof Collection<?> roles)) return List.of();
            return roles.stream().filter(String.class::isInstance).map(String.class::cast)
                    .map(String::toUpperCase).map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                    .map(GrantedAuthority.class::cast).toList();
        }
    }
}
