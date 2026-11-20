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

@WebMvcTest({ShipmentController.class,CollectionController.class})
@Import(SecurityConfig.class)
class ShipmentSecurityTest {
    @Test void editingFrequentRecipientsRequiresOperationalPermissions() throws Exception {
        var path="/api/shipments/customer/00000000-0000-0000-0000-000000000001/recipients/"+"a".repeat(64);
        var body="{\"designation\":\"Destino\",\"address\":\"Rua\",\"postalCode\":\"4620-675\",\"locality\":\"Lousada\",\"country\":\"PT\",\"hidden\":false,\"revision\":0}";
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        for(var role:List.of("ACCOUNTING","CUSTOMER","DRIVER"))mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path).with(jwtWithRole(role)).contentType("application/json").content(body)).andExpect(status().isForbidden());
    }
    @Test void recipientAddressesRequireAuthorisedRoles() throws Exception {
        var path="/api/shipments/customer/00000000-0000-0000-0000-000000000001/recipients";
        mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        for(var role:List.of("ADMIN","OPERATOR","FRONT_DESK","ACCOUNTING"))
            mockMvc.perform(get(path).with(jwtWithRole(role))).andExpect(status().isOk());
        for(var role:List.of("CUSTOMER","DRIVER"))
            mockMvc.perform(get(path).with(jwtWithRole(role))).andExpect(status().isForbidden());
    }
    @Test void protectsEditingAndHistory() throws Exception {
        var path="/api/shipments/00000000-0000-0000-0000-000000000001";
        for(var role:List.of("ADMIN","OPERATOR","FRONT_DESK")){
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path).with(jwtWithRole(role))
                .header("Idempotency-Key","test-edit-00000001").contentType("application/json")
                .content("{\"revision\":0,\"shipment\":"+validShipmentJson()+"}")).andExpect(status().isOk());
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path+"/notes").with(jwtWithRole(role))
                .header("Idempotency-Key","test-notes-000001").contentType("application/json")
                .content("{\"revision\":0,\"internalNotes\":\"note\"}")).andExpect(status().isOk());
        }
        for(var role:List.of("ACCOUNTING","CUSTOMER","DRIVER"))
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path).with(jwtWithRole(role))
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(get(path+"/history").with(jwtWithRole("ACCOUNTING"))).andExpect(status().isOk());
        mockMvc.perform(get(path+"/history").with(jwtWithRole("CUSTOMER"))).andExpect(status().isForbidden());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path+"/notes").with(jwtWithRole("ADMIN"))
            .header("Idempotency-Key","test-notes-000001").contentType("application/json").content("{}")).andExpect(status().isBadRequest());
    }
    @Autowired MockMvc mockMvc;
    @MockitoBean ShipmentService shipmentService;
    @MockitoBean CustomerRecipientPreferences recipientPreferences;
    @MockitoBean CollectionService collectionService;
    @MockitoBean JwtDecoder jwtDecoder;

    @Test
    void rejectsAnonymousAccess() throws Exception {
        mockMvc.perform(get("/api/shipments")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/shipments/collections")).andExpect(status().isUnauthorized());
    }

    @Test void collectionPermissionsAndValidation() throws Exception {
        for(var role:List.of("CUSTOMER","DRIVER")){
            mockMvc.perform(get("/api/shipments/collections").with(jwtWithRole(role))).andExpect(status().isForbidden());
        }
        for(var role:List.of("ADMIN","OPERATOR","FRONT_DESK","ACCOUNTING")){
            mockMvc.perform(get("/api/shipments/collections").with(jwtWithRole(role))).andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/shipments/collections").with(jwtWithRole("ACCOUNTING")).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        for(var role:List.of("ADMIN","OPERATOR","FRONT_DESK")){
            mockMvc.perform(post("/api/shipments/collections").with(jwtWithRole(role)).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
            mockMvc.perform(post("/api/shipments/collections").with(jwtWithRole(role)).header("Idempotency-Key","collection-test-key").contentType("application/json").content(validShipmentJson())).andExpect(status().isCreated());
        }
        mockMvc.perform(post("/api/shipments/collections/00000000-0000-0000-0000-000000000001/status").with(jwtWithRole("OPERATOR")).contentType("application/json").content("{\"status\":\"COLLECTED\"}")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/shipments?minWeight=-1").with(jwtWithRole("ADMIN"))).andExpect(status().isBadRequest());
    }

    @Test
    void permitsReadRolesForGetAndHead() throws Exception {
        for(var role:List.of("ADMIN","OPERATOR","ACCOUNTING","FRONT_DESK"))
            mockMvc.perform(get("/api/shipments").with(jwtWithRole(role))).andExpect(status().isOk());
        mockMvc.perform(get("/api/shipments").with(jwtWithRole("DRIVER"))).andExpect(status().isForbidden());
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
        mockMvc.perform(post("/api/shipments/complete").with(jwtWithRole("OPERATOR"))
                        .header("Idempotency-Key","test-complete-000001").contentType("application/json").content(request))
                .andExpect(status().isCreated());
        for(var role:List.of("ACCOUNTING","CUSTOMER","DRIVER"))
            mockMvc.perform(post("/api/shipments/complete").with(jwtWithRole(role)).contentType("application/json").content(request))
                    .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/shipments/complete").with(jwtWithRole("OPERATOR")).contentType("application/json").content(request))
                .andExpect(status().isBadRequest());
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
