package pt.glsmanagement.identity.domain;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
class IdentityLifecycleService {
    private final KeycloakAdminClient keycloak;
    private final IdentityAuditRepository audit;
    private final IdentityAccessControl accessControl;
    private final CollaboratorAccountRepository accounts;
    private final CollaboratorAccountLookup collaborators;

    IdentityLifecycleService(
            KeycloakAdminClient keycloak, IdentityAuditRepository audit, IdentityAccessControl accessControl,
            CollaboratorAccountRepository accounts, CollaboratorAccountLookup collaborators) {
        this.keycloak = keycloak;
        this.audit = audit;
        this.accessControl = accessControl;
        this.accounts = accounts;
        this.collaborators = collaborators;
    }

    List<IdentityUserResponse> list() { return keycloak.listUsers(); }

    record AccountLink(java.util.UUID collaboratorId, String userId) {}
    List<AccountLink> accountLinks() {
        return accounts.findAll().stream().map(a -> new AccountLink(a.collaboratorId,a.userId)).toList();
    }

    @Transactional
    AccountLink linkExistingDriver(String userId, java.util.UUID collaboratorId, Jwt actor) {
        var user=keycloak.get(userId);
        if(!user.enabled() || !user.roles().equals(java.util.Set.of(PlatformRole.DRIVER)))
            throw new IllegalArgumentException("An active driver account is required");
        collaborators.requireActiveDriver(collaboratorId,actor);
        if(accounts.existsById(collaboratorId)||accounts.existsByUserId(userId))
            throw new org.springframework.dao.DataIntegrityViolationException("Account or collaborator already linked");
        var account=new CollaboratorAccount(collaboratorId,actor.getSubject());
        account.userId=userId;accounts.saveAndFlush(account);
        record(actor,"LINK_DRIVER",user,"",roles(user),"Associação à ficha "+collaboratorId);
        return new AccountLink(collaboratorId,userId);
    }

    @Transactional
    IdentityUserResponse join(JoinerRequest request, Jwt actor) {
        CollaboratorAccount account=null;
        if (request.collaboratorId()!=null) {
            if(request.role()==PlatformRole.CUSTOMER) throw new IllegalArgumentException("Invalid collaborator role");
            collaborators.requireActive(request.collaboratorId(), actor);
            // Flush the unique reservation before contacting Keycloak: concurrent requests cannot create two accounts.
            if(accounts.existsById(request.collaboratorId()))
                throw new org.springframework.dao.DataIntegrityViolationException("Collaborator already linked");
            account=new CollaboratorAccount(request.collaboratorId(),actor.getSubject());
            // persist (not merge) so an existing UUID cannot be overwritten by a concurrent request.
            accounts.saveAndFlush(account);
        }
        var user = keycloak.create(request);
        try {
            if(account!=null) { account.userId=user.id(); accounts.saveAndFlush(account); }
            accessControl.activate(user.id(), request.role());
            record(actor, "JOINER", user, "", roles(user), "Utilizador criado e ativado");
            return user;
        } catch (RuntimeException failure) {
            compensateJoiner(user.id(), failure);
            throw failure;
        }
    }

    @Transactional
    IdentityUserResponse move(String id, MoverRequest request, Jwt actor) {
        if(request.role()==PlatformRole.CUSTOMER && accounts.existsByUserId(id))
            throw new IllegalArgumentException("Invalid collaborator role");
        var before = keycloak.get(id);
        accessControl.activate(id, request.role());
        var user = keycloak.move(id, request.role());
        record(actor, "MOVER", user, roles(before), roles(user), "Perfis da plataforma substituídos");
        return user;
    }

    @Transactional
    IdentityUserResponse leave(String id, Jwt actor) {
        var before = keycloak.get(id);
        accessControl.disable(id);
        var user = keycloak.leave(id);
        record(actor, "LEAVER", user, roles(before), roles(user), "Utilizador desativado e sessões terminadas");
        return user;
    }

    private void record(
            Jwt actor, String action, IdentityUserResponse user, String previous, String next, String details) {
        audit.save(IdentityAuditEvent.create(
                actor.getSubject(), actor.getClaimAsString("preferred_username"), action,
                user.id(), user.username(), previous, next, details));
    }

    private void compensateJoiner(String userId, RuntimeException originalFailure) {
        try {
            keycloak.delete(userId);
        } catch (RuntimeException compensationFailure) {
            originalFailure.addSuppressed(compensationFailure);
        }
        try {
            accessControl.disable(userId);
        } catch (RuntimeException compensationFailure) {
            originalFailure.addSuppressed(compensationFailure);
        }
    }

    private static String roles(IdentityUserResponse user) {
        return user.roles().stream().map(Enum::name).sorted().reduce((left, right) -> left + "," + right)
                .orElse("");
    }
}
