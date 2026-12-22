package pt.glsmanagement.identity.domain;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.glsmanagement.identity.security.SecurityConfig;
import java.util.List;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OwnCollaboratorController.class)
@Import(SecurityConfig.class)
class OwnCollaboratorSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean CollaboratorAccountRepository accounts;
    @MockitoBean IdentityAccessControl access;
    @MockitoBean JwtDecoder decoder;
    @Test void onlyDriverCanRequestOwnLink() throws Exception {
        String path="/internal/v1/identity-service/collaborators/self";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        for(String role:List.of("ADMIN","OPERATOR","ACCOUNTING","CUSTOMER","FRONT_DESK"))
            mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role)))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_DRIVER")))).andExpect(status().isForbidden());
    }
}
