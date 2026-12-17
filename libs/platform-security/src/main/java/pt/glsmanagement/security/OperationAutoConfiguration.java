package pt.glsmanagement.security;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.ObjectProvider;

@AutoConfiguration(after = JdbcTemplateAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBean(JdbcTemplate.class)
public class OperationAutoConfiguration {
    @Bean OperationLedger operationLedger(JdbcTemplate jdbc) { return new OperationLedger(jdbc); }
    @Bean FilterRegistrationBean<OperationFilter> operationFilter(OperationLedger ledger, ObjectProvider<LegacyReservationGuard> legacyGuard) {
        var registration = new FilterRegistrationBean<>(new OperationFilter(ledger, legacyGuard.getIfAvailable()));
        // Security's servlet filter is -100: authenticate AND authorize every
        // operation/status/replay before looking at the ledger. No bypass route.
        registration.setOrder(0);
        registration.addUrlPatterns("/api/*");
        return registration;
    }
}
