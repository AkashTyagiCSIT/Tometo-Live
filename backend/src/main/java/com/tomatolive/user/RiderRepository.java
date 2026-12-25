package com.tomatolive.user;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RiderRepository extends JpaRepository<Rider, Long> {

    Optional<Rider> findByUserId(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Rider r WHERE r.id = :id")
    Optional<Rider> findByIdForUpdate(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Rider r SET r.activeOrdersCount = r.activeOrdersCount + 1, r.version = r.version + 1 " +
           "WHERE r.id = :riderId AND r.activeOrdersCount < r.maxCapacity")
    int tryIncrementActiveOrders(@Param("riderId") Long riderId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Rider r SET r.activeOrdersCount = r.activeOrdersCount - 1, r.version = r.version + 1 " +
           "WHERE r.id = :riderId AND r.activeOrdersCount > 0")
    int tryDecrementActiveOrders(@Param("riderId") Long riderId);

    @Modifying
    @Query("UPDATE Rider r SET r.online = false WHERE r.online = true AND r.lastLocationAt < :cutoff")
    int markOfflineBefore(@Param("cutoff") Instant cutoff);

    @Modifying
    @Query("UPDATE Rider r SET r.online = true, r.lastLatitude = :lat, r.lastLongitude = :lng, r.lastLocationAt = :at " +
           "WHERE r.id = :riderId")
    int updateLastLocation(@Param("riderId") Long riderId,
                           @Param("lat") double lat,
                           @Param("lng") double lng,
                           @Param("at") Instant at);

    @Query("SELECT r FROM Rider r WHERE r.online = true AND r.activeOrdersCount < r.maxCapacity")
    List<Rider> findOnlineWithSpareCapacity();

    long countByOnlineTrue();

    @Query("SELECT COUNT(r) FROM Rider r WHERE r.online = true AND r.activeOrdersCount < r.maxCapacity")
    long countOnlineWithSpareCapacity();
}
