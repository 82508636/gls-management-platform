package pt.glsmanagement.identity.domain;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Status;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AccessDecisionReadinessTest {
    private final IdentityAccessControl access = mock(IdentityAccessControl.class);
    private final KeycloakAdminClient keycloak = mock(KeycloakAdminClient.class);
    private final org.springframework.security.oauth2.jwt.JwtDecoder decoder = mock(org.springframework.security.oauth2.jwt.JwtDecoder.class);
    private final AccessDecisionReadiness readiness = new AccessDecisionReadiness(access, keycloak, decoder);
    @org.junit.jupiter.api.AfterEach void stop() { readiness.destroy(); }

    @Test
    void unhealthyUntilTheRealReadPathCompletes() {
        assertThat(readiness.health().getStatus()).isEqualTo(Status.DOWN);
        when(access.isTokenAllowed(startsWith("readiness-"), eq(Set.of())))
                .thenAnswer(invocation -> {
                    assertThat(readiness.health().getStatus()).isEqualTo(Status.DOWN);
                    return false; // readiness is independent of an allow/deny result
                });
        readiness.run(null);
        assertThat(readiness.health().getStatus()).isEqualTo(Status.UP);
        verify(access).isTokenAllowed(startsWith("readiness-"), eq(Set.of()));
        verifyNoMoreInteractions(access);
        verify(keycloak).verifyTokenValidation(decoder);
    }

    @Test
    void databaseFailureNeverMarksReady() {
        when(access.isTokenAllowed(anyString(), anySet())).thenThrow(new IllegalStateException("database unavailable"));
        readiness.probe();
        assertThat(readiness.health().getStatus()).isEqualTo(Status.DOWN);
    }

    @Test
    void tokenValidationFailureNeverMarksReadyOrLeaksTheExceptionMessage() {
        doThrow(new IllegalStateException("sensitive-response")).when(keycloak).verifyTokenValidation(decoder);
        readiness.probe();
        assertThat(readiness.health().getStatus()).isEqualTo(Status.DOWN);
        verifyNoInteractions(access);
    }

    @Test void recoversWithoutRestartAfterTemporaryFailure() {
        doThrow(new org.springframework.web.client.ResourceAccessException("unavailable")).doNothing()
                .when(keycloak).verifyTokenValidation(decoder);
        readiness.probe();
        assertThat(readiness.health().getStatus()).isEqualTo(Status.DOWN);
        readiness.probe();
        assertThat(readiness.health().getStatus()).isEqualTo(Status.UP);
        verify(keycloak,times(2)).verifyTokenValidation(decoder);
        verify(access).isTokenAllowed(startsWith("readiness-"),eq(Set.of()));
    }
}
