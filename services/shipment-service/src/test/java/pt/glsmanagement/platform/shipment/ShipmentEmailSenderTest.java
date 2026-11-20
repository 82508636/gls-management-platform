package pt.glsmanagement.platform.shipment;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShipmentEmailSenderTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final JavaMailSender mail = mock(JavaMailSender.class);
    private final ShipmentEmailSender sender = new ShipmentEmailSender(jdbc, mail, "notificacoes@ltft.local");
    private final ShipmentEmailNotification notification = new ShipmentEmailNotification("evt-1", "1", "LTFT-1", "teste@example.com");

    @Test
    void sendsFirstOccurrence() {
        when(jdbc.update(anyString(), eq("evt-1"))).thenReturn(1);
        sender.send(notification);
        verify(mail).send(any(SimpleMailMessage.class));
    }

    @Test
    void skipsAlreadyDeliveredNotification() {
        when(jdbc.update(anyString(), eq("evt-1"))).thenReturn(0);
        sender.send(notification);
        verifyNoInteractions(mail);
    }
}
