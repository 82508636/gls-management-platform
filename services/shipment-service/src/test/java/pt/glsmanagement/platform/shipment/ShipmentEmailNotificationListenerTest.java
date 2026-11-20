package pt.glsmanagement.platform.shipment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ShipmentEmailNotificationListenerTest {
    private final ShipmentEmailSender sender = mock(ShipmentEmailSender.class);
    private final ShipmentEmailNotificationListener listener = new ShipmentEmailNotificationListener(new ObjectMapper(), sender);

    @Test
    void sendsValidNotification() {
        listener.receive(message("""
                {"notificationId":"evt-1","shipmentId":"123","shipmentNumber":"LTFT-123","recipient":"teste@example.com"}
                """));
        verify(sender).send(new ShipmentEmailNotification("evt-1", "123", "LTFT-123", "teste@example.com"));
    }

    @Test
    void rejectsMalformedAndInvalidNotifications() {
        assertThrows(AmqpRejectAndDontRequeueException.class, () -> listener.receive(message("{")));
        assertThrows(AmqpRejectAndDontRequeueException.class, () -> listener.receive(message("""
                {"notificationId":"evt-1","shipmentId":"123","shipmentNumber":"LTFT-123","recipient":"invalid address"}
                """)));
        verifyNoInteractions(sender);
    }

    private Message message(String text) {
        return new Message(text.getBytes(StandardCharsets.UTF_8), new MessageProperties());
    }
}
