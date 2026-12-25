# Tomato Live — Complete Engineering Flow & Master Blueprint

> **Tech Stack**: React.js + TypeScript (Vite) · Java 21 + Spring Boot 3 · PostgreSQL + Spring Data JPA (Flyway) · Redis (GEO, Heartbeat, Scheduler, Rate Limit, Pub/Sub) · Apache Kafka (Async Event Backbone)  
> **Deployment Model**: Modular Monolith (single deployable backend app with strictly separated domain modules) + React SPA + Docker Compose (`postgres`, `redis`, `kafka`)  
> **Source Alignment**: Incorporates every requirement from both the text brief **and** the attached official problem statement images (exact routes, HMAC signature format, env flags, `/docs` OpenAPI, payment-before-accept rule, 100-rider/300-order concurrency test, and walkthrough prep).

> [!IMPORTANT]
> **Critical Details Captured from the Official Problem Statement Screenshots**
> 1. **Exact HMAC Webhook Signature**: `X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>` with deployment secret env var `WEBHOOK_SECRET=whsec_aiopen_r2_test`.
> 2. **OpenAPI Docs Path**: Must be served at **`/docs`** (not only `/swagger-ui.html`).
> 3. **Payment-Before-Accept Rule (M6)**: An order **cannot** be transitioned from `PLACED` → `ACCEPTED` until its payment webhook succeeds (`payment_status = PAID`).
> 4. **Eval Concurrency Target**: Official rubric tests **100 riders, 300 orders in 2 minutes, zero double assignment** (while G2 simulator script tests 200 orders and 100 moving riders).
> 5. **Required Test Hooks**: `POST /api/eval/actors` (gated by env flag, snake_case `rider_capacity` and `near: {lat, lng}`), `GET /api/riders/:id/offers` returning `{"offers": [{"offer_id", "order_id"}]}`, and `Order` JSON containing `id`, `status`, and `total`.
> 6. **Walkthrough Questions Prepared**: (a) How you prevent double assignment, (b) What happens when a rider accepts after the 30-second timeout, and (c) How high-frequency location writes scale.

---

# Stage A — Planning & SRS

## A.1 Complete Requirement Specification (SRS)

### Purpose & Scope
Tomato Live is an event-driven, concurrency-safe food delivery dispatch and live tracking platform designed to sustain **50,000 orders/day** in a single city (~0.58 orders/sec average, 10–25 orders/sec peak bursts) and **12,000+ GPS pings/min** (1,000 active riders pinging every 5 seconds).

The platform connects four actors (`CUSTOMER`, `RESTAURANT`, `RIDER`, `ADMIN`) through:
- A hardened **Order & Lifecycle REST API**
- An **asynchronous Kafka-driven Dispatch Engine** (never inside the HTTP request)
- A **high-throughput Rider Location Ingestion Pipeline** (Redis GEO + ZSET heartbeat + async DB flush)
- A **real-time Tracking Gateway** (SSE at `GET /api/orders/{id}/track` + WebSocket STOMP channel for the React UI)
- A **cryptographically verified Payment Webhook processor**
- A **grounded AI Order Support Assistant** (`POST /api/support/ask`) using tool calls over live database state
- A **React + TypeScript multi-role web console** (Customer Tracking, Restaurant Kitchen Board, Rider Console, Admin/Ops Dispatch Monitor, Eval & Load Simulator)

### In-Scope vs. Out-of-Scope
- **In-Scope**: Full M1–M7 mandatory modules, all exact eval hooks, G1 concurrency race integration tests, G2 simulator script (200–300 orders, 100 riders), B1–B3 bonus features (batching, surge-aware assignment, rate limiting), React+TS frontend, Docker Compose local/cloud deployment.
- **Out-of-Scope**: Real payment processor merchant onboarding (mock webhook provider included), real SMS/push notification carriers, third-party paid routing APIs (Haversine + detour factor + EMA speed used with a pluggable `RoutingProvider` interface).

---

## A.2 Functional & Non-Functional Requirements

### Functional Requirements (FR)

| ID | Module | Requirement | Priority |
|---|---|---|---|
| FR-01 | M1 Auth | Register/login endpoints returning signed JWT with `sub`, `role`, `actorId`, `exp`. Support roles: `CUSTOMER`, `RESTAURANT`, `RIDER`, `ADMIN`. | Mandatory |
| FR-02 | M1 Auth | Role-based & ownership-based authorization (e.g., rider can only ping/view/accept *own* ID; restaurant can only mutate *own* orders; customer can only view/track/ask about *own* orders). | Mandatory |
| FR-03 | M1 Validation | Bean Validation (`@Valid`) on all DTOs and one unified error response JSON across all controllers and security filters. | Mandatory |
| FR-04 | M2 Orders | `POST /api/orders` requires `Idempotency-Key` header; repeated identical requests return the original response without creating duplicate orders. | Mandatory |
| FR-05 | M2 State | Strict Order State Machine: `PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED` plus legal `CANCELLED` transitions. All illegal transitions return `409 Conflict`. | Mandatory |
| FR-06 | M3 Location | `POST /api/riders/{id}/location` ingests GPS every 5s into Redis GEO + heartbeat ZSET. Riders silent for >60s are marked offline and excluded from dispatch. | Mandatory |
| FR-07 | M4 Dispatch | Setting order to `READY` publishes an outbox event relayed to Kafka. Async worker finds nearest online rider with spare capacity inside radius and creates a 30s offer. | Mandatory |
| FR-08 | M4 Timeout | If a rider does not accept within 30s (checked against server UTC `expires_at`), the offer expires and the worker offers the order to the next nearest eligible rider. | Mandatory |
| FR-09 | M4 Safety | Under concurrent dispatch and accept calls: **zero** orders assigned to 2 riders; **zero** riders assigned more orders than `max_capacity`. | Mandatory |
| FR-10 | M5 Tracking | `GET /api/orders/{id}/track` (SSE) and `/ws` (STOMP WebSocket) push real-time status, rider coordinates, distance remaining, and continuously updating ETA. | Mandatory |
| FR-11 | M6 Payments | `POST /api/payments/webhook` verifies `X-Signature` HMAC-SHA256 against raw request body, checks timestamp freshness, rejects forged/replayed events, verifies amount matches `order.total`, and marks order `PAID`. | Mandatory |
| FR-12 | M6 Gate | Restaurant cannot transition `PLACED → ACCEPTED` unless `payment_status == PAID`. | Mandatory |
| FR-13 | M7 AI Support | `POST /api/support/ask` answers status/delay questions using real backend tool calls only (never fabricates status) and classifies `delayReason` for ops. | Mandatory |
| FR-14 | Eval Hooks | `POST /api/eval/actors` (env-flagged), `GET /api/riders/{id}/offers`, and exact webhook/order schemas. | Mandatory |
| FR-15 | Docs | Interactive OpenAPI 3 / Swagger UI served at `/docs`. | Mandatory |
| FR-16 | B1–B3 Bonus | Route batching (2 orders on 1 rider), surge-aware priority & dynamic radius expansion, Redis Lua rate limiting (bypassable for eval). | Bonus (+30) |
| FR-17 | Frontend | React + TS SPA with role-based views: Customer Order + Live Map + AI Chat, Restaurant KDS, Rider Offer + GPS Simulator, Admin Ops Dashboard + Eval Runner. | User Req |

