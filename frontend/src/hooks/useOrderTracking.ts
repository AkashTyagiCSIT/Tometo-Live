import { useEffect, useState } from 'react';
import { API_BASE, getStoredToken } from '../api/client';
import type { TrackingEvent } from '../types';

export function useOrderTracking(orderId: number | null) {
  const [latestEvent, setLatestEvent] = useState<TrackingEvent | null>(null);
  const [connected, setConnected] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setLatestEvent(null);
    setConnected(false);
    setError(null);
    if (!orderId) {
      return;
    }

    const token = getStoredToken();
    const qs = token ? `?token=${encodeURIComponent(token)}` : '';
    const source = new EventSource(`${API_BASE}/api/orders/${orderId}/track${qs}`);

    source.onopen = () => {
      setConnected(true);
      setError(null);
    };

    const onTracking = (ev: MessageEvent) => {
      try {
        const parsed = JSON.parse(ev.data) as TrackingEvent;
        setLatestEvent(parsed);
        setConnected(true);
      } catch {
        // Ignore malformed event
      }
    };

    source.addEventListener('tracking', onTracking as EventListener);
    source.onerror = () => {
      setConnected(false);
      setError('Reconnecting to live stream...');
    };

    return () => {
      source.removeEventListener('tracking', onTracking as EventListener);
      source.close();
      setConnected(false);
    };
  }, [orderId]);

  return { latestEvent, connected, error };
}
