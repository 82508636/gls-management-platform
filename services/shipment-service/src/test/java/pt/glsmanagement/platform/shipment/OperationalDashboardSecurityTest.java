package pt.glsmanagement.platform.shipment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.glsmanagement.platform.security.SecurityConfig;
import java.util.List;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({ShipmentIncidentController.class,PickupTaskController.class})
@Import(SecurityConfig.class)
class OperationalDashboardSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean JdbcTemplate db;
    @MockitoBean JwtDecoder decoder;
    @Test void incidentsAreReadOnlyForInternalNonDrivers() throws Exception {
        mvc.perform(get("/api/shipments/incidents")).andExpect(status().isUnauthorized());
        for(String role:List.of("ADMIN","OPERATOR","ACCOUNTING","FRONT_DESK"))
            mvc.perform(get("/api/shipments/incidents").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role)))).andExpect(status().isOk());
        for(String role:List.of("DRIVER","CUSTOMER"))
            mvc.perform(get("/api/shipments/incidents").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/shipments/incidents").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_DRIVER"),new SimpleGrantedAuthority("ROLE_ADMIN")))).andExpect(status().isForbidden());
        mvc.perform(post("/api/shipments/incidents").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))).andExpect(status().isForbidden());
    }
    @Test void driverActionsAreNotAvailableToOtherRoles() throws Exception {
        String path="/api/shipments/tasks/00000000-0000-0000-0000-000000000001/accept";
        for(String role:List.of("ADMIN","OPERATOR","ACCOUNTING","FRONT_DESK","CUSTOMER"))
            mvc.perform(post(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role))).contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
        mvc.perform(post(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_DRIVER"))).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/shipments/tasks/driver").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))).andExpect(status().isForbidden());
    }
}
