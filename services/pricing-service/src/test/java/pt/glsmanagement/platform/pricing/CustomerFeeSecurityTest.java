package pt.glsmanagement.platform.pricing;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CustomerFeeController.class) @Import(SecurityConfig.class)
class CustomerFeeSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean CustomerFeeService service;
    @MockitoBean JwtDecoder decoder;
    private final String path="/api/pricing/customers/"+UUID.randomUUID()+"/fees/"+UUID.randomUUID();
    private final String body="{\"revision\":0,\"feeVersion\":1,\"entries\":[]}";
    @Test void writesRequireAdminAndRecordTokenActor() throws Exception {
        mvc.perform(put(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        for(var role:java.util.List.of("OPERATOR","FRONT_DESK","ACCOUNTING"))
            mvc.perform(put(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role))).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(put(path).with(jwt().jwt(j->j.subject("admin-test")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))).contentType("application/json").content(body)).andExpect(status().isOk());
        verify(service).save(any(),any(),any(),eq("admin-test"));
    }
}
