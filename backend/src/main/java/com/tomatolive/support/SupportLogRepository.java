package com.tomatolive.support;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SupportLogRepository extends JpaRepository<SupportLog, Long> {
    List<SupportLog> findByOrderIdOrderByCreatedAtDesc(Long orderId);
}
