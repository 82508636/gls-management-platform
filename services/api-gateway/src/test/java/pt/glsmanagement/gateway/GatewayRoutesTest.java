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
                "customer-service-explicit", "shipment-service-explicit", "pickup-service-explicit",
                "workforce-service-explicit", "identity-service-explicit", "catalog-service-explicit",
                "pricing-service-explicit", "catalog-domain",
                "supplier-service-explicit", "supplier-service-carriers-explicit", "supplier-service-catalog-alias", "supplier-service-legacy",
                "fee-service-catalog-alias", "fee-service-legacy",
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
    void explicitServiceRoutesRewriteToExistingControllersAndKeepTheirCircuitBreaker() {
        var routes = routeDefinitionLocator.getRouteDefinitions().collectList().block();
        assertThat(routes).isNotNull();
        for (String service : java.util.List.of("customer", "shipment", "pickup", "workforce", "identity", "catalog", "pricing")) {
            var route = routes.stream().filter(r -> r.getId().equals(service + "-service-explicit")).findFirst().orElseThrow();
            assertThat(route.getOrder()).isLessThan(0);
            assertThat(route.getFilters()).anySatisfy(filter -> {
                assertThat(filter.getName()).isEqualTo("RewritePath");
                assertThat(filter.getArgs().values()).anyMatch(value -> value.contains("/api/" + service + "-service/"));
            });
            assertThat(route.getFilters()).anySatisfy(filter -> assertThat(filter.getName()).isEqualTo("CircuitBreaker"));
        }
    }

    @Test
    void prioritizesShipmentCustomerServicesBeforeTheGeneralCustomerRoute() {
        var routesById = routeDefinitionLocator.getRouteDefinitions().collectList().block().stream()
                .collect(Collectors.toMap(RouteDefinition::getId, Function.identity()));

        assertThat(routesById.get("shipment-customer-services").getOrder())
                .isLessThan(routesById.get("customer-service").getOrder());
    }

    @Test
    void supplierRoutesPrecedeTheCatalogueAndDefaultToTheCurrentService() {
        var routes = routeDefinitionLocator.getRouteDefinitions().collectList().block().stream()
                .collect(Collectors.toMap(RouteDefinition::getId, Function.identity()));
        var supplier = routes.get("supplier-service-catalog-alias");
        assertThat(supplier.getOrder()).isLessThan(routes.get("catalog-service-explicit").getOrder());
        assertThat(supplier.getUri()).isEqualTo(routes.get("catalog-service").getUri());
        for (String id : java.util.List.of("supplier-service-explicit", "supplier-service-carriers-explicit",
                "supplier-service-catalog-alias", "supplier-service-legacy")) {
            assertThat(routes.get(id).getUri()).isEqualTo(routes.get("catalog-service").getUri());
        }
    }

    @Test
    void explicitCarrierAliasRewritesToAControllerAvailableOnBothSidesOfTheCutover() {
        var route = routeDefinitionLocator.getRouteDefinitions()
                .filter(r -> r.getId().equals("supplier-service-carriers-explicit"))
                .single().block();
        assertThat(route).isNotNull();
        assertThat(route.getPredicates()).anySatisfy(predicate -> {
            assertThat(predicate.getName()).isEqualTo("Path");
            assertThat(predicate.getArgs().values()).contains("/api/supplier-service/carriers/**");
        });
        var rewrite = route.getFilters().stream()
                .filter(filter -> filter.getName().equals("RewritePath")).findFirst().orElseThrow();
        var args = rewrite.getArgs();
        var regex = args.get("_genkey_0");
        var replacement = args.get("_genkey_1");
        assertThat("/api/supplier-service/carriers".replaceAll(regex, replacement))
                .isEqualTo("/api/operational-services/carriers");
        assertThat("/api/supplier-service/carriers/123".replaceAll(regex, replacement))
                .isEqualTo("/api/operational-services/carriers/123");
    }

    @Test
    void feeCompatibilityRoutesPrecedeCatalogueAndDefaultToTheCurrentService() {
        var routes = routeDefinitionLocator.getRouteDefinitions().collectList().block().stream()
                .collect(Collectors.toMap(RouteDefinition::getId, Function.identity()));
        for (String id : java.util.List.of("fee-service-catalog-alias", "fee-service-legacy")) {
            var route = routes.get(id);
            assertThat(route.getOrder()).isLessThan(routes.get("catalog-service").getOrder());
            assertThat(route.getUri()).isEqualTo(routes.get("catalog-service").getUri());
        }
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
