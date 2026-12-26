import { useEffect, useRef, useState } from 'react';
import { Bike, Check, Clock, Navigation, PackageCheck, Play, Square } from 'lucide-react';
import { api, ApiClientError } from '../api/client';
import { LiveCityMap, type MapMarker } from '../components/LiveCityMap';
import { OrderStatusBadge } from '../components/StatusBadge';
import { useAuth } from '../hooks/useAuth';
import type { DetailedOffer, OrderResponse } from '../types';

export function RiderDashboard() {
  const { session } = useAuth();
  const riderId = session?.actorId ?? 1;

  const [lat, setLat] = useState(28.6152);
  const [lng, setLng] = useState(77.2112);
  const [autoPing, setAutoPing] = useState(false);
  const [offers, setOffers] = useState<DetailedOffer[]>([]);
  const [activeOrders, setActiveOrders] = useState<OrderResponse[]>([]);
  const [nowMs, setNowMs] = useState(Date.now());
  const [msg, setMsg] = useState<{ type: 'success' | 'error'; text: string } | null>(null);
  const coordRef = useRef({ lat, lng });
  coordRef.current = { lat, lng };
  const activeOrdersRef = useRef<OrderResponse[]>([]);
  activeOrdersRef.current = activeOrders;

  const loadData = async () => {
    try {
      const [offs, orders] = await Promise.all([
        api.getRiderDetailedOffers(riderId),
        api.listOrders(),
      ]);
      setOffers(offs);
      setActiveOrders(orders);
    } catch (e) {
      setMsg({ type: 'error', text: e instanceof ApiClientError ? e.message : 'Failed loading rider state' });
    }
  };

  useEffect(() => {
    loadData();
    const poll = setInterval(loadData, 2500);
    const tick = setInterval(() => setNowMs(Date.now()), 500);
    return () => {
      clearInterval(poll);
      clearInterval(tick);
    };
  }, [riderId]);

  const sendPing = async (nextLat = coordRef.current.lat, nextLng = coordRef.current.lng) => {
    try {
      await api.sendRiderLocation(riderId, nextLat, nextLng, 24);
      setMsg({ type: 'success', text: `GPS ping sent (${nextLat.toFixed(4)}, ${nextLng.toFixed(4)})` });
    } catch (err) {
      setMsg({ type: 'error', text: err instanceof ApiClientError ? err.message : 'Ping failed' });
    }
  };

  useEffect(() => {
    if (!autoPing) return;
    sendPing();
    const id = setInterval(() => {
      // Gently drift toward active order drop-off if assigned
      const active = activeOrdersRef.current[0];
      let nLat = coordRef.current.lat;
      let nLng = coordRef.current.lng;
      if (active) {
        const targetLat = active.status === 'PICKED_UP' ? active.deliveryLat : active.restaurantLat;
        const targetLng = active.status === 'PICKED_UP' ? active.deliveryLng : active.restaurantLng;
        nLat += (targetLat - nLat) * 0.18;
        nLng += (targetLng - nLng) * 0.18;
      } else {
        nLat += (Math.random() - 0.5) * 0.0012;
        nLng += (Math.random() - 0.5) * 0.0012;
      }
      setLat(nLat);
      setLng(nLng);
      sendPing(nLat, nLng);
    }, 5000);
    return () => clearInterval(id);
  }, [autoPing, activeOrders.length]);

  const accept = async (offerId: number) => {
    setMsg(null);
    try {
      const res = await api.acceptOffer(riderId, offerId);
      setMsg({
        type: 'success',
        text: `Accepted Offer #${res.offerId} → Order #${res.orderId} (${res.activeOrdersCount}/${res.maxCapacity} load${res.isBatched ? ', BATCHED' : ''})`,
      });
      await loadData();
    } catch (err) {
      setMsg({ type: 'error', text: err instanceof ApiClientError ? `${err.code}: ${err.message}` : 'Accept failed' });
      await loadData();
    }
  };

  const advance = async (orderId: number, status: 'PICKED_UP' | 'DELIVERED') => {
    try {
      await api.updateOrderStatus(orderId, status);
      setMsg({ type: 'success', text: `Order #${orderId} updated to ${status}.` });
      await loadData();
    } catch (err) {
      setMsg({ type: 'error', text: err instanceof ApiClientError ? err.message : 'Update failed' });
    }
  };

  const markers: MapMarker[] = [
    { id: `rider-${riderId}`, label: `You (Rider #${riderId})`, lat, lng, kind: autoPing ? 'rider-online' : 'rider-offline' },
  ];
  activeOrders.forEach((o) => {
    markers.push({ id: `rest-${o.id}`, label: o.restaurantName, lat: o.restaurantLat, lng: o.restaurantLng, kind: 'restaurant' });
    markers.push({ id: `drop-${o.id}`, label: `Drop #${o.id}`, lat: o.deliveryLat, lng: o.deliveryLng, kind: 'customer' });
  });

  return (
    <div className="stack" style={{ gap: 18 }}>
      <div className="row-between">
        <div className="row">
          <Bike size={20} color="var(--tomato)" />
          <div>
            <h2 className="card-title" style={{ fontSize: 19 }}>Rider Console · #{riderId}</h2>
            <p className="card-subtitle">Go online with 5-second GPS pings to receive Redis GEO dispatch offers.</p>
          </div>
        </div>
        <div className="row">
          <button className="btn btn-secondary btn-sm" onClick={() => sendPing()}>
            <Navigation size={14} /> Ping Now
          </button>
          <button
            className={`btn btn-sm ${autoPing ? 'btn-danger' : 'btn-success'}`}
            onClick={() => setAutoPing((v) => !v)}
          >
            {autoPing ? <><Square size={13} /> Stop 5s GPS</> : <><Play size={13} /> Start 5s GPS</>}
          </button>
        </div>
      </div>

      {msg && <div className={`alert ${msg.type === 'success' ? 'alert-success' : 'alert-error'}`}>{msg.text}</div>}

      <div className="grid grid-asymmetric">
        <div className="stack">
          <div className="card stack">
            <h3 className="card-title">Incoming Offers (30s Window)</h3>
            {offers.length === 0 ? (
              <p className="muted" style={{ fontSize: 13 }}>No pending offers right now. Stay online with GPS active.</p>
            ) : (
              offers.map((o) => {
                const secsLeft = Math.max(0, Math.ceil((new Date(o.expiresAt).getTime() - nowMs) / 1000));
                return (
                  <div
                    key={o.offer_id}
                    className="card stack"
                    style={{
                      border: secsLeft <= 8 ? '2px solid var(--tomato)' : '1px solid var(--border)',
                      background: secsLeft <= 8 ? 'var(--tomato-soft)' : '#fff',
                      padding: 14,
                    }}
                  >
                    <div className="row-between">
                      <strong>Offer #{o.offer_id} · Order #{o.order_id}</strong>
                      <span className={`badge ${secsLeft <= 8 ? 'badge-red' : 'badge-amber'}`}>
                        <Clock size={11} /> {secsLeft}s left
                      </span>
                    </div>
                    <div className="row-between muted" style={{ fontSize: 12.5 }}>
                      <span>{o.restaurantName} · {o.distanceKm.toFixed(2)} km away</span>
                      {o.isBatched && <span className="badge badge-purple">BATCHED</span>}
                    </div>
                    <button className="btn btn-success btn-sm" onClick={() => accept(o.offer_id)}>
                      <Check size={14} /> Accept Delivery
                    </button>
                  </div>
                );
              })
            )}
          </div>

          <div className="card stack">
            <h3 className="card-title">Active Assigned Deliveries</h3>
            {activeOrders.length === 0 ? (
              <p className="muted" style={{ fontSize: 13 }}>No active deliveries.</p>
            ) : (
              activeOrders.map((o) => (
                <div key={o.id} className="card stack" style={{ padding: 14 }}>
                  <div className="row-between">
                    <strong>Order #{o.id}</strong>
                    <OrderStatusBadge status={o.status} />
                  </div>
                  <div className="muted" style={{ fontSize: 12.5 }}>
                    {o.restaurantName} → ({o.deliveryLat.toFixed(4)}, {o.deliveryLng.toFixed(4)})
                  </div>
                  <div className="row">
                    {o.status === 'READY' && (
                      <button className="btn btn-primary btn-sm" onClick={() => advance(o.id, 'PICKED_UP')}>
                        <PackageCheck size={13} /> Mark PICKED_UP
                      </button>
                    )}
                    {o.status === 'PICKED_UP' && (
                      <button className="btn btn-success btn-sm" onClick={() => advance(o.id, 'DELIVERED')}>
                        <Check size={13} /> Mark DELIVERED
                      </button>
                    )}
                  </div>
                </div>
              ))
            )}
          </div>
        </div>

        <div className="stack">
          <div className="card stack">
            <div className="grid grid-2" style={{ gap: 10 }}>
              <div>
                <label className="label">Current Latitude</label>
                <input className="input" type="number" step="0.0005" value={lat} onChange={(e) => setLat(parseFloat(e.target.value) || 0)} />
              </div>
              <div>
                <label className="label">Current Longitude</label>
                <input className="input" type="number" step="0.0005" value={lng} onChange={(e) => setLng(parseFloat(e.target.value) || 0)} />
              </div>
            </div>
            <LiveCityMap markers={markers} height={320} title="Rider Position & Active Route" />
          </div>
        </div>
      </div>
    </div>
  );
}
