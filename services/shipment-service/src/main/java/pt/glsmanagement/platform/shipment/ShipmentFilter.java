package pt.glsmanagement.platform.shipment;

import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;
import java.math.BigDecimal;
import java.time.LocalDate;

public record ShipmentFilter(
    @Size(max=200) String query, ShipmentStatus status, PaymentStatus paymentStatus,
    @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,
    @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to,
    @Size(max=60) String route, @Size(max=200) String customer,
    @Pattern(regexp="(?i)[a-z]{2}|") String country, @Size(max=20) String postalCode,
    @Size(max=120) String createdBy, @Min(1) Integer minParcels, @Min(1) Integer maxParcels,
    @DecimalMin("0") BigDecimal minWeight, @DecimalMin("0") BigDecimal maxWeight,
    Boolean hideFinished
) {
    static ShipmentFilter basic(String query,ShipmentStatus status) {return new ShipmentFilter(query,status,null,null,null,null,null,null,null,null,null,null,null,null,false);}
    void validate() {
        if((from!=null&&to!=null&&from.isAfter(to))||
           (minParcels!=null&&maxParcels!=null&&minParcels>maxParcels)||
           (minWeight!=null&&maxWeight!=null&&minWeight.compareTo(maxWeight)>0))throw ShipmentException.invalidData();
    }
    static String pattern(String text){return "%"+text.trim().toLowerCase(java.util.Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";}
}
