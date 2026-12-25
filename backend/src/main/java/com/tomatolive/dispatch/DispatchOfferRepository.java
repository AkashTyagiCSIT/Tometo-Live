package com.tomatolive.dispatch;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DispatchOfferRepository extends JpaRepository<DispatchOffer, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM DispatchOffer d WHERE d.id = :id")
    Optional<DispatchOffer> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT d FROM DispatchOffer d WHERE d.riderId = :riderId AND d.status = 'PENDING' AND d.expiresAt > :now ORDER BY d.offeredAt DESC")
    List<DispatchOffer> findActivePendingForRider(@Param("riderId") Long riderId, @Param("now") Instant now);

    List<DispatchOffer> findByOrderIdOrderByAttemptNumberAscOfferedAtAsc(Long orderId);

    @Query("SELECT d.riderId FROM DispatchOffer d WHERE d.orderId = :orderId")
    List<Long> findOfferedRiderIdsForOrder(@Param("orderId") Long orderId);

    @Query("SELECT CASE WHEN COUNT(d) > 0 THEN true ELSE false END FROM DispatchOffer d " +
           "WHERE d.orderId = :orderId AND d.status = 'PENDING' AND d.expiresAt > :now")
    boolean existsActivePendingOffer(@Param("orderId") Long orderId, @Param("now") Instant now);

    @Query("SELECT DISTINCT d.riderId FROM DispatchOffer d WHERE d.status = 'PENDING' AND d.expiresAt > :now")
    List<Long> findRiderIdsWithActivePendingOffer(@Param("now") Instant now);

    @Query("SELECT COUNT(d) FROM DispatchOffer d " +
           "WHERE d.riderId = :riderId AND d.status = 'PENDING' AND d.expiresAt > :now")
    long countActivePendingForRider(@Param("riderId") Long riderId, @Param("now") Instant now);

    @Query("SELECT d FROM DispatchOffer d WHERE d.riderId = :riderId AND d.status = 'PENDING' AND d.expiresAt > :now")
    List<DispatchOffer> findPendingOffersToReassignForFullRider(@Param("riderId") Long riderId, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE DispatchOffer d SET d.status = 'CANCELLED', d.respondedAt = :now " +
           "WHERE d.orderId = :orderId AND d.status = 'PENDING' AND d.id <> :acceptedOfferId")
    int cancelOtherPendingOffers(@Param("orderId") Long orderId,
                                 @Param("acceptedOfferId") Long acceptedOfferId,
                                 @Param("now") Instant now);

    @Modifying
    @Query("UPDATE DispatchOffer d SET d.status = 'CANCELLED', d.respondedAt = :now " +
           "WHERE d.orderId = :orderId AND d.status = 'PENDING'")
    int cancelAllPendingForOrder(@Param("orderId") Long orderId, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE DispatchOffer d SET d.status = 'EXPIRED', d.respondedAt = :now " +
           "WHERE d.id = :offerId AND d.status = 'PENDING' AND d.expiresAt <= :now")
    int expireIfOverdue(@Param("offerId") Long offerId, @Param("now") Instant now);

    @Query(value = "SELECT * FROM dispatch_offers WHERE status = 'PENDING' AND expires_at <= :now " +
                   "ORDER BY expires_at ASC LIMIT 50 FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<DispatchOffer> claimExpiredBatch(@Param("now") Instant now);

    long countByOrderIdAndStatus(Long orderId, DispatchOffer.Status status);
}
