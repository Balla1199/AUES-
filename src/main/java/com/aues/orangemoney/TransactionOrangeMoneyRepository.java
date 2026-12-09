package com.aues.orangemoney;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TransactionOrangeMoneyRepository extends JpaRepository<TransactionOrangeMoney, Integer> {
    Optional<TransactionOrangeMoney> findByOrderId(String orderId);
    Optional<TransactionOrangeMoney> findByNotifToken(String notifToken);
}
