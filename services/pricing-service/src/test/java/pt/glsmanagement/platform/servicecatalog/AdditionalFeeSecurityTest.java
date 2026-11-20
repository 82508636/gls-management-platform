package pt.glsmanagement.platform.servicecatalog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.glsmanagement.platform.security.SecurityConfig;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdditionalFeeController.class) @Import(SecurityConfig.class)
@TestPropertySource(properties="LTFT_PRICING_OWN_FEES_ENABLED=true")
class AdditionalFeeSecurityTest {
 @Autowired MockMvc mvc; @MockitoBean AdditionalFeeService fees; @MockitoBean JwtDecoder jwt;
 @Test void anonymousCannotRead() throws Exception {mvc.perform(get("/api/pricing/additional-fees")).andExpect(status().isUnauthorized());}
 @Test @WithMockUser(roles="OPERATOR") void operatorCanReadButCannotWrite() throws Exception {
  mvc.perform(get("/api/pricing/additional-fees")).andExpect(status().isOk());
  mvc.perform(post("/api/pricing/additional-fees").contentType("application/json").content("{}")) .andExpect(status().isForbidden());
 }
 @Test @WithMockUser(roles="ADMIN") void adminReachesValidation() throws Exception {
  mvc.perform(post("/api/pricing/additional-fees").contentType("application/json").content("{}")) .andExpect(status().isBadRequest());
 }
 @Test void legacyAliasRejectsAnonymous() throws Exception {
  mvc.perform(get("/api/additional-fees")).andExpect(status().isUnauthorized());
 }
 @Test @WithMockUser(roles="OPERATOR") void legacyAliasPreservesReadAndWritePermissions() throws Exception {
  mvc.perform(get("/api/additional-fees")).andExpect(status().isOk());
  mvc.perform(post("/api/additional-fees").contentType("application/json").content("{}")) .andExpect(status().isForbidden());
 }
 @Test @WithMockUser(roles="ADMIN") void legacyAliasPermitsAdminToReachValidation() throws Exception {
  mvc.perform(post("/api/additional-fees").contentType("application/json").content("{}")) .andExpect(status().isBadRequest());
 }
}
