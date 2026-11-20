package pt.glsmanagement.platform.billing;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PostalCodeDirectoryTest {
    @Test void validatesOnlyThePrefixAndNeverTreatsMissingPartialDataAsInvalid() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("PT"), eq("4820"), eq("4820:"))).thenReturn(true);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("ES"), eq("28"), eq("28:"))).thenReturn(false);
        var directory = new PostalCodeDirectory(jdbc, false);
        assertThat(directory.validatePrefix("pt", " 4820-250 "))
                .isEqualTo(new BillingZoneDtos.PostalPrefixValidation("PT", "4820", "CONFIRMED_PREFIX"));
        assertThat(directory.validatePrefix("PT", "4820250").status()).isEqualTo("CONFIRMED_PREFIX");
        assertThat(directory.validatePrefix("ES", "28001"))
                .isEqualTo(new BillingZoneDtos.PostalPrefixValidation("ES", "28", "UNKNOWN_PREFIX"));
        assertThat(directory.validatePrefix("PT", "4820").status()).isEqualTo("INVALID_FORMAT");
        assertThat(directory.validatePrefix("PT", "4820--250").status()).isEqualTo("INVALID_FORMAT");
        assertThat(directory.validatePrefix("ES", "28 001").status()).isEqualTo("INVALID_FORMAT");
        assertThat(directory.validatePrefix("DE", "10115").status()).isEqualTo("UNSUPPORTED_COUNTRY");
        verify(jdbc, times(3)).queryForObject(anyString(), eq(Boolean.class), anyString(), anyString(), anyString());
    }

    @Test void europeanPrefixesAreInformationalAndSpecialBritishCodesAreNotRejected() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("NL"), eq("1011"))).thenReturn(true);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("IE"), eq("D6W"))).thenReturn(true);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("GB"), eq("SW1A"))).thenReturn(true);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("GB"), eq("BT1"))).thenReturn(true);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("GB"), eq("GIR"))).thenReturn(false);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("MT"), eq("VLT"))).thenReturn(true);
        var directory = new PostalCodeDirectory(jdbc, false);
        assertThat(directory.validatePrefix("nl", "1011 aa")).isEqualTo(new BillingZoneDtos.PostalPrefixValidation("NL", "1011", "CONFIRMED_PREFIX"));
        assertThat(directory.validatePrefix("IE", "D6W 1234")).isEqualTo(new BillingZoneDtos.PostalPrefixValidation("IE", "D6W", "CONFIRMED_PREFIX"));
        assertThat(directory.validatePrefix("GB", "SW1A 1AA")).isEqualTo(new BillingZoneDtos.PostalPrefixValidation("GB", "SW1A", "CONFIRMED_PREFIX"));
        assertThat(directory.validatePrefix("GB", "BT1 1AA")).isEqualTo(new BillingZoneDtos.PostalPrefixValidation("GB", "BT1", "CONFIRMED_PREFIX"));
        assertThat(directory.validatePrefix("GB", "GIR 0AA")).isEqualTo(new BillingZoneDtos.PostalPrefixValidation("GB", "GIR", "UNKNOWN_PREFIX"));
        assertThat(directory.validatePrefix("MT", "VLT 1111")).isEqualTo(new BillingZoneDtos.PostalPrefixValidation("MT", "VLT", "CONFIRMED_PREFIX"));
        assertThat(directory.validatePrefix("GB", "BFPO 123").status()).isEqualTo("FORMAT_UNCONFIRMED");
        assertThat(directory.validatePrefix("IE", "D6W").status()).isEqualTo("FORMAT_UNCONFIRMED");
    }
    @Test void prefixesAreNotTreatedAsCompletePostcodes() {
        var jdbc = mock(JdbcTemplate.class);
        var directory = new PostalCodeDirectory(jdbc, false);
        assertThat(directory.europeanContains("GB", "AB10 1AA")).isFalse();
        assertThat(directory.europeanContains("NL", "1011 AA")).isFalse();
        assertThat(directory.europeanContains("IE", "D01 A001")).isFalse();
        verifyNoInteractions(jdbc);
    }

    @Test void checksNormalizedExactCodeForOtherCountries() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("DE"), eq("10115"))).thenReturn(true);
        assertThat(new PostalCodeDirectory(jdbc, false).europeanContains("de", "101-15")).isTrue();
    }

    @Test void iberianCodesMustBeCompleteAndBelongToTheSelectedRegion() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("PT"), eq("CONTINENTAL"), eq("4620-675"))).thenReturn(true);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("PT"), eq("ISLANDS"), eq("4620-675"))).thenReturn(false);
        var directory = new PostalCodeDirectory(jdbc, false);
        assertThat(directory.iberianContains("PT", "CONTINENTAL", "4620675")).isTrue();
        assertThat(directory.iberianContains("PT", "ISLANDS", "4620-675")).isFalse();
        assertThat(directory.iberianContains("PT", "CONTINENTAL", "4620")).isFalse();
        assertThat(directory.iberianContains("ES", "CONTINENTAL", "12##3")).isFalse();
    }

    @Test void iberianRegionUsesKnownPrefixNotCompleteCode() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("PT"), eq("CONTINENTAL"), eq("4820"), eq("4820:"), eq("PT"), eq("CONTINENTAL"), eq("4820"), eq("4820:"))).thenReturn(true);
        var directory = new PostalCodeDirectory(jdbc, false);
        assertThat(directory.iberianPrefixContains("PT", "CONTINENTAL", "4820-999")).isTrue();
        assertThat(directory.iberianPrefixContains("PT", "CONTINENTAL", "4820")).isFalse();
        assertThat(directory.iberianPrefixContains("ES", "CONTINENTAL", "ABCDE")).isFalse();
    }
}
