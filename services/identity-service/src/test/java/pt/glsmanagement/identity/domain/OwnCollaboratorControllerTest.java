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
        var repo=mock(CollaboratorAccountRepository.class);var id=UUID.randomUUID();var account=new CollaboratorAccount(id,"admin");account.userId="driver-1";
        when(repo.findByUserId("driver-1")).thenReturn(Optional.of(account));
        assertThat(new OwnCollaboratorController(repo).self(token("driver-1")).collaboratorId()).isEqualTo(id);
        assertThatThrownBy(()->new OwnCollaboratorController(repo).self(token("driver-2"))).isInstanceOf(ResponseStatusException.class);
        verify(repo).findByUserId("driver-1");verify(repo).findByUserId("driver-2");
    }
}