### Non-Functional Requirements (NFR)

| Category | Target | Design Mechanism |
|---|---|---|
| **Throughput** | 50,000 orders/day; burst 300 orders / 2 min; 12,000+ GPS pings/min | Async Kafka dispatch, Redis GEO pipeline, batched async DB breadcrumb writes |
| **Dispatch Latency** | Order `READY` → first rider offer `< 2s` p95 | Transactional outbox relay (200ms poll) + Kafka consumer + Redis `GEOSEARCH` |
| **Location Write Latency** | `POST /api/riders/{id}/location` `< 20ms` p95 | Single Redis pipeline (`GEOADD` + `ZADD` + `HSET`), no synchronous DB write |
| **Consistency & Correctness** | 0 double assignments, 0 capacity overflows, 0 duplicate orders | DB row locks (`FOR UPDATE`), atomic conditional updates, `UNIQUE` + `CHECK` constraints |
| **Availability / Resilience** | Survives broker blips & worker restarts without losing dispatches | Transactional Outbox + DB fallback sweep for expired 30s offers + Kafka DLQ |
| **Security** | Zero unauthenticated protected calls, constant-time HMAC check, ownership checks | Spring Security stateless JWT, `MessageDigest.isEqual`, raw-body signature verification, CORS, rate limit |
| **Observability** | Traceable order lifecycle & dispatch metrics | Structured JSON logs with `correlationId`/`orderId`, Spring Actuator + Micrometer metrics |

---

## A.3 User Roles & Permissions Matrix (RBAC)

| Capability / Endpoint | `CUSTOMER` | `RESTAURANT` | `RIDER` | `ADMIN` | `PUBLIC / SYSTEM` |
|---|:---:|:---:|:---:|:---:|:---:|
| Register / Login (`/api/auth/**`) | ✓ | ✓ | ✓ | ✓ | ✓ |
| OpenAPI `/docs`, `/actuator/health` | ✓ | ✓ | ✓ | ✓ | ✓ |
| `POST /api/orders` | ✓ (self) | ✗ | ✗ | ✓ | ✗ |
| `GET /api/orders/{id}` | Own orders | Own restaurant | Assigned order | All | ✗ |
| `POST /api/orders/{id}/status` → `ACCEPTED`, `READY` | ✗ | Own restaurant | ✗ | ✓ | ✗ |
| `POST /api/orders/{id}/status` → `PICKED_UP`, `DELIVERED` | ✗ | ✗ | Assigned rider | ✓ | ✗ |
| `POST /api/orders/{id}/status` → `CANCELLED` | Own (`PLACED`/`ACCEPTED`) | Own (`PLACED`/`ACCEPTED`) | ✗ | Any pre-delivered | ✗ |
| `POST /api/riders/{id}/location` | ✗ | ✗ | Own `id` | ✓ | ✗ |
| `GET /api/riders/{id}/offers` | ✗ | ✗ | Own `id` | ✓ | ✗ |
| `POST /api/riders/{id}/offers/{offerId}/accept` | ✗ | ✗ | Own `id` | ✗ | ✗ |
| `GET /api/orders/{id}/track` (SSE / WS) | Own orders | Own restaurant | Assigned order | All | ✗ |
| `POST /api/support/ask` | Own orders | Own restaurant | Assigned order | All | ✗ |
| `POST /api/payments/webhook` | ✗ | ✗ | ✗ | ✗ | HMAC-verified only |
| `POST /api/eval/actors` | ✗ | ✗ | ✗ | ✗ | Env-flag `EVAL_HOOKS_ENABLED=true` |
| Admin Ops endpoints (`/api/admin/**`) | ✗ | ✗ | ✗ | ✓ | ✗ |

---

## A.4 User Journeys & Workflows

### Order State Machine (M2)

```mermaid
stateDiagram-v2
    [*] --> PLACED: POST /api/orders (Idempotency-Key)
    PLACED --> ACCEPTED: RESTAURANT (only if payment_status == PAID)
    PLACED --> CANCELLED: CUSTOMER / RESTAURANT / ADMIN
    ACCEPTED --> READY: RESTAURANT (emits Outbox Dispatch Event)
    ACCEPTED --> CANCELLED: CUSTOMER / RESTAURANT / ADMIN
    READY --> PICKED_UP: RIDER (only assigned rider)
    READY --> CANCELLED: ADMIN (cancels pending offers, frees rider)
    PICKED_UP --> DELIVERED: RIDER (decrements active_orders_count)
    PICKED_UP --> CANCELLED: ADMIN (exception only, frees rider)
    DELIVERED --> [*]
    CANCELLED --> [*]
```

**Cancellation Rules**:
- `CUSTOMER` & `RESTAURANT`: allowed only in `PLACED` or `ACCEPTED` (triggers refund-pending flag if already `PAID`).
- `ADMIN`: allowed in `PLACED`, `ACCEPTED`, `READY`, or `PICKED_UP` (reason required). If a rider was assigned, atomically cancel the assignment and decrement `active_orders_count` inside the same transaction.
- `DELIVERED` and `CANCELLED` are **terminal states** — zero outgoing transitions allowed.

### Journey 1 — Happy Path Order-to-Delivery
1. **Customer** places order (`POST /api/orders` + `Idempotency-Key`) → `PLACED`, `payment_status = PENDING`.
2. **Payment Provider** sends signed webhook (`POST /api/payments/webhook`, `type = payment.succeeded`) → HMAC verified → `payment_status = PAID`.
3. **Restaurant** accepts (`POST /api/orders/{id}/status` = `ACCEPTED`) → allowed because `PAID`.
4. **Restaurant** finishes cooking (`READY`) → status updated + `outbox_events` row inserted atomically.
5. **Outbox Relay → Kafka → Dispatch Worker** queries Redis GEO for online riders (`heartbeat >= now - 60s`), filters `active_orders_count < max_capacity` (DB authoritative), creates `dispatch_offers` row with `expires_at = now + 30s`, schedules deadline in Redis ZSET, notifies rider via WS/SSE.
6. **Rider** polls `GET /api/riders/{id}/offers` (or sees live push) and calls `POST /api/riders/{id}/offers/{offerId}/accept` within 30s → atomic transaction assigns order, increments rider load, cancels competing offers.
7. **Rider** streams GPS every 5s (`POST /api/riders/{id}/location`) → Redis GEO updated → tracking event + recalculated ETA broadcast to Customer.
8. **Rider** marks `PICKED_UP` at restaurant, then `DELIVERED` at customer → `active_orders_count` decremented, order terminal.

