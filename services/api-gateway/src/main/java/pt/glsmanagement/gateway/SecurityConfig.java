package pt.glsmanagement.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import java.util.Arrays;
import java.util.List;

@Configuration
class SecurityConfig {
    @Bean
    SecurityWebFilterChain securityWebFilterChain(
            ServerHttpSecurity http,
            ServerAuthenticationEntryPoint authenticationEntryPoint,
            ServerAccessDeniedHandler accessDeniedHandler,
            Environment environment) {
        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .requestCache(ServerHttpSecurity.RequestCacheSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .cors(Customizer.withDefaults())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeExchange(authorize -> authorize
                        .matchers(exchange -> {
                            var local = exchange.getRequest().getLocalAddress();
                            int managementPort = environment.getProperty("local.management.port", Integer.class,
                                    environment.getProperty("management.server.port", Integer.class, 9090));
                            int applicationPort = environment.getProperty("local.server.port", Integer.class,
                                    environment.getProperty("server.port", Integer.class, 8090));
                            var method = exchange.getRequest().getMethod();
                            boolean scrape = local != null && local.getPort() == managementPort
                                    && managementPort != applicationPort
                                    && "/actuator/prometheus".equals(exchange.getRequest().getPath().value())
                                    && (method == HttpMethod.GET || method == HttpMethod.HEAD);
                            return scrape ? ServerWebExchangeMatcher.MatchResult.match()
                                    : ServerWebExchangeMatcher.MatchResult.notMatch();
                        }).permitAll()
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .pathMatchers("/actuator/health", "/actuator/info", "/livez", "/readyz", "/error").permitAll()
                        .pathMatchers("/api/**").authenticated()
                        .anyExchange().denyAll())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
                .build();
    }

    @Bean
    ServerAuthenticationEntryPoint authenticationEntryPoint(GatewayErrorResponseWriter responseWriter) {
        return (exchange, exception) -> responseWriter.write(
                exchange.getResponse(), HttpStatus.UNAUTHORIZED,
                "É necessário iniciar sessão para continuar.");
    }

    @Bean
    ServerAccessDeniedHandler accessDeniedHandler(GatewayErrorResponseWriter responseWriter) {
        return (exchange, exception) -> responseWriter.write(
                exchange.getResponse(), HttpStatus.FORBIDDEN,
                "Não tem permissão para realizar esta operação.");
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins:http://localhost:5173}") String allowedOrigins) {
        var configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(Arrays.stream(allowedOrigins.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).toList());
        configuration.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of(
                HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, "Idempotency-Key", "Idempotency-Status", CorrelationIdFilter.HEADER));
        configuration.setExposedHeaders(List.of(
                "X-Operation-State", "Retry-After", "Location",
                CorrelationIdFilter.HEADER,
                "X-RateLimit-Remaining",
                "X-RateLimit-Replenish-Rate",
                "X-RateLimit-Burst-Capacity",
                "X-RateLimit-Requested-Tokens",
                ReferenceResponseCacheFilter.CACHE_HEADER));
        configuration.setMaxAge(3600L);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
