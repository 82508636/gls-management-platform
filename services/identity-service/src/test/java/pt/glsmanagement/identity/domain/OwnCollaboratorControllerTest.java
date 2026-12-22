package pt.glsmanagement.identity.domain;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class OwnCollaboratorControllerTest {
    private Jwt token(String subject){return Jwt.withTokenValue("token").header("alg","none").subject(subject).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();}
    @Test void resolvesOnlyTheAuthenticatedAccount(){
        var repo=mock(CollaboratorAccountRepository.class);var access=mock(IdentityAccessControl.class);var id=UUID.randomUUID();var account=new CollaboratorAccount(id,"admin");account.userId="driver-1";
        when(access.isTokenAllowed(anyString(),anySet())).thenReturn(true);
        when(repo.findByUserId("driver-1")).thenReturn(Optional.of(account));
        assertThat(new OwnCollaboratorController(repo,access).self(token("driver-1")).collaboratorId()).isEqualTo(id);
        assertThatThrownBy(()->new OwnCollaboratorController(repo,access).self(token("driver-2"))).isInstanceOf(ResponseStatusException.class);
        verify(repo).findByUserId("driver-1");verify(repo).findByUserId("driver-2");
    }
    @Test void revokedAccountCannotReadItsLink(){
        var repo=mock(CollaboratorAccountRepository.class);var access=mock(IdentityAccessControl.class);
        when(access.isTokenAllowed(anyString(),anySet())).thenReturn(false);
        assertThatThrownBy(()->new OwnCollaboratorController(repo,access).self(token("revoked"))).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(repo);
    }
}
