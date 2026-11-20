package pt.glsmanagement.workforce.collaborator;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.domain.*;
import org.springframework.data.repository.query.Param;
import java.util.UUID;

interface CollaboratorRepository extends JpaRepository<Collaborator,UUID> {
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Collaborator c where c.id=:id")
    java.util.Optional<Collaborator> findForUpdate(@Param("id") UUID id);
    @Query(value="select nextval('collaborator_code_seq')",nativeQuery=true) long nextCode();
    @Query("select c from Collaborator c where (:active is null or c.active=:active) and (lower(c.fullName) like :query escape '\\' or lower(c.code) like :query escape '\\')")
    Page<Collaborator> search(@Param("query") String query,@Param("active") Boolean active,Pageable pageable);
}
