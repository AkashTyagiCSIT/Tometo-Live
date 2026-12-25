package com.tomatolive.order;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    @Query("SELECT o FROM Order o JOIN FETCH o.customer JOIN FETCH o.restaurant LEFT JOIN FETCH o.assignedRider LEFT JOIN FETCH o.items WHERE o.id = :id")
    Optional<Order> findDetailedById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT DISTINCT o FROM Order o JOIN FETCH o.restaurant LEFT JOIN FETCH o.assignedRider LEFT JOIN FETCH o.items WHERE o.customer.id = :customerId ORDER BY o.createdAt DESC")
    List<Order> findByCustomerIdDetailed(@Param("customerId") Long customerId);

    @Query("SELECT DISTINCT o FROM Order o JOIN FETCH o.customer JOIN FETCH o.restaurant LEFT JOIN FETCH o.assignedRider LEFT JOIN FETCH o.items WHERE o.restaurant.id = :restaurantId ORDER BY o.createdAt DESC")
    List<Order> findByRestaurantIdDetailed(@Param("restaurantId") Long restaurantId);

    @Query("SELECT DISTINCT o FROM Order o JOIN FETCH o.customer JOIN FETCH o.restaurant LEFT JOIN FETCH o.items WHERE o.assignedRider.id = :riderId AND o.status IN ('READY', 'PICKED_UP') ORDER BY o.updatedAt DESC")
    List<Order> findActiveByRiderId(@Param("riderId") Long riderId);

    @Query("SELECT DISTINCT o FROM Order o JOIN FETCH o.customer JOIN FETCH o.restaurant LEFT JOIN FETCH o.assignedRider LEFT JOIN FETCH o.items ORDER BY o.createdAt DESC")
    List<Order> findTopRecentDetailed();

    long countByStatus(OrderStatus status);

    long countByStatusAndAssignedRiderIsNull(OrderStatus status);
}
