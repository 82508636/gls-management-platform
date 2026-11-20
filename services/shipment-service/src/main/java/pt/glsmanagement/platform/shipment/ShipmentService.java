package pt.glsmanagement.platform.shipment;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
class ShipmentService {
    @org.springframework.beans.factory.annotation.Autowired private org.springframework.beans.factory.ObjectProvider<CustomerRecipientPreferences> recipientPreferences;
    @org.springframework.beans.factory.annotation.Autowired private CollectionLink collectionLink;
    @org.springframework.beans.factory.annotation.Autowired private com.fasterxml.jackson.databind.ObjectMapper mapper;
    @org.springframework.beans.factory.annotation.Autowired private jakarta.validation.Validator validator;
    @org.springframework.beans.factory.annotation.Autowired private ShipmentHistoryRepository history;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private NotificationOutbox notificationOutbox;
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
    ShipmentResponse createComplete(ShipmentRequest request,String actor) {
        ShipmentFormDetails.validate(request,mapper,validator);
        return create(request,actor);
    }

    @Transactional(readOnly=true)
    ShipmentResponse get(UUID id) {return ShipmentResponse.from(shipments.findById(id).orElseThrow(ShipmentException::notFound));}

    @Transactional(readOnly=true)
    List<ShipmentHistory.Entry> history(UUID id) {
        get(id);
        return history.findByShipmentIdOrderByRevisionDesc(id).stream().map(ShipmentHistory::entry).toList();
    }

    @Transactional
    ShipmentResponse update(UUID id,long revision,ShipmentRequest request,String actor) {
        collectionLink.guard(id);
        var shipment=shipments.findById(id).orElseThrow(ShipmentException::notFound);
        if(shipment.revision()!=revision)throw ShipmentException.conflict("O envio foi alterado por outro utilizador. Volte a abrir o envio antes de editar.");
        if(!shipment.editable())throw ShipmentException.conflict("Só pode editar envios criados e ainda por pagar.");
        if(request.paymentStatus()!=shipment.paymentStatus())throw ShipmentException.invalidData();
        ShipmentFormDetails.validate(request,mapper,validator);
        validateDates(request);
        var customer=customers.customer(request.customerId());
        var quote=pricing.quote(request);
        validateQuote(request,quote);
        var before=mapper.valueToTree(ShipmentResponse.from(shipment));
        var recipient=customers.register(request.recipient());
        shipment.replace(Shipment.create(shipment.shipmentNumber(),customer,recipient,request,quote,actor));
        shipments.flush(); // Optimistic version check occurs before recording the committed audit.
        var result=ShipmentResponse.from(shipment);
        collectionLink.sync(result,request,actor);
        if(shipment.revision()!=revision)history.save(new ShipmentHistory(id,shipment.revision(),actor,before,mapper.valueToTree(result)));
        return result;
    }

    @Transactional
    ShipmentResponse notes(UUID id,ShipmentController.Notes notes,String actor) {
        collectionLink.guard(id);
        var shipment=shipments.findById(id).orElseThrow(ShipmentException::notFound);
        if(shipment.revision()!=notes.revision())throw ShipmentException.conflict("O envio foi alterado por outro utilizador. Volte a abrir o envio antes de editar.");
        if(!shipment.editable())throw ShipmentException.conflict("Só pode editar envios criados e ainda por pagar.");
        var before=mapper.valueToTree(ShipmentResponse.from(shipment));
        shipment.notes(notes,mapper);
        shipments.flush();
        var result=ShipmentResponse.from(shipment);
        collectionLink.sync(result,result.editRequest(),actor);
        if(shipment.revision()!=notes.revision())history.save(new ShipmentHistory(id,shipment.revision(),actor,before,mapper.valueToTree(result)));
        return result;
    }

