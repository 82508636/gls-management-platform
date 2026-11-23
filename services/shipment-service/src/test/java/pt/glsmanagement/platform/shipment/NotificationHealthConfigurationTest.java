package pt.glsmanagement.platform.shipment;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.actuate.amqp.RabbitHealthIndicator;
import org.springframework.boot.actuate.autoconfigure.amqp.RabbitHealthContributorAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.health.HealthContributorAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.mail.MailHealthContributorAutoConfiguration;
import org.springframework.boot.actuate.mail.MailHealthIndicator;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Tests the real application.yml, not a duplicated copy of its health settings. */
class NotificationHealthConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(HealthContributorAutoConfiguration.class,
                    MailHealthContributorAutoConfiguration.class, RabbitHealthContributorAutoConfiguration.class))
            .withBean(JavaMailSenderImpl.class, () -> mock(JavaMailSenderImpl.class))
            .withBean(RabbitTemplate.class, () -> mock(RabbitTemplate.class));

    @Test void disabledNotificationsDoNotRequireSmtpOrRabbitForHealth() {
        runner.withPropertyValues("LTFT_NOTIFICATIONS_ENABLED=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(MailHealthIndicator.class);
            assertThat(context).doesNotHaveBean(RabbitHealthIndicator.class);
        });
    }

    @Test void enabledNotificationsRegisterSmtpAndRabbitHealthIndicators() {
        runner.withPropertyValues("LTFT_NOTIFICATIONS_ENABLED=true").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(MailHealthIndicator.class);
            assertThat(context).hasSingleBean(RabbitHealthIndicator.class);
        });
    }
}
