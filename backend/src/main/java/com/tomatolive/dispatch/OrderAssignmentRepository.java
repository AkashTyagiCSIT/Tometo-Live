package com.tomatolive.dispatch;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface OrderAssignmentRepository extends JpaRepository<OrderAssignment, Long> {
    Optional<OrderAssignment> findByOrderId(Long orderId);
    boolean existsByOrderId(Long orderId);
    long countByRiderIdAndReleasedAtIsNull(Long riderId);
}
