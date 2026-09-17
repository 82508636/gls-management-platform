package pt.glsmanagement.platform.shipment;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

final class RemoteCallSupport {
    private RemoteCallSupport() {}

    static String bearerToken() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return jwt.getToken().getTokenValue();
        }
        throw ShipmentException.customerUnavailable();
    }
}
