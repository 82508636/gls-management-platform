package pt.glsmanagement.gateway;

import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class GatewayRoutesTest {
    @MockitoBean ReactiveJwtDecoder jwtDecoder;

    @Autowired RouteDefinitionLocator routeDefinitionLocator;
    @Autowired TimeLimiterRegistry timeLimiterRegistry;
    @Value("${app.identity-validation.timeout}") Duration identityValidationTimeout;

    @Test
    void publishesOnlyTheExpectedRouteDefinitions() {
        var routes = routeDefinitionLocator.getRouteDefinitions().collectList().block();

        assertThat(routes).isNotNull();
        assertThat(routes).extracting(RouteDefinition::getId).containsExactlyInAnyOrder(
                "shipment-customer-services",
                "shipment-service",
                "customer-service",
                "pickup-service",
                "workforce-service",
                "identity-service",
                "catalog-service",
                "pricing-service");
    }

    @Test
    void prioritizesShipmentCustomerServicesBeforeTheGeneralCustomerRoute() {
        var routesById = routeDefinitionLocator.getRouteDefinitions().collectList().block().stream()
                .collect(Collectors.toMap(RouteDefinition::getId, Function.identity()));

        assertThat(routesById.get("shipment-customer-services").getOrder())
                .isLessThan(routesById.get("customer-service").getOrder());
    }

    @Test
    void isolatesEveryDestinationWithItsOwnCircuitBreaker() {
        var routes = routeDefinitionLocator.getRouteDefinitions().collectList().block();

        assertThat(routes).isNotNull();
        assertThat(routes).allSatisfy(route -> assertThat(route.getFilters())
                .anySatisfy(filter -> {
                    assertThat(filter.getName()).isEqualTo("CircuitBreaker");
                    assertThat(filter.getArgs()).containsKey("name");
                }));
    }

    @Test
    void allowsTheCustomerRouteToReturnTheControlledViesTimeoutResponse() {
        var customerRoute = routeDefinitionLocator.getRouteDefinitions()
                .filter(route -> route.getId().equals("customer-service"))
                .single()
                .block();

        assertThat(customerRoute).isNotNull();
        assertThat(((Number) customerRoute.getMetadata().get("response-timeout")).longValue())
                .isEqualTo(18_000L);
        assertThat(timeLimiterRegistry.timeLimiter("customerService").getTimeLimiterConfig().getTimeoutDuration())
                .isEqualTo(Duration.ofSeconds(18));
    }

    @Test
    void givesTheSynchronousJmlDecisionEnoughTimeOnConstrainedDevelopmentHosts() {
        assertThat(identityValidationTimeout).isEqualTo(Duration.ofSeconds(5));
    }
}
