package pt.glsmanagement.workforce.collaborator;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY;

/** Configuration only: this model does not implement payroll or statutory entitlements. */
public record DossierData(
    @PositiveOrZero long version,
    @NotNull @Size(max=60) Map<@NotBlank String,@NotNull @Size(max=200) String> salary,
    @NotNull @Size(max=100) List<@Valid Contract> contracts,
    @NotNull @Size(max=100) List<@Valid Card> cards,
    @NotNull @Size(max=500) List<@Valid Shift> shifts,
    @NotNull @Size(max=500) List<@Valid Absence> absences) {
    public record Contract(@NotNull UUID id,@NotBlank @Size(max=100) String type,@NotNull LocalDate start,LocalDate end,@Min(0) @Max(365) int noticeDays) {}
    public record Card(@NotNull UUID id,@NotBlank @Size(max=100) String name,@Size(max=100) String number,LocalDate issued,LocalDate expires,@Min(0) @Max(365) int noticeDays,@Size(max=2000) String notes) {}
    public record Shift(@NotNull UUID id,@NotBlank @Size(max=30) String vehicle,@NotBlank @Size(max=100) String type,@NotNull LocalDateTime start,@NotNull LocalDateTime end,@NotNull @DecimalMin("0") @DecimalMax("99999999") BigDecimal initialKm,@NotNull @DecimalMin("0") @DecimalMax("99999999") BigDecimal finalKm,@Size(max=500) String locations) {}
    public record Absence(@NotNull UUID id,@NotBlank String type,@NotBlank String period,@NotNull LocalDate start,@NotNull LocalDate end,@NotNull @DecimalMin("0.01") @DecimalMax("3660") BigDecimal amount,@NotBlank String status,boolean paid,boolean meal,@Size(max=2000) String notes) {}
    public static final Set<String> ABSENCE_TYPES=Set.of("100","101","102","103","200","201","202","203","204","205","206","300","301","302","303","400","401","402","500","900","901");
    static final Set<String> MONEY=Set.of("base","complement","seniority","clause47","clause61","tir","night","loading","adrAllowance","mealAllowance","christmas","holiday","scheduleExemption","weekend","nationalBreakfast","nationalLunch","nationalDinner","nationalSupper","nationalDaily","nationalKm","iberianBreakfast","iberianLunch","iberianDinner","iberianSupper","iberianDaily","iberianKm","internationalBreakfast","internationalLunch","internationalDinner","internationalSupper","internationalDaily","internationalKm");
    static final Set<String> FLAGS=Set.of("adr","cam","salesperson","tripSalary");
    static final Set<String> TEXT=Set.of("level","supplier","salesManager","workingDays");
    public static DossierData empty(){return new DossierData(0,Map.of(),List.of(),List.of(),List.of(),List.of());}
    DossierData next(){return new DossierData(version+1,salary,contracts,cards,shifts,absences);}
    void validateBusinessRules(){
        salary.forEach((key,value)->{
            require(MONEY.contains(key)||FLAGS.contains(key)||TEXT.contains(key)||Set.of("socialSecurity","commission","holidayDays").contains(key),"Campo salarial desconhecido.");
            if(value.isBlank())return;
            if(FLAGS.contains(key))require(Set.of("true","false").contains(value),"Opção salarial inválida.");
            if(key.equals("workingDays"))require(value.matches("[1-7](,[1-7])*"),"Dias de trabalho inválidos.");
            if(MONEY.contains(key)||Set.of("socialSecurity","commission","holidayDays").contains(key)){
                try {var n=new BigDecimal(value);require(n.signum()>=0&&n.scale()<=2&&n.compareTo(new BigDecimal(MONEY.contains(key)?"99999999":key.equals("holidayDays")?"366":"100"))<=0,"Valor salarial fora dos limites.");}
                catch(NumberFormatException e){throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"Valor salarial inválido.");}
            }
        });
        unique(contracts.stream().map(Contract::id).toList());unique(cards.stream().map(Card::id).toList());unique(shifts.stream().map(Shift::id).toList());unique(absences.stream().map(Absence::id).toList());
        for(var c:contracts)require(c.end==null||!c.end.isBefore(c.start),"O fim do contrato não pode anteceder o início.");
        for(var c:cards)require(c.issued==null||c.expires==null||!c.expires.isBefore(c.issued),"A validade não pode anteceder a emissão.");
        for(var s:shifts){require(s.end.isAfter(s.start),"O fim do horário deve ser posterior ao início.");require(s.finalKm.compareTo(s.initialKm)>=0,"Os quilómetros finais não podem ser inferiores aos iniciais.");}
        for(var a:absences){require(ABSENCE_TYPES.contains(a.type),"Tipo de ausência inválido.");require(Set.of("DAYS","HOURS").contains(a.period),"Período inválido.");require(Set.of("PENDING","APPROVED","REJECTED").contains(a.status),"Estado inválido.");require(!a.end.isBefore(a.start),"O fim da ausência não pode anteceder o início.");require(a.start.getYear()==a.end.getYear(),"Divida as ausências por ano civil.");if(Set.of("900","901").contains(a.type))require(a.period.equals("DAYS"),"O ajuste de férias é expresso em dias.");}
    }
    private static void unique(List<UUID> ids){require(new HashSet<>(ids).size()==ids.size(),"Existem registos duplicados.");}
    static void require(boolean condition,String message){if(!condition)throw new ResponseStatusException(UNPROCESSABLE_ENTITY,message);}
}
