package pt.glsmanagement.platform.servicecatalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.*;

interface SupplierRepository extends JpaRepository<SupplierRecord,UUID> {
    List<SupplierRecord> findAllByOrderByCodeAsc();
    @Query(value="select nextval('supplier_code_seq')",nativeQuery=true) long nextCode();
}
