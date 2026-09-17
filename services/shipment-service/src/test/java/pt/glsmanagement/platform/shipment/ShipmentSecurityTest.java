package pt.glsmanagement.platform.shipment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.glsmanagement.platform.security.SecurityConfig;

import java.util.List;
import java.util.Map;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ShipmentController.class)
@Import(SecurityConfig.class)
class ShipmentSecurityTest {
    @Autowired MockMvc mockMvc;
    @MockitoBean ShipmentService shipmentService;
    @MockitoBean JwtDecoder jwtDecoder;

    @Test
    void rejectsAnonymousAccess() throws Exception {
        mockMvc.perform(get("/api/shipments")).andExpect(status().isUnauthorized());
    }

    @Test
    void permitsReadRolesForGetAndHead() throws Exception {
        mockMvc.perform(get("/api/shipments").with(jwtWithRole("ACCOUNTING")))
                .andExpect(status().isOk());
        mockMvc.perform(head("/api/shipments").with(jwtWithRole("FRONT_DESK")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/shipments").with(jwtWithRole("CUSTOMER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void permitsOperationalWritesButRejectsAccounting() throws Exception {
        var request = validShipmentJson();
        mockMvc.perform(post("/api/shipments").with(jwtWithRole("OPERATOR"))
                        .contentType("application/json").content(request))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/shipments").with(jwtWithRole("ACCOUNTING"))
                        .contentType("application/json").content(request))
                .andExpect(status().isForbidden());
    }

    private static SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor jwtWithRole(String role) {
        return jwt().jwt(value -> value.claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private static String validShipmentJson() {
        return """
                {
                  "customerId":"00000000-0000-0000-0000-000000000001",
                  "pricingPlanId":"00000000-0000-0000-0000-000000000002",
                  "routeCode":"PT-CONT",
                  "shipmentDate":"2026-09-08",
                  "parcelCount":1,
                  "actualWeightKg":2.5,
                  "recipient":{
                    "designation":"Destino",
                    "address":"Rua 1",
                    "postalCode":"4700-000",
                    "locality":"Braga",
                    "country":"PT"
                  },
                  "paymentStatus":"PENDING"
                }
                """;
    }
}
