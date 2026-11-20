package pt.glsmanagement.platform.shipment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(prefix = "ltft.notifications", name = "enabled", havingValue = "true")
class ShipmentEmailSender {
    private final JdbcTemplate jdbc;
    private final JavaMailSender mail;
    private final String from;

    ShipmentEmailSender(JdbcTemplate jdbc, JavaMailSender mail, @Value("${ltft.notifications.from}") String from) {
        this.jdbc = jdbc;
        this.mail = mail;
        this.from = from;
    }

    @Transactional
    public void send(ShipmentEmailNotification notification) {
        // The unique insert serializes concurrent deliveries of the same event.
        int inserted = jdbc.update("INSERT INTO email_notification_delivery (notification_id) VALUES (?) ON CONFLICT DO NOTHING",
                notification.notificationId());
        if (inserted == 0) return;
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(notification.recipient());
        message.setSubject("LTFT — envio criado");
        message.setText("O envio " + notification.shipmentNumber() + " foi criado.\n\nLTFT");
        mail.send(message);
    }
}
