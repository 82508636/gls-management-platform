package pt.glsmanagement.platform.servicecatalog;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import pt.glsmanagement.platform.security.SecurityConfig;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pt.glsmanagement.platform.security.SecurityTestJwt.jwtWithRole;

@WebMvcTest(AdditionalFeeController.class)
@Import(SecurityConfig.class)
class AdditionalFeeSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean AdditionalFeeService service;
    @MockitoBean JwtDecoder decoder;
    @Test void readAndHeadPermissionsMatchExistingCatalogues() throws Exception {
        when(service.list()).thenReturn(List.of());
        mvc.perform(get("/api/additional-fees")).andExpect(status().isUnauthorized());
        for(var role:List.of("DRIVER","CUSTOMER")) {
            mvc.perform(get("/api/additional-fees").with(jwtWithRole(role))).andExpect(status().isForbidden());
            mvc.perform(head("/api/additional-fees").with(jwtWithRole(role))).andExpect(status().isForbidden());
        }
        for(var role:List.of("ADMIN","OPERATOR","ACCOUNTING","FRONT_DESK")) {
            mvc.perform(get("/api/additional-fees").with(jwtWithRole(role))).andExpect(status().isOk());
            mvc.perform(head("/api/additional-fees").with(jwtWithRole(role))).andExpect(status().isOk());
        }
    }
    @Test void onlyAdminsCanCreateAndUpdate() throws Exception {
        for(var role:List.of("OPERATOR","ACCOUNTING","FRONT_DESK","CUSTOMER","DRIVER")) {
            mvc.perform(post("/api/additional-fees").with(jwtWithRole(role)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
            mvc.perform(put("/api/additional-fees/00000000-0000-0000-0000-000000000001").with(jwtWithRole(role)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/additional-fees").with(jwtWithRole("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        var body=mapper.writeValueAsString(AdditionalFeeServiceTest.request(List.of(AdditionalFeeServiceTest.rule(null,null,null)),List.of(),null));
        mvc.perform(post("/api/additional-fees").with(jwtWithRole("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }
}