### Journey 2 — Offer Timeout & Re-Dispatch Sequence (M4)

```mermaid
sequenceDiagram
    autonumber
    participant R as Restaurant
    participant API as Order API
    participant DB as PostgreSQL
    participant K as Kafka (dispatch)
    participant W as Dispatch Worker
    participant RD as Redis (GEO & Deadlines)
    participant A as Rider A (0.8km)
    participant B as Rider B (1.2km)

    R->>API: POST /api/orders/101/status {status: READY}
    API->>DB: TX: update order READY + insert outbox_event
    API-->>R: 200 OK (returns immediately)
    DB->>K: Outbox Relay publishes OrderReadyEvent(101)
    K->>W: Consume OrderReadyEvent(101)
    W->>RD: GEOSEARCH + filter heartbeat >= now-60s
    RD-->>W: [Rider A (0.8km), Rider B (1.2km)]
    W->>DB: Insert offer#501 (Rider A, PENDING, expires=+30s)
    W->>RD: ZADD dispatch:offer_deadlines (+30s, offer#501)
    Note over A: 30s elapses without accept
    RD->>W: Deadline sweeper claims expired offer#501
    W->>DB: UPDATE offer#501 SET status=EXPIRED WHERE status=PENDING AND expires_at<=now()
    W->>K: Publish DispatchRetryEvent(order=101, excluded=[Rider A])
    A->>API: Late accept POST /riders/A/offers/501/accept
    API->>DB: Check offer#501 -> status=EXPIRED / now() > expires_at
    API-->>A: 409 Conflict {code: OFFER_EXPIRED}
    K->>W: Consume DispatchRetryEvent(101)
    W->>DB: Insert offer#502 (Rider B, PENDING, expires=+30s)
    B->>API: POST /riders/B/offers/502/accept (within 30s)
    API->>DB: Atomic TX (lock order -> lock rider -> assign & active_count+1)
    API-->>B: 200 OK {assigned: true}
```

### Journey 3 — Customer Live Tracking & AI Support
- Customer opens tracking page → browser connects to `GET /api/orders/{id}/track` (SSE) or STOMP `/topic/orders/{id}`. Every rider GPS ping updates marker position, distance remaining, and EMA-smoothed ETA.
- If delayed, customer asks `"Why is my order late?"` → `POST /api/support/ask` triggers tool calls (`getOrderDetails`, `getActiveDispatchInfo`, `getLiveTrackingInfo`, `getOrderTimeline`) → returns grounded explanation + `delayReason` classification enum (e.g., `RIDER_UNAVAILABLE`, `RESTAURANT_DELAY`, `OFFER_EXPIRED_CHURN`).

---

## A.5 Database ER Diagram

```mermaid
erDiagram
    USERS ||--o| CUSTOMERS : "has profile"
    USERS ||--o| RESTAURANTS : "owns"
    USERS ||--o| RIDERS : "operates"
    CUSTOMERS ||--o{ ORDERS : "places"
    RESTAURANTS ||--o{ ORDERS : "fulfills"
    RIDERS ||--o{ ORDERS : "assigned_to"
    ORDERS ||--|{ ORDER_ITEMS : "contains"
    ORDERS ||--o{ ORDER_STATUS_HISTORY : "logs"
    ORDERS ||--o{ DISPATCH_OFFERS : "generates"
    RIDERS ||--o{ DISPATCH_OFFERS : "receives"
    ORDERS ||--o| ORDER_ASSIGNMENTS : "locked_assignment"
    RIDERS ||--o{ ORDER_ASSIGNMENTS : "holds"
    ORDERS ||--o{ PAYMENT_EVENTS : "paid_by"
    USERS ||--o{ IDEMPOTENCY_KEYS : "scoped_to"
    ORDERS ||--o{ SUPPORT_LOGS : "audited_in"

    USERS {
        bigint id PK
        varchar email UK
        varchar password_hash
        varchar role
        boolean active
        timestamptz created_at
    }
    CUSTOMERS {
        bigint id PK
        bigint user_id FK, UK
        varchar full_name
        double latitude
        double longitude
    }
    RESTAURANTS {
        bigint id PK
        bigint user_id FK, UK
        varchar name
        double latitude
        double longitude
        boolean is_open
    }
    RIDERS {
        bigint id PK
        bigint user_id FK, UK
        varchar full_name
        int max_capacity
        int active_orders_count
        boolean online
        double last_latitude
        double last_longitude
        timestamptz last_location_at
        bigint version
    }
    ORDERS {
        bigint id PK
        bigint customer_id FK
        bigint restaurant_id FK
        bigint assigned_rider_id FK
        varchar status
        varchar payment_status
        numeric total
        double delivery_lat
        double delivery_lng
        int eta_minutes
        varchar delay_reason
        timestamptz ready_at
        timestamptz accepted_at
        timestamptz picked_up_at
        timestamptz delivered_at
        bigint version
        timestamptz created_at
        timestamptz updated_at
    }
    ORDER_ITEMS {
        bigint id PK
        bigint order_id FK
        varchar item_name
        int quantity
        numeric unit_price
    }
    ORDER_STATUS_HISTORY {
        bigint id PK
        bigint order_id FK
        varchar from_status
        varchar to_status
        bigint changed_by_user_id
        varchar changed_by_role
        varchar note
        timestamptz created_at
    }
    DISPATCH_OFFERS {
        bigint id PK
        bigint order_id FK
        bigint rider_id FK
        int attempt_number
        double distance_km
        varchar status
        timestamptz offered_at
        timestamptz expires_at
        timestamptz responded_at
    }
    ORDER_ASSIGNMENTS {
        bigint id PK
        bigint order_id FK, UK
        bigint rider_id FK
        bigint offer_id FK
        boolean is_batched
        timestamptz assigned_at
        timestamptz released_at
    }
    IDEMPOTENCY_KEYS {
        bigint id PK
        bigint user_id FK
        varchar idempotency_key
        varchar request_hash
        int response_status
        jsonb response_body
        timestamptz expires_at
    }
    PAYMENT_EVENTS {
        varchar event_id PK
        varchar event_type
        bigint order_id FK
        numeric amount
        bigint signature_timestamp
        varchar payload_hash
        varchar processing_status
        timestamptz processed_at
    }
    OUTBOX_EVENTS {
        uuid id PK
        varchar aggregate_type
        varchar aggregate_id
        varchar topic
        varchar event_type
        jsonb payload
        varchar status
        int retry_count
        timestamptz created_at
        timestamptz published_at
    }
    RIDER_LOCATION_HISTORY {
        bigint id PK
        bigint rider_id FK
        double latitude
        double longitude
        double speed_kmh
        timestamptz recorded_at
    }
    SUPPORT_LOGS {
        bigint id PK
        bigint order_id FK
        bigint user_id FK
        text question
        text answer
        varchar actual_status
        varchar delay_reason
        jsonb tool_calls
        varchar mode
        timestamptz created_at
    }
```

