package pt.glsmanagement.identity.domain;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class JoinerRequestTest {
    @Test void defaultsToTemporaryAndDoesNotExposePasswordInToString() {
        var request=new JoinerRequest("user","user@example.test","First","Last",PlatformRole.DRIVER,"Secret-123456!");
        assertThat(request.passwordIsTemporary()).isTrue();
        assertThat(request.toString()).doesNotContain("Secret-123456!");
    }
    @Test void supportsExplicitPermanentPasswordAndSafeNullDefault() {
        assertThat(new JoinerRequest("user","user@example.test","First","Last",PlatformRole.DRIVER,"Secret-123456!",false,null).passwordIsTemporary()).isFalse();
        assertThat(new JoinerRequest("user","user@example.test","First","Last",PlatformRole.DRIVER,"Secret-123456!",null,null).passwordIsTemporary()).isTrue();
    }
}
