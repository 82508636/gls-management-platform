package pt.glsmanagement.platform.customer;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CustomerEditHistoryTest {
    @Test void showsOnlyLastTenPercentOfDigits(){
        assertThat(CustomerEditHistory.mask("123456789")).isEqualTo("••••••••9");
        assertThat(CustomerEditHistory.mask("PT50 1234 5678 9012 3456 7890 1")).isEqualTo("PT•• •••• •••• •••• •••• ••90 1");
        assertThat(CustomerEditHistory.mask(null)).isNull();
        assertThat(CustomerEditHistory.mask("Sem dígitos")).isEqualTo("Sem dígitos");
    }
    @Test void recordsOnlyChangedFieldsWithTheAuthenticatedActor() throws Exception {
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        var db=mock(org.springframework.jdbc.core.JdbcTemplate.class);
        var history=new CustomerEditHistory(db,mapper);var id=java.util.UUID.randomUUID();
        var before=mapper.convertValue(java.util.Map.of("id",id.toString(),"shippingName","Cliente","phone","123456789"),CustomerResponse.class);
        var after=mapper.convertValue(java.util.Map.of("id",id.toString(),"shippingName","Cliente novo","phone","987654321"),CustomerResponse.class);
        var jwt=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg","none").subject("subject").claim("preferred_username","operador").build();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt));
        try{
            history.record(id,before,after);
            var captured=org.mockito.ArgumentCaptor.forClass(String.class);
            verify(db).update(eq("insert into customer_edit_history(customer_id,actor,changes) values(?,?,?::jsonb)"),eq(id),eq("operador"),captured.capture());
            var changes=mapper.readTree(captured.getValue());assertThat(changes).hasSize(2);
            assertThat(changes.toString()).contains("shippingName","phone").doesNotContain("customerCode");
        } finally {org.springframework.security.core.context.SecurityContextHolder.clearContext();}
    }
}
