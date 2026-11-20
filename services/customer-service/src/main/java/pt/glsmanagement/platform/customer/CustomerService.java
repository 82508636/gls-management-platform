package pt.glsmanagement.platform.customer;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.glsmanagement.platform.entity.RecipientRegistration;
import pt.glsmanagement.platform.entity.RecipientRegistrationService;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class CustomerService {
    private final CustomerRepository repository;
    private final CustomerCodeGenerator codeGenerator;
    private final RecipientRegistrationService recipientRegistrationService;
    private final CustomerEditHistory editHistory;

    CustomerService(
            CustomerRepository repository,
            CustomerCodeGenerator codeGenerator,
            RecipientRegistrationService recipientRegistrationService, CustomerEditHistory editHistory) {
        this.repository = repository;
        this.codeGenerator = codeGenerator;
        this.recipientRegistrationService = recipientRegistrationService;
        this.editHistory = editHistory;
    }

    @Transactional(readOnly = true)
    public CustomerPageResponse list(int page, int requestedSize, String query, Boolean active) {
        var pageable = PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(requestedSize, 1), 50),
                Sort.by(Sort.Direction.ASC, "shippingName"));
        var normalizedQuery = query == null || query.isBlank()
                ? null : query.trim().toLowerCase(Locale.ROOT);
        var result = normalizedQuery == null
                ? (active == null ? repository.findAll(pageable) : repository.findAllByActive(active, pageable))
                : repository.search(normalizedQuery, active, pageable);
        return CustomerPageResponse.from(result);
    }

    @Transactional(readOnly = true)
    public CustomerResponse get(UUID id) { return CustomerResponse.from(find(id)); }

    @Transactional(readOnly = true)
    public CustomerShipmentSnapshot shipmentSnapshot(UUID id) {
        var customer = find(id);
        return new CustomerShipmentSnapshot(customer.customerCode(), customer.shippingName());
    }

    @Transactional(readOnly = true)
    public boolean allExist(Set<UUID> ids) {
        return ids.isEmpty() || repository.countByIdIn(ids) == ids.size();
    }

    @Transactional
    public CustomerResponse create(CustomerRequest request) {
        var vat = VatNumberNormalizer.normalize(vatCountry(request), request.vatNumber());
        if (repository.existsByVatKey(vat.key())) {
            throw new DuplicateCustomerVatNumberException(vat.number());
        }
        var customer = repository.save(Customer.create(request, codeGenerator.next(request.agency()), vat));
        synchronizeRecipient(customer);
        return CustomerResponse.from(customer);
    }

    @Transactional
    public CustomerResponse update(UUID id, CustomerRequest request) {
        var customer = find(id);
        var before=CustomerResponse.from(customer);
        if (!customer.agency().equals(request.agency())) {
            throw new IllegalArgumentException("Customer agency is immutable");
        }
        var vat = VatNumberNormalizer.normalize(vatCountry(request), request.vatNumber());
        if (repository.existsByVatKeyAndIdNot(vat.key(), id)) {
            throw new DuplicateCustomerVatNumberException(vat.number());
        }
        customer.updateDetails(request, vat);
        synchronizeRecipient(customer);
        var after=CustomerResponse.from(customer);editHistory.record(id,before,after);return after;
    }

    @Transactional
    public CustomerResponse updateStatus(UUID id, boolean active) {
        var customer = find(id);
        var before=CustomerResponse.from(customer);
        customer.setActive(active);
        var after=CustomerResponse.from(customer);editHistory.record(id,before,after);return after;
    }

    @Transactional
    public void delete(UUID id) { repository.delete(find(id)); }

    private Customer find(UUID id) {
        return repository.findById(id).orElseThrow(() -> new CustomerNotFoundException(id));
    }

    private void synchronizeRecipient(Customer customer) {
        recipientRegistrationService.registerFromCustomer(new RecipientRegistration(
                customer.customerCode(), customer.shippingName(), null, customer.address(), customer.postalCode(),
                customer.locality(), customer.country(), customer.contactEmail(), customer.phone(), customer.mobile()));
    }

    private static String vatCountry(CustomerRequest request) {
        return request.billingCountry() == null || request.billingCountry().isBlank()
                ? request.country() : request.billingCountry();
    }
}
