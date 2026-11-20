package pt.glsmanagement.platform.shipment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in: requires only the isolated containers in compose.notifications.test.yaml. */
@EnabledIfEnvironmentVariable(named = "LTFT_RUN_NOTIFICATION_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:15441/ltft_notification_test",
        "spring.datasource.username=ltft_test", "spring.datasource.password=ltft_test_only",
        "spring.rabbitmq.host=127.0.0.1", "spring.rabbitmq.port=15673",
        "spring.rabbitmq.username=guest", "spring.rabbitmq.password=guest",
        "spring.mail.host=127.0.0.1", "spring.mail.port=11026",
        "spring.mail.properties.mail.smtp.connectiontimeout=1000",
        "spring.mail.properties.mail.smtp.timeout=1000",
        "spring.mail.properties.mail.smtp.writetimeout=1000",
        "ltft.notifications.enabled=true", "ltft.notifications.from=test@ltft.local",
        "ltft.notifications.email.poll-ms=3600000"
})
class NotificationPipelineIntegrationTest {
    @Autowired JdbcTemplate db;
    @Autowired RabbitTemplate rabbit;
    @Autowired NotificationOutboxPublisher publisher;
    @Autowired JavaMailSenderImpl mail;
    @Autowired ObjectMapper mapper;

    @Test
    void publishesAndDeliversOnceThenRecoversAfterSmtpFailure() throws Exception {
        // This assertion runs before any test writes; the test has no reference to a work database.
        assertThat(db.queryForObject("select current_database()", String.class)).isEqualTo("ltft_notification_test");
        var initialMailCount = mailCount();
        assertThat(initialMailCount).isGreaterThanOrEqualTo(0);
        await(() -> queueSize(NotificationQueueConfiguration.QUEUE) >= 0
                && queueSize(NotificationQueueConfiguration.DEAD_QUEUE) >= 0, "queues were not declared");
        assertThat(queueSize(NotificationQueueConfiguration.DEAD_QUEUE)).isZero();
        var first = fixture();
        publisher.publishNext();
        await(() -> deliveryCount(first.id()) == 1 && mailCount() == initialMailCount + 1,
                "first event was not delivered to Mailpit");
        assertThat(published(first.id())).isTrue();
        assertThat(mailCount()).isEqualTo(initialMailCount + 1);

        // Replay the same event through the actual broker: idempotency prevents ordinary duplicates.
        rabbit.send("", NotificationQueueConfiguration.QUEUE, message(first));
        await(() -> queueSize(NotificationQueueConfiguration.QUEUE) == 0, "replayed event was not consumed");
        Thread.sleep(1200); // Give an accidentally repeated SMTP delivery time to reach Mailpit.
        assertThat(deliveryCount(first.id())).isEqualTo(1);
        assertThat(mailCount()).isEqualTo(initialMailCount + 1);

        // Simulate unavailable SMTP locally and verify failed attempts reach the DLQ.
        var second = fixture();
        try {
            mail.setPort(11027);
            publisher.publishNext();
            await(() -> queueSize(NotificationQueueConfiguration.DEAD_QUEUE) >= 1, "failed event did not reach the dead-letter queue");
            assertThat(deliveryCount(second.id())).isZero();
            assertThat(mailCount()).isEqualTo(initialMailCount + 1);
        } finally {
            mail.setPort(11026);
        }
        Message failed = rabbit.receive(NotificationQueueConfiguration.DEAD_QUEUE, 3000);
        assertThat(failed).isNotNull();
        rabbit.send("", NotificationQueueConfiguration.QUEUE, failed);
        await(() -> deliveryCount(second.id()) == 1 && mailCount() == initialMailCount + 2,
                "replayed event was not delivered after SMTP recovery");
        assertThat(mailCount()).isEqualTo(initialMailCount + 2);
    }

    private Event fixture() throws Exception {
        var shipmentId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var number = "TEST-" + eventId.toString().substring(0, 8);
        db.update("INSERT INTO shipments (id,shipment_number,external_reference,customer_id,customer_code,customer_name,"
                + "recipient_id,recipient_designation,recipient_address,recipient_postal_code,recipient_locality,recipient_country,"
                + "pricing_plan_id,pricing_plan_code,pricing_plan_version,route_code,route_designation,shipment_date,due_date,"
                + "parcel_count,actual_weight_kg,volumetric_weight_kg,chargeable_weight_kg,base_price,fuel_surcharge,"
                + "subtotal,vat,total,currency,shipment_status,payment_status,created_at,created_by) "
                + "VALUES (?,?,?,?,'123456','Teste',?,'Teste','Rua teste','4820-000','Fafe','PT',?,'TEST',1,'TEST','Teste',"
                + "CURRENT_DATE,CURRENT_DATE,1,1,0,1,1,0,1,0,1,'EUR','CREATED','PENDING',now(),'teste')",
                shipmentId, number, number, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var payload = mapper.writeValueAsString(new NotificationOutbox.EmailEvent(eventId, shipmentId, number, "teste@example.org"));
        db.update("INSERT INTO notification_outbox(id,shipment_id,payload) VALUES (?,?,?)", eventId, shipmentId, payload);
        return new Event(eventId, payload);
    }

    private Message message(Event event) {
        var properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setMessageId(event.id().toString());
        return new Message(event.payload().getBytes(StandardCharsets.UTF_8), properties);
    }

    private boolean published(UUID id) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT published_at IS NOT NULL FROM notification_outbox WHERE id=?", Boolean.class, id));
    }
    private int deliveryCount(UUID id) {
        return db.queryForObject("SELECT count(*) FROM email_notification_delivery WHERE notification_id=?", Integer.class, id.toString());
    }
    private int queueSize(String name) {
        var info = new RabbitAdmin(rabbit.getConnectionFactory()).getQueueInfo(name);
        return info == null ? -1 : info.getMessageCount();
    }
    private int mailCount() {
        try {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:18026/api/v1/messages"))
                    .timeout(Duration.ofSeconds(3)).GET().build();
            var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return -1;
            return mapper.readTree(response.body()).path("total").asInt(-1);
        } catch (Exception e) { return -1; }
    }
    private static void await(BooleanSupplier condition, String failure) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(200);
        }
        throw new AssertionError(failure);
    }
    private record Event(UUID id, String payload) {}
}
