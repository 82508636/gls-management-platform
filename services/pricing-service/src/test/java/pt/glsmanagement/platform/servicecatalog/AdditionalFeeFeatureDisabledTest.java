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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdditionalFeeController.class) @Import(SecurityConfig.class)
@TestPropertySource(properties="LTFT_PRICING_OWN_FEES_ENABLED=false")
class AdditionalFeeFeatureDisabledTest {
 @Autowired MockMvc mvc; @MockitoBean AdditionalFeeService fees; @MockitoBean JwtDecoder jwt;
 @Test @WithMockUser(roles="ADMIN") void cannotReachNewStoreBeforeCutover() throws Exception {
  mvc.perform(get("/api/pricing/additional-fees")).andExpect(status().isNotFound());
  mvc.perform(get("/api/additional-fees")).andExpect(status().isNotFound());
 }
}
