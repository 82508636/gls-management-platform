package pt.glsmanagement.platform.shipment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

final class CollectionDtos {
    enum Status { REQUESTED,SCHEDULED,IN_COLLECTION,COLLECTED,CANCELLED }
    record Data(
        @NotNull UUID customerId,@NotNull LocalDate requestedDate,
        LocalTime fromTime,LocalTime toTime,
        @NotBlank @Size(max=200) String contactName,
        @NotBlank @Size(max=50) String phone,
        @NotBlank @Size(max=500) String address,
        @NotBlank @Size(max=20) String postalCode,
        @NotBlank @Size(max=120) String locality,
        @NotBlank @Pattern(regexp="[A-Z]{2}") String country,
        @Min(1) @Max(10000) int parcelCount,
        @NotNull @DecimalMin(value="0",inclusive=false) @DecimalMax("9999999") BigDecimal weightKg,
        @Size(max=2000) String notes
    ) {
        void validate(){
            if((fromTime==null)!=(toTime==null)||fromTime!=null&&!fromTime.isBefore(toTime))throw ShipmentException.invalidData();
        }
    }
    record Update(@NotNull @Min(0) Long version,@NotNull @Min(0) Long revision,@NotNull @Valid ShipmentRequest shipment) {}
    record StateChange(@NotNull @Min(0) Long version,@NotNull Status status) {}
    record Response(UUID id,String number,String customerName,Status status,Data data,long version,
                    OffsetDateTime createdAt,String createdBy,OffsetDateTime updatedAt,String updatedBy,UUID shipmentId,String shipmentNumber) {}
    record Page(List<Response> content,int page,int totalPages,long totalElements) {}
}
