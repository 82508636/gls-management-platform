package pt.glsmanagement.platform.pricing;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.glsmanagement.platform.security.SecurityConfig;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;
@WebMvcTest(CustomerPriceCustomizationController.class) @Import(SecurityConfig.class)
class CustomerPriceCustomizationSecurityTest {
 @Autowired MockMvc mvc; @MockitoBean CustomerPriceCustomization service; @MockitoBean JwtDecoder decoder;
 String path="/api/pricing/customers/"+UUID.randomUUID()+"/custom-prices/G";
 String body="{\"planId\":\""+UUID.randomUUID()+"\",\"assignmentRevision\":1,\"grid\":{\"revision\":0,\"rows\":[{\"weight\":1,\"prices\":{}}],\"extraPrices\":{},\"extraStepKg\":1}}";
 @Test void requiresAdmin()throws Exception{
  mvc.perform(put(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
  mvc.perform(put(path).with(jwt().authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_OPERATOR"))).contentType("application/json").content(body)).andExpect(status().isForbidden());
  verifyNoInteractions(service);
 }
 @Test void adminCanSaveAndActorComesFromToken()throws Exception{
  mvc.perform(put(path).with(jwt().jwt(j->j.subject("trusted-admin")).authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"))).contentType("application/json").content(body)).andExpect(status().isOk());
  verify(service).save(any(),eq("G"),any(),eq("trusted-admin"));
 }
 @Test void rejectsInvalidWeightBeforeSaving()throws Exception{
  mvc.perform(put(path).with(jwt().authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"))).contentType("application/json").content(body.replace("\"weight\":1","\"weight\":-1"))).andExpect(status().isBadRequest());verifyNoInteractions(service);
 }
}
