import { Flame, LogOut, BookOpen } from 'lucide-react';
import { API_BASE } from './api/client';
import { AuthProvider, useAuth } from './hooks/useAuth';
import { AdminDashboard } from './pages/AdminDashboard';
import { CustomerDashboard } from './pages/CustomerDashboard';
import { LoginPage } from './pages/LoginPage';
import { RestaurantDashboard } from './pages/RestaurantDashboard';
import { RiderDashboard } from './pages/RiderDashboard';

function Shell() {
  const { session, logout } = useAuth();
  if (!session) return <LoginPage />;

  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="brand">
          <div className="brand-dot"><Flame size={19} /></div>
          <span>Tomato Live</span>
          <span className="badge badge-red">{session.role}</span>
        </div>

        <div className="row" style={{ gap: 12 }}>
          <a
            href={`${API_BASE || 'http://localhost:8080'}/docs`}
            target="_blank"
            rel="noreferrer"
            className="btn btn-secondary btn-sm"
            style={{ textDecoration: 'none' }}
          >
            <BookOpen size={14} /> OpenAPI /docs
          </a>
          <div style={{ fontSize: 13, textAlign: 'right' }}>
            <div style={{ fontWeight: 700 }}>{session.name}</div>
            <div className="muted" style={{ fontSize: 11.5 }}>{session.email}</div>
          </div>
          <button className="btn btn-secondary btn-sm" onClick={logout}>
            <LogOut size={14} /> Logout
          </button>
        </div>
      </header>

      <main className="main-content">
        {session.role === 'CUSTOMER' && <CustomerDashboard />}
        {session.role === 'RESTAURANT' && <RestaurantDashboard />}
        {session.role === 'RIDER' && <RiderDashboard />}
        {session.role === 'ADMIN' && <AdminDashboard />}
      </main>
    </div>
  );
}

export function App() {
  return (
    <AuthProvider>
      <Shell />
    </AuthProvider>
  );
}

export default App;
