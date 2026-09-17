package pt.glsmanagement.platform.shipment;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
class ShipmentService {
    private final ShipmentRepository shipments;
    private final ShipmentNumberGenerator numbers;
    private final RemoteCustomerService customers;
    private final RemotePricingService pricing;

    ShipmentService(ShipmentRepository shipments, ShipmentNumberGenerator numbers,
                    RemoteCustomerService customers, RemotePricingService pricing) {
        this.shipments = shipments;
        this.numbers = numbers;
        this.customers = customers;
        this.pricing = pricing;
    }

    @Transactional
    ShipmentResponse create(ShipmentRequest request, String actor) {
        validateDates(request);
        var customer = customers.customer(request.customerId());
        var quote = pricing.quote(request);
        if (!request.recipient().country().equalsIgnoreCase(quote.destinationCountry())) {
            throw ShipmentException.invalidData();
        }
        var recipient = customers.register(request.recipient());
        var number = numbers.next(request.shipmentDate());
        var normalizedActor = actor == null || actor.isBlank() ? "Sistema" : actor.trim();
        return ShipmentResponse.from(shipments.save(Shipment.create(
                number, customer, recipient, request, quote, normalizedActor)));
    }

    @Transactional(readOnly = true)
    ShipmentPageResponse list(int page, int size) {
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50),
                Sort.by(Sort.Order.desc("shipmentDate"), Sort.Order.desc("createdAt")));
        return ShipmentPageResponse.from(shipments.findAll(pageable));
    }

    @Transactional(readOnly = true)
    List<CustomerAccountServiceResponse> customerServices(UUID customerId) {
        customers.customer(customerId);
        return shipments.findByCustomerIdOrderByShipmentDateDescCreatedAtDesc(customerId).stream()
                .map(CustomerAccountServiceResponse::from).toList();
    }

    private static void validateDates(ShipmentRequest request) {
        if (request.dueDate() != null && request.dueDate().isBefore(request.shipmentDate())) {
            throw ShipmentException.invalidData();
        }
    }
}
