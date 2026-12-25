#!/usr/bin/env python3
"""Stage D End-to-End API, SSE, AI Support, and Security Edge-Case Verifier."""

import json
import urllib.error
import urllib.request
import uuid

BASE = "http://localhost:8080"


def req(method, path, body=None, hdrs=None):
    headers = {"Accept": "application/json"}
    if hdrs:
        headers.update(hdrs)
    data = json.dumps(body).encode("utf-8") if body is not None else None
    if data is not None:
        headers.setdefault("Content-Type", "application/json")
    r = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=10) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode("utf-8"))


def main():
    c, a = req("POST", "/api/eval/actors", {
        "riders": 1, "restaurants": 1, "customers": 1,
        "near": {"lat": 28.6139, "lng": 77.2090}, "rider_capacity": 1
    })
    assert c == 200, (c, a)
    ct = a["customers"][0]["token"]
    rt = a["restaurants"][0]["token"]
    dt = a["riders"][0]["token"]
    rid = a["riders"][0]["id"]
    rest_id = a["restaurants"][0]["id"]

    # 1. Create order + check contract (id, status, total)
    key = "edge-" + uuid.uuid4().hex[:8]
    c, o = req("POST", "/api/orders", {
        "restaurantId": rest_id,
        "items": [{"name": "Pizza", "quantity": 1, "unitPrice": 400}],
        "deliveryLat": 28.62, "deliveryLng": 77.21
    }, {"Authorization": "Bearer " + ct, "Idempotency-Key": key})
    assert c == 201 and {"id", "status", "total"} <= set(o.keys()), (c, o)
    oid = o["id"]

    # 2. Same Idempotency-Key with different payload -> 409 IDEMPOTENCY_KEY_CONFLICT
    c2, e2 = req("POST", "/api/orders", {
        "restaurantId": rest_id,
        "items": [{"name": "Pizza", "quantity": 2, "unitPrice": 400}],
        "deliveryLat": 28.62, "deliveryLng": 77.21
    }, {"Authorization": "Bearer " + ct, "Idempotency-Key": key})
    assert c2 == 409 and e2["code"] == "IDEMPOTENCY_KEY_CONFLICT", (c2, e2)

    # 3. Payment-before-accept gate -> 409 PAYMENT_REQUIRED
    c3, e3 = req("POST", f"/api/orders/{oid}/status", {"status": "ACCEPTED"}, {"Authorization": "Bearer " + rt})
    assert c3 == 409 and e3["code"] == "PAYMENT_REQUIRED", (c3, e3)

    # 4. Illegal jump PLACED -> DELIVERED -> 409 INVALID_STATE_TRANSITION
    c4, e4 = req("POST", f"/api/orders/{oid}/status", {"status": "DELIVERED"}, {"Authorization": "Bearer " + rt})
    assert c4 == 409 and e4["code"] == "INVALID_STATE_TRANSITION", (c4, e4)

    # 5. Ownership check on AI Support (unassigned rider -> 403)
    c5, e5 = req("POST", "/api/support/ask", {"orderId": oid, "question": "Where is my order?"}, {"Authorization": "Bearer " + dt})
    assert c5 == 403, (c5, e5)

    # 6. Grounded AI Support (customer -> 200 with real status, delayReason, toolCalls)
    c6, sup = req("POST", "/api/support/ask", {"orderId": oid, "question": "Why is my order late?"}, {"Authorization": "Bearer " + ct})
    assert c6 == 200 and sup["actualStatus"] == "PLACED" and sup["delayReason"] == "PAYMENT_PENDING" and len(sup["toolCalls"]) >= 4, (c6, sup)

    # 7. Real-time SSE tracking initial event arrives
    sse_req = urllib.request.Request(f"{BASE}/api/orders/{oid}/track?token={ct}", headers={"Accept": "text/event-stream"})
    lines = []
    with urllib.request.urlopen(sse_req, timeout=8) as resp:
        for _ in range(5):
            ln = resp.readline().decode("utf-8", errors="ignore").strip()
            if ln:
                lines.append(ln)
            if ln.startswith("data:"):
                break
    assert any("tracking" in l for l in lines) and any("orderId" in l for l in lines), lines

    # 8. Exact GET /api/riders/{id}/offers contract
    c7, offs = req("GET", f"/api/riders/{rid}/offers", None, {"Authorization": "Bearer " + dt})
    assert c7 == 200 and "offers" in offs and isinstance(offs["offers"], list), (c7, offs)

    # 9. Customer cancel PLACED order -> 200 CANCELLED
    c8, canc = req("POST", f"/api/orders/{oid}/status", {"status": "CANCELLED", "reason": "Stage D test"}, {"Authorization": "Bearer " + ct})
    assert c8 == 200 and canc["status"] == "CANCELLED", (c8, canc)

    # 10. Illegal transition out of terminal CANCELLED -> 409
    c9, e9 = req("POST", f"/api/orders/{oid}/status", {"status": "ACCEPTED"}, {"Authorization": "Bearer " + rt})
    assert c9 == 409 and e9["code"] == "INVALID_STATE_TRANSITION", (c9, e9)

    print("ALL_10_STAGE_D_CHECKS_PASSED")
    print("SSE_EVENT:", lines)
    print("AI_SUPPORT:", sup["delayReason"], "|", sup["mode"], "|", sup["answer"])


if __name__ == "__main__":
    main()
