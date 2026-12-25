import type { DelayReason, OrderStatus, PaymentStatus } from '../types';

export function OrderStatusBadge({ status }: { status: OrderStatus }) {
  const cls =
    status === 'DELIVERED'
      ? 'badge-green'
      : status === 'CANCELLED'
        ? 'badge-red'
        : status === 'PICKED_UP'
          ? 'badge-purple'
          : status === 'READY'
            ? 'badge-amber'
            : status === 'ACCEPTED'
              ? 'badge-blue'
              : 'badge-gray';
  return <span className={`badge ${cls}`}>{status}</span>;
}

export function PaymentStatusBadge({ status }: { status: PaymentStatus }) {
  const cls =
    status === 'PAID'
      ? 'badge-green'
      : status === 'FAILED'
        ? 'badge-red'
        : status === 'REFUND_PENDING'
          ? 'badge-purple'
          : 'badge-amber';
  return <span className={`badge ${cls}`}>{status}</span>;
}

export function DelayReasonBadge({ reason }: { reason: DelayReason }) {
  if (reason === 'NONE') {
    return <span className="badge badge-green">ON TIME</span>;
  }
  const cls =
    reason === 'PAYMENT_PENDING'
      ? 'badge-amber'
      : reason === 'CANCELLED'
        ? 'badge-gray'
        : 'badge-red';
  return <span className={`badge ${cls}`}>{reason}</span>;
}
