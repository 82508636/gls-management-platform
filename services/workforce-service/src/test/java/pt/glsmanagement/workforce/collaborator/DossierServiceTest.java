package pt.glsmanagement.workforce.collaborator;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class DossierServiceTest {
 final JdbcTemplate db=mock(JdbcTemplate.class);
 final CollaboratorRepository collaborators=mock(CollaboratorRepository.class);
 final DossierService service=new DossierService(db,new ObjectMapper().findAndRegisterModules(),collaborators);
 final UUID id=UUID.randomUUID();
 @Test void rejectsUnknownCollaboratorWithoutTouchingDossierStorage(){assertEquals(404,assertThrows(ResponseStatusException.class,()->service.get(id)).getStatusCode().value());verifyNoInteractions(db);}
 @Test void rejectsStaleVersionBeforeUpdate(){when(collaborators.existsById(id)).thenReturn(true);when(db.queryForObject(anyString(),eq(Long.class),eq(id))).thenReturn(2L);assertEquals(409,assertThrows(ResponseStatusException.class,()->service.save(id,DossierData.empty(),"admin")).getStatusCode().value());verify(db,never()).update(startsWith("update collaborator_dossiers"),any(),any(),any(),any());}
 @Test void acceptedVersionIsIncremented(){when(collaborators.existsById(id)).thenReturn(true);when(db.queryForObject(anyString(),eq(Long.class),eq(id))).thenReturn(0L);assertEquals(1,service.save(id,DossierData.empty(),"admin").version());verify(db).update(startsWith("update collaborator_dossiers"),eq(1L),any(),eq("admin"),eq(id));}
 @Test void limitsFileSizeBeforeWriting(){when(collaborators.existsById(id)).thenReturn(true);assertEquals(413,assertThrows(ResponseStatusException.class,()->service.upload(id,"Test","OTHER",new byte[1048577],"admin")).getStatusCode().value());verifyNoInteractions(db);}
}
