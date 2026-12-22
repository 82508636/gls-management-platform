package pt.glsmanagement.workforce.collaborator;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import java.time.Duration;
import java.util.UUID;

/** Resolves only the authenticated driver's linked, active collaborator. */
@RestController
class OwnDriverController {
    private final CollaboratorRepository collaborators;
    private final RestClient identity;
    record Link(UUID collaboratorId) {}
    OwnDriverController(CollaboratorRepository collaborators,@Value("${ltft.security.identity.base-url}") String identityUrl){
        this.collaborators=collaborators;
        var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(Duration.ofSeconds(2));factory.setReadTimeout(Duration.ofSeconds(5));
        this.identity=RestClient.builder().baseUrl(identityUrl).requestFactory(factory).build();
    }
    @GetMapping("/internal/v1/workforce-service/drivers/self")
    DriverReferenceController.Driver self(@AuthenticationPrincipal Jwt jwt){
        Link link;
        try {link=identity.get().uri("/internal/v1/identity-service/collaborators/self")
                .headers(h->h.setBearerAuth(jwt.getTokenValue())).retrieve().body(Link.class);}
        catch(RestClientResponseException ex){
            if(ex.getStatusCode().value()==403)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"A conta não está associada a um motorista ativo.");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível validar a conta do motorista.");
        }catch(RestClientException ex){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível validar a conta do motorista.");}
        if(link==null||link.collaboratorId()==null)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"A conta não está associada a um motorista ativo.");
        var driver=collaborators.findById(link.collaboratorId()).filter(DriverReferenceController::eligible)
                .orElseThrow(()->new ResponseStatusException(HttpStatus.FORBIDDEN,"A conta não está associada a um motorista ativo."));
        return new DriverReferenceController.Driver(driver.id,driver.code,driver.fullName);
    }
}
