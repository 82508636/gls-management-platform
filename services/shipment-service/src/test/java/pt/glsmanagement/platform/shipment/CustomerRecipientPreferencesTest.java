package pt.glsmanagement.platform.shipment;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class CustomerRecipientPreferencesTest {
    @Test void identityIsStableAndDistinguishesDifferentAddresses(){
        var first=List.of("recipient-id","Rua A","4620-675","Lousada","PT");
        var second=List.of("recipient-id","Rua B","4620-675","Lousada","PT");
        assertThat(CustomerRecipientPreferences.key(first)).hasSize(64).isEqualTo(CustomerRecipientPreferences.key(first));
        assertThat(CustomerRecipientPreferences.key(first)).isNotEqualTo(CustomerRecipientPreferences.key(second));
        assertThat(CustomerRecipientPreferences.key(List.of("ab","c"))).isNotEqualTo(CustomerRecipientPreferences.key(List.of("a","bc")));
    }
}
