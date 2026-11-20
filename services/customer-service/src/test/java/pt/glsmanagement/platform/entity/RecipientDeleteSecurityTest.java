package pt.glsmanagement.platform.entity;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.glsmanagement.platform.security.SecurityConfig;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RecipientController.class)
@Import(SecurityConfig.class)
class RecipientDeleteSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean RecipientRegistrationService service;
    @MockitoBean JwtDecoder decoder;
    @Test void onlyAdminCanDelete() throws Exception {
        var id=UUID.randomUUID();var path="/api/recipients/"+id;
        mvc.perform(delete(path)).andExpect(status().isUnauthorized());
        for(var role: new String[]{"OPERATOR","ACCOUNTING","FRONT_DESK","CUSTOMER","DRIVER"})
            mvc.perform(delete(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role)))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
        mvc.perform(delete(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))).andExpect(status().isNoContent());
        verify(service).delete(id);
    }
}
