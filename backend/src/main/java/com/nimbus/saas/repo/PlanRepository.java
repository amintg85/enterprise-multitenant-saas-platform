package com.nimbus.saas.repo;

import com.nimbus.saas.domain.Plan;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlanRepository extends JpaRepository<Plan, UUID> {
    Optional<Plan> findByCode(String code);

    Optional<Plan> findByStripePriceId(String stripePriceId);

    List<Plan> findAllByOrderBySortOrder();
}
