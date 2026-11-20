package pt.glsmanagement.workforce.collaborator;

import org.junit.jupiter.api.Test;
import jakarta.validation.Validation;
import java.util.*;
import java.time.*;
import java.math.BigDecimal;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class DossierDataTest {
    @Test void emptyAndManualSalaryAreValid(){DossierData.empty().validateBusinessRules();new DossierData(0,Map.of("base","1250.50","holidayDays","22","adr","true","workingDays","1,2,3"),List.of(),List.of(),List.of(),List.of()).validateBusinessRules();}
    @Test void rejectsUnknownNegativeAndExcessiveFinancialFields(){for(var salary:List.of(Map.of("password","secret"),Map.of("base","-1"),Map.of("commission","101"),Map.of("base","1.001"),Map.of("base","NaN")))assertThrows(ResponseStatusException.class,()->new DossierData(0,salary,List.of(),List.of(),List.of(),List.of()).validateBusinessRules());}
    @Test void validatesDateAndMileageOrder(){var start=LocalDateTime.of(2026,10,1,9,0);var shift=new DossierData.Shift(UUID.randomUUID(),"AA-00-AA","Condução",start,start.plusHours(8),new BigDecimal("200"),new BigDecimal("100"),"");assertThrows(ResponseStatusException.class,()->new DossierData(0,Map.of(),List.of(),List.of(),List.of(shift),List.of()).validateBusinessRules());var contract=new DossierData.Contract(UUID.randomUUID(),"Termo",start.toLocalDate(),start.toLocalDate().minusDays(1),30);assertThrows(ResponseStatusException.class,()->new DossierData(0,Map.of(),List.of(contract),List.of(),List.of(),List.of()).validateBusinessRules());}
    @Test void supportsEveryScreenshotAbsenceTypeAndRejectsInvalidType(){for(String type:DossierData.ABSENCE_TYPES)new DossierData(0,Map.of(),List.of(),List.of(),List.of(),List.of(absence(type))).validateBusinessRules();assertThrows(ResponseStatusException.class,()->new DossierData(0,Map.of(),List.of(),List.of(),List.of(),List.of(absence("999"))).validateBusinessRules());}
    @Test void rejectsDuplicateIdsAndMissingRequiredFields(){var a=absence("100");assertThrows(ResponseStatusException.class,()->new DossierData(0,Map.of(),List.of(),List.of(),List.of(),List.of(a,a)).validateBusinessRules());try(var factory=Validation.buildDefaultValidatorFactory()){assertFalse(factory.getValidator().validate(new DossierData(0,null,List.of(),List.of(),List.of(),List.of())).isEmpty());}}
    @Test void detectsFileSignatureRatherThanTrustingFileName(){assertEquals("application/pdf",DossierService.mediaType("%PDF-1.7".getBytes()));assertThrows(ResponseStatusException.class,()->DossierService.mediaType("<script>alert(1)</script>".getBytes()));}
    private DossierData.Absence absence(String type){return new DossierData.Absence(UUID.randomUUID(),type,"DAYS",LocalDate.of(2026,10,1),LocalDate.of(2026,10,1),BigDecimal.ONE,"PENDING",false,false,"");}
}
