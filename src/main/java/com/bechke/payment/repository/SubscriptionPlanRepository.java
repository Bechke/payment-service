package com.bechke.payment.repository;

import com.bechke.payment.entity.SubscriptionPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface SubscriptionPlanRepository extends JpaRepository<SubscriptionPlan, Long> {
    Optional<SubscriptionPlan> findByNameAndContext(String name, String context);

    /** Mobile's plan-upgrade screen — only plans currently on offer, scoped to PERSONAL or ORG pricing. */
    List<SubscriptionPlan> findByActiveTrueAndContextOrderByPricePaiseAsc(String context);
}
