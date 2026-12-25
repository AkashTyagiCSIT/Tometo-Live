package com.tomatolive.order;

import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;
import com.tomatolive.user.UserRole;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OrderStateMachineTest {

    private final OrderStateMachine sm = new OrderStateMachine();

    private Order order(OrderStatus status, PaymentStatus paymentStatus) {
        Order o = new Order();
        o.setStatus(status);
        o.setPaymentStatus(paymentStatus);
        return o;
    }

    @Test
    void happyPathTransitionsSucceedWhenPaid() {
        assertDoesNotThrow(() -> sm.validateTransition(order(OrderStatus.PLACED, PaymentStatus.PAID), OrderStatus.ACCEPTED, UserRole.RESTAURANT));
        assertDoesNotThrow(() -> sm.validateTransition(order(OrderStatus.ACCEPTED, PaymentStatus.PAID), OrderStatus.READY, UserRole.RESTAURANT));
        assertDoesNotThrow(() -> sm.validateTransition(order(OrderStatus.READY, PaymentStatus.PAID), OrderStatus.PICKED_UP, UserRole.RIDER));
        assertDoesNotThrow(() -> sm.validateTransition(order(OrderStatus.PICKED_UP, PaymentStatus.PAID), OrderStatus.DELIVERED, UserRole.RIDER));
    }

    @Test
    void cannotAcceptUnpaidOrder() {
        ApiException ex = assertThrows(ApiException.class,
                () -> sm.validateTransition(order(OrderStatus.PLACED, PaymentStatus.PENDING), OrderStatus.ACCEPTED, UserRole.RESTAURANT));
        assertEquals(ErrorCode.PAYMENT_REQUIRED, ex.getErrorCode());
    }

    @Test
    void illegalJumpsAndTerminalTransitionsAreRejected() {
        assertEquals(ErrorCode.INVALID_STATE_TRANSITION,
                assertThrows(ApiException.class,
                        () -> sm.validateTransition(order(OrderStatus.PLACED, PaymentStatus.PAID), OrderStatus.DELIVERED, UserRole.ADMIN)).getErrorCode());
        assertEquals(ErrorCode.INVALID_STATE_TRANSITION,
                assertThrows(ApiException.class,
                        () -> sm.validateTransition(order(OrderStatus.DELIVERED, PaymentStatus.PAID), OrderStatus.READY, UserRole.ADMIN)).getErrorCode());
        assertEquals(ErrorCode.INVALID_STATE_TRANSITION,
                assertThrows(ApiException.class,
                        () -> sm.validateTransition(order(OrderStatus.CANCELLED, PaymentStatus.PAID), OrderStatus.ACCEPTED, UserRole.ADMIN)).getErrorCode());
    }

    @Test
    void cancellationRulesRespectRolesAndStates() {
        assertDoesNotThrow(() -> sm.validateTransition(order(OrderStatus.PLACED, PaymentStatus.PENDING), OrderStatus.CANCELLED, UserRole.CUSTOMER));
        assertDoesNotThrow(() -> sm.validateTransition(order(OrderStatus.ACCEPTED, PaymentStatus.PAID), OrderStatus.CANCELLED, UserRole.RESTAURANT));
        assertThrows(ApiException.class,
                () -> sm.validateTransition(order(OrderStatus.READY, PaymentStatus.PAID), OrderStatus.CANCELLED, UserRole.CUSTOMER));
        assertThrows(ApiException.class,
                () -> sm.validateTransition(order(OrderStatus.PICKED_UP, PaymentStatus.PAID), OrderStatus.CANCELLED, UserRole.RIDER));
        assertDoesNotThrow(() -> sm.validateTransition(order(OrderStatus.PICKED_UP, PaymentStatus.PAID), OrderStatus.CANCELLED, UserRole.ADMIN));
    }
}
