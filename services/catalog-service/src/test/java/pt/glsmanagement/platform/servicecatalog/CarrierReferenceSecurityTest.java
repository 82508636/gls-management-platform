package pt.glsmanagement.platform.servicecatalog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.glsmanagement.platform.security.SecurityConfig;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;
import java.util.List;
@WebMvcTest(CarrierReferenceController.class)
@Import({SecurityConfig.class,SupplierCarrierLookup.class})
class CarrierReferenceSecurityTest {
 @Autowired MockMvc mvc;
 @MockitoBean SupplierRepository suppliers;
 @MockitoBean JwtDecoder decoder;
 @Test void anonymousCannotRead()throws Exception{mvc.perform(get("/api/operational-services/carriers")).andExpect(status().isUnauthorized());verifyNoInteractions(suppliers);}
 @Test @WithMockUser(roles="CUSTOMER") void customerCannotRead()throws Exception{mvc.perform(get("/api/operational-services/carriers")).andExpect(status().isForbidden());verifyNoInteractions(suppliers);}
 @Test @WithMockUser(roles="OPERATOR") void operatorGetsOnlyMinimalActiveCarrierReference()throws Exception{
  var active=new SupplierRecord();active.id=java.util.UUID.randomUUID();active.data=mock(SupplierDtos.Request.class);when(active.data.active()).thenReturn(true);when(active.data.carrier()).thenReturn(true);when(active.data.shortName()).thenReturn("Transportador");
  var off=new SupplierRecord();off.id=java.util.UUID.randomUUID();off.data=mock(SupplierDtos.Request.class);
  when(suppliers.findAllByOrderByCodeAsc()).thenReturn(List.of(active,off));
  mvc.perform(get("/api/operational-services/carriers")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].designation").value("Transportador")).andExpect(jsonPath("$[0].data").doesNotExist());
  mvc.perform(get("/api/suppliers")).andExpect(status().isForbidden());
 }
 @Test @WithMockUser(roles="OPERATOR") void unavailableSupplierDoesNotAppearAsInvalidOrSuccess()throws Exception{
  var id=java.util.UUID.randomUUID();when(suppliers.findById(id)).thenThrow(new SupplierCarrierUnavailableException());
  mvc.perform(get("/api/operational-services/carriers/"+id)).andExpect(status().isServiceUnavailable());
 }
}
