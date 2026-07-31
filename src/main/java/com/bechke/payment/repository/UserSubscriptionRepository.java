package com.bechke.payment.repository;

import com.bechke.payment.entity.SubscriptionStatus;
import com.bechke.payment.entity.UserSubscription;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserSubscriptionRepository extends JpaRepository<UserSubscription, Long> {

    Optional<UserSubscription> findByUserId(String userId);

    Optional<UserSubscription> findByUserIdAndStatus(String userId, SubscriptionStatus status);

    Optional<UserSubscription> findByRazorpaySubscriptionId(String razorpaySubscriptionId);
}
