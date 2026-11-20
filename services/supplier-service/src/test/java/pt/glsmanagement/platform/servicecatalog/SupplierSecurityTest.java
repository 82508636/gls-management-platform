package pt.glsmanagement.platform.servicecatalog;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.glsmanagement.platform.security.SecurityConfig;
import java.util.List;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pt.glsmanagement.platform.security.SecurityTestJwt.jwtWithRole;

@WebMvcTest(SupplierController.class) @Import(SecurityConfig.class)
class SupplierSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean SupplierService service;
    @MockitoBean JwtDecoder decoder;
    @Test void bankingDataIsRestrictedIncludingHead() throws Exception {
        for(var path:List.of("/api/suppliers","/api/suppliers/categories")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            for(var role:List.of("CUSTOMER","DRIVER","OPERATOR","FRONT_DESK")) {
                mvc.perform(get(path).with(jwtWithRole(role))).andExpect(status().isForbidden());
                mvc.perform(head(path).with(jwtWithRole(role))).andExpect(status().isForbidden());
            }
            for(var role:List.of("ADMIN","ACCOUNTING")) {
                mvc.perform(get(path).with(jwtWithRole(role))).andExpect(status().isOk());
                mvc.perform(head(path).with(jwtWithRole(role))).andExpect(status().isOk());
            }
        }
    }
    @Test void onlyAdminMayWriteAndInvalidBodiesAreRejected() throws Exception {
        for(var path:List.of("/api/suppliers","/api/suppliers/categories")) {
            for(var role:List.of("ACCOUNTING","OPERATOR","FRONT_DESK","CUSTOMER","DRIVER")) {
                mvc.perform(post(path).with(jwtWithRole(role)).contentType(MediaType.APPLICATION_JSON).content("{}")) .andExpect(status().isForbidden());
                mvc.perform(put(path+"/00000000-0000-0000-0000-000000000001").with(jwtWithRole(role)).contentType(MediaType.APPLICATION_JSON).content("{}")) .andExpect(status().isForbidden());
            }
            mvc.perform(post(path).with(jwtWithRole("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{}")) .andExpect(status().isBadRequest());
        }
    }
}