---

## A.6 High-Level System Architecture

```mermaid
flowchart LR
    subgraph Clients["Clients (React + TS & Automated Evaluators)"]
        CUST["Customer App"]
        REST["Restaurant KDS"]
        RIDER["Rider App (5s GPS)"]
        ADMIN["Admin Ops & Simulator"]
        PAY["Mock Payment Provider"]
    end

    subgraph Backend["Spring Boot 3 Modular Monolith (Single Deployable)"]
        SEC["JWT Auth + RBAC + Rate Limit Filter"]
        ORD["order module\n(State Machine + Idempotency + Outbox)"]
        LOC["location module\n(High-Freq Ingestion + Offline Guard)"]
        DSP["dispatch module\n(Async Kafka Consumer + 30s Scheduler + Batching)"]
        TRK["tracking module\n(SSE + STOMP WS + ETA Engine)"]
        PMT["payment module\n(Raw-Body HMAC + Replay Guard)"]
        SUP["support module\n(LLM Tool Calls + Delay Classifier)"]
        EVL["eval module\n(Env-Flagged Actor Seeder)"]
    end

    subgraph Infra["Infrastructure (Docker Compose)"]
        PG[("PostgreSQL 16\nSource of Truth")]
        RD[("Redis 7\nGEO + Heartbeat + Deadlines\nPub/Sub + Rate Limit")]
        KF[("Apache Kafka\ndispatch / status / location / DLQ")]
        LLM["LLM API\n(Tool Calling)"]
    end

    CUST & REST & RIDER & ADMIN --> SEC
    PAY --> PMT
    SEC --> ORD & LOC & DSP & TRK & SUP & EVL
    ORD --> PG
    ORD -.->|"Outbox Relay"| KF
    LOC -->|"Pipeline GEOADD + ZADD"| RD
    LOC -.->|"Async ping event"| KF
    KF --> DSP
    DSP --> RD
    DSP --> PG
    DSP -.->|"Offer/Assign events"| RD
    KF --> TRK
    RD -->|"Pub/Sub fan-out"| TRK
    TRK -->|"SSE / WS"| CUST
    PMT --> PG
    SUP --> LLM
    SUP --> ORD & DSP & TRK & PMT
    EVL --> PG & RD
```

### Why Redis & Kafka Are Used ("When Needed" Discipline)
| Technology | Exact Responsibility | Why Not Just PostgreSQL? |
|---|---|---|
| **PostgreSQL** | Orders, state machine, assignments, capacity, idempotency, payment events, outbox | ACID transactions, `FOR UPDATE` row locks, `UNIQUE`/`CHECK` invariants |
| **Redis** | (1) `GEO` nearest-rider search, (2) `ZSET` 60s offline heartbeat, (3) `ZSET` 30s offer deadline wheel, (4) Pub/Sub tracking fan-out, (5) Sliding-window rate limit, (6) Optional idempotency read cache | 12,000+ GPS writes/min + sub-ms radius queries would overload row-level DB indexes |
| **Kafka** | (1) `order.dispatch.requested` (key=`orderId`, partitioned), (2) `order.status.changed`, (3) `rider.location.updated` (buffered async DB persistence), (4) `order.dispatch.dlq` | Decouples HTTP API latency from dispatch/ETA/persistence; survives traffic spikes & worker restarts |

---

# Stage B — Architecture & Technical Design

## B.1 Backend Package Structure (Spring Boot 3 + Java 21)

```text
backend/
├── pom.xml
├── Dockerfile
├── src/main/resources/
│   ├── application.yml
│   ├── application-dev.yml
│   ├── application-prod.yml
│   ├── application-test.yml
│   └── db/migration/
│       ├── V1__init_schema.sql
│       ├── V2__constraints_and_indexes.sql
│       └── V3__seed_admin_optional.sql
└── src/main/java/com/tomatolive/
    ├── TomatoLiveApplication.java
    ├── config/                  # SecurityConfig, OpenApiConfig (/docs), RedisConfig, KafkaConfig, WebSocketConfig, CorsConfig
    ├── common/
    │   ├── exception/           # ApiException, ErrorCode, GlobalExceptionHandler
    │   ├── response/            # ApiErrorResponse, PageResponse
    │   ├── util/                # GeoMath (Haversine + detour), HmacVerifier, HashUtil
    │   └── ratelimit/           # RedisRateLimitFilter (Lua token/sliding window)
    ├── auth/                    # AuthController, AuthService, JwtService, JwtAuthFilter, UserPrincipal
    ├── user/                    # User, Customer, Restaurant, Rider entities & repos
    ├── order/                   # OrderController, OrderService, OrderStateMachine, IdempotencyService, OutboxEvent, OutboxRelayJob
    ├── location/                # LocationController, LocationIngestionService, RiderGeoRepository (Redis), OfflineSweeperJob, LocationPersistConsumer
    ├── dispatch/                # DispatchOfferController, DispatchService, DispatchKafkaConsumer, OfferTimeoutScheduler, BatchingPolicy, SurgeService
    ├── tracking/                # TrackingController (SSE), TrackingWsPublisher (STOMP), SseRegistry, EtaCalculator, TrackingKafkaConsumer
    ├── payment/                 # PaymentWebhookController, RawBodyCachingFilter, PaymentWebhookService, MockPaymentController
    ├── support/                 # SupportController, SupportAiService, SupportTools, DelayClassifier, LlmClient (Gemini/OpenAI + Deterministic Fallback)
    ├── admin/                   # AdminOpsController (metrics, active orders, rider fleet, stuck orders, DLQ replay)
    └── eval/                    # EvalController (@ConditionalOnProperty eval.hooks.enabled), EvalActorService
```

## B.2 Frontend Folder Structure (React + TypeScript + Vite)

