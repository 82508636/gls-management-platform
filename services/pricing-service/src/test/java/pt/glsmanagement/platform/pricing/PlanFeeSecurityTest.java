package pt.glsmanagement.platform.pricing;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.glsmanagement.platform.security.SecurityConfig;
import java.util.UUID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.mockito.Mockito.*;
@WebMvcTest(PlanFeeController.class)
@Import(SecurityConfig.class)
class PlanFeeSecurityTest {
 @Autowired MockMvc mvc;
 @MockitoBean ServicePrices prices;
 @MockitoBean JwtDecoder decoder;
 final UUID plan=UUID.randomUUID();
 @Test void anonymousCannotRead()throws Exception{mvc.perform(get("/api/pricing/plans/{id}/fee",plan)).andExpect(status().isUnauthorized());verifyNoInteractions(prices);}
 @Test @WithMockUser(roles="ACCOUNTING") void accountingCannotAssign()throws Exception{mvc.perform(put("/api/pricing/plans/{id}/fee",plan).contentType(MediaType.APPLICATION_JSON).content("{\"feeId\":null,\"validFrom\":\"2026-10-19\",\"revision\":0}")).andExpect(status().isForbidden());verifyNoInteractions(prices);}
 @Test void adminCanAssociate()throws Exception{mvc.perform(put("/api/pricing/plans/{id}/fee",plan).with(jwt().authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"))).contentType(MediaType.APPLICATION_JSON).content("{\"feeId\":null,\"validFrom\":\"2026-10-19\",\"revision\":0}")).andExpect(status().isOk());verify(prices).assignFee(eq(plan),any(),anyString());}
}
