package pt.glsmanagement.platform.entity;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RecipientReferenceController.class)
@Import(SecurityConfig.class)
class RecipientReferenceSecurityTest {
    @Autowired MockMvc mockMvc;
    @MockitoBean RecipientRegistrationService service;
    @MockitoBean JwtDecoder jwtDecoder;

    @Test
    void onlyOperationalRolesCanRegisterShipmentRecipients() throws Exception {
        var request = """
                {"designation":"Destino","address":"Rua 1","postalCode":"4700-000",
                 "locality":"Braga","country":"PT"}
                """;
        mockMvc.perform(post("/internal/v1/recipients/register")
                        .contentType("application/json").content(request))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/internal/v1/recipients/register").with(jwtWithRole("ACCOUNTING"))
                        .contentType("application/json").content(request))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/internal/v1/recipients/register").with(jwtWithRole("OPERATOR"))
                        .contentType("application/json").content(request))
                .andExpect(status().isOk());
    }

    private static SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor jwtWithRole(String role) {
        return jwt().jwt(value -> value.claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