```text
frontend/
├── package.json
├── vite.config.ts
├── tsconfig.json
├── index.html
└── src/
    ├── main.tsx
    ├── App.tsx
    ├── api/
    │   ├── client.ts            # Axios instance, JWT interceptor, unified ApiError parser
    │   ├── authApi.ts
    │   ├── orderApi.ts
    │   ├── riderApi.ts
    │   ├── paymentApi.ts
    │   ├── supportApi.ts
    │   └── adminApi.ts
    ├── hooks/
    │   ├── useAuth.ts
    │   ├── useOrderTracking.ts  # SSE (EventSource w/ fetch auth polyfill) + STOMP WS hook
    │   └── useRiderGpsSim.ts    # Sends simulated GPS ticks every 5s
    ├── types/                   # Shared TS interfaces matching OpenAPI contracts
    │   ├── auth.ts
    │   ├── order.ts
    │   ├── rider.ts
    │   ├── tracking.ts
    │   └── support.ts
    ├── components/
    │   ├── layout/              # AppShell, RoleNav, StatusBanner, ToastContainer
    │   ├── map/                 # LiveCityMap (Leaflet / React-Leaflet: restaurants, riders, route polyline)
    │   ├── orders/              # OrderTimeline, OrderStatusBadge, OrderCard
    │   └── support/             # AiSupportDrawer (chat + tool-call audit pills + delayReason badge)
    ├── pages/
    │   ├── LoginPage.tsx        # Register/Login + Quick Demo Actor switcher
    │   ├── customer/
    │   │   ├── CustomerHomePage.tsx       # Place order w/ Idempotency-Key + mock pay trigger
    │   │   └── OrderTrackingPage.tsx      # Live map, ETA countdown, SSE feed, AI Support chat
    │   ├── restaurant/
    │   │   └── KitchenBoardPage.tsx       # Kanban columns: PLACED (paid badge) -> ACCEPTED -> READY
    │   ├── rider/
    │   │   └── RiderConsolePage.tsx       # Online/GPS ping toggle, 30s countdown offer cards, active deliveries
    │   └── admin/
    │       ├── OpsDashboardPage.tsx       # KPIs, live fleet map, surge indicator, delay reason chart
    │       └── EvalSimulatorPage.tsx      # Trigger /api/eval/actors & run mini browser load sim
    └── styles/
        └── globals.css          # Tailwind v4 design tokens (Tomato warm slate + crisp status colors)
```

---

## B.3 Key PostgreSQL DDL & Concurrency Constraints (Flyway `V1` + `V2`)

Below are the critical tables and **database-enforced invariants** that physically prevent double assignment, capacity overflow, duplicate orders, and webhook replay:

```sql
CREATE TABLE riders (
    id                  BIGSERIAL PRIMARY KEY,
    user_id             BIGINT NOT NULL UNIQUE REFERENCES users(id),
    full_name           VARCHAR(120) NOT NULL,
    max_capacity        INT NOT NULL DEFAULT 2 CHECK (max_capacity >= 1 AND max_capacity <= 10),
    active_orders_count INT NOT NULL DEFAULT 0,
    online              BOOLEAN NOT NULL DEFAULT FALSE,
    last_latitude       DOUBLE PRECISION,
    last_longitude      DOUBLE PRECISION,
    last_location_at    TIMESTAMPTZ,
    version             BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_rider_capacity_bounds CHECK (active_orders_count >= 0 AND active_orders_count <= max_capacity)
);

CREATE TABLE orders (
    id                BIGSERIAL PRIMARY KEY,
    customer_id       BIGINT NOT NULL REFERENCES customers(id),
    restaurant_id     BIGINT NOT NULL REFERENCES restaurants(id),
    assigned_rider_id BIGINT REFERENCES riders(id),
    status            VARCHAR(24) NOT NULL,
    payment_status    VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    total             NUMERIC(12,2) NOT NULL CHECK (total >= 0),
    delivery_lat      DOUBLE PRECISION NOT NULL,
    delivery_lng      DOUBLE PRECISION NOT NULL,
    eta_minutes       INT,
    delay_reason      VARCHAR(32) NOT NULL DEFAULT 'NONE',
    ready_at          TIMESTAMPTZ,
    accepted_at       TIMESTAMPTZ,
    picked_up_at      TIMESTAMPTZ,
    delivered_at      TIMESTAMPTZ,
    version           BIGINT NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE dispatch_offers (
    id             BIGSERIAL PRIMARY KEY,
    order_id       BIGINT NOT NULL REFERENCES orders(id),
    rider_id       BIGINT NOT NULL REFERENCES riders(id),
    attempt_number INT NOT NULL,
    distance_km    DOUBLE PRECISION NOT NULL,
    status         VARCHAR(24) NOT NULL, -- PENDING, ACCEPTED, EXPIRED, REJECTED, CANCELLED
    offered_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at     TIMESTAMPTZ NOT NULL,
    responded_at   TIMESTAMPTZ
);

-- At most ONE accepted offer per order across the entire cluster
CREATE UNIQUE INDEX uq_dispatch_offer_accepted_order
    ON dispatch_offers (order_id) WHERE status = 'ACCEPTED';

-- At most ONE active pending offer per (order, rider) pair
CREATE UNIQUE INDEX uq_dispatch_offer_pending_pair
    ON dispatch_offers (order_id, rider_id) WHERE status = 'PENDING';

-- Fast sweep for expired 30s offers
CREATE INDEX idx_dispatch_offers_expiry
    ON dispatch_offers (expires_at) WHERE status = 'PENDING';

-- Hard physical lock: 1 active assignment per order
CREATE TABLE order_assignments (
    id          BIGSERIAL PRIMARY KEY,
    order_id    BIGINT NOT NULL UNIQUE REFERENCES orders(id),
    rider_id    BIGINT NOT NULL REFERENCES riders(id),
    offer_id    BIGINT NOT NULL REFERENCES dispatch_offers(id),
    is_batched  BOOLEAN NOT NULL DEFAULT FALSE,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    released_at TIMESTAMPTZ
);

-- Idempotent order creation (atomic unique key per user)
CREATE TABLE idempotency_keys (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL REFERENCES users(id),
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash    VARCHAR(64) NOT NULL,
    response_status INT NOT NULL,
    response_body   JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_user_idempotency_key UNIQUE (user_id, idempotency_key)
);

-- Webhook replay protection (event_id is PRIMARY KEY)
CREATE TABLE payment_events (
    event_id            VARCHAR(128) PRIMARY KEY,
    event_type          VARCHAR(64) NOT NULL,
    order_id            BIGINT NOT NULL REFERENCES orders(id),
    amount              NUMERIC(12,2) NOT NULL,
    signature_timestamp BIGINT NOT NULL,
    payload_hash        VARCHAR(64) NOT NULL,
    processing_status   VARCHAR(24) NOT NULL,
    processed_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Transactional Outbox for guaranteed async dispatch publishing
CREATE TABLE outbox_events (
    id             UUID PRIMARY KEY,
    aggregate_type VARCHAR(40) NOT NULL,
    aggregate_id   VARCHAR(64) NOT NULL,
    topic          VARCHAR(100) NOT NULL,
    event_type     VARCHAR(64) NOT NULL,
    payload        JSONB NOT NULL,
    status         VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    retry_count    INT NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_at   TIMESTAMPTZ
);
CREATE INDEX idx_outbox_pending ON outbox_events (created_at) WHERE status = 'PENDING';
```

