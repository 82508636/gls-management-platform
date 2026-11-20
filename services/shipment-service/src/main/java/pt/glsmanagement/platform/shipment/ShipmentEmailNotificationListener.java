package pt.glsmanagement.platform.shipment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "ltft.notifications", name = "enabled", havingValue = "true")
class ShipmentEmailNotificationListener {
    private final ObjectMapper mapper;
    private final ShipmentEmailSender sender;

    ShipmentEmailNotificationListener(ObjectMapper mapper, ShipmentEmailSender sender) {
        this.mapper = mapper;
        this.sender = sender;
    }

    @RabbitListener(queues = NotificationQueueConfiguration.QUEUE, containerFactory = "shipmentEmailListenerFactory")
    void receive(Message message) {
        ShipmentEmailNotification notification;
        try {
            notification = mapper.readValue(message.getBody(), ShipmentEmailNotification.class);
        } catch (JsonProcessingException e) {
            throw new AmqpRejectAndDontRequeueException("Invalid notification payload", e);
        } catch (java.io.IOException e) {
            throw new AmqpRejectAndDontRequeueException("Unreadable notification payload", e);
        }
        if (!valid(notification)) {
            throw new AmqpRejectAndDontRequeueException("Invalid notification fields");
        }
        sender.send(notification);
    }

    private boolean valid(ShipmentEmailNotification n) {
        if (n == null || blankOrTooLong(n.notificationId(), 100) || blankOrTooLong(n.shipmentId(), 100)
                || blankOrTooLong(n.shipmentNumber(), 100) || blankOrTooLong(n.recipient(), 254)) return false;
        try {
            var address = new InternetAddress(n.recipient(), true);
            address.validate();
            return n.recipient().equals(address.getAddress());
        } catch (AddressException e) {
            return false;
        }
    }

    private boolean blankOrTooLong(String value, int maximum) {
        return value == null || value.isBlank() || value.length() > maximum;
    }
}
