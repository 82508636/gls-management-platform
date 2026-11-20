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
                        .requestMatchers(HttpMethod.POST, "/internal/v1/pricing/quotes", "/internal/v1/pricing/service-quotes", "/internal/v1/pricing-service/pricing/quotes", "/internal/v1/pricing-service/pricing/service-quotes")
                                .hasAnyRole("ADMIN", "OPERATOR", "FRONT_DESK")
                        .requestMatchers(HttpMethod.GET, "/api/pricing/plans/*/history").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.HEAD, "/api/pricing/plans/*/history").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/pricing/customers/*/price-history").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.HEAD, "/api/pricing/customers/*/price-history").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/pricing/customers/**").hasAnyRole("ADMIN", "OPERATOR", "FRONT_DESK", "ACCOUNTING")
                        .requestMatchers(HttpMethod.GET, "/api/pricing/additional-fees", "/api/pricing/additional-fees/**", "/api/additional-fees", "/api/additional-fees/**").hasAnyRole("ADMIN", "OPERATOR", "ACCOUNTING", "FRONT_DESK")
                        .requestMatchers(HttpMethod.HEAD, "/api/pricing/additional-fees", "/api/pricing/additional-fees/**", "/api/additional-fees", "/api/additional-fees/**").hasAnyRole("ADMIN", "OPERATOR", "ACCOUNTING", "FRONT_DESK")
                        .requestMatchers("/api/additional-fees", "/api/additional-fees/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/pricing/customers/*/quote").hasAnyRole("ADMIN", "OPERATOR", "FRONT_DESK")
                        .requestMatchers(HttpMethod.GET, "/api/pricing/shipment-options").hasAnyRole("ADMIN", "OPERATOR", "FRONT_DESK", "ACCOUNTING")
                        .requestMatchers(HttpMethod.POST, "/api/pricing/plans/*/routes").denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/pricing/**").hasAnyRole("ADMIN", "ACCOUNTING")
                        .requestMatchers(HttpMethod.HEAD, "/api/pricing/**").hasAnyRole("ADMIN", "ACCOUNTING")
                        .requestMatchers(HttpMethod.POST, "/api/pricing/simulations")
                                .hasAnyRole("ADMIN", "ACCOUNTING")
                        .requestMatchers("/api/pricing/**").hasRole("ADMIN")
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
