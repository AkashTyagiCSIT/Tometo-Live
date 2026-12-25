import type {
  ApiErrorShape,
  AuthSession,
  DetailedOffer,
  OpsDashboard,
  OrderResponse,
  OrderStatus,
  RestaurantSummary,
  SupportResponse,
  UserRole,
} from '../types';

export const API_BASE = import.meta.env.VITE_API_BASE_URL ?? '';
const SESSION_KEY = 'tomato_live_session';

export class ApiClientError extends Error {
  status: number;
  code: string;
  details: string[];

  constructor(err: ApiErrorShape) {
    super(err.message || `Request failed (${err.status})`);
    this.status = err.status;
    this.code = err.code ?? 'ERROR';
    this.details = err.details ?? [];
  }
}

export function getStoredToken(): string | null {
  try {
    const raw = localStorage.getItem(SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as AuthSession;
    return parsed.token ?? null;
  } catch {
    return null;
  }
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const token = getStoredToken();
  const headers = new Headers(init.headers);
  if (!headers.has('Content-Type') && init.body) {
    headers.set('Content-Type', 'application/json');
  }
  if (token && !headers.has('Authorization')) {
    headers.set('Authorization', `Bearer ${token}`);
  }

  const res = await fetch(`${API_BASE}${path}`, { ...init, headers });
  const text = await res.text();
  let json: unknown = null;
  if (text) {
    try {
      json = JSON.parse(text);
    } catch {
      json = { status: res.status, message: text };
    }
  }

  if (!res.ok) {
    const errObj = (json ?? { status: res.status, message: res.statusText }) as ApiErrorShape;
    throw new ApiClientError({ ...errObj, status: res.status });
  }
  return json as T;
}

export const api = {
  register: (payload: {
    email: string;
    password: string;
    role: UserRole;
    name: string;
    latitude?: number;
    longitude?: number;
    riderCapacity?: number;
  }) =>
    request<AuthSession>('/api/auth/register', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  login: (email: string, password: string) =>
    request<AuthSession>('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify({ email, password }),
    }),

  listRestaurants: () => request<RestaurantSummary[]>('/api/restaurants'),

  listOrders: () => request<OrderResponse[]>('/api/orders'),

  getOrder: (id: number) => request<OrderResponse>(`/api/orders/${id}`),

  createOrder: (
    payload: {
      restaurantId: number;
      items: { name: string; quantity: number; unitPrice: number }[];
      deliveryLat: number;
      deliveryLng: number;
    },
    idempotencyKey: string
  ) =>
    request<OrderResponse>('/api/orders', {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify(payload),
    }),

  updateOrderStatus: (orderId: number, status: OrderStatus, reason?: string) =>
    request<OrderResponse>(`/api/orders/${orderId}/status`, {
      method: 'POST',
      body: JSON.stringify({ status, reason }),
    }),

  mockPayOrder: (orderId: number) =>
    request<{ received: boolean; eventId: string; orderId: number; paymentStatus: string }>(
      `/api/payments/mock/${orderId}/pay`,
      { method: 'POST' }
    ),

  sendRiderLocation: (riderId: number, latitude: number, longitude: number, speedKmh = 24) =>
    request<{ riderId: number; online: boolean; recordedAt: string }>(
      `/api/riders/${riderId}/location`,
      {
        method: 'POST',
        body: JSON.stringify({ latitude, longitude, speedKmh }),
      }
    ),

  getRiderDetailedOffers: (riderId: number) =>
    request<DetailedOffer[]>(`/api/riders/${riderId}/offers/detailed`),

  acceptOffer: (riderId: number, offerId: number) =>
    request<{
      offerId: number;
      orderId: number;
      riderId: number;
      status: string;
      activeOrdersCount: number;
      maxCapacity: number;
      isBatched: boolean;
    }>(`/api/riders/${riderId}/offers/${offerId}/accept`, { method: 'POST' }),

  askSupport: (orderId: number, question: string) =>
    request<SupportResponse>('/api/support/ask', {
      method: 'POST',
      body: JSON.stringify({ orderId, question }),
    }),

  getAdminOverview: () => request<OpsDashboard>('/api/admin/overview'),

  seedEvalActors: (payload: {
    riders: number;
    restaurants: number;
    customers: number;
    near: { lat: number; lng: number };
    rider_capacity: number;
  }) =>
    request<{
      riders: { id: number; token: string; capacity: number }[];
      restaurants: { id: number; token: string }[];
      customers: { id: number; token: string }[];
    }>('/api/eval/actors', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
};
