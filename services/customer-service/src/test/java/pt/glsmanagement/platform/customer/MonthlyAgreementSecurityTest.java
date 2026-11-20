package pt.glsmanagement.platform.customer;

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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MonthlyAgreementController.class) @Import(SecurityConfig.class)
class MonthlyAgreementSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean JdbcTemplate db;
    @MockitoBean JwtDecoder decoder;
    final String path="/api/customers/00000000-0000-0000-0000-000000000001/monthly-agreements";
    @Test void financialRolesOnly() throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        for(var role:java.util.List.of("OPERATOR","FRONT_DESK","CUSTOMER","DRIVER")){
            var user=jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role));
            mvc.perform(get(path).with(user)).andExpect(status().isForbidden());
            mvc.perform(post(path).with(user).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        }
        for(var role:java.util.List.of("ADMIN","ACCOUNTING"))
            mvc.perform(post(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role))).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
    }
}