---

## B.4 Exact API Contracts

### 1. Create Order — `POST /api/orders`
- **Auth**: `CUSTOMER` (or `ADMIN`)
- **Required Header**: `Idempotency-Key: <unique-string>`
- **Request**:
```json
{
  "restaurantId": 10,
  "items": [{ "name": "Margherita Pizza", "quantity": 1, "unitPrice": 450.00 }],
  "deliveryLat": 28.6200,
  "deliveryLng": 77.2150
}
```
- **Response (`201 Created` — or replayed original status/body on duplicate key)**:
```json
{
  "id": 101,
  "status": "PLACED",
  "paymentStatus": "PENDING",
  "total": 450.00,
  "customerId": 1,
  "restaurantId": 10,
  "assignedRiderId": null,
  "etaMinutes": null,
  "delayReason": "PAYMENT_PENDING",
  "items": [{ "name": "Margherita Pizza", "quantity": 1, "unitPrice": 450.00 }],
  "createdAt": "2026-12-25T08:30:00Z"
}
```
*(Note: `id`, `status`, and `total` are always guaranteed top-level fields. Missing `Idempotency-Key` returns `400 Bad Request`; reusing same key with different payload hash returns `409 Conflict`.)*

### 2. Update Order Status — `POST /api/orders/{id}/status`
- **Request**: `{ "status": "ACCEPTED" | "READY" | "PICKED_UP" | "DELIVERED" | "CANCELLED", "reason": "optional" }`
- **Response (`200 OK`)**: Full `Order` JSON with updated `status`, `updatedAt`.
- **Errors**: `409 Conflict` with `INVALID_STATE_TRANSITION` or `PAYMENT_REQUIRED` (if `PLACED → ACCEPTED` before webhook confirms `PAID`).

### 3. Update Rider Location — `POST /api/riders/{id}/location`
- **Auth**: `RIDER` (must match `{id}`) or `ADMIN`
- **Request**: `{ "latitude": 28.6139, "longitude": 77.2090 }` *(accept `@JsonAlias({"lat"})` and `@JsonAlias({"lng"})` for harness robustness)*
- **Response (`200 OK`)**: `{ "riderId": 1, "online": true, "recordedAt": "2026-12-25T08:30:05Z" }`

### 4. Get Rider Offers (Eval Hook) — `GET /api/riders/{id}/offers`
- **Auth**: `RIDER` (must match `{id}`) or `ADMIN`
- **Response (`200 OK`)** *(exact required schema)*:
```json
{
  "offers": [
    { "offer_id": 501, "order_id": 101 }
  ]
}
```
*(Optional query param `?detailed=true` adds `expires_at`, `distance_km`, `status`, `restaurant_name` for the Rider React UI without breaking automated eval parsing!)*

### 5. Accept Delivery Offer — `POST /api/riders/{id}/offers/{offerId}/accept`
- **Auth**: `RIDER` (must match `{id}`)
- **Response (`200 OK`)**:
```json
{
  "offerId": 501,
  "orderId": 101,
  "riderId": 1,
  "status": "ACCEPTED",
  "activeOrdersCount": 1,
  "maxCapacity": 2,
  "isBatched": false
}
```
- **Errors**: `409 Conflict` (`OFFER_EXPIRED`, `OFFER_ALREADY_PROCESSED`, `ORDER_ALREADY_ASSIGNED`, `RIDER_CAPACITY_EXCEEDED`), `403 Forbidden` (`OFFER_OWNERSHIP_MISMATCH`).

### 6. Track Order (SSE) — `GET /api/orders/{id}/track`
- **Auth**: Bearer token header OR `?token=<jwt>` (browser `EventSource` cannot send custom headers directly, though our React app uses `fetch` streaming / `@microsoft/fetch-event-source` AND supports query token fallback!).
- **Content-Type**: `text/event-stream`
- **Event payload (`event: tracking`)**:
```json
{
  "orderId": 101,
  "status": "PICKED_UP",
  "riderId": 1,
  "latitude": 28.6145,
  "longitude": 77.2095,
  "distanceRemainingKm": 1.4,
  "etaMinutes": 6,
  "riderOnline": true,
  "updatedAt": "2026-12-25T08:35:10Z"
}
```
- **WebSocket Alternative (for React UI)**: STOMP endpoint `/ws`, subscribe to `/topic/orders/{orderId}` (JWT validated on `CONNECT` frame).

### 7. Payment Webhook — `POST /api/payments/webhook`
- **Header**: `X-Signature: t=<unix_seconds>,v1=<hex HMAC-SHA256(WEBHOOK_SECRET, "<t>.<raw body>")>`
- **Body**:
```json
{
  "id": "evt_payment_123",
  "type": "payment.succeeded",
  "data": { "order_id": 101, "amount": 450.00 }
}
```
- **Behavior**:
  1. Invalid / missing header / malformed signature / stale `t` (> `WEBHOOK_TOLERANCE_SECONDS`, default 300s) / HMAC mismatch → **`401 Unauthorized`** (`INVALID_WEBHOOK_SIGNATURE`).
  2. Already seen `event_id` → **`409 Conflict`** (`DUPLICATE_WEBHOOK_EVENT`) — never re-processed!
  3. Order not found → **`404 Not Found`**.
  4. Amount mismatch → **`400 Bad Request`** (`AMOUNT_MISMATCH`).
  5. Valid `payment.succeeded` → marks `orders.payment_status = 'PAID'`, inserts `payment_events` row atomically → **`200 OK`** `{ "received": true, "eventId": "evt_payment_123", "orderId": 101, "paymentStatus": "PAID" }`.

