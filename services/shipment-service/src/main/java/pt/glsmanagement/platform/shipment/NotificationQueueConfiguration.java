package pt.glsmanagement.platform.shipment;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "ltft.notifications", name = "enabled", havingValue = "true")
class NotificationQueueConfiguration {
    static final String QUEUE = "shipment.notification.email";
    static final String DEAD_EXCHANGE = "shipment.notification.dead";
    static final String DEAD_QUEUE = "shipment.notification.email.dead";

    @Bean
    Queue shipmentEmailNotificationQueue() {
        return QueueBuilder.durable(QUEUE)
                .deadLetterExchange(DEAD_EXCHANGE)
                .deadLetterRoutingKey(DEAD_QUEUE)
                .build();
    }

    @Bean
    DirectExchange shipmentNotificationDeadExchange() {
        return new DirectExchange(DEAD_EXCHANGE, true, false);
    }

    @Bean
    Queue shipmentEmailNotificationDeadQueue() {
        return QueueBuilder.durable(DEAD_QUEUE).build();
    }

    @Bean
    Binding shipmentEmailNotificationDeadBinding(@Qualifier("shipmentEmailNotificationDeadQueue") Queue shipmentEmailNotificationDeadQueue,
                                                   @Qualifier("shipmentNotificationDeadExchange") DirectExchange shipmentNotificationDeadExchange) {
        return BindingBuilder.bind(shipmentEmailNotificationDeadQueue)
                .to(shipmentNotificationDeadExchange).with(DEAD_QUEUE);
    }

    @Bean
    SimpleRabbitListenerContainerFactory shipmentEmailListenerFactory(ConnectionFactory connectionFactory) {
        var factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setDefaultRequeueRejected(false);
        factory.setAdviceChain(RetryInterceptorBuilder.stateless()
                .maxAttempts(3)
                .backOffOptions(1000, 2, 5000)
                .recoverer(new RejectAndDontRequeueRecoverer())
                .build());
        return factory;
    }
}
