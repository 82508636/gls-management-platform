package pt.glsmanagement.platform.customer;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CustomerCodeGeneratorTest {
    @Test void usesOneCounterWithoutAnAgencyPrefix() {
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(),eq(Integer.class),eq("LTFT"))).thenReturn(1,200010,999999);
        var generator=new CustomerCodeGenerator(jdbc);
        assertThat(generator.next("LTFT")).isEqualTo("000001");
        assertThat(generator.next("LTFT")).isEqualTo("200010");
        assertThat(generator.next("LTFT")).isEqualTo("999999");
    }
    @Test void rejectsOldAgenciesBeforeAllocating() {
        var jdbc=mock(JdbcTemplate.class);
        var generator=new CustomerCodeGenerator(jdbc);
        for(String agency: new String[]{"LTFT01","LTFT02","OTHER"})
            assertThatThrownBy(()->generator.next(agency)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(jdbc);
    }
    @Test void apiOnlyAcceptsLtft() {
        var factory=jakarta.validation.Validation.buildDefaultValidatorFactory();
        try {
            assertThat(factory.getValidator().validateValue(CustomerRequest.class,"agency","LTFT")).isEmpty();
            for(String agency:new String[]{"LTFT01","LTFT02","OTHER",""})
                assertThat(factory.getValidator().validateValue(CustomerRequest.class,"agency",agency)).isNotEmpty();
        } finally { factory.close(); }
    }
}
