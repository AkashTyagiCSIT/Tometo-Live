# Tomato Live — Live Progress Tracker & Execution Journey

> **Master Plan & Architecture**: See [PLAN.md](./PLAN.md) *(architecture, ER diagram, DDL, API contracts, and Stage A–D specs already live there — not duplicated here).*

---

## Overall Status Snapshot

| Stage | Status | Summary |
|---|---|---|
| **Stage A — Planning & SRS** | ✅ Done | SRS, FR/NFR, RBAC, workflows, ER diagram, API specs in `docs/PLAN.md` |
| **Stage B — Architecture** | ✅ Done | Modular monolith packages, React folders, DDL constraints, security & error model in `docs/PLAN.md` |
| **Stage C — Implementation (Code)** | ✅ Code Written | All M1–M7, Eval hooks, B1–B3 bonus, React+TS UI, G1 test, G2 simulator created |
| **Stage C — Build Verification** | ✅ All Tests Passed | Frontend `tsc -b && vite build` ✅ · Simulator `py_compile` ✅ · Backend `12/12` tests (11 unit + **G1 PostgreSQL race test**) ✅ |
| **Stage D — Runtime QA, Load & Deploy** | 🟢 Verified Locally | Live stack UP, `/docs` 200, G1 + G2 (100 riders / 300 orders) PASS, 10/10 Stage D checks PASS · Remaining: public repo & cloud deploy |

---

## Module-by-Module Checklist (Stage C)

- [x] **C.1** Scaffolding & Infra (`docker-compose.yml`, `.env.example`, `pom.xml`, Flyway `V1`+`V2`, OpenAPI `/docs`, Vite skeleton)
- [x] **C.2** M1 Auth, Roles & Eval Hook (`auth/`, `user/`, `eval/`, `SecurityConfig`, `GlobalExceptionHandler`)
- [x] **C.3** M2 Orders, State Machine, Idempotency & Outbox (`order/`)
- [x] **C.4** M6 HMAC Payment Webhook & Payment-Before-Accept Gate (`payment/`, `HmacVerifier`)
- [x] **C.5** M3 Rider Locations (Redis GEO + Heartbeat + 60s Offline Sweep) (`location/`)
- [x] **C.6** M4 Async Kafka Dispatch + 30s Timeout + Bonus B1 Batching & B2 Surge (`dispatch/`)
- [x] **C.7** M5 Live Tracking (SSE + STOMP WebSocket + Redis Pub/Sub) & ETA Engine (`tracking/`)
- [x] **C.8** M7 Grounded AI Support & Delay Classifier (`support/`) + Admin Ops (`admin/`)
- [x] **C.9** React + TypeScript Multi-Role Console (`frontend/`) — **Build verified (`npm run build` passed)**
- [x] **C.10** G2 Load Simulator (`simulator/simulate.py`) — **Syntax verified** + `README.md` + Bonus B3 (`RedisRateLimitFilter`)

---

## Ordered Journey — What We Do Next (In Exact Sequence)

```text
Step 1 → Local Toolchain Setup (Install Maven + Docker Desktop; JDK 21 & Node already installed)
Step 2 → Backend Compile & Unit Tests (`cd backend && mvn test` — verify M2, M5, M6, M7 unit tests)
Step 3 → Start Infrastructure (`docker compose up -d postgres redis kafka`)
Step 4 → Run G1 Concurrency Race Test (`DispatchRaceIntegrationTest` on real PostgreSQL)
Step 5 → Boot Backend & Verify Contracts (`/actuator/health`, `/docs`, `/api/eval/actors`)
Step 6 → Run G2 Load Simulator (`python simulator/simulate.py --orders 300 --riders 100`)
Step 7 → Run Frontend E2E Walkthrough (`npm --prefix frontend run dev` across all 4 roles)
Step 8 → Stage D Security & Edge-Case Audit (late accept >30s, 60s offline, cancel frees rider, rate limit)
Step 9 → Add CI Workflow + Frontend Dockerfile & Deploy Publicly (`WEBHOOK_SECRET=whsec_aiopen_r2_test`)
```

### Detailed Remaining Checklist (Update as you complete each)

#### Step 1 — Toolchain
- [x] Add official Apache Maven Wrapper (`backend/mvnw`, `backend/mvnw.cmd`, `3.3.2` → Maven `3.9.9`)
- [x] Install Docker Desktop (`29.10.2`, Compose `v5.8.1`)

