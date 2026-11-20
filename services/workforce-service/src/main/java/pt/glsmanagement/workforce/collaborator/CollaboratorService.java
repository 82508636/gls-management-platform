package pt.glsmanagement.workforce.collaborator;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import pt.glsmanagement.workforce.reference.CollaboratorReferenceLookup;
import java.time.*;
import java.math.BigInteger;
import java.util.*;
import static pt.glsmanagement.workforce.collaborator.CollaboratorDtos.*;

@Service @Transactional
class CollaboratorService {
    static final Set<String> FIELDS=Set.of("abbreviation","gender","birthDate","civilStatus","nationality","admissionDate","terminationDate","jobTitle","department","workGroups","companyEmail","companyMobile","notes","address","postalCode","locality","country","personalEmail","personalMobile","phone","emergencyContact","emergencyMobile","emergencyPhone","identityDocument","taxNumber","socialSecurityNumber","dependents","income","disability","academicDegree","institution","course","grade","bankName","iban","swift","linkedin","facebook","twitter");
    private final CollaboratorRepository repository;
    private final CollaboratorReferenceLookup references;
    CollaboratorService(CollaboratorRepository repository,CollaboratorReferenceLookup references) {this.repository=repository;this.references=references;}
    Response create(Request request,String actor) {
        var profile=request.accountProfileId().trim().toUpperCase(Locale.ROOT);
        var category=request.professionalCategoryId()==null || request.professionalCategoryId().isBlank()?null:request.professionalCategoryId().trim().toUpperCase(Locale.ROOT);
        require(references.activeProfile(profile),"Selecione um perfil de colaborador ativo.");
        require(category==null || references.activeCategory(category),"Selecione uma categoria profissional ativa.");
        require(FIELDS.containsAll(request.details().keySet()),"O formulário contém campos não suportados.");
        var details=new LinkedHashMap<String,String>();request.details().forEach((k,v)->details.put(k,v.trim()));
        validateDetails(details);
        var normalized=new Request(request.fullName().trim().replaceAll("\\s+"," "),profile,category,request.agency(),request.active(),Map.copyOf(details));
        return repository.saveAndFlush(Collaborator.create(normalized,repository.nextCode(),actor)).response();
    }
    @Transactional(readOnly=true) Response get(UUID id) {return repository.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Colaborador não encontrado.")).response();}
    Response updatePersonal(UUID id,PersonalUpdate request,String actor) {
        var c=repository.findForUpdate(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Colaborador não encontrado."));
        if(!c.updatedAt.toInstant().equals(request.updatedAt().toInstant()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Os dados foram alterados noutro separador. Reabra a ficha antes de guardar.");
        require(FIELDS.containsAll(request.details().keySet()),"O formulário contém campos não suportados.");
        var details=new LinkedHashMap<String,String>();request.details().forEach((k,v)->details.put(k,v.trim()));
        validateDetails(details);
        c.fullName=request.fullName().trim().replaceAll("\\s+"," ");c.details=Map.copyOf(details);
        c.updatedAt=OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);c.updatedBy=actor;
        return repository.saveAndFlush(c).response();
    }
    @Transactional(readOnly=true) PageResponse list(String query,Boolean active,int page,int size) {
        require(page>=0 && size>=1 && size<=100 && query.length()<=200,"Parâmetros de pesquisa inválidos.");
        var escaped=query.trim().toLowerCase(Locale.ROOT).replace("\\","\\\\").replace("%","\\%").replace("_","\\_");
        var result=repository.search("%"+escaped+"%",active,PageRequest.of(page,size,Sort.by("code")));
        return new PageResponse(result.getContent().stream().map(Collaborator::summary).toList(),page,size,result.getTotalElements(),result.getTotalPages());
    }
    static void validateDetails(Map<String,String> d) {
        // Apply the same closed choices to both creation and personal updates.
        var choices=Map.ofEntries(
            Map.entry("gender",Set.of("Feminino","Masculino","Outro","Prefiro não indicar")),
            Map.entry("civilStatus",Set.of("Solteiro/a","Casado/a","União de facto","Divorciado/a","Viúvo/a")),
            Map.entry("dependents",Set.of("0","1","2","3","4","5+")),
            Map.entry("income",Set.of("Não indicado","Categoria A","Categoria B","Outros")),
            Map.entry("disability",Set.of("Não","Sim","Não indicado")),
            Map.entry("academicDegree",Set.of("Ensino básico","Ensino secundário","Licenciatura","Mestrado","Doutoramento","Outro"))
        );
        choices.forEach((key,allowed)->{
            var value=d.getOrDefault(key,"");
            require(value.isEmpty() || allowed.contains(value),"Opção inválida no campo "+key+".");
        });
        for(var entry:d.entrySet()) require(entry.getValue().length()<=(entry.getKey().equals("notes")?2000:300),"Um dos campos excede o tamanho permitido.");
        for(var field:List.of("companyEmail","personalEmail")) {
            var email=d.getOrDefault(field,"");require(email.isEmpty() || email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"),"O endereço de e-mail não é válido.");
        }
        LocalDate birth=date(d,"birthDate"),admission=date(d,"admissionDate"),termination=date(d,"terminationDate");
        require(birth==null || !birth.isAfter(LocalDate.now(ZoneOffset.UTC)),"A data de nascimento não pode ser futura.");
        require(admission==null || termination==null || !termination.isBefore(admission),"A demissão não pode ser anterior à admissão.");
        require(birth==null || admission==null || !admission.isBefore(birth),"A admissão não pode ser anterior ao nascimento.");
        for(var key:List.of("taxNumber","socialSecurityNumber","iban","swift")) if(d.containsKey(key)) d.put(key,d.get(key).replaceAll("\\s+","").toUpperCase(Locale.ROOT));
        var nif=d.getOrDefault("taxNumber","");
        if(!nif.isEmpty()) {
            require(nif.matches("[1235689][0-9]{8}"),"O contribuinte deve ser um NIF português válido.");
            int sum=0;for(int i=0;i<8;i++)sum+=(nif.charAt(i)-'0')*(9-i);int check=11-sum%11;
            require(nif.charAt(8)-'0'==(check>=10?0:check),"O dígito de controlo do NIF não é válido.");
        }
        var niss=d.getOrDefault("socialSecurityNumber","");require(niss.isEmpty() || niss.matches("[0-9]{11}"),"O número de Segurança Social deve ter 11 dígitos.");
        var iban=d.getOrDefault("iban","");
        if(!iban.isEmpty()) {
            require(iban.matches("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}") && (!iban.startsWith("PT") || iban.length()==25),"O IBAN não é válido.");
            var number=new StringBuilder();for(char c:(iban.substring(4)+iban.substring(0,4)).toCharArray()) {if(Character.isDigit(c))number.append(c);else number.append(c-'A'+10);}
            require(new BigInteger(number.toString()).mod(BigInteger.valueOf(97)).intValue()==1,"O IBAN não é válido.");
        }
        var swift=d.getOrDefault("swift","");require(swift.isEmpty() || swift.matches("[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?"),"O BIC/SWIFT não é válido.");
    }
    private static LocalDate date(Map<String,String> d,String key) {var value=d.getOrDefault(key,"");if(value.isEmpty())return null;try{return LocalDate.parse(value);}catch(java.time.format.DateTimeParseException e){throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"Data inválida.");}}
    private static void require(boolean condition,String message) {if(!condition)throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,message);}
}
