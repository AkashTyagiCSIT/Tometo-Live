package com.tomatolive.order;

public enum DelayReason {
    NONE,
    PAYMENT_PENDING,
    RESTAURANT_DELAY,
    RIDER_UNAVAILABLE,
    OFFER_EXPIRED_CHURN,
    RIDER_OFFLINE,
    RIDER_DELAY,
    CANCELLED,
    UNKNOWN
}
