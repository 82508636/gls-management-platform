package pt.glsmanagement.workforce.collaborator;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.glsmanagement.workforce.security.SecurityConfig;
import java.util.List;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CollaboratorController.class) @Import(SecurityConfig.class)
class CollaboratorSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean CollaboratorService service;
    @MockitoBean JwtDecoder decoder;
    static SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor jwt(String role){return SecurityMockMvcRequestPostProcessors.jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role));}
    @Test void getHeadPostRequireAdmin() throws Exception {
        mvc.perform(get("/api/collaborators")).andExpect(status().isUnauthorized());
        for(var role:List.of("OPERATOR","ACCOUNTING","FRONT_DESK","CUSTOMER","DRIVER")){
            mvc.perform(get("/api/collaborators").with(jwt(role))).andExpect(status().isForbidden());
            mvc.perform(head("/api/collaborators").with(jwt(role))).andExpect(status().isForbidden());
            mvc.perform(put("/api/collaborators/"+java.util.UUID.randomUUID()+"/personal-data").with(jwt(role)).contentType("application/json").content("{}")).andExpect(status().isForbidden());
            mvc.perform(post("/api/collaborators").with(jwt(role)).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/collaborators").with(jwt("ADMIN"))).andExpect(status().isOk());
        mvc.perform(head("/api/collaborators").with(jwt("ADMIN"))).andExpect(status().isOk());
    }
    @Test void invalidPayloadReturnsSafeErrorAndValidPayloadIsAccepted() throws Exception {
        mvc.perform(post("/api/collaborators").with(jwt("ADMIN")).contentType("application/json").content("{\"details\":{\"notes\":\"private-data\"}}"))
            .andExpect(status().isBadRequest()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-data"))));
        mvc.perform(post("/api/collaborators").with(jwt("ADMIN")).contentType("application/json").content("{\"fullName\":\"Ana\",\"accountProfileId\":\"DRIVER\",\"agency\":\"LTFT\",\"active\":true,\"details\":{}}"))
            .andExpect(status().isCreated());
    }
}
