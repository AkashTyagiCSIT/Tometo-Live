import { useState } from 'react';
import { Flame, ShieldCheck, Bike, ChefHat, ShoppingBag } from 'lucide-react';
import { api, ApiClientError } from '../api/client';
import { useAuth } from '../hooks/useAuth';
import type { UserRole } from '../types';

export function LoginPage() {
  const { setSession } = useAuth();
  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [role, setRole] = useState<UserRole>('CUSTOMER');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('password123');
  const [name, setName] = useState('');
  const [lat, setLat] = useState('28.6139');
  const [lng, setLng] = useState('77.2090');
  const [capacity, setCapacity] = useState('2');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      const session =
        mode === 'login'
          ? await api.login(email, password)
          : await api.register({
              email,
              password,
              role,
              name: name || `${role} User`,
              latitude: parseFloat(lat),
              longitude: parseFloat(lng),
              riderCapacity: role === 'RIDER' ? parseInt(capacity, 10) : undefined,
            });
      setSession(session);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Authentication failed');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div style={{ minHeight: '100vh', display: 'grid', placeItems: 'center', padding: 24 }}>
      <div className="grid grid-asymmetric" style={{ width: '100%', maxWidth: 960, alignItems: 'center' }}>
        <div className="stack" style={{ gap: 20, paddingRight: 16 }}>
          <div className="row" style={{ gap: 12 }}>
            <div className="brand-dot" style={{ width: 46, height: 46, borderRadius: 14 }}>
              <Flame size={26} />
            </div>
            <div>
              <h1 style={{ margin: 0, fontSize: 32, fontWeight: 800, letterSpacing: '-0.03em' }}>
                Tomato Live
              </h1>
              <p className="muted" style={{ margin: 0, fontSize: 14 }}>
                Event-Driven Order Dispatch & Real-Time Tracking
              </p>
            </div>
          </div>

          <p style={{ margin: 0, color: '#374151', lineHeight: 1.6, fontSize: 15 }}>
            Built for 50,000 orders/day with Kafka-backed asynchronous dispatch, Redis GEO
            nearest-rider matching, strict concurrency locking, HMAC-signed payment webhooks,
            live SSE/WebSocket tracking, and grounded AI support.
          </p>

          <div className="grid grid-2" style={{ gap: 10 }}>
            {[
              { icon: ShoppingBag, label: 'Customer', desc: 'Order, pay, live map & AI chat' },
              { icon: ChefHat, label: 'Restaurant', desc: 'Kitchen queue & dispatch trigger' },
              { icon: Bike, label: 'Rider', desc: '5s GPS pings & 30s offer accepts' },
              { icon: ShieldCheck, label: 'Admin Ops', desc: 'Surge monitor, fleet & eval hooks' },
            ].map(({ icon: Icon, label, desc }) => (
              <div key={label} className="card" style={{ padding: 12 }}>
                <div className="row" style={{ gap: 8, marginBottom: 4 }}>
                  <Icon size={15} color="var(--tomato)" />
                  <strong style={{ fontSize: 13 }}>{label}</strong>
                </div>
                <span className="muted" style={{ fontSize: 12 }}>{desc}</span>
              </div>
            ))}
          </div>
        </div>

        <div className="card stack" style={{ padding: 26, boxShadow: 'var(--shadow-lg)' }}>
          <div className="row-between">
            <h2 className="card-title" style={{ fontSize: 19 }}>
              {mode === 'login' ? 'Sign in to console' : 'Create actor account'}
            </h2>
            <div className="pill-tabs">
              <button
                type="button"
                className={`pill-tab ${mode === 'login' ? 'active' : ''}`}
                onClick={() => setMode('login')}
              >
                Login
              </button>
              <button
                type="button"
                className={`pill-tab ${mode === 'register' ? 'active' : ''}`}
                onClick={() => setMode('register')}
              >
                Register
              </button>
            </div>
          </div>

          {error && <div className="alert alert-error">{error}</div>}

          <form className="stack" onSubmit={handleSubmit}>
            {mode === 'register' && (
              <>
                <div>
                  <label className="label">Role</label>
                  <select className="select" value={role} onChange={(e) => setRole(e.target.value as UserRole)}>
                    <option value="CUSTOMER">Customer</option>
                    <option value="RESTAURANT">Restaurant</option>
                    <option value="RIDER">Delivery Rider</option>
                    <option value="ADMIN">Admin / Ops</option>
                  </select>
                </div>
                <div>
                  <label className="label">Full / Business Name</label>
                  <input
                    className="input"
                    required
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    placeholder={role === 'RESTAURANT' ? 'Pizza Junction' : 'Akash Sharma'}
                  />
                </div>
              </>
            )}

            <div>
              <label className="label">Email</label>
              <input
                className="input"
                type="email"
                required
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="you@tomato.local"
              />
            </div>

            <div>
              <label className="label">Password</label>
              <input
                className="input"
                type="password"
                required
                minLength={6}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
              />
            </div>

            {mode === 'register' && role !== 'ADMIN' && (
              <div className="grid grid-2" style={{ gap: 10 }}>
                <div>
                  <label className="label">Latitude</label>
                  <input className="input" value={lat} onChange={(e) => setLat(e.target.value)} />
                </div>
                <div>
                  <label className="label">Longitude</label>
                  <input className="input" value={lng} onChange={(e) => setLng(e.target.value)} />
                </div>
              </div>
            )}

            {mode === 'register' && role === 'RIDER' && (
              <div>
                <label className="label">Max Order Capacity</label>
                <input
                  className="input"
                  type="number"
                  min={1}
                  max={10}
                  value={capacity}
                  onChange={(e) => setCapacity(e.target.value)}
                />
              </div>
            )}

            <button className="btn btn-primary" type="submit" disabled={loading} style={{ marginTop: 4 }}>
              {loading ? 'Please wait...' : mode === 'login' ? 'Sign In' : `Register as ${role}`}
            </button>
          </form>

          <p className="muted" style={{ margin: 0, fontSize: 12, textAlign: 'center' }}>
            OpenAPI docs available at <span className="mono">/docs</span> once backend is running.
          </p>
        </div>
      </div>
    </div>
  );
}