    @Transactional
    ShipmentResponse create(ShipmentRequest request, String actor) {
        validateDates(request);
        if(request.formDetails()!=null && (!request.formDetails().isObject() || request.formDetails().toString().length()>65536))
            throw ShipmentException.invalidData();
        var customer = customers.customer(request.customerId());
        var quote = pricing.quote(request);
        validateQuote(request,quote);
        var recipient = customers.register(request.recipient());
        var number = numbers.next(request.shipmentDate());
        var normalizedActor = actor == null || actor.isBlank() ? "Sistema" : actor.trim();
        var shipment = shipments.save(Shipment.create(
                number, customer, recipient, request, quote, normalizedActor));
        var response = ShipmentResponse.from(shipment);
        if (notificationOutbox != null && notificationOutbox.shouldRecord(request.formDetails())) {
            shipments.flush();
            notificationOutbox.record(response, request.formDetails());
        }
        return response;
    }

    private static void validateQuote(ShipmentRequest request,Shipment.PricingQuote quote) {
        var expected=request.expectedPrice();
        if(expected!=null && (!expected.planId().equals(quote.planId()) || expected.planVersion()!=quote.planVersion()
                || expected.subtotal().compareTo(quote.subtotal())!=0 || expected.vat().compareTo(quote.vat())!=0
                || expected.total().compareTo(quote.total())!=0 || !expected.currency().equals(quote.currency())))
            throw ShipmentException.calculationInvalid("O preço foi alterado. Reveja o cálculo atualizado antes de gravar novamente.");
        if (!request.recipient().country().equalsIgnoreCase(quote.destinationCountry())) {
            throw ShipmentException.invalidData();
        }
    }

    @Transactional(readOnly = true)
    ShipmentPageResponse list(int page, int size) {
        return list(page,size,"",null);
    }

    @Transactional(readOnly = true)
    ShipmentPageResponse list(int page, int size, String query, ShipmentStatus status) {
        return list(page,size,ShipmentFilter.basic(query,status));
    }

