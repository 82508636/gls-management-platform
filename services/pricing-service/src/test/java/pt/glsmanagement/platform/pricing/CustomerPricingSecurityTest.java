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
@WebMvcTest(CustomerPricingController.class)
@Import(SecurityConfig.class)
class CustomerPricingSecurityTest {
 @Autowired MockMvc mvc;
 @MockitoBean CustomerPricing assignments;
 @MockitoBean ServicePrices prices;
 @MockitoBean JwtDecoder jwtDecoder;
 private final UUID id=UUID.randomUUID();
 @Test @WithMockUser(roles="OPERATOR") void cargoPreviewUsesPathCustomerAndRejectsFractionalQuantity()throws Exception {
  var body="{\"customerId\":\""+UUID.randomUUID()+"\",\"routeCode\":\"S\",\"country\":\"PT\",\"postalCode\":\"4620-675\",\"shipmentDate\":\"2026-10-14\",\"actualWeightKg\":1,\"parcelCount\":1,\"pieces\":[{\"quantity\":1,\"weightKg\":1,\"lengthCm\":42,\"widthCm\":30,\"heightCm\":6}]}";
  mvc.perform(post("/api/pricing/customers/{id}/quote",id).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
  verify(prices).quote(argThat(input->input.customerId().equals(id)&&input.pieces().getFirst().lengthCm().intValue()==42));
  clearInvocations(prices);
  mvc.perform(post("/api/pricing/customers/{id}/quote",id).contentType(MediaType.APPLICATION_JSON).content(body.replace("\"quantity\":1","\"quantity\":1.5"))).andExpect(status().isBadRequest());
  verifyNoInteractions(prices);
 }
 @Test void anonymousCannotReadAssignment()throws Exception{mvc.perform(get("/api/pricing/customers/{id}/plan",id)).andExpect(status().isUnauthorized());}
 @Test @WithMockUser(roles="OPERATOR") void operatorCanReadButCannotReassign()throws Exception{
  mvc.perform(get("/api/pricing/customers/{id}/plan",id)).andExpect(status().isOk());
  mvc.perform(put("/api/pricing/customers/{id}/plan",id).contentType(MediaType.APPLICATION_JSON).content("{\"planId\":null,\"revision\":0}")).andExpect(status().isForbidden());
  verify(assignments,never()).assign(any(),any(),anyLong(),any());
 }
 @Test void adminCanExplicitlyRemoveAssignment()throws Exception{
  mvc.perform(put("/api/pricing/customers/{id}/plan",id).with(jwt().authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")))
    .contentType(MediaType.APPLICATION_JSON).content("{\"planId\":null,\"revision\":3}")).andExpect(status().isOk());
  verify(assignments).assign(eq(id),isNull(),eq(3L),anyString());
 }
 @Test @WithMockUser(roles="FRONT_DESK") void missingTableIsExplicit()throws Exception{
  when(prices.options(eq(id),any(),any(),any())).thenThrow(PricingException.customerPlanMissing());
  mvc.perform(get("/api/pricing/customers/{id}/services",id).param("shipmentDate","2026-10-12").param("country","PT").param("postalCode","1000-001"))
    .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("não tem tabela")));
 }
 @Test @WithMockUser(roles="OPERATOR") void previewIsAnUncachedRead()throws Exception{
  mvc.perform(get("/api/pricing/customers/{id}/quote",id).param("routeCode","PT").param("country","PT").param("postalCode","1000-001")
    .param("shipmentDate","2026-10-12").param("actualWeightKg","2"))
    .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
  verify(prices).quote(argThat(input->input.customerId().equals(id)&&input.planId()==null));
 }
}
