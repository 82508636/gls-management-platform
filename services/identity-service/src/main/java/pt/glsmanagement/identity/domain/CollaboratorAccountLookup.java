package pt.glsmanagement.identity.domain;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import java.time.Duration;
import java.util.UUID;

@Component
class CollaboratorAccountLookup {
    private final RestClient http;
    CollaboratorAccountLookup(RestClient.Builder builder,
            @Value("${ltft.identity.workforce-url:http://workforce-service:8083}") String baseUrl) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        http=builder.baseUrl(baseUrl).requestFactory(factory).build();
    }
    void requireActive(UUID id, Jwt actor) {
        var result=http.get().uri("/api/workforce-service/collaborators/{id}",id)
                .headers(headers -> headers.setBearerAuth(actor.getTokenValue()))
                .retrieve().body(Collaborator.class);
        if(result==null || !id.equals(result.id()) || result.data()==null || !result.data().active())
            throw new IllegalArgumentException("An active collaborator is required");
    }
    private record Collaborator(UUID id, Data data) {}
    private record Data(boolean active) {}
}
