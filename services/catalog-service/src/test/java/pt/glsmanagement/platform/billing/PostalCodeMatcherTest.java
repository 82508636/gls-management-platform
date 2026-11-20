package pt.glsmanagement.platform.billing;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
class PostalCodeMatcherTest {
 @Test void matchesExactPrefixAndExplicitWildcard(){
  assertThat(PostalCodeMatcher.matches("4620","4620-675")).isTrue();
  assertThat(PostalCodeMatcher.matches("4620-675","4620675")).isTrue();
  assertThat(PostalCodeMatcher.matches("46*","4620-675")).isTrue();
  assertThat(PostalCodeMatcher.matches("4620-675","4620-676")).isFalse();
  assertThat(PostalCodeMatcher.matches("4620","46200")).isFalse();
  assertThat(PostalCodeMatcher.matches("*","")).isFalse();
  assertThat(PostalCodeMatcher.matches(".*","4620-675")).isFalse();
 }
 @Test void numericTemplatesRequireExactlyTheExpectedNumberOfDigits(){
  assertThat(PostalCodeMatcher.matches("4######","4620-675")).isTrue();
  assertThat(PostalCodeMatcher.matches("4######","4620-67A")).isFalse();
  assertThat(PostalCodeMatcher.matches("4######","4620")).isFalse();
  assertThat(PostalCodeMatcher.matches("07###","07001")).isTrue();
  assertThat(PostalCodeMatcher.matches("07###","0700")).isFalse();
  assertThat(PostalCodeMatcher.matches("07###","0700A")).isFalse();
 }
 @Test void iberianTemplatesKeepContinentalAndIslandDestinationsSeparate(){
  var ptMain=java.util.stream.IntStream.rangeClosed(1,8).mapToObj(n->n+"######").toList();
  var esMain=java.util.stream.IntStream.rangeClosed(1,50).filter(n->n!=7&&n!=35&&n!=38).mapToObj(n->String.format("%02d###",n)).toList();
  var esExtra=java.util.List.of("07###","35###","38###","51###","52###");
  assertThat(ptMain.stream().anyMatch(p->PostalCodeMatcher.matches(p,"4620-675"))).isTrue();
  assertThat(PostalCodeMatcher.matches("9######","9000-039")).isTrue();
  assertThat(ptMain.stream().anyMatch(p->PostalCodeMatcher.matches(p,"9000-039"))).isFalse();
  for(var code:java.util.List.of("07001","35001","38001","51001","52001")){
   assertThat(esExtra.stream().anyMatch(p->PostalCodeMatcher.matches(p,code))).isTrue();
   assertThat(esMain.stream().anyMatch(p->PostalCodeMatcher.matches(p,code))).isFalse();
  }
  assertThat(esMain.stream().anyMatch(p->PostalCodeMatcher.matches(p,"28001"))).isTrue();
  assertThat(esExtra.stream().anyMatch(p->PostalCodeMatcher.matches(p,"28001"))).isFalse();
 }
}
