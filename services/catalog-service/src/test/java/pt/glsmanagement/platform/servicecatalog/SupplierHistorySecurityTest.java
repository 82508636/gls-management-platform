package pt.glsmanagement.platform.servicecatalog;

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
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SupplierHistoryController.class) @Import(SecurityConfig.class)
class SupplierHistorySecurityTest {
 @Autowired MockMvc mvc; @MockitoBean JdbcTemplate db; @MockitoBean SupplierService suppliers; @MockitoBean JwtDecoder decoder;
 @Test void adminOnly()throws Exception{var path="/api/suppliers/00000000-0000-0000-0000-000000000001/history";mvc.perform(get(path)).andExpect(status().isUnauthorized());for(var role:java.util.List.of("ACCOUNTING","OPERATOR","FRONT_DESK"))mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role)))).andExpect(status().isForbidden());mvc.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))).andExpect(status().isOk());}
 @Test void masksDigits(){assertThat(SupplierHistoryController.mask("123456789")).isEqualTo("••••••••9");}
 @Test void nestedChangesExposeOnlyMaskedValues()throws Exception{var mapper=new com.fasterxml.jackson.databind.ObjectMapper();var changes=new java.util.ArrayList<SupplierHistoryController.Change>();SupplierHistoryController.flatten("",mapper.readTree("{\"billingAddress\":{\"postalCode\":\"123456789\"}}"),mapper.readTree("{\"billingAddress\":{\"postalCode\":\"987654321\"}}"),changes);assertThat(changes).hasSize(1);assertThat(changes.getFirst().field()).isEqualTo("billingAddress.postalCode");assertThat(changes.getFirst().before()).isEqualTo("••••••••9");assertThat(changes.getFirst().after()).isEqualTo("••••••••1");}
}
