import { useEffect, useState } from 'react';
import { Activity, RefreshCw, Users, Zap } from 'lucide-react';
import { api, ApiClientError } from '../api/client';
import { LiveCityMap, type MapMarker } from '../components/LiveCityMap';
import { DelayReasonBadge, OrderStatusBadge, PaymentStatusBadge } from '../components/StatusBadge';
import type { DelayReason, OpsDashboard } from '../types';

export function AdminDashboard() {
  const [data, setData] = useState<OpsDashboard | null>(null);
  const [msg, setMsg] = useState<{ type: 'success' | 'error'; text: string } | null>(null);
  const [seeding, setSeeding] = useState(false);

  const load = async () => {
    try {
      setData(await api.getAdminOverview());
    } catch (e) {
      setMsg({ type: 'error', text: e instanceof ApiClientError ? e.message : 'Failed loading ops overview' });
    }
  };

  useEffect(() => {
    load();
    const t = setInterval(load, 5000);
    return () => clearInterval(t);
  }, []);

  const seedEval = async () => {
    setSeeding(true);
    setMsg(null);
    try {
      const res = await api.seedEvalActors({
        riders: 15,
        restaurants: 4,
        customers: 10,
        near: { lat: 28.6139, lng: 77.209 },
        rider_capacity: 2,
      });
      setMsg({
        type: 'success',
        text: `Seeded ${res.riders.length} online riders, ${res.restaurants.length} restaurants, ${res.customers.length} customers via /api/eval/actors.`,
      });
      await load();
    } catch (e) {
      setMsg({ type: 'error', text: e instanceof ApiClientError ? e.message : 'Eval seed failed (check EVAL_HOOKS_ENABLED)' });
    } finally {
      setSeeding(false);
    }
  };

  const markers: MapMarker[] = [];
  data?.riders.forEach((r) => {
    if (r.lastLatitude != null && r.lastLongitude != null) {
      markers.push({
        id: `r-${r.id}`,
        label: `R#${r.id} (${r.activeOrdersCount}/${r.maxCapacity})`,
        lat: r.lastLatitude,
        lng: r.lastLongitude,
        kind: r.online ? 'rider-online' : 'rider-offline',
      });
    }
  });

  return (
    <div className="stack" style={{ gap: 18 }}>
      <div className="row-between">
        <div className="row">
          <Activity size={20} color="var(--tomato)" />
          <div>
            <h2 className="card-title" style={{ fontSize: 19 }}>Admin Operations & Surge Monitor</h2>
            <p className="card-subtitle">Real-time fleet load, Redis GEO heartbeat health, and delay classifications.</p>
          </div>
        </div>
        <div className="row">
          <button className="btn btn-primary btn-sm" onClick={seedEval} disabled={seeding}>
            <Users size={14} /> {seeding ? 'Seeding...' : 'Seed Eval Actors'}
          </button>
          <button className="btn btn-secondary btn-sm" onClick={load}><RefreshCw size={14} /></button>
        </div>
      </div>

      {msg && <div className={`alert ${msg.type === 'success' ? 'alert-success' : 'alert-error'}`}>{msg.text}</div>}

      {data && (
        <>
          <div className="grid grid-4">
            <div className="card">
              <span className="muted" style={{ fontSize: 12, fontWeight: 700 }}>ONLINE RIDERS (REDIS)</span>
              <div className="kpi-value">{data.onlineRidersRedis}</div>
              <span className="muted" style={{ fontSize: 12 }}>DB online: {data.onlineRidersDb} / {data.totalRiders}</span>
            </div>
            <div className="card">
              <span className="muted" style={{ fontSize: 12, fontWeight: 700 }}>PENDING READY</span>
              <div className="kpi-value">{data.surge.pendingReadyOrders}</div>
              <span className="muted" style={{ fontSize: 12 }}>Free riders: {data.surge.onlineFreeRiders}</span>
            </div>
            <div className="card">
              <span className="muted" style={{ fontSize: 12, fontWeight: 700 }}>SURGE MULTIPLIER</span>
              <div className="kpi-value" style={{ color: data.surge.surgeMultiplier > 1 ? 'var(--tomato)' : 'var(--green)' }}>
                {data.surge.surgeMultiplier.toFixed(1)}×
              </div>
              <span className="badge badge-amber"><Zap size={11} /> {data.surge.level}</span>
            </div>
            <div className="card">
              <span className="muted" style={{ fontSize: 12, fontWeight: 700 }}>SEARCH RADIUS</span>
              <div className="kpi-value">{data.surge.recommendedRadiusKm.toFixed(1)} km</div>
              <span className="muted" style={{ fontSize: 12 }}>Auto-widens under surge</span>
            </div>
          </div>

          <div className="grid grid-asymmetric">
            <LiveCityMap markers={markers} height={330} title="City Fleet Distribution (Live Heartbeats)" />
            <div className="card stack">
              <h3 className="card-title">Ops Delay Classification Breakdown</h3>
              <div className="stack">
                {Object.entries(data.delayBreakdown).length === 0 ? (
                  <p className="muted" style={{ fontSize: 13 }}>No orders yet.</p>
                ) : (
                  Object.entries(data.delayBreakdown).map(([reason, count]) => (
                    <div key={reason} className="row-between">
                      <DelayReasonBadge reason={reason as DelayReason} />
                      <strong>{count}</strong>
                    </div>
                  ))
                )}
              </div>
              <hr style={{ border: 'none', borderTop: '1px solid var(--border)', width: '100%' }} />
              <h3 className="card-title">Orders by State</h3>
              <div className="grid grid-2" style={{ gap: 8 }}>
                {Object.entries(data.ordersByStatus).map(([st, cnt]) => (
                  <div key={st} className="row-between" style={{ padding: '6px 10px', background: 'var(--surface-muted)', borderRadius: 8 }}>
                    <span style={{ fontSize: 12, fontWeight: 600 }}>{st}</span>
                    <strong>{cnt}</strong>
                  </div>
                ))}
              </div>
            </div>
          </div>

          <div className="card stack">
            <h3 className="card-title">Recent Platform Orders</h3>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr><th>ID</th><th>Restaurant</th><th>Status</th><th>Payment</th><th>Rider</th><th>Delay Reason</th><th>ETA</th><th>Total</th></tr>
                </thead>
                <tbody>
                  {data.recentOrders.map((o) => (
                    <tr key={o.id}>
                      <td>#{o.id}</td>
                      <td>{o.restaurantName}</td>
                      <td><OrderStatusBadge status={o.status} /></td>
                      <td><PaymentStatusBadge status={o.paymentStatus} /></td>
                      <td>{o.assignedRiderId ? `#${o.assignedRiderId}` : '—'}</td>
                      <td><DelayReasonBadge reason={o.delayReason} /></td>
                      <td>{o.etaMinutes != null ? `${o.etaMinutes}m` : '—'}</td>
                      <td>₹{Number(o.total).toFixed(2)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        </>
      )}
    </div>
  );
}