#### Step 2 — Backend Compile & Unit Tests
- [x] Compile all 86 main Java files & 5 test files cleanly (0 errors, 0 warnings)
- [x] Confirm `OrderStateMachineTest` passes (4/4)
- [x] Confirm `HmacVerifierTest` passes (3/3)
- [x] Confirm `EtaCalculatorTest` passes (2/2)
- [x] Confirm `DelayClassifierTest` passes (2/2)

#### Step 3 — Infrastructure
- [x] `docker compose up -d postgres redis kafka` (all 3 healthy: `:5432`, `:6379`, `:9092`)
- [x] Confirm Flyway `V1` and `V2` migrations apply cleanly on PostgreSQL

#### Step 4 — G1 Concurrency Integration Test
- [x] Confirm `DispatchRaceIntegrationTest` passes on real PostgreSQL 16 (exactly 2 accepted out of 6 concurrent offers for capacity=2 rider; 0 double assignments)

#### Step 5 — Live Backend Contract Check
- [x] Backend JAR starts cleanly (`jdbc:postgresql://localhost:5433/tomato_live`, Redis `:6379`, Kafka `:9092`)
- [x] `http://localhost:8080/actuator/health` returns `{"status":"UP"}`
- [x] `http://localhost:8080/docs` returns `200` (Swagger UI)
- [x] `POST /api/eval/actors` returns riders, restaurants, customers + JWTs

#### Step 6 — G2 Simulator (Eval Stress Target)
- [x] `python simulator/simulate.py --base-url http://localhost:8080 --orders 300 --riders 100` → **`STATUS: PASS`** (`300` orders placed in `7.63s`, forged=`401`, replay=`409`, `0` double assignments, `0` capacity overflows, max load=`2`)
- [x] SQL audit verified `1,500` outbox events `PUBLISHED`, `0` double-assigned orders, `0` capacity overflows
- [x] Eliminated N+1 queries in `DispatchService` (`findAllById` + `findRiderIdsWithActivePendingOffer`)

#### Step 7 — Live Frontend E2E Walkthrough
- [x] Verified `GET /api/orders/{id}/track` SSE stream delivers real-time `event:tracking` JSON
- [x] Verified `POST /api/support/ask` returns grounded status, `delayReason`, and `toolCalls`
- [ ] Optional manual browser clickthrough (`npm --prefix frontend run dev` → `http://localhost:5173`) across all 4 roles

#### Step 8 — Stage D Edge Cases & Security Audit
- [x] Reuse `Idempotency-Key` with different payload → `409 IDEMPOTENCY_KEY_CONFLICT` (`verify_edge_cases.py`)
- [x] `PLACED → ACCEPTED` before payment → `409 PAYMENT_REQUIRED` (`verify_edge_cases.py`)
- [x] Illegal jump `PLACED → DELIVERED` → `409 INVALID_STATE_TRANSITION` (`verify_edge_cases.py`)
- [x] Unassigned rider calling AI support → `403 FORBIDDEN` (`verify_edge_cases.py`)
- [x] Cancel `PLACED` order → `200 CANCELLED`, then `CANCELLED → ACCEPTED` → `409` (`verify_edge_cases.py`)
- [x] Exact `GET /api/riders/{id}/offers` contract verified
- [ ] Optional: live check with `EVAL_HOOKS_ENABLED=false` → `404` & `RATE_LIMIT_ENABLED=true` → `429`
- [ ] Optional: configure `LLM_API_KEY` (Gemini or OpenAI) and verify `mode: "llm-grounded:..."`

#### Step 9 — CI, Public Repo & Deployment
- [x] Add `.github/workflows/ci.yml` (backend `mvn test` + frontend `npm run build` + simulator syntax)
- [x] Add `frontend/Dockerfile` & `frontend/nginx.conf` (SSE-friendly `proxy_buffering off` Nginx config)
- [ ] Verify `.env` is NOT committed (only `.env.example`)
- [ ] Deploy backend with `WEBHOOK_SECRET=whsec_aiopen_r2_test` & `EVAL_HOOKS_ENABLED=true`
- [ ] Push code to a **public** GitHub repository
- [ ] Smoke-test live deployed URL with `simulator/simulate.py --base-url <DEPLOYED_URL>`
