package pt.glsmanagement.platform.pricing;

import org.springframework.data.jpa.repository.*;
import java.util.*;

interface PricingPlanRepository extends JpaRepository<PricingPlan, UUID> {
    boolean existsByCodeIgnoreCaseAndVersion(String code, int version);
    List<PricingPlan> findAllByOrderByUpdatedAtDesc();
    @Query(value="select count(*) from service_price_groups g where g.plan_id=:id and exists (select 1 from jsonb_array_elements(g.data->'rows') r where exists (select 1 from jsonb_each(r->'prices') e where e.value <> 'null'::jsonb))",nativeQuery=true)
    long configuredServiceGroups(@org.springframework.data.repository.query.Param("id") UUID id);
}
