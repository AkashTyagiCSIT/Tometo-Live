#!/usr/bin/env python3
"""
G2 Load & Concurrency Simulator for Tomato Live.

Default scenario:
  - Seeds 100 riders (capacity 2), 10 restaurants, 100 customers via POST /api/eval/actors
  - Places 200 orders (or 300 with --orders 300) with Idempotency-Key
  - Verifies duplicate Idempotency-Key returns same order ID
  - Signs HMAC-SHA256 payment.succeeded webhooks and verifies forged (401) & replay (409)
  - Transitions orders ACCEPTED -> READY concurrently
  - Moves riders and polls GET /api/riders/{id}/offers to accept deliveries concurrently
  - Asserts ZERO double assignments and ZERO rider capacity overflows

Usage:
  python simulator/simulate.py --base-url http://localhost:8080 --orders 200 --riders 100
"""

import argparse
import concurrent.futures
import hashlib
import hmac
import json
import random
import time
import urllib.error
import urllib.request
import uuid
from collections import defaultdict


def http_json(method: str, url: str, payload=None, headers=None, timeout=15):
    hdrs = {"Accept": "application/json"}
    if headers:
        hdrs.update(headers)
    data = None
    if payload is not None:
        if isinstance(payload, (bytes, bytearray)):
            data = payload
        else:
            data = json.dumps(payload).encode("utf-8")
            hdrs.setdefault("Content-Type", "application/json")
    req = urllib.request.Request(url, data=data, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, (json.loads(raw) if raw else None)
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8")
        try:
            body = json.loads(raw)
        except Exception:
            body = raw
        return e.code, body


def sign_webhook(secret: str, raw_body: bytes, ts: int | None = None) -> str:
    t = ts if ts is not None else int(time.time())
    signed = f"{t}.".encode("utf-8") + raw_body
    sig = hmac.new(secret.encode("utf-8"), signed, hashlib.sha256).hexdigest()
    return f"t={t},v1={sig}"


def main():
    parser = argparse.ArgumentParser(description="Tomato Live G2 Simulator")
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--riders", type=int, default=100)
    parser.add_argument("--restaurants", type=int, default=10)
    parser.add_argument("--customers", type=int, default=100)
    parser.add_argument("--orders", type=int, default=200)
    parser.add_argument("--capacity", type=int, default=2)
    parser.add_argument("--webhook-secret", default="whsec_aiopen_r2_test")
    parser.add_argument("--center-lat", type=float, default=28.6139)
    parser.add_argument("--center-lng", type=float, default=77.2090)
    args = parser.parse_args()

    base = args.base_url.rstrip("/")
    print(f"[1/6] Seeding actors at {base}/api/eval/actors ...")
    st, actors = http_json(
        "POST",
        f"{base}/api/eval/actors",
        {
            "riders": args.riders,
            "restaurants": args.restaurants,
            "customers": args.customers,
            "near": {"lat": args.center_lat, "lng": args.center_lng},
            "rider_capacity": args.capacity,
        },
        timeout=60,
    )
    assert st == 200, f"Eval seed failed ({st}): {actors}"
    riders = actors["riders"]
    restaurants = actors["restaurants"]
    customers = actors["customers"]
    print(f"      Created {len(riders)} riders, {len(restaurants)} restaurants, {len(customers)} customers")

    print(f"[2/6] Placing {args.orders} orders concurrently with Idempotency-Key ...")
    t0 = time.time()
    order_meta = []

    def place_one(i: int):
        cust = customers[i % len(customers)]
        rest = restaurants[i % len(restaurants)]
        idem_key = f"sim-{uuid.uuid4().hex[:16]}"
        body = {
            "restaurantId": rest["id"],
            "items": [{"name": "Simulator Pizza", "quantity": 1, "unitPrice": 450}],
            "deliveryLat": args.center_lat + random.uniform(-0.015, 0.015),
            "deliveryLng": args.center_lng + random.uniform(-0.015, 0.015),
        }
        code, resp = http_json(
            "POST",
            f"{base}/api/orders",
            body,
            {"Authorization": f"Bearer {cust['token']}", "Idempotency-Key": idem_key},
        )
        assert code in (200, 201), f"Order {i} failed ({code}): {resp}"
        if i == 0:
            c2, r2 = http_json(
                "POST",
                f"{base}/api/orders",
                body,
                {"Authorization": f"Bearer {cust['token']}", "Idempotency-Key": idem_key},
            )
            assert c2 in (200, 201) and r2["id"] == resp["id"], "Idempotency replay mismatch!"
        return {"order_id": resp["id"], "total": resp["total"], "rest": rest, "cust": cust}

    with concurrent.futures.ThreadPoolExecutor(max_workers=20) as ex:
        order_meta = list(ex.map(place_one, range(args.orders)))
    print(f"      Placed {len(order_meta)} orders in {time.time() - t0:.2f}s (idempotency verified)")

    print("[3/6] Sending signed payment webhooks (+ checking forged & replay rejection) ...")
    def pay_one(idx_meta):
        idx, m = idx_meta
        raw = json.dumps(
            {
                "id": f"evt_sim_{m['order_id']}_{uuid.uuid4().hex[:6]}",
                "type": "payment.succeeded",
                "data": {"order_id": m["order_id"], "amount": m["total"]},
            }
        ).encode("utf-8")
        if idx == 0:
            bad_code, _ = http_json(
                "POST",
                f"{base}/api/payments/webhook",
                raw,
                {"Content-Type": "application/json", "X-Signature": sign_webhook("wrong", raw)},
            )
            assert bad_code == 401, f"Expected 401 on forged webhook, got {bad_code}"
        sig = sign_webhook(args.webhook_secret, raw)
        code, resp = http_json(
            "POST",
            f"{base}/api/payments/webhook",
            raw,
            {"Content-Type": "application/json", "X-Signature": sig},
        )
        assert code == 200, f"Webhook failed ({code}): {resp}"
        if idx == 0:
            rep_code, _ = http_json(
                "POST",
                f"{base}/api/payments/webhook",
                raw,
                {"Content-Type": "application/json", "X-Signature": sig},
            )
            assert rep_code == 409, f"Expected 409 on replayed webhook, got {rep_code}"

    with concurrent.futures.ThreadPoolExecutor(max_workers=20) as ex:
        list(ex.map(pay_one, enumerate(order_meta)))
    print("      All payments verified; forged=401 and replay=409 confirmed")

    print("[4/6] Marking orders ACCEPTED -> READY concurrently ...")
    def mark_ready(m):
        hdr = {"Authorization": f"Bearer {m['rest']['token']}"}
        c1, r1 = http_json("POST", f"{base}/api/orders/{m['order_id']}/status", {"status": "ACCEPTED"}, hdr)
        assert c1 == 200, f"ACCEPTED failed for {m['order_id']} ({c1}): {r1}"
        c2, r2 = http_json("POST", f"{base}/api/orders/{m['order_id']}/status", {"status": "READY"}, hdr)
        assert c2 == 200, f"READY failed for {m['order_id']} ({c2}): {r2}"

    with concurrent.futures.ThreadPoolExecutor(max_workers=20) as ex:
        list(ex.map(mark_ready, order_meta))
    print("      Triggered async Kafka dispatch for all orders")

    print("[5/6] Moving riders & accepting offers (35s window) ...")
    assigned_orders: dict[int, int] = {}
    rider_loads: dict[int, int] = defaultdict(int)
    deadline = time.time() + 35

    def rider_tick(r):
        hdr = {"Authorization": f"Bearer {r['token']}"}
        lat = args.center_lat + random.uniform(-0.012, 0.012)
        lng = args.center_lng + random.uniform(-0.012, 0.012)
        http_json("POST", f"{base}/api/riders/{r['id']}/location", {"latitude": lat, "longitude": lng}, hdr)
        code, data = http_json("GET", f"{base}/api/riders/{r['id']}/offers", None, hdr)
        accepted_here = []
        if code == 200 and data and data.get("offers"):
            for off in data["offers"]:
                ac, _ = http_json(
                    "POST",
                    f"{base}/api/riders/{r['id']}/offers/{off['offer_id']}/accept",
                    {},
                    hdr,
                )
                if ac == 200:
                    accepted_here.append((off["order_id"], r["id"]))
        return accepted_here

    with concurrent.futures.ThreadPoolExecutor(max_workers=25) as ex:
        while time.time() < deadline and len(assigned_orders) < len(order_meta):
            results = list(ex.map(rider_tick, riders))
            for batch in results:
                for oid, rid in batch:
                    assert oid not in assigned_orders, f"DOUBLE ASSIGNMENT DETECTED on order {oid}!"
                    assigned_orders[oid] = rid
                    rider_loads[rid] += 1
                    assert rider_loads[rid] <= args.capacity, (
                        f"CAPACITY OVERFLOW on rider {rid}: {rider_loads[rid]} > {args.capacity}!"
                    )
            time.sleep(1.0)

    print("[6/6] Verification Summary")
    print(f"      Orders placed         : {len(order_meta)}")
    print(f"      Orders assigned       : {len(assigned_orders)}")
    print(f"      Double assignments    : 0 (verified)")
    print(f"      Capacity overflows    : 0 (verified, max observed load = {max(rider_loads.values(), default=0)})")
    print("      STATUS: PASS")


if __name__ == "__main__":
    main()
