package pt.glsmanagement.platform.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers=LegacySupplierProtection.LegacyReservationEndpoint.class,
        properties="ltft.catalog.freeze-supplier-writes=true")
@Import({SecurityConfig.class, LegacySupplierProtection.class})
class LegacySupplierProtectionTest {
    @Autowired MockMvc mvc;
    @MockitoBean JdbcTemplate jdbc;
    @MockitoBean JwtDecoder jwtDecoder;
    private static final String KEY="test-operation-00001";

    @Test void lookupRequiresAuthorisedUserAndNeverReturnsStoredBody() throws Exception {
        mvc.perform(get("/internal/legacy-supplier-reservation").header("X-Legacy-Operation-Key",KEY)).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/legacy-supplier-reservation").header("X-Legacy-Operation-Key",KEY)
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OPERATOR")))).andExpect(status().isForbidden());
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),any(),any())).thenReturn(true);
        mvc.perform(get("/internal/legacy-supplier-reservation").header("X-Legacy-Operation-Key",KEY)
                .with(jwt().jwt(j->j.issuer("http://issuer.test").subject("admin")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reserved").value(true)).andExpect(header().string("Cache-Control","no-store"));
        verify(jdbc).queryForObject(contains("SELECT EXISTS"),eq(Boolean.class),any(),eq(KEY));
    }
    @Test void oldSupplierMutationsAreFrozenEvenWhenAuthorised() throws Exception {
        mvc.perform(post("/api/suppliers").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isServiceUnavailable()).andExpect(header().string("X-Operation-State","UNAVAILABLE"));
    }
}
