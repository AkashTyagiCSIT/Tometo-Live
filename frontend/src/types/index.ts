export type UserRole = 'CUSTOMER' | 'RESTAURANT' | 'RIDER' | 'ADMIN';

export type OrderStatus =
  | 'PLACED'
  | 'ACCEPTED'
  | 'READY'
  | 'PICKED_UP'
  | 'DELIVERED'
  | 'CANCELLED';

export type PaymentStatus = 'PENDING' | 'PAID' | 'REFUND_PENDING' | 'FAILED';

export type DelayReason =
  | 'NONE'
  | 'PAYMENT_PENDING'
  | 'RESTAURANT_DELAY'
  | 'RIDER_UNAVAILABLE'
  | 'OFFER_EXPIRED_CHURN'
  | 'RIDER_OFFLINE'
  | 'RIDER_DELAY'
  | 'CANCELLED'
  | 'UNKNOWN';

export interface AuthSession {
  token: string;
  userId: number;
  actorId: number | null;
  role: UserRole;
  email: string;
  name: string;
}

export interface RestaurantSummary {
  id: number;
  name: string;
  latitude: number;
  longitude: number;
  open: boolean;
}

export interface OrderItem {
  id: number;
  name: string;
  quantity: number;
  unitPrice: number;
}

export interface OrderResponse {
  id: number;
  status: OrderStatus;
  total: number;
  paymentStatus: PaymentStatus;
  customerId: number;
  restaurantId: number;
  restaurantName: string;
  restaurantLat: number;
  restaurantLng: number;
  assignedRiderId: number | null;
  assignedRiderName: string | null;
  deliveryLat: number;
  deliveryLng: number;
  etaMinutes: number | null;
  distanceKm: number | null;
  delayReason: DelayReason;
  readyAt: string | null;
  acceptedAt: string | null;
  pickedUpAt: string | null;
  deliveredAt: string | null;
  createdAt: string;
  updatedAt: string;
  items: OrderItem[];
}

export interface DetailedOffer {
  offer_id: number;
  order_id: number;
  riderId: number;
  attemptNumber: number;
  distanceKm: number;
  isBatched: boolean;
  status: string;
  offeredAt: string;
  expiresAt: string;
  restaurantName: string;
  restaurantLat: number;
  restaurantLng: number;
  deliveryLat: number;
  deliveryLng: number;
}

export interface TrackingEvent {
  orderId: number;
  status: OrderStatus;
  riderId: number | null;
  latitude: number | null;
  longitude: number | null;
  distanceRemainingKm: number | null;
  etaMinutes: number | null;
  riderOnline: boolean;
  updatedAt: string;
}

export interface SupportResponse {
  orderId: number;
  actualStatus: OrderStatus;
  delayReason: DelayReason;
  answer: string;
  toolCalls: string[];
  dataSnapshot: Record<string, unknown>;
  mode: string;
  generatedAt: string;
}

export interface SurgeSnapshot {
  pendingReadyOrders: number;
  onlineFreeRiders: number;
  surgeMultiplier: number;
  recommendedRadiusKm: number;
  level: string;
}

export interface AdminRiderSummary {
  id: number;
  name: string;
  online: boolean;
  activeOrdersCount: number;
  maxCapacity: number;
  lastLatitude: number | null;
  lastLongitude: number | null;
  lastLocationAt: string | null;
}

export interface OpsDashboard {
  ordersByStatus: Record<string, number>;
  delayBreakdown: Record<string, number>;
  onlineRidersRedis: number;
  onlineRidersDb: number;
  totalRiders: number;
  surge: SurgeSnapshot;
  recentOrders: OrderResponse[];
  riders: AdminRiderSummary[];
}

export interface ApiErrorShape {
  timestamp?: string;
  status: number;
  error?: string;
  code?: string;
  message: string;
  path?: string;
  details?: string[];
}
