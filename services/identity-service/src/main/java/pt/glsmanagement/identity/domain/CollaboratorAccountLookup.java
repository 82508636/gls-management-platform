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
    void requireActiveDriver(UUID id, Jwt actor) {
        try {
            var result=http.get().uri("/api/workforce-service/reference-data/drivers/{id}",id)
                    .headers(headers -> headers.setBearerAuth(actor.getTokenValue())).retrieve().body(Driver.class);
            if(result==null || !id.equals(result.id()))throw new IllegalArgumentException("An active driver is required");
        } catch(org.springframework.web.client.HttpClientErrorException.NotFound ex){
            throw new IllegalArgumentException("An active driver is required");
        }
    }
    private record Driver(UUID id) {}
    private record Collaborator(UUID id, Data data) {}
    private record Data(boolean active) {}
}
