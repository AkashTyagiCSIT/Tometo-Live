package com.tomatolive.support;

import com.tomatolive.dispatch.DispatchOffer;
import com.tomatolive.location.LocationDtos;
import com.tomatolive.order.DelayReason;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderStatus;
import com.tomatolive.order.PaymentStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DelayClassifierTest {

    private final DelayClassifier classifier = new DelayClassifier();

    @Test
    void classifiesPaymentPendingAndRiderUnavailableAndOfferChurn() {
        Instant now = Instant.now();

        Order unpaid = new Order();
        unpaid.setStatus(OrderStatus.PLACED);
        unpaid.setPaymentStatus(PaymentStatus.PENDING);
        assertEquals(DelayReason.PAYMENT_PENDING, classifier.classify(unpaid, List.of(), Optional.empty(), 5, now));

        Order readyNoRiders = new Order();
        readyNoRiders.setStatus(OrderStatus.READY);
        readyNoRiders.setPaymentStatus(PaymentStatus.PAID);
        readyNoRiders.setReadyAt(now.minusSeconds(120));
        assertEquals(DelayReason.RIDER_UNAVAILABLE, classifier.classify(readyNoRiders, List.of(), Optional.empty(), 0, now));

        DispatchOffer e1 = new DispatchOffer(1L, 1L, 1, 1.0, false, now.minusSeconds(90), now.minusSeconds(60));
        e1.setStatus(DispatchOffer.Status.EXPIRED);
        DispatchOffer e2 = new DispatchOffer(1L, 2L, 2, 1.5, false, now.minusSeconds(60), now.minusSeconds(30));
        e2.setStatus(DispatchOffer.Status.EXPIRED);
        assertEquals(DelayReason.OFFER_EXPIRED_CHURN,
                classifier.classify(readyNoRiders, List.of(e1, e2), Optional.empty(), 3, now));
    }

    @Test
    void classifiesOfflineAssignedRider() {
        Instant now = Instant.now();
        Order o = new Order();
        o.setStatus(OrderStatus.PICKED_UP);
        o.setAssignedRider(new com.tomatolive.user.Rider());
        LocationDtos.RiderLocationState offlineState =
                new LocationDtos.RiderLocationState(1L, 28.61, 77.21, 20.0, now.minusSeconds(120).toEpochMilli(), false);

        assertEquals(DelayReason.RIDER_OFFLINE, classifier.classify(o, List.of(), Optional.of(offlineState), 5, now));
    }
}
