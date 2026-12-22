package pt.glsmanagement.identity.domain;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import java.util.UUID;

/** Internal self lookup; never accepts a caller-selected user or collaborator ID. */
@RestController
class OwnCollaboratorController {
    private final CollaboratorAccountRepository accounts;
    private final IdentityAccessControl access;
    OwnCollaboratorController(CollaboratorAccountRepository accounts,IdentityAccessControl access){this.accounts=accounts;this.access=access;}
    record Link(UUID collaboratorId) {}
    @GetMapping("/internal/v1/identity-service/collaborators/self")
    Link self(@AuthenticationPrincipal Jwt jwt){
        if(!access.isTokenAllowed(jwt.getSubject(),AccessDecisionController.platformRoles(jwt)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"A conta não está ativa.");
        return accounts.findByUserId(jwt.getSubject()).map(a->new Link(a.collaboratorId))
                .orElseThrow(()->new ResponseStatusException(HttpStatus.FORBIDDEN,"A conta não está associada a um colaborador."));
    }
}
