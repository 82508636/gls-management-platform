package pt.glsmanagement.platform.servicecatalog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
interface SupplierCategoryRepository extends JpaRepository<SupplierCategory,UUID> {
    List<SupplierCategory> findAllByOrderByDesignationAsc();
}
