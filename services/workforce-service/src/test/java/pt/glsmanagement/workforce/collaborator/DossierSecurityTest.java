package pt.glsmanagement.workforce.collaborator;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.glsmanagement.workforce.security.SecurityConfig;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pt.glsmanagement.workforce.collaborator.CollaboratorSecurityTest.jwt;

@WebMvcTest(DossierController.class) @Import(SecurityConfig.class)
class DossierSecurityTest {
 @Autowired MockMvc mvc;@MockitoBean DossierService service;@MockitoBean JwtDecoder decoder;
 final String path="/api/collaborators/"+UUID.randomUUID();
 @Test void protectsSensitiveDataAndDocumentsForEveryNonAdmin() throws Exception {
  mvc.perform(get(path+"/dossier")).andExpect(status().isUnauthorized());
  for(String role:List.of("DRIVER","OPERATOR","ACCOUNTING","CUSTOMER","FRONT_DESK")){
   mvc.perform(get(path+"/dossier").with(jwt(role))).andExpect(status().isForbidden());
   mvc.perform(put(path+"/dossier").with(jwt(role)).contentType("application/json").content("{}")).andExpect(status().isForbidden());
   mvc.perform(get(path+"/documents").with(jwt(role))).andExpect(status().isForbidden());
   mvc.perform(get(path+"/documents/"+UUID.randomUUID()).with(jwt(role))).andExpect(status().isForbidden());
   mvc.perform(delete(path+"/documents/"+UUID.randomUUID()).with(jwt(role))).andExpect(status().isForbidden());
  }verifyNoInteractions(service);
 }
 @Test void adminCanReadAndInvalidPayloadDoesNotReachService() throws Exception {
  when(service.get(any())).thenReturn(DossierData.empty());mvc.perform(get(path+"/dossier").with(jwt("ADMIN"))).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0));
  mvc.perform(put(path+"/dossier").with(jwt("ADMIN")).contentType("application/json").content("{\"salary\":null}")).andExpect(status().isBadRequest());verify(service,never()).save(any(),any(),any());
 }
 @Test void downloadsAreAttachmentsWithoutBrowserCaching() throws Exception {
  when(service.download(any(),any())).thenReturn(new DossierService.Download("%PDF-1.7".getBytes(),"application/pdf"));
  mvc.perform(get(path+"/documents/"+UUID.randomUUID()).with(jwt("ADMIN"))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff")).andExpect(header().string("Content-Disposition",org.hamcrest.Matchers.startsWith("attachment;")));
 }
}
