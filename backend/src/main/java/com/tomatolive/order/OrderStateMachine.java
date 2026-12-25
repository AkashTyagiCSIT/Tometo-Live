package com.tomatolive.order;

import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;
import com.tomatolive.user.UserRole;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Enforces legal Order lifecycle transitions and role-based mutation rules.
 *
 * Legal path:
 *   PLACED -> ACCEPTED -> READY -> PICKED_UP -> DELIVERED
 * Cancellation:
 *   CUSTOMER / RESTAURANT: PLACED, ACCEPTED
 *   ADMIN: PLACED, ACCEPTED, READY, PICKED_UP
 * Payment gate (M6):
 *   PLACED -> ACCEPTED requires paymentStatus == PAID.
 */
@Component
public class OrderStateMachine {

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED = new EnumMap<>(OrderStatus.class);

    static {
        ALLOWED.put(OrderStatus.PLACED, EnumSet.of(OrderStatus.ACCEPTED, OrderStatus.CANCELLED));
        ALLOWED.put(OrderStatus.ACCEPTED, EnumSet.of(OrderStatus.READY, OrderStatus.CANCELLED));
        ALLOWED.put(OrderStatus.READY, EnumSet.of(OrderStatus.PICKED_UP, OrderStatus.CANCELLED));
        ALLOWED.put(OrderStatus.PICKED_UP, EnumSet.of(OrderStatus.DELIVERED, OrderStatus.CANCELLED));
        ALLOWED.put(OrderStatus.DELIVERED, EnumSet.noneOf(OrderStatus.class));
        ALLOWED.put(OrderStatus.CANCELLED, EnumSet.noneOf(OrderStatus.class));
    }

    public boolean isLegalTransition(OrderStatus from, OrderStatus to) {
        Set<OrderStatus> targets = ALLOWED.get(from);
        return targets != null && targets.contains(to);
    }

    public void validateTransition(Order order, OrderStatus target, UserRole actorRole) {
        OrderStatus current = order.getStatus();
        if (!isLegalTransition(current, target)) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE_TRANSITION,
                    "Illegal order status transition from " + current + " to " + target
            );
        }

        // M6: Payment-before-accept invariant
        if (current == OrderStatus.PLACED && target == OrderStatus.ACCEPTED
                && order.getPaymentStatus() != PaymentStatus.PAID) {
            throw new ApiException(
                    ErrorCode.PAYMENT_REQUIRED,
                    "Order #" + order.getId() + " cannot be accepted until payment succeeds (current paymentStatus: "
                            + order.getPaymentStatus() + ")"
            );
        }

        if (actorRole == UserRole.ADMIN) {
            return;
        }

        switch (target) {
            case ACCEPTED, READY -> {
                if (actorRole != UserRole.RESTAURANT) {
                    throw new ApiException(ErrorCode.FORBIDDEN,
                            "Only RESTAURANT or ADMIN may transition an order to " + target);
                }
            }
            case PICKED_UP, DELIVERED -> {
                if (actorRole != UserRole.RIDER) {
                    throw new ApiException(ErrorCode.FORBIDDEN,
                            "Only the assigned RIDER or ADMIN may transition an order to " + target);
                }
            }
            case CANCELLED -> {
                if (actorRole == UserRole.RIDER) {
                    throw new ApiException(ErrorCode.FORBIDDEN, "Riders cannot cancel orders");
                }
                if (current != OrderStatus.PLACED && current != OrderStatus.ACCEPTED) {
                    throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION,
                            "Only ADMIN may cancel an order in state " + current);
                }
            }
            default -> throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Unsupported target status: " + target);
        }
    }
}
