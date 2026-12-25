package com.tomatolive.tracking;

import com.tomatolive.order.Order;
import com.tomatolive.order.OrderStatus;
import com.tomatolive.user.Restaurant;
import com.tomatolive.user.User;
import com.tomatolive.user.UserRole;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EtaCalculatorTest {

    private final EtaCalculator calculator = new EtaCalculator();

    private Order sampleOrder(OrderStatus status) {
        Restaurant rest = new Restaurant(new User("r@t.com", "h", UserRole.RESTAURANT), "Kitchen", 28.6139, 77.2090);
        Order o = new Order();
        o.setRestaurant(rest);
        o.setStatus(status);
        o.setDeliveryLat(28.6500);
        o.setDeliveryLng(77.2500);
        return o;
    }

    @Test
    void etaDecreasesAsRiderApproachesDropoff() {
        Order o = sampleOrder(OrderStatus.PICKED_UP);
        EtaCalculator.EtaResult far = calculator.calculate(o, 28.6140, 77.2090, 22.0);
        EtaCalculator.EtaResult near = calculator.calculate(o, 28.6450, 77.2450, 22.0);

        assertTrue(near.distanceRemainingKm() < far.distanceRemainingKm());
        assertTrue(near.etaMinutes() < far.etaMinutes());
    }

    @Test
    void deliveredOrderReturnsZeroEta() {
        EtaCalculator.EtaResult res = calculator.calculate(sampleOrder(OrderStatus.DELIVERED), 28.65, 77.25, 22.0);
        assertEquals(0, res.etaMinutes());
        assertEquals(0.0, res.distanceRemainingKm());
    }
}
