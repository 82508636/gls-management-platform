package pt.glsmanagement.security;

/** A positive result blocks dispatch; failures must throw and fail closed. */
@FunctionalInterface
public interface LegacyReservationGuard {
    boolean exists(String operationKey, String bearerToken);
}
