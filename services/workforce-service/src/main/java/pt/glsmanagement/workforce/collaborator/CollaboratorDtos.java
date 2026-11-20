package pt.glsmanagement.workforce.collaborator;

import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.*;

public final class CollaboratorDtos {
    private CollaboratorDtos() {}
    public enum Agency { LTFT }
    public record PersonalUpdate(@NotBlank @Size(max=200) String fullName,
            @NotNull OffsetDateTime updatedAt,
            @NotNull @Size(max=40) Map<@NotBlank @Size(max=40) String,@NotNull @Size(max=2000) String> details) {}
    public record Request(@NotBlank @Size(max=200) String fullName,
            @NotBlank @Size(max=40) String accountProfileId,
            @Size(max=40) String professionalCategoryId,
            @NotNull Agency agency, boolean active,
            @NotNull @Size(max=40) Map<@NotBlank @Size(max=40) String,@NotNull @Size(max=2000) String> details) {}
    public record Summary(UUID id,String code,String fullName,String accountProfileId,
            String professionalCategoryId,Agency agency,boolean active,String companyEmail,String companyMobile) {}
    public record Response(UUID id,String code,Request data,OffsetDateTime createdAt,
                           String createdBy,OffsetDateTime updatedAt,String updatedBy) {}
    public record PageResponse(List<Summary> content,int page,int size,long totalElements,int totalPages) {}
}
