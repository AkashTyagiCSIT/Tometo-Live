# Tomato Live: Order Dispatch & Live Tracking Backend + React Console

Event-driven, concurrency-safe food delivery backend inspired by Swiggy, Zomato, Uber Eats, and DoorDash — engineered for **50,000 orders/day**, **12,000+ GPS pings/min**, **zero double assignments**, **HMAC-verified payment webhooks**, **real-time SSE + WebSocket tracking**, and **grounded AI order support**.

## Live Deployment

- **Frontend Console (Vercel)**: https://tometo-live.vercel.app/
- **Backend API (Render)**: https://tometo-live.onrender.com
- **Swagger / OpenAPI Docs**: https://tometo-live.onrender.com/docs
- **Health Check**: https://tometo-live.onrender.com/actuator/health
- **Cloud Stack**: Render (Java 21 Docker) · Render PostgreSQL · Upstash Redis (TLS) · Aiven Apache Kafka (`SASL_SSL`) · Vercel (React + Vite)

> **Note:** The backend runs on Render's Free tier and spins down after 15 minutes of inactivity — the first request after idle may take ~30–50s to wake up.

Run the G2 load & concurrency simulator against the live deployment:
```bash
python simulator/simulate.py --base-url https://tometo-live.onrender.com --orders 50 --riders 30
```

## Architecture

- **Frontend**: React 18 + TypeScript + Vite (`frontend/`) — Customer Tracking + AI Support, Restaurant Kitchen Board, Rider Offer & 5s GPS Console, Admin Ops & Surge Monitor
- **Backend**: Java 21 + Spring Boot 3.4 modular monolith (`backend/`)
- **Database**: PostgreSQL 16 + Spring Data JPA + Flyway migrations (`V1`, `V2`)
- **Hot Geospatial & Coordination Store**: Redis 7 (`GEO`, heartbeat `ZSET` for 60s offline detection, deadline `ZSET` for 30s offer timeout, Pub/Sub tracking fan-out, Lua sliding-window rate limiter)
- **Async Event Backbone**: Apache Kafka 3.9 (KRaft) with Transactional Outbox (`order.dispatch.requested`, `order.status.changed`, `rider.location.updated`, `order.dispatch.dlq`)
- **OpenAPI / Swagger UI**: Served at **`/docs`**
- **Master Plan & Architecture**: [docs/PLAN.md](./docs/PLAN.md)
- **Live Progress Tracker**: [docs/PROGRESS.md](./docs/PROGRESS.md)

## Required API Contract & Test Hooks

| Method | Endpoint | Auth | Notes |
|---|---|---|---|
| `POST` | `/api/auth/register` | Public | Register `CUSTOMER`, `RESTAURANT`, `RIDER`, or `ADMIN` |
| `POST` | `/api/auth/login` | Public | Returns signed JWT |
| `POST` | `/api/orders` | `CUSTOMER` | Requires **`Idempotency-Key`** header; returns `{id, status, total, ...}` |
| `GET` | `/api/orders/{id}` | Owner / `ADMIN` | Includes `id`, `status`, `total`, `paymentStatus`, `etaMinutes` |
| `POST` | `/api/orders/{id}/status` | Role-checked | State machine: `PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED` + `CANCELLED`. Requires `PAID` before `ACCEPTED`. |
| `POST` | `/api/riders/{id}/location` | `RIDER` (self) | Redis GEO + heartbeat pipeline (`latitude`/`longitude` or `lat`/`lng`) |
| `GET` | `/api/riders/{id}/offers` | `RIDER` (self) | Exact eval hook: `{"offers": [{"offer_id": ..., "order_id": ...}]}` |
| `POST` | `/api/riders/{id}/offers/{offerId}/accept` | `RIDER` (self) | Atomic 30s acceptance with lock-order safety |
| `GET` | `/api/orders/{id}/track` | Owner / `ADMIN` | **SSE** (`text/event-stream`, supports `?token=` for browser `EventSource`) |
| `WS` | `/ws` → `/topic/orders/{id}` | STOMP | WebSocket alternative streaming identical `TrackingEvent` JSON |
| `POST` | `/api/payments/webhook` | HMAC Header | `X-Signature: t=<unix>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>` |
| `POST` | `/api/support/ask` | Owner / `ADMIN` | Grounded AI answers from live tool calls + `delayReason` classification |
| `POST` | `/api/eval/actors` | `EVAL_HOOKS_ENABLED=true` | Bulk seeds actors + JWTs + online Redis GEO coordinates |
| `GET` | `/api/admin/overview` | `ADMIN` | Surge multiplier, fleet health, delay reason breakdown |

