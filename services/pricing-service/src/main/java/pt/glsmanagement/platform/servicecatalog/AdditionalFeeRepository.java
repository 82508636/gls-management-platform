package pt.glsmanagement.platform.servicecatalog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
interface AdditionalFeeRepository extends JpaRepository<AdditionalFee, UUID> {
    List<AdditionalFee> findAllByOrderByDisplayOrderAscCodeAsc();
    boolean existsByCode(String code);
    boolean existsByCodeAndIdNot(String code, UUID id);
}
