-- Tomato Live Core Schema (PostgreSQL 16)

CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         VARCHAR(180) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(24)  NOT NULL CHECK (role IN ('CUSTOMER', 'RESTAURANT', 'RIDER', 'ADMIN')),
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE customers (
    id        BIGSERIAL PRIMARY KEY,
    user_id   BIGINT       NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    full_name VARCHAR(120) NOT NULL,
    latitude  DOUBLE PRECISION,
    longitude DOUBLE PRECISION
);

CREATE TABLE restaurants (
    id        BIGSERIAL PRIMARY KEY,
    user_id   BIGINT       NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    name      VARCHAR(160) NOT NULL,
    latitude  DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    is_open   BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE TABLE riders (
    id                  BIGSERIAL PRIMARY KEY,
    user_id             BIGINT       NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    full_name           VARCHAR(120) NOT NULL,
    max_capacity        INT          NOT NULL DEFAULT 2 CHECK (max_capacity >= 1 AND max_capacity <= 10),
    active_orders_count INT          NOT NULL DEFAULT 0,
    online              BOOLEAN      NOT NULL DEFAULT FALSE,
    last_latitude       DOUBLE PRECISION,
    last_longitude      DOUBLE PRECISION,
    last_location_at    TIMESTAMPTZ,
    version             BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT chk_rider_capacity_bounds CHECK (active_orders_count >= 0 AND active_orders_count <= max_capacity)
);

CREATE TABLE orders (
    id                BIGSERIAL PRIMARY KEY,
    customer_id       BIGINT         NOT NULL REFERENCES customers(id),
    restaurant_id     BIGINT         NOT NULL REFERENCES restaurants(id),
    assigned_rider_id BIGINT                  REFERENCES riders(id),
    status            VARCHAR(24)    NOT NULL CHECK (status IN ('PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED')),
    payment_status    VARCHAR(24)    NOT NULL DEFAULT 'PENDING' CHECK (payment_status IN ('PENDING', 'PAID', 'REFUND_PENDING', 'FAILED')),
    total             NUMERIC(12, 2) NOT NULL CHECK (total >= 0),
    delivery_lat      DOUBLE PRECISION NOT NULL,
    delivery_lng      DOUBLE PRECISION NOT NULL,
    eta_minutes       INT,
    distance_km       DOUBLE PRECISION,
    delay_reason      VARCHAR(32)    NOT NULL DEFAULT 'NONE',
    cancellation_note VARCHAR(255),
    ready_at          TIMESTAMPTZ,
    accepted_at       TIMESTAMPTZ,
    picked_up_at      TIMESTAMPTZ,
    delivered_at      TIMESTAMPTZ,
    version           BIGINT         NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ    NOT NULL DEFAULT NOW()
);

CREATE TABLE order_items (
    id         BIGSERIAL PRIMARY KEY,
    order_id   BIGINT         NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    item_name  VARCHAR(160)   NOT NULL,
    quantity   INT            NOT NULL CHECK (quantity > 0),
    unit_price NUMERIC(12, 2) NOT NULL CHECK (unit_price >= 0)
);

CREATE TABLE order_status_history (
    id                 BIGSERIAL PRIMARY KEY,
    order_id           BIGINT      NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    from_status        VARCHAR(24),
    to_status          VARCHAR(24) NOT NULL,
    changed_by_user_id BIGINT,
    changed_by_role    VARCHAR(24),
    note               VARCHAR(255),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE dispatch_offers (
    id             BIGSERIAL PRIMARY KEY,
    order_id       BIGINT           NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    rider_id       BIGINT           NOT NULL REFERENCES riders(id) ON DELETE CASCADE,
    attempt_number INT              NOT NULL DEFAULT 1,
    distance_km    DOUBLE PRECISION NOT NULL,
    is_batched     BOOLEAN          NOT NULL DEFAULT FALSE,
    status         VARCHAR(24)      NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'REJECTED', 'CANCELLED')),
    offered_at     TIMESTAMPTZ      NOT NULL DEFAULT NOW(),
    expires_at     TIMESTAMPTZ      NOT NULL,
    responded_at   TIMESTAMPTZ
);

CREATE TABLE order_assignments (
    id          BIGSERIAL PRIMARY KEY,
    order_id    BIGINT      NOT NULL UNIQUE REFERENCES orders(id) ON DELETE CASCADE,
    rider_id    BIGINT      NOT NULL REFERENCES riders(id),
    offer_id    BIGINT      NOT NULL REFERENCES dispatch_offers(id),
    is_batched  BOOLEAN     NOT NULL DEFAULT FALSE,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    released_at TIMESTAMPTZ
);

CREATE TABLE idempotency_keys (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    response_status INT          NOT NULL,
    response_body   TEXT         NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    expires_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_user_idempotency_key UNIQUE (user_id, idempotency_key)
);

CREATE TABLE payment_events (
    event_id            VARCHAR(128) PRIMARY KEY,
    event_type          VARCHAR(64)    NOT NULL,
    order_id            BIGINT         NOT NULL REFERENCES orders(id),
    amount              NUMERIC(12, 2) NOT NULL,
    signature_timestamp BIGINT         NOT NULL,
    payload_hash        VARCHAR(64)    NOT NULL,
    processing_status   VARCHAR(24)    NOT NULL,
    processed_at        TIMESTAMPTZ    NOT NULL DEFAULT NOW()
);

CREATE TABLE outbox_events (
    id             UUID         PRIMARY KEY,
    aggregate_type VARCHAR(40)  NOT NULL,
    aggregate_id   VARCHAR(64)  NOT NULL,
    topic          VARCHAR(100) NOT NULL,
    event_type     VARCHAR(64)  NOT NULL,
    payload        TEXT         NOT NULL,
    status         VARCHAR(20)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    retry_count    INT          NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    published_at   TIMESTAMPTZ
);

CREATE TABLE rider_location_history (
    id          BIGSERIAL PRIMARY KEY,
    rider_id    BIGINT           NOT NULL REFERENCES riders(id) ON DELETE CASCADE,
    latitude    DOUBLE PRECISION NOT NULL,
    longitude   DOUBLE PRECISION NOT NULL,
    speed_kmh   DOUBLE PRECISION,
    recorded_at TIMESTAMPTZ      NOT NULL DEFAULT NOW()
);

CREATE TABLE support_logs (
    id            BIGSERIAL PRIMARY KEY,
    order_id      BIGINT      NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    user_id       BIGINT      NOT NULL REFERENCES users(id),
    question      TEXT        NOT NULL,
    answer        TEXT        NOT NULL,
    actual_status VARCHAR(24) NOT NULL,
    delay_reason  VARCHAR(32) NOT NULL,
    tool_calls    TEXT        NOT NULL,
    mode          VARCHAR(40) NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
