package pt.glsmanagement.carrier;

import org.junit.jupiter.api.Test;
import jakarta.servlet.Filter;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityConfigurationTest {
    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    @Import({SecurityConfiguration.class, Probe.class})
    static class TestConfiguration {}

    @RestController
    static class Probe {
        @GetMapping("/actuator/health") String health() { return "ok"; }
        @GetMapping("/api/carrier-integration-service/shipments") String list() { return "must not be exposed"; }
        @PostMapping("/api/carrier-integration-service/shipments") String create() { return "must not be exposed"; }
    }

    @Test void onlyHealthIsAccessible() throws Exception {
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.register(TestConfiguration.class);
            context.refresh();
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
            mvc.perform(get("/actuator/health")).andExpect(status().isOk());
            mvc.perform(get("/api/carrier-integration-service/shipments")).andExpect(status().isForbidden());
            mvc.perform(post("/api/carrier-integration-service/shipments")).andExpect(status().isForbidden());
            mvc.perform(get("/actuator/env")).andExpect(status().isForbidden());
        }
    }
}
