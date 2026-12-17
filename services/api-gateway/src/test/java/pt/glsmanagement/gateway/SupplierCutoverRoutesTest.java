package pt.glsmanagement.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Verifies routing configuration without contacting either service or a database. */
@SpringBootTest(properties = {
        "SUPPLIER_SERVICE_URL=http://supplier-isolated:8088",
        "CATALOG_SERVICE_URL=http://catalog-isolated:8085"
})
class SupplierCutoverRoutesTest {
    @MockitoBean ReactiveJwtDecoder jwtDecoder;
    @Autowired RouteDefinitionLocator routeDefinitionLocator;

    @Test
    void cutoverMovesEverySupplierAliasToTheSameDestination() {
        var routes = routeDefinitionLocator.getRouteDefinitions().collectList().block().stream()
                .collect(Collectors.toMap(RouteDefinition::getId, Function.identity()));
        for (String id : List.of("supplier-service-explicit", "supplier-service-carriers-explicit",
                "supplier-service-catalog-alias", "supplier-service-legacy")) {
            assertThat(routes.get(id).getUri()).isEqualTo(URI.create("http://supplier-isolated:8088"));
            assertThat(routes.get(id).getOrder()).isLessThan(routes.get("catalog-service-explicit").getOrder());
        }
        assertThat(routes.get("catalog-service").getUri()).isEqualTo(URI.create("http://catalog-isolated:8085"));
    }
}
