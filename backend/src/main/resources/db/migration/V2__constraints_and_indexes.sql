-- Concurrency invariants & hot-path indexes

-- At most ONE accepted offer per order across all concurrent workers
CREATE UNIQUE INDEX uq_dispatch_offer_accepted_order
    ON dispatch_offers (order_id) WHERE status = 'ACCEPTED';

-- At most ONE active pending offer per (order, rider)
CREATE UNIQUE INDEX uq_dispatch_offer_pending_pair
    ON dispatch_offers (order_id, rider_id) WHERE status = 'PENDING';

-- Sub-millisecond sweep for expired 30-second offers
CREATE INDEX idx_dispatch_offers_expiry
    ON dispatch_offers (expires_at) WHERE status = 'PENDING';

CREATE INDEX idx_dispatch_offers_rider_pending
    ON dispatch_offers (rider_id, status, expires_at);

CREATE INDEX idx_orders_status_created
    ON orders (status, created_at);

CREATE INDEX idx_orders_customer
    ON orders (customer_id, created_at DESC);

CREATE INDEX idx_orders_restaurant
    ON orders (restaurant_id, status, created_at DESC);

CREATE INDEX idx_orders_assigned_rider
    ON orders (assigned_rider_id, status) WHERE assigned_rider_id IS NOT NULL;

CREATE INDEX idx_order_assignments_rider_active
    ON order_assignments (rider_id) WHERE released_at IS NULL;

CREATE INDEX idx_order_status_history_order
    ON order_status_history (order_id, created_at);

CREATE INDEX idx_outbox_pending
    ON outbox_events (created_at) WHERE status = 'PENDING';

CREATE INDEX idx_payment_events_order
    ON payment_events (order_id);

CREATE INDEX idx_rider_loc_history_rider_time
    ON rider_location_history (rider_id, recorded_at DESC);

CREATE INDEX idx_support_logs_order
    ON support_logs (order_id, created_at DESC);
