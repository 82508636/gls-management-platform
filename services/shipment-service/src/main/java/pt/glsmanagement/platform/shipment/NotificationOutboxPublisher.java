package pt.glsmanagement.platform.shipment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "ltft.notifications.enabled", havingValue = "true")
class NotificationSchedulingConfiguration {}

@Component
@ConditionalOnProperty(name = "ltft.notifications.enabled", havingValue = "true")
class NotificationOutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(NotificationOutboxPublisher.class);
    private static final String QUEUE = "shipment.notification.email";
    private final JdbcTemplate db;
    private final RabbitTemplate rabbit;
    private final TransactionTemplate transaction;

    NotificationOutboxPublisher(JdbcTemplate db, RabbitTemplate rabbit, TransactionTemplate transaction) {
        this.db = db;
        this.rabbit = rabbit;
        this.transaction = transaction;
    }

    @Scheduled(fixedDelayString = "${ltft.notifications.email.poll-ms:2000}")
    void publishNext() {
        try {
            transaction.executeWithoutResult(status -> {
                var pending = db.query("SELECT id, payload FROM notification_outbox WHERE published_at IS NULL " +
                                "ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED",
                        (rs, n) -> new Pending(rs.getObject("id", UUID.class), rs.getString("payload")));
                if (pending.isEmpty()) return;
                var item = pending.get(0);
                var properties = new MessageProperties();
                properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
                properties.setContentEncoding(StandardCharsets.UTF_8.name());
                properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                properties.setMessageId(item.id().toString());
                var message = new Message(item.payload().getBytes(StandardCharsets.UTF_8), properties);
                rabbit.invoke(operations -> {
                    var returned = new java.util.concurrent.atomic.AtomicBoolean();
                    var listener = operations.execute(channel -> {
                        channel.queueDeclarePassive(QUEUE);
                        return channel.addReturnListener(result -> returned.set(true));
                    });
                    try {
                        operations.send("", QUEUE, message);
                        operations.waitForConfirmsOrDie(10000);
                        if (returned.get()) throw new IllegalStateException("Notificação não encaminhada para a fila.");
                    } finally {
                        operations.execute(channel -> { channel.removeReturnListener(listener); return null; });
                    }
                    return null;
                });
                db.update("UPDATE notification_outbox SET published_at = now() WHERE id = ?", item.id());
            });
        } catch (Exception e) {
            // The transaction rolls back: the pending record is retried on the next poll.
            log.warn("Não foi possível publicar a notificação; será tentado novamente ({}).", e.getClass().getSimpleName());
        }
    }

    private record Pending(UUID id, String payload) {}
}