## Environment Variables

Copy `.env.example` to `.env`:

- `WEBHOOK_SECRET=whsec_aiopen_r2_test` *(exact test signing secret for automated evaluation)*
- `WEBHOOK_TOLERANCE_SECONDS=300`
- `EVAL_HOOKS_ENABLED=true` *(set `false` in real production)*
- `JWT_SECRET=<min 32 bytes>`
- `RATE_LIMIT_ENABLED=false` *(Bonus B3 Redis Lua rate limiter; keep `false` for burst evals)*
- `LLM_PROVIDER=gemini` *(or `openai`)* & `LLM_API_KEY=` *(optional; falls back cleanly to deterministic tool-grounded responses if blank)*

## Quick Start

### 1. Start Infrastructure (PostgreSQL, Redis, Kafka)
```bash
docker compose up -d postgres redis kafka
```

Or build and start the backend container too:
```bash
docker compose --profile full up --build
```

### 2. Run Backend Locally (requires Java 21 — uses included Maven Wrapper)
```bash
cd backend
./mvnw spring-boot:run   # On Windows: .\mvnw.cmd spring-boot:run
```
Swagger UI: **http://localhost:8080/docs**

### 3. Run React + TypeScript Frontend
```bash
cd frontend
npm install
npm run dev
```
Frontend Console: **http://localhost:5173**

### 4. Run Tests (Unit + G1 Testcontainers Concurrency Race Test)
```bash
cd backend
./mvnw test   # On Windows: .\mvnw.cmd test
```

### 5. Run G2 Load & Concurrency Simulator
```bash
python simulator/simulate.py --base-url http://localhost:8080 --orders 200 --riders 100
```
To match the full evaluator stress target:
```bash
python simulator/simulate.py --base-url http://localhost:8080 --orders 300 --riders 100
```

## Signing a Test Payment Webhook Manually

```python
import hmac, hashlib, time, json

secret = "whsec_aiopen_r2_test"
raw = json.dumps({"id": "evt_101", "type": "payment.succeeded", "data": {"order_id": 1, "amount": 450}}).encode()
ts = int(time.time())
sig = hmac.new(secret.encode(), f"{ts}.".encode() + raw, hashlib.sha256).hexdigest()
print(f"X-Signature: t={ts},v1={sig}")
```

## Walkthrough Engineering Summary

1. **How double assignment is prevented**: 4 defense-in-depth layers — Kafka partitioning by `orderId`, deterministic pessimistic lock order (`ORDER → RIDER → OFFER`), atomic conditional updates (`assigned_rider_id IS NULL` and `active_orders_count < max_capacity`), and PostgreSQL `UNIQUE`/`CHECK` constraints (`uq_dispatch_offer_accepted_order`, `order_assignments.order_id UNIQUE`, `chk_rider_capacity_bounds`).
2. **What happens when a rider accepts after 30s**: `acceptOffer` compares server UTC `now()` directly against `dispatch_offers.expires_at`. Even before the background sweeper fires, it commits `EXPIRED` in a `REQUIRES_NEW` transaction, queues a `DispatchRetryEvent` to Kafka excluding that rider, and returns `409 Conflict (OFFER_EXPIRED)`.
3. **How high-frequency location writes scale**: Every 5s ping uses a single pipelined Redis write (`GEOADD` + `ZADD` heartbeat + `HSET` EMA speed) with zero synchronous PostgreSQL writes. Kafka decouples live ETA/tracking fan-out (Redis Pub/Sub → SSE/WS) and throttles historical DB breadcrumbs to ~1 write per 15s per rider.
