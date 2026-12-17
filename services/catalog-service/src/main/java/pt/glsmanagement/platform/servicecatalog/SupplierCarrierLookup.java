package pt.glsmanagement.platform.servicecatalog;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Fail closed: when enabled, the catalogue never falls back to stale suppliers. */
@Component
class SupplierCarrierLookup {
    private final SupplierRepository suppliers;
    private final boolean remoteEnabled;
    private final RestClient remote;

    @org.springframework.beans.factory.annotation.Autowired
    SupplierCarrierLookup(SupplierRepository suppliers,
            @Value("${LTFT_CATALOG_SUPPLIERS_REMOTE_ENABLED:false}") boolean remoteEnabled,
            @Value("${LTFT_CATALOG_SUPPLIER_URL:http://supplier-service:8088}") String baseUrl) {
        this.suppliers=suppliers;this.remoteEnabled=remoteEnabled;
        if(remoteEnabled && !"http://supplier-service:8088".equals(baseUrl)) throw new IllegalArgumentException("Invalid internal supplier URL");
        var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
        var factory=new JdkClientHttpRequestFactory(client);factory.setReadTimeout(Duration.ofSeconds(5));
        this.remote=RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }
    SupplierCarrierLookup(SupplierRepository suppliers,RestClient remote) {
        this.suppliers=suppliers;this.remoteEnabled=true;this.remote=remote;
    }
    boolean active(UUID id) {
        if(!remoteEnabled)return suppliers.findById(id).map(s->s.data.active()&&s.data.carrier()).orElse(false);
        var value=get("/api/supplier-service/carriers/"+id,Boolean.class);
        if(value==null)throw unavailable();
        return value;
    }
    List<CarrierReferenceController.Reference> list() {
        if(!remoteEnabled)return suppliers.findAllByOrderByCodeAsc().stream().filter(s->s.data.active()&&s.data.carrier()).map(s->new CarrierReferenceController.Reference(s.id,s.data.shortName())).toList();
        var values=get("/api/supplier-service/carriers",CarrierReferenceController.Reference[].class);
        if(values==null || Arrays.stream(values).anyMatch(v->v==null||v.id()==null||v.designation()==null))throw unavailable();
        return List.copyOf(Arrays.asList(values));
    }
    private <T> T get(String path,Class<T> type) {
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        if(!(authentication instanceof JwtAuthenticationToken jwt))throw unavailable();
        try {
            return remote.get().uri(path).headers(h->h.setBearerAuth(jwt.getToken().getTokenValue()))
                    .retrieve().onStatus(status->!status.is2xxSuccessful(),(request,response)->{throw unavailable();}).body(type);
        }catch(RestClientException exception){throw unavailable();}
    }
    private static SupplierCarrierUnavailableException unavailable(){return new SupplierCarrierUnavailableException();}
}
