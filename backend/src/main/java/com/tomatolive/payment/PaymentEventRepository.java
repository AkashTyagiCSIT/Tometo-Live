package com.tomatolive.payment;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface PaymentEventRepository extends JpaRepository<PaymentEvent, String> {
    List<PaymentEvent> findByOrderIdOrderByProcessedAtDesc(Long orderId);
}
