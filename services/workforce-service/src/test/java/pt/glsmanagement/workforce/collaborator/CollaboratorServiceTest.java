package pt.glsmanagement.workforce.collaborator;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.*;
import org.springframework.web.server.ResponseStatusException;
import pt.glsmanagement.workforce.reference.CollaboratorReferenceLookup;
import jakarta.validation.Validation;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static pt.glsmanagement.workforce.collaborator.CollaboratorDtos.*;

class CollaboratorServiceTest {
    @Test void rejectsUnknownChoicesOnCreationAndPersonalUpdate(){
        validReferences();
        var c=Collaborator.create(request(Map.of()),1,"creator");
        when(repository.findForUpdate(c.id)).thenReturn(Optional.of(c));
        for(var key:List.of("gender","civilStatus","dependents","income","disability","academicDegree")){
            assertThatThrownBy(()->service.create(request(Map.of(key,"invalid-choice")),"editor")).isInstanceOf(ResponseStatusException.class);
            assertThatThrownBy(()->service.updatePersonal(c.id,new PersonalUpdate("Nome",c.updatedAt,Map.of(key,"invalid-choice")),"editor")).isInstanceOf(ResponseStatusException.class);
        }
        verify(repository,never()).saveAndFlush(any());
    }
    @Test void acceptsExistingChoicesAndUnspecifiedOptionalValues(){
        var details=new HashMap<>(Map.of("gender","Prefiro não indicar","civilStatus","União de facto","dependents","5+","income","Categoria A","disability","Não indicado","academicDegree","Mestrado"));
        assertThatCode(()->CollaboratorService.validateDetails(details)).doesNotThrowAnyException();
        details.replaceAll((key,value)->"");
        assertThatCode(()->CollaboratorService.validateDetails(details)).doesNotThrowAnyException();
    }
    final CollaboratorRepository repository=mock(CollaboratorRepository.class);
    final CollaboratorReferenceLookup references=mock(CollaboratorReferenceLookup.class);
    final CollaboratorService service=new CollaboratorService(repository,references);
    static Request request(Map<String,String> details){return new Request(" Ana   Teste ","DRIVER","2",Agency.LTFT,true,details);}
    void validReferences(){when(references.activeProfile("DRIVER")).thenReturn(true);when(references.activeCategory("2")).thenReturn(true);}
    @Test void updatesPersonalDetailsWithoutChangingProfileOrCode(){
        var c=Collaborator.create(request(Map.of()),1,"creator");when(repository.findForUpdate(c.id)).thenReturn(Optional.of(c));when(repository.saveAndFlush(c)).thenReturn(c);
        var result=service.updatePersonal(c.id,new PersonalUpdate(" Nome   Revisto ",c.updatedAt,Map.of("companyEmail","revisto@example.test")),"editor");
        assertThat(result.data().fullName()).isEqualTo("Nome Revisto");assertThat(result.data().accountProfileId()).isEqualTo("DRIVER");assertThat(result.code()).isEqualTo("COL-000001");assertThat(result.createdBy()).isEqualTo("creator");assertThat(result.updatedBy()).isEqualTo("editor");verifyNoInteractions(references);
    }
    @Test void rejectsStalePersonalEditAndInvalidDetails(){
        var c=Collaborator.create(request(Map.of()),1,"creator");when(repository.findForUpdate(c.id)).thenReturn(Optional.of(c));
        assertThatThrownBy(()->service.updatePersonal(c.id,new PersonalUpdate("Nome",c.updatedAt.minusSeconds(1),Map.of()),"editor")).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(409));
        assertThatThrownBy(()->service.updatePersonal(c.id,new PersonalUpdate("Nome",c.updatedAt,Map.of("companyEmail","invalid")),"editor")).isInstanceOf(ResponseStatusException.class);
        verify(repository,never()).saveAndFlush(any());
    }
    @Test void createsWithCodeNormalizedFieldsAndAuditWithoutProvisioningAccounts(){
        validReferences();when(repository.nextCode()).thenReturn(12L);when(repository.saveAndFlush(any())).thenAnswer(c->c.getArgument(0));
        var saved=service.create(request(Map.of("companyEmail","ana@example.test","notes"," Registo ","iban","PT50 0002 0123 12345678901 54")),"admin");
        assertThat(saved.code()).isEqualTo("COL-000012");assertThat(saved.data().fullName()).isEqualTo("Ana Teste");
        assertThat(saved.data().details()).containsEntry("notes","Registo").containsEntry("iban","PT50000201231234567890154");
        assertThat(saved.createdBy()).isEqualTo("admin");assertThat(saved.createdAt()).isNotNull();
        verify(repository).saveAndFlush(any());verify(references).activeProfile("DRIVER");verify(references).activeCategory("2");
    }
    @Test void inactiveReferencesAreRejected(){
        assertThatThrownBy(()->service.create(request(Map.of()),"admin")).isInstanceOf(ResponseStatusException.class);
        when(references.activeProfile("DRIVER")).thenReturn(true);
        assertThatThrownBy(()->service.create(request(Map.of()),"admin")).isInstanceOf(ResponseStatusException.class);
        verify(repository,never()).saveAndFlush(any());
    }
    @Test void unknownFieldsCannotBeSilentlyStored(){validReferences();assertThatThrownBy(()->service.create(request(Map.of("password","do-not-store")),"admin")).isInstanceOf(ResponseStatusException.class);}
    @Test void validatesDatesAndEmails(){
        for(var details:List.of(Map.of("birthDate","2999-01-01"),Map.of("birthDate","invalid"),Map.of("admissionDate","2026-01-02","terminationDate","2026-01-01"),Map.of("personalEmail","bad")))
            assertThatThrownBy(()->CollaboratorService.validateDetails(new HashMap<>(details))).isInstanceOf(ResponseStatusException.class);
    }
    @Test void validatesTaxAndBankFields(){
        for(var details:List.of(Map.of("taxNumber","500225681"),Map.of("socialSecurityNumber","123"),Map.of("iban","PT50000201231234567890155"),Map.of("swift","invalid!")))
            assertThatThrownBy(()->CollaboratorService.validateDetails(new HashMap<>(details))).isInstanceOf(ResponseStatusException.class);
        var valid=new HashMap<>(Map.of("taxNumber","509 999 999","socialSecurityNumber","12345678901"));CollaboratorService.validateDetails(valid);assertThat(valid.get("taxNumber")).isEqualTo("509999999");
    }
    @Test void requiresCoreFieldsAndBoundsDetailSize(){
        try(var factory=Validation.buildDefaultValidatorFactory()){
            var validator=factory.getValidator();assertThat(validator.validate(request(Map.of()))).isEmpty();
            assertThat(validator.validate(new Request("","",null,null,true,Map.of()))).isNotEmpty();
            assertThat(validator.validate(request(Map.of("notes","a".repeat(2001))))).isNotEmpty();
        }
    }
    @Test void searchEscapesWildcardsAndDoesNotExposePersonalDetails(){
        var entity=Collaborator.create(request(Map.of("iban","private","notes","private")),1,"admin");
        when(repository.search(anyString(),any(),any())).thenReturn(new PageImpl<>(List.of(entity)));
        var result=service.list("%_",true,0,25);assertThat(result.content().getFirst().fullName()).isEqualTo(" Ana   Teste ");
        verify(repository).search(eq("%\\%\\_%"),eq(true),any());
        assertThatThrownBy(()->service.list("",null,0,101)).isInstanceOf(ResponseStatusException.class);
    }
    @Test void missingDetailReturnsNotFound(){assertThatThrownBy(()->service.get(UUID.randomUUID())).isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");}
}