### 8. AI Support — `POST /api/support/ask`
- **Request**: `{ "orderId": 101, "question": "Why is my order late?" }`
- **Response (`200 OK`)**:
```json
{
  "orderId": 101,
  "actualStatus": "READY",
  "delayReason": "RIDER_UNAVAILABLE",
  "answer": "Your order #101 is currently READY at the restaurant. Our dispatch system has sent 2 delivery offers that expired without acceptance while searching nearby riders; we are widening the search radius now.",
  "toolCalls": ["getOrderDetails(101)", "getActiveDispatchInfo(101)", "getOrderTimeline(101)"],
  "mode": "llm-grounded",
  "generatedAt": "2026-12-25T08:40:00Z"
}
```
**Delay Reason Enum**: `NONE`, `PAYMENT_PENDING`, `RESTAURANT_DELAY`, `RIDER_UNAVAILABLE`, `OFFER_EXPIRED_CHURN`, `RIDER_OFFLINE`, `RIDER_DELAY`, `CANCELLED`, `UNKNOWN`.

### 9. Eval Actors Hook — `POST /api/eval/actors`
- **Gate**: Only mounted/enabled when `EVAL_HOOKS_ENABLED=true`.
- **Request**: `{ "riders": 100, "restaurants": 10, "customers": 100, "near": { "lat": 28.6139, "lng": 77.2090 }, "rider_capacity": 2 }`
- **Response (`200 OK`)**:
```json
{
  "riders": [{ "id": 1, "token": "<jwt>", "capacity": 2 }],
  "restaurants": [{ "id": 1, "token": "<jwt>" }],
  "customers": [{ "id": 1, "token": "<jwt>" }]
}
```
*(Bulk-inserts into PostgreSQL AND seeds initial coordinates + current heartbeat into Redis GEO/ZSET in one pipeline so spawned riders are immediately online and dispatchable!)*

---

## B.5 Concurrency, Race Safety & Walkthrough Answers

### How Double Assignment Is Prevented (Walkthrough Q1)
We apply **4 defense-in-depth layers**:
1. **Kafka Partitioning by `orderId`**: All dispatch events for the same order route to the same partition (sequential processing per order).
2. **Deterministic Pessimistic Lock Order**: When accepting an offer, every transaction locks **`orders` row FIRST (`SELECT ... FOR UPDATE`), then `riders` row (`SELECT ... FOR UPDATE`)** — consistent ordering eliminates deadlocks!
3. **Atomic Conditional Updates**:
   - `UPDATE orders SET assigned_rider_id = :r WHERE id = :o AND assigned_rider_id IS NULL AND status = 'READY'`
   - `UPDATE riders SET active_orders_count = active_orders_count + 1 WHERE id = :r AND active_orders_count < max_capacity`
   - Must affect **exactly 1 row** each, otherwise rollback!
4. **PostgreSQL Physical Constraints**: `UNIQUE (order_id)` on `order_assignments`, partial `UNIQUE (order_id) WHERE status='ACCEPTED'` on `dispatch_offers`, and `CHECK (active_orders_count <= max_capacity)` on `riders`. Even a rogue bug cannot corrupt state.

### What Happens When a Rider Accepts After 30s (Walkthrough Q2)
- Authority is the **PostgreSQL UTC column `dispatch_offers.expires_at`**, never just the scheduler firing time.
- Inside the accept transaction, we evaluate `now() > offer.expires_at` **even if the background sweeper hasn't flipped the status yet**.
- If expired: flip `status = 'EXPIRED'` (if still `PENDING`), commit that flip in a short/separate transaction (`REQUIRES_NEW`) or conditional update, do **not** assign the order, do **not** touch `active_orders_count`, and return **`409 Conflict` (`OFFER_EXPIRED`)**.
- Meanwhile, the Redis deadline ZSET + DB fallback sweeper emits `DispatchRetryEvent` to Kafka excluding that rider so the next nearest rider immediately receives an offer.

### How High-Frequency Location Writes Scale (Walkthrough Q3)
- 1,000 riders × 1 ping/5s = **200 writes/sec (12,000/min)**; 10,000 riders = **2,000 writes/sec**.
- Each HTTP request executes a **single non-blocking Redis pipeline** (`GEOADD riders:geo`, `ZADD riders:heartbeat`, `HSET rider:state:{id}`) — **0 synchronous PostgreSQL writes**!
- Redis serves `GEOSEARCH` in sub-millisecond `O(log N + M)`.
- If a rider is assigned to an active order, the location event is published asynchronously to Kafka `rider.location.updated` → ETA engine updates Redis Pub/Sub → SSE/WS streams to customer.
- Historical breadcrumbs are batch-flushed to PostgreSQL every 15–30s (or downsampled), reducing DB write amplification by ~95%.

---

## B.6 Authentication, Security & Error-Handling Architecture

### Security Checklist
- **JWT**: HS256 / RS256 signed token with secret from `JWT_SECRET` env var (min 256-bit), TTL configurable (`JWT_EXPIRY_MINUTES=1440`), stateless `SessionCreationPolicy.STATELESS`.
- **Passwords**: `BCryptPasswordEncoder(10)`.
- **Webhook Raw Body**: Custom `CachedBodyHttpServletRequest` filter wraps only `POST /api/payments/webhook` so HMAC verification reads the exact untouched raw bytes.
- **Timing-Safe Comparison**: `MessageDigest.isEqual(expectedHexBytes, receivedHexBytes)`.
- **AI Prompt Injection Guard**: System prompt strictly instructs LLM to quote tool output only, forbid fabricating statuses, and enforce ownership check on `orderId` **before** any tool call executes.
- **Rate Limiting (Bonus B3)**: Redis Lua script sliding-window limiter returning `429 Too Many Requests` + `Retry-After` header. Controlled via `RATE_LIMIT_ENABLED` so eval burst tests stay unaffected.
- **CORS**: Explicit allowlist via `CORS_ALLOWED_ORIGINS` env var.
- **Secrets Management**: Zero secrets hardcoded in source — `.env.example` documents `DATABASE_URL`, `REDIS_URL`, `KAFKA_BOOTSTRAP_SERVERS`, `JWT_SECRET`, `WEBHOOK_SECRET`, `EVAL_HOOKS_ENABLED`, `LLM_API_KEY`, `LLM_PROVIDER`.

### Unified Error Response Format
```json
{
  "timestamp": "2026-12-25T08:40:00Z",
  "status": 409,
  "error": "Conflict",
  "code": "OFFER_EXPIRED",
  "message": "Offer #501 expired at 2026-12-25T08:31:00Z and can no longer be accepted.",
  "path": "/api/riders/1/offers/501/accept",
  "traceId": "c8f1a2d94e",
  "details": []
}
```
Handled centrally by `@RestControllerAdvice GlobalExceptionHandler`, custom `AuthenticationEntryPoint` (`401`), and `AccessDeniedHandler` (`403`) — **one consistent shape everywhere**.

---

# Stage C — Module-by-Module Implementation Plan

Every module follows a strict gate: **Implement → Unit & Integration Test → Self-Review (bugs, security, SQL) → Move to Next**.