    @Transactional(readOnly = true)
    ShipmentPageResponse list(int page,int size,ShipmentFilter filters) {
        filters.validate();
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50),
                Sort.by(Sort.Order.desc("shipmentDate"), Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        var search=filters.query()==null?"":filters.query().trim();
        if(search.length()>200)throw ShipmentException.invalidData();
        org.springframework.data.jpa.domain.Specification<Shipment> filter=(root,q,cb)->{
            var conditions=new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if(filters.status()!=null)conditions.add(cb.equal(root.get("shipmentStatus"),filters.status()));
            if(filters.paymentStatus()!=null)conditions.add(cb.equal(root.get("paymentStatus"),filters.paymentStatus()));
            if(Boolean.TRUE.equals(filters.hideFinished()))conditions.add(cb.not(root.get("shipmentStatus").in(ShipmentStatus.DELIVERED,ShipmentStatus.CANCELLED)));
            if(filters.from()!=null)conditions.add(cb.greaterThanOrEqualTo(root.get("shipmentDate"),filters.from()));
            if(filters.to()!=null)conditions.add(cb.lessThanOrEqualTo(root.get("shipmentDate"),filters.to()));
            if(filters.minParcels()!=null)conditions.add(cb.ge(root.get("parcelCount"),filters.minParcels()));
            if(filters.maxParcels()!=null)conditions.add(cb.le(root.get("parcelCount"),filters.maxParcels()));
            if(filters.minWeight()!=null)conditions.add(cb.ge(root.get("actualWeightKg"),filters.minWeight()));
            if(filters.maxWeight()!=null)conditions.add(cb.le(root.get("actualWeightKg"),filters.maxWeight()));
            if(filters.country()!=null&&!filters.country().isBlank())conditions.add(cb.equal(cb.upper(root.get("recipientCountry")),filters.country().toUpperCase(java.util.Locale.ROOT)));
            if(filters.route()!=null&&!filters.route().isBlank())conditions.add(cb.or(
                cb.like(cb.lower(root.get("routeCode")),ShipmentFilter.pattern(filters.route()),'!'),
                cb.like(cb.lower(root.get("routeDesignation")),ShipmentFilter.pattern(filters.route()),'!')));
            if(filters.customer()!=null&&!filters.customer().isBlank())conditions.add(cb.or(
                cb.like(cb.lower(root.get("customerCode")),ShipmentFilter.pattern(filters.customer()),'!'),
                cb.like(cb.lower(root.get("customerName")),ShipmentFilter.pattern(filters.customer()),'!')));
            for(var pair:new String[][]{{"recipientPostalCode",filters.postalCode()},{"createdBy",filters.createdBy()}}){
                if(pair[1]!=null&&!pair[1].isBlank())conditions.add(cb.like(cb.lower(root.get(pair[0])),ShipmentFilter.pattern(pair[1]),'!'));
            }
            if(!search.isEmpty()){
                var pattern="%"+search.toLowerCase(java.util.Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
                var terms=new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
                java.util.stream.Stream.of("shipmentNumber","externalReference","customerCode","customerName","recipientCode","recipientDesignation","recipientPostalCode","routeCode","routeDesignation")
                    .forEach(field->terms.add(cb.like(cb.lower(root.get(field)),pattern,'!')));
                for(var reference:List.of("reference","reference2"))terms.add(cb.like(cb.lower(
                    cb.function("jsonb_extract_path_text",String.class,root.get("formDetails"),cb.literal(reference))),pattern,'!'));
                conditions.add(cb.or(terms.toArray(jakarta.persistence.criteria.Predicate[]::new)));
            }
            return cb.and(conditions.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        var result=shipments.findAll(filter,pageable);
        // An edit may remove the last result on the current page. Clamp using the
        // filtered total, never display an impossible page number or drop filters.
        if(pageable.getPageNumber()>0 && pageable.getPageNumber()>=result.getTotalPages())
            result=shipments.findAll(filter,PageRequest.of(Math.max(0,result.getTotalPages()-1),pageable.getPageSize(),pageable.getSort()));
        return ShipmentPageResponse.from(result);
    }

    @Transactional(readOnly = true)
    List<CustomerAccountServiceResponse> customerServices(UUID customerId) {
        customers.customer(customerId);
        return shipments.findByCustomerIdOrderByShipmentDateDescCreatedAtDesc(customerId).stream()
                .map(CustomerAccountServiceResponse::from).toList();
    }

    @Transactional(readOnly = true)
    List<CustomerRecipientResponse> customerRecipients(UUID customerId) {
        return customerRecipients(customerId,false);
    }

    @Transactional(readOnly = true)
    List<CustomerRecipientResponse> customerRecipients(UUID customerId,boolean includeHidden) {
        customers.customer(customerId);
        var unique = new java.util.LinkedHashMap<List<String>, CustomerRecipientResponse>();
        for (var shipment : shipments.findByCustomerIdOrderByShipmentDateDescCreatedAtDesc(customerId)) {
            var key = List.of(shipment.recipientId().toString(), shipment.recipientAddress(), shipment.recipientPostalCode(),
                    shipment.recipientLocality(), shipment.recipientCountry());
            var sourceKey=CustomerRecipientPreferences.key(key);
            unique.putIfAbsent(key, new CustomerRecipientResponse(shipment.recipientCode(), shipment.recipientDesignation(),
                    shipment.recipientAddress(), shipment.recipientPostalCode(), shipment.recipientLocality(),
                    shipment.recipientCountry(), shipment.shipmentDate(),sourceKey,false,0));
        }
        var list=List.copyOf(unique.values());
        return recipientPreferences==null?list:recipientPreferences.getObject().merge(customerId,list,includeHidden);
    }

    private static void validateDates(ShipmentRequest request) {
        if (request.dueDate() != null && request.dueDate().isBefore(request.shipmentDate())) {
            throw ShipmentException.invalidData();
        }
    }
}
