import { useEffect, useMemo, useState } from 'react';
import { CreditCard, Radio, RefreshCw, ShoppingBag, XCircle } from 'lucide-react';
import { api, ApiClientError } from '../api/client';
import { AiSupportPanel } from '../components/AiSupportPanel';
import { LiveCityMap, type MapMarker } from '../components/LiveCityMap';
import { DelayReasonBadge, OrderStatusBadge, PaymentStatusBadge } from '../components/StatusBadge';
import { useOrderTracking } from '../hooks/useOrderTracking';
import type { OrderResponse, RestaurantSummary } from '../types';

export function CustomerDashboard() {
  const [restaurants, setRestaurants] = useState<RestaurantSummary[]>([]);
  const [orders, setOrders] = useState<OrderResponse[]>([]);
  const [selectedOrderId, setSelectedOrderId] = useState<number | null>(null);
  const [restaurantId, setRestaurantId] = useState<string>('');
  const [itemName, setItemName] = useState('Margherita Pizza');
  const [qty, setQty] = useState(1);
  const [unitPrice, setUnitPrice] = useState(450);
  const [deliveryLat, setDeliveryLat] = useState('28.6215');
  const [deliveryLng, setDeliveryLng] = useState('77.2165');
  const [idemKey, setIdemKey] = useState(() => `ord-${crypto.randomUUID().slice(0, 8)}`);
  const [msg, setMsg] = useState<{ type: 'success' | 'error'; text: string } | null>(null);
  const [busy, setBusy] = useState(false);

  const selectedOrder = useMemo(
    () => orders.find((o) => o.id === selectedOrderId) ?? null,
    [orders, selectedOrderId]
  );

  const { latestEvent, connected } = useOrderTracking(selectedOrderId);

  const refresh = async () => {
    try {
      const [rests, myOrders] = await Promise.all([api.listRestaurants(), api.listOrders()]);
      setRestaurants(rests);
      if (rests.length > 0) {
        setRestaurantId((prev) => prev || String(rests[0].id));
      }
      setOrders(myOrders);
      if (myOrders.length > 0) {
        setSelectedOrderId((prev) => prev ?? myOrders[0].id);
      }
    } catch (e) {
      setMsg({ type: 'error', text: e instanceof ApiClientError ? e.message : 'Failed loading data' });
    }
  };

  useEffect(() => {
    refresh();
    const t = setInterval(refresh, 8000);
    return () => clearInterval(t);
  }, []);

  const placeOrder = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!restaurantId) return;
    setBusy(true);
    setMsg(null);
    try {
      const created = await api.createOrder(
        {
          restaurantId: Number(restaurantId),
          items: [{ name: itemName, quantity: qty, unitPrice }],
          deliveryLat: parseFloat(deliveryLat),
          deliveryLng: parseFloat(deliveryLng),
        },
        idemKey
      );
      setMsg({
        type: 'success',
        text: `Order #${created.id} returned (${created.status}) with Idempotency-Key: ${idemKey}. Re-click with the same key to verify zero duplicates!`,
      });
      setSelectedOrderId(created.id);
      await refresh();
    } catch (err) {
      setMsg({ type: 'error', text: err instanceof ApiClientError ? `${err.code}: ${err.message}` : 'Order failed' });
    } finally {
      setBusy(false);
    }
  };

  const payNow = async (orderId: number) => {
    setBusy(true);
    setMsg(null);
    try {
      await api.mockPayOrder(orderId);
      setMsg({ type: 'success', text: `Signed payment.succeeded webhook verified for order #${orderId}!` });
      await refresh();
    } catch (err) {
      setMsg({ type: 'error', text: err instanceof ApiClientError ? err.message : 'Payment failed' });
    } finally {
      setBusy(false);
    }
  };

  const cancelOrder = async (orderId: number) => {
    setBusy(true);
    try {
      await api.updateOrderStatus(orderId, 'CANCELLED', 'Cancelled by customer');
      setMsg({ type: 'success', text: `Order #${orderId} cancelled.` });
      await refresh();
    } catch (err) {
      setMsg({ type: 'error', text: err instanceof ApiClientError ? err.message : 'Cancel failed' });
    } finally {
      setBusy(false);
    }
  };

  const mapMarkers: MapMarker[] = [];
  const routePts: { lat: number; lng: number }[] = [];
  if (selectedOrder) {
    mapMarkers.push({
      id: `rest-${selectedOrder.restaurantId}`,
      label: selectedOrder.restaurantName,
      lat: selectedOrder.restaurantLat,
      lng: selectedOrder.restaurantLng,
      kind: 'restaurant',
    });
    mapMarkers.push({
      id: `cust-${selectedOrder.id}`,
      label: 'You (Drop-off)',
      lat: selectedOrder.deliveryLat,
      lng: selectedOrder.deliveryLng,
      kind: 'customer',
    });
    if (latestEvent?.latitude != null && latestEvent?.longitude != null) {
      mapMarkers.push({
        id: `rider-${latestEvent.riderId}`,
        label: `Rider #${latestEvent.riderId}`,
        lat: latestEvent.latitude,
        lng: latestEvent.longitude,
        kind: latestEvent.riderOnline ? 'rider-online' : 'rider-offline',
      });
      routePts.push(
        { lat: latestEvent.latitude, lng: latestEvent.longitude },
        { lat: selectedOrder.deliveryLat, lng: selectedOrder.deliveryLng }
      );
    } else {
      routePts.push(
        { lat: selectedOrder.restaurantLat, lng: selectedOrder.restaurantLng },
        { lat: selectedOrder.deliveryLat, lng: selectedOrder.deliveryLng }
      );
    }
  }

  return (
    <div className="stack" style={{ gap: 20 }}>
      {msg && <div className={`alert ${msg.type === 'success' ? 'alert-success' : 'alert-error'}`}>{msg.text}</div>}

      <div className="grid grid-asymmetric">
        <div className="card stack">
          <div className="row-between">
            <div className="row">
              <ShoppingBag size={18} color="var(--tomato)" />
              <div>
                <h2 className="card-title">Place Order (Idempotent)</h2>
                <p className="card-subtitle">Uses mandatory Idempotency-Key header</p>
              </div>
            </div>
            <button
              type="button"
              className="btn btn-secondary btn-sm"
              onClick={() => setIdemKey(`ord-${crypto.randomUUID().slice(0, 8)}`)}
            >
              <RefreshCw size={13} /> New Key
            </button>
          </div>

          <form className="stack" onSubmit={placeOrder}>
            <div>
              <label className="label">Restaurant</label>
              <select
                className="select"
                required
                value={restaurantId}
                onChange={(e) => setRestaurantId(e.target.value)}
              >
                {restaurants.length === 0 && <option value="">No restaurants registered yet</option>}
                {restaurants.map((r) => (
                  <option key={r.id} value={r.id}>
                    #{r.id} · {r.name} ({r.latitude.toFixed(3)}, {r.longitude.toFixed(3)})
                  </option>
                ))}
              </select>
            </div>
            <div className="grid grid-3" style={{ gap: 10 }}>
              <div>
                <label className="label">Item Name</label>
                <input className="input" value={itemName} onChange={(e) => setItemName(e.target.value)} required />
              </div>
              <div>
                <label className="label">Qty</label>
                <input className="input" type="number" min={1} value={qty} onChange={(e) => setQty(Number(e.target.value))} required />
              </div>
              <div>
                <label className="label">Unit Price (₹)</label>
                <input className="input" type="number" min={1} value={unitPrice} onChange={(e) => setUnitPrice(Number(e.target.value))} required />
              </div>
            </div>
            <div className="grid grid-3" style={{ gap: 10 }}>
              <div>
                <label className="label">Delivery Lat</label>
                <input className="input" value={deliveryLat} onChange={(e) => setDeliveryLat(e.target.value)} />
              </div>
              <div>
                <label className="label">Delivery Lng</label>
                <input className="input" value={deliveryLng} onChange={(e) => setDeliveryLng(e.target.value)} />
              </div>
              <div>
                <label className="label">Idempotency-Key</label>
                <input className="input mono" value={idemKey} onChange={(e) => setIdemKey(e.target.value)} required />
              </div>
            </div>
            <button className="btn btn-primary" type="submit" disabled={busy || !restaurantId}>
              Place Order · ₹{(qty * unitPrice).toFixed(2)}
            </button>
          </form>
        </div>

        <div className="card stack">
          <div className="row-between">
            <div>
              <h2 className="card-title">My Orders</h2>
              <p className="card-subtitle">Select an order to track live via SSE</p>
            </div>
            <button className="btn btn-secondary btn-sm" onClick={refresh}><RefreshCw size={13} /></button>
          </div>
          <div className="stack" style={{ maxHeight: 280, overflowY: 'auto' }}>
            {orders.length === 0 ? (
              <p className="muted" style={{ fontSize: 13 }}>No orders yet.</p>
            ) : (
              orders.map((o) => (
                <div
                  key={o.id}
                  onClick={() => setSelectedOrderId(o.id)}
                  style={{
                    cursor: 'pointer',
                    padding: 12,
                    borderRadius: 10,
                    border: o.id === selectedOrderId ? '2px solid var(--tomato)' : '1px solid var(--border)',
                    background: o.id === selectedOrderId ? 'var(--tomato-soft)' : '#fff',
                  }}
                >
                  <div className="row-between">
                    <strong>Order #{o.id} · ₹{Number(o.total).toFixed(2)}</strong>
                    <OrderStatusBadge status={o.status} />
                  </div>
                  <div className="row-between" style={{ marginTop: 6 }}>
                    <span className="muted" style={{ fontSize: 12 }}>{o.restaurantName}</span>
                    <div className="row" style={{ gap: 6 }}>
                      <PaymentStatusBadge status={o.paymentStatus} />
                      {o.etaMinutes != null && o.status !== 'DELIVERED' && o.status !== 'CANCELLED' && (
                        <span className="badge badge-blue">ETA {o.etaMinutes}m</span>
                      )}
                    </div>
                  </div>
                  <div className="row" style={{ marginTop: 8, gap: 6 }}>
                    {o.paymentStatus === 'PENDING' && o.status === 'PLACED' && (
                      <button
                        type="button"
                        className="btn btn-success btn-sm"
                        disabled={busy}
                        onClick={(e) => { e.stopPropagation(); payNow(o.id); }}
                      >
                        <CreditCard size={13} /> Simulate Signed Pay
                      </button>
                    )}
                    {(o.status === 'PLACED' || o.status === 'ACCEPTED') && (
                      <button
                        type="button"
                        className="btn btn-danger btn-sm"
                        disabled={busy}
                        onClick={(e) => { e.stopPropagation(); cancelOrder(o.id); }}
                      >
                        <XCircle size={13} /> Cancel
                      </button>
                    )}
                  </div>
                </div>
              ))
            )}
          </div>
        </div>
      </div>

      {selectedOrder && (
        <div className="grid grid-asymmetric">
          <div className="stack">
            <div className="card stack">
              <div className="row-between">
                <div>
                  <h2 className="card-title">Tracking Order #{selectedOrder.id}</h2>
                  <p className="card-subtitle">
                    Status: <strong>{latestEvent?.status ?? selectedOrder.status}</strong> ·
                    Rider: <strong>{latestEvent?.riderId ?? selectedOrder.assignedRiderId ?? 'Searching...'}</strong>
                  </p>
                </div>
                <div className="row">
                  <DelayReasonBadge reason={selectedOrder.delayReason} />
                  <span className={`badge ${connected ? 'badge-green' : 'badge-amber'}`}>
                    <Radio size={11} /> {connected ? 'SSE LIVE' : 'CONNECTING'}
                  </span>
                </div>
              </div>

              <div className="grid grid-3" style={{ gap: 10 }}>
                <div className="card" style={{ padding: 12, boxShadow: 'none' }}>
                  <span className="muted" style={{ fontSize: 11.5, fontWeight: 700 }}>LIVE ETA</span>
                  <div className="kpi-value" style={{ fontSize: 24 }}>
                    {latestEvent?.etaMinutes ?? selectedOrder.etaMinutes ?? '—'} min
                  </div>
                </div>
                <div className="card" style={{ padding: 12, boxShadow: 'none' }}>
                  <span className="muted" style={{ fontSize: 11.5, fontWeight: 700 }}>REMAINING DIST</span>
                  <div className="kpi-value" style={{ fontSize: 24 }}>
                    {latestEvent?.distanceRemainingKm != null
                      ? `${latestEvent.distanceRemainingKm.toFixed(2)} km`
                      : selectedOrder.distanceKm != null ? `${selectedOrder.distanceKm.toFixed(2)} km` : '—'}
                  </div>
                </div>
                <div className="card" style={{ padding: 12, boxShadow: 'none' }}>
                  <span className="muted" style={{ fontSize: 11.5, fontWeight: 700 }}>PAYMENT</span>
                  <div style={{ marginTop: 10 }}><PaymentStatusBadge status={selectedOrder.paymentStatus} /></div>
                </div>
              </div>

              <LiveCityMap
                markers={mapMarkers}
                route={routePts}
                height={300}
                title={`Order #${selectedOrder.id} Real-Time Telemetry`}
              />
            </div>
          </div>

          <AiSupportPanel orderId={selectedOrder.id} />
        </div>
      )}
    </div>
  );
}