| Step | Module | Deliverables | Verification Gate |
|---|---|---|---|
| **C.1** | Project Scaffolding & Infra | `docker-compose.yml` (Postgres 16, Redis 7, Kafka KRaft), Spring Boot 3 skeleton, Flyway `V1–V2`, `GlobalExceptionHandler`, OpenAPI at `/docs`, React+TS Vite skeleton | `mvn test` passes; `/actuator/health` & `/docs` return 200 |
| **C.2** | M1 Auth, Roles & Eval Hook | `auth/`, `user/`, JWT filter, RBAC rules, `POST /api/eval/actors` (env-flagged, bulk DB + Redis seed) | Auth matrix tests (401/403/200), validation 400 format, eval actor contract test |
| **C.3** | M2 Orders, State Machine & Idempotency | `order/`, `OrderStateMachine`, `IdempotencyService`, `OutboxEvent` + `OutboxRelayJob` | Illegal transition tests (all pairs), duplicate `Idempotency-Key` concurrent race test |
| **C.4** | M6 Payment Webhook | `payment/`, `RawBodyCachingFilter`, HMAC-SHA256 `X-Signature` verifier, replay protection, payment-before-accept gate | Valid webhook, forged sig (401), stale timestamp (401), replay (409), wrong amount (400), accept-before-pay (409) |
| **C.5** | M3 Rider Locations & Offline Detection | `location/`, Redis GEO + ZSET heartbeat pipeline, 60s offline check, async Kafka breadcrumb flush | Write perf test, nearest-rider radius order test, simulated 61s silence goes offline |
| **C.6** | M4 Async Dispatch Engine + Bonus B1/B2 | `dispatch/`, Kafka consumer, 30s deadline Redis ZSET + DB sweeper, atomic lock-order accept TX, `GET /api/riders/:id/offers`, batching & surge priority | **G1**: 100 riders / 300 concurrent orders Testcontainers race test — **0 double assigns, 0 capacity overflows**; late-accept returns 409 |
| **C.7** | M5 Live Tracking & ETA | `tracking/`, SSE `GET /api/orders/:id/track`, STOMP `/ws`, Redis Pub/Sub bridge, EMA-smoothed phase-aware ETA calculator | End-to-end SSE & WS event receipt test, ETA decreases monotonically as rider moves closer |
| **C.8** | M7 AI Order Support | `support/`, tool-calling loop (`getOrderDetails`, `getActiveDispatchInfo`, `getLiveTrackingInfo`, `getOrderTimeline`), `delayReason` classifier, deterministic fallback | Grounded status test, delay classification matrix, ownership 403 test, LLM-down fallback test |
| **C.9** | React + TS Frontend Console | Auth page, Customer ordering + live Leaflet map + SSE + AI Support drawer, Restaurant KDS board, Rider 30s offer countdown + GPS simulator, Admin Ops & Surge dashboard | `npm run build` zero TS errors, live E2E clickthrough across all 4 roles |
| **C.10** | G2 Simulator, Bonus B3 & Deployment Docs | Python/Node/Java simulator (200–300 orders, 100 moving riders), Redis Lua rate limiting, polished `README.md` with architecture, WS/SSE docs, curl examples & Render/Railway/Fly deployment guide | Simulator report: 100% invariant pass, p95 latency metrics, clean Docker run |

---

# Stage D — Quality Assurance & Verification Checklist

Every module is audited against these 7 QA pillars before completion:

1. **Automated Test Matrix**
   - Unit tests: `OrderStateMachine` (exhaustive matrix), `HmacVerifier`, `EtaCalculator`, `DelayClassifier`, `BatchingPolicy`.
   - Testcontainers integration tests: PostgreSQL 16 + Redis 7 + Kafka — test real SQL locks, partial unique indexes, `CHECK` constraints, and outbox-to-Kafka flow.
   - **G1 Concurrency Stress Test**: `ExecutorService` firing 300 orders across 100 riders + simultaneous double-accepts on the same `offerId` + simultaneous accepts from the same rider exceeding `max_capacity`. Assert:
     - `SELECT order_id, COUNT(*) FROM order_assignments GROUP BY order_id HAVING COUNT(*) > 1` → **0 rows**.
     - `SELECT id FROM riders WHERE active_orders_count > max_capacity` → **0 rows**.
     - Total assigned rows per rider match `active_orders_count` exactly.
2. **Security Audit**
   - Check every endpoint for missing ownership checks (IDOR on `orders/{id}`, `riders/{id}/location`, `riders/{id}/offers`, `support/ask`).
   - Verify HMAC uses raw bytes + `MessageDigest.isEqual` + timestamp skew limit.
   - Verify `EVAL_HOOKS_ENABLED=false` returns `404` and never exposes actor generation publicly.
   - Verify SQL queries use parameterized JPA/JDBC (zero string concatenation).
3. **SQL Performance & N+1 Check**
   - Enable `hibernate.show_sql` / query-count assertion tests in dev; verify `JOIN FETCH` on `order → items`.
   - Run `EXPLAIN ANALYZE` on expired-offer sweep (`idx_dispatch_offers_expiry`), outbox relay (`idx_outbox_pending`), and `orders` status/rider filters.
4. **Edge Cases**
   - Customer replays `Idempotency-Key` with **different** body → `409`.
   - Rider sends GPS ping with invalid coords (`lat=200`) → `400`.
   - Rider accepts offer at `t = 30.05s` before sweeper runs → `409 OFFER_EXPIRED`.
   - Order placed with 0 riders online → stays `READY`, enters DLQ/retry backoff, AI reports `RIDER_UNAVAILABLE`.
   - Order cancelled while rider has a pending offer → offer cancelled, rider untouched.
   - Order cancelled after rider accepted → `active_orders_count` decremented atomically inside same TX.
   - Duplicate payment webhook fired twice in parallel threads → exactly 1 succeeds (`200`), 1 rejected (`409`).
5. **Code Review & Duplication Check**
   - Extract shared coordinate validation, ownership guards, and order DTO mappers (no duplicated state checks across controllers).
6. **API Contract Audit**
   - Verify exact path casing, snake_case on `/api/eval/actors` and `/api/riders/:id/offers`, `id`/`status`/`total` in Order JSON, `/docs` OpenAPI matches live responses.
7. **Deployment & Public Repo Readiness**
   - `docker compose up --build` starts cleanly from scratch.
   - Confirm `WEBHOOK_SECRET=whsec_aiopen_r2_test` and `EVAL_HOOKS_ENABLED=true` are documented clearly for the evaluator environment.
   - README includes architecture diagram, env vars table, SSE/WS tracking docs, sample `curl` signing script, and simulator command.
