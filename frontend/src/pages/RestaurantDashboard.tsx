import { useEffect, useState } from 'react';
import { CheckCircle2, ChefHat, RefreshCw, XCircle } from 'lucide-react';
import { api, ApiClientError } from '../api/client';
import { OrderStatusBadge, PaymentStatusBadge } from '../components/StatusBadge';
import type { OrderResponse, OrderStatus } from '../types';

export function RestaurantDashboard() {
  const [orders, setOrders] = useState<OrderResponse[]>([]);
  const [msg, setMsg] = useState<{ type: 'success' | 'error'; text: string } | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);

  const load = async () => {
    try {
      setOrders(await api.listOrders());
    } catch (e) {
      setMsg({ type: 'error', text: e instanceof ApiClientError ? e.message : 'Failed loading orders' });
    }
  };

  useEffect(() => {
    load();
    const t = setInterval(load, 5000);
    return () => clearInterval(t);
  }, []);

  const transition = async (orderId: number, status: OrderStatus) => {
    setBusyId(orderId);
    setMsg(null);
    try {
      await api.updateOrderStatus(orderId, status);
      setMsg({
        type: 'success',
        text: status === 'READY'
          ? `Order #${orderId} marked READY — async Kafka rider dispatch triggered!`
          : `Order #${orderId} moved to ${status}.`,
      });
      await load();
    } catch (err) {
      setMsg({ type: 'error', text: err instanceof ApiClientError ? `${err.code}: ${err.message}` : 'Transition rejected' });
    } finally {
      setBusyId(null);
    }
  };

  const columns: { title: string; status: OrderStatus }[] = [
    { title: 'Incoming (PLACED)', status: 'PLACED' },
    { title: 'Preparing (ACCEPTED)', status: 'ACCEPTED' },
    { title: 'Ready / Dispatching', status: 'READY' },
  ];

  return (
    <div className="stack" style={{ gap: 18 }}>
      <div className="row-between">
        <div className="row">
          <ChefHat size={20} color="var(--tomato)" />
          <div>
            <h2 className="card-title" style={{ fontSize: 19 }}>Kitchen Display Board</h2>
            <p className="card-subtitle">Orders can only be accepted after verified payment webhook (M6).</p>
          </div>
        </div>
        <button className="btn btn-secondary btn-sm" onClick={load}><RefreshCw size={14} /> Refresh</button>
      </div>

      {msg && <div className={`alert ${msg.type === 'success' ? 'alert-success' : 'alert-error'}`}>{msg.text}</div>}

      <div className="grid grid-3">
        {columns.map((col) => {
          const items = orders.filter((o) => o.status === col.status);
          return (
            <div key={col.status} className="card stack" style={{ background: '#fbfcfd' }}>
              <div className="row-between">
                <strong style={{ fontSize: 14 }}>{col.title}</strong>
                <span className="badge badge-gray">{items.length}</span>
              </div>
              {items.length === 0 ? (
                <p className="muted" style={{ fontSize: 13 }}>No orders in this column.</p>
              ) : (
                items.map((o) => (
                  <div key={o.id} className="card stack" style={{ padding: 14, gap: 8 }}>
                    <div className="row-between">
                      <strong>Order #{o.id}</strong>
                      <PaymentStatusBadge status={o.paymentStatus} />
                    </div>
                    <div className="muted" style={{ fontSize: 12.5 }}>
                      {o.items.map((i) => `${i.quantity}× ${i.name}`).join(', ')}
                    </div>
                    <div className="row-between" style={{ fontSize: 12.5 }}>
                      <span>Total: <strong>₹{Number(o.total).toFixed(2)}</strong></span>
                      {o.assignedRiderId && <span className="badge badge-green">Rider #{o.assignedRiderId}</span>}
                    </div>
                    <div className="row" style={{ gap: 6, flexWrap: 'wrap' }}>
                      {o.status === 'PLACED' && (
                        <button
                          className="btn btn-primary btn-sm"
                          disabled={busyId === o.id}
                          onClick={() => transition(o.id, 'ACCEPTED')}
                        >
                          <CheckCircle2 size={13} /> Accept Order
                        </button>
                      )}
                      {o.status === 'ACCEPTED' && (
                        <button
                          className="btn btn-success btn-sm"
                          disabled={busyId === o.id}
                          onClick={() => transition(o.id, 'READY')}
                        >
                          Mark READY & Dispatch
                        </button>
                      )}
                      {(o.status === 'PLACED' || o.status === 'ACCEPTED') && (
                        <button
                          className="btn btn-danger btn-sm"
                          disabled={busyId === o.id}
                          onClick={() => transition(o.id, 'CANCELLED')}
                        >
                          <XCircle size={13} /> Cancel
                        </button>
                      )}
                    </div>
                  </div>
                ))
              )}
            </div>
          );
        })}
      </div>

      <div className="card stack">
        <h3 className="card-title">Completed & Active Transit</h3>
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>ID</th><th>Status</th><th>Payment</th><th>Rider</th><th>Total</th><th>ETA</th></tr>
            </thead>
            <tbody>
              {orders.filter((o) => !['PLACED', 'ACCEPTED', 'READY'].includes(o.status)).map((o) => (
                <tr key={o.id}>
                  <td>#{o.id}</td>
                  <td><OrderStatusBadge status={o.status} /></td>
                  <td><PaymentStatusBadge status={o.paymentStatus} /></td>
                  <td>{o.assignedRiderId ? `#${o.assignedRiderId}` : '—'}</td>
                  <td>₹{Number(o.total).toFixed(2)}</td>
                  <td>{o.etaMinutes != null ? `${o.etaMinutes}m` : '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
