package pt.glsmanagement.identity.domain;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record JoinerRequest(
        @NotBlank @Size(max = 100) String username,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(max = 100) String firstName,
        @NotBlank @Size(max = 100) String lastName,
        @NotNull PlatformRole role,
        @NotBlank @Size(min = 12, max = 128) String temporaryPassword,
        Boolean requirePasswordChange,
        java.util.UUID collaboratorId) {
    JoinerRequest(String username, String email, String firstName, String lastName,
                  PlatformRole role, String temporaryPassword) {
        this(username, email, firstName, lastName, role, temporaryPassword, true, null);
    }
    boolean passwordIsTemporary() { return requirePasswordChange == null || requirePasswordChange; }
    @Override public String toString() { return "JoinerRequest[REDACTED]"; }
}

record MoverRequest(@NotNull PlatformRole role) {}
