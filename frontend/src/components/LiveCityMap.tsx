import { useMemo } from 'react';

export interface MapMarker {
  id: string;
  label: string;
  lat: number;
  lng: number;
  kind: 'restaurant' | 'customer' | 'rider-online' | 'rider-offline';
}

interface LiveCityMapProps {
  markers: MapMarker[];
  route?: { lat: number; lng: number }[];
  height?: number;
  title?: string;
}

/**
 * Self-contained SVG geo-projected live map (works offline with zero external tile keys).
 */
export function LiveCityMap({ markers, route = [], height = 340, title }: LiveCityMapProps) {
  const width = 680;
  const pad = 48;

  const { project, centerLat, centerLng, spanDeg } = useMemo(() => {
    const pts = [
      ...markers.map((m) => ({ lat: m.lat, lng: m.lng })),
      ...route,
    ].filter((p) => Number.isFinite(p.lat) && Number.isFinite(p.lng) && (p.lat !== 0 || p.lng !== 0));

    if (pts.length === 0) {
      pts.push({ lat: 28.6139, lng: 77.209 });
    }

    let minLat = Math.min(...pts.map((p) => p.lat));
    let maxLat = Math.max(...pts.map((p) => p.lat));
    let minLng = Math.min(...pts.map((p) => p.lng));
    let maxLng = Math.max(...pts.map((p) => p.lng));

    const spanLat = Math.max(maxLat - minLat, 0.018);
    const spanLng = Math.max(maxLng - minLng, 0.022);
    const cLat = (minLat + maxLat) / 2;
    const cLng = (minLng + maxLng) / 2;

    minLat = cLat - spanLat * 0.62;
    maxLat = cLat + spanLat * 0.62;
    minLng = cLng - spanLng * 0.62;
    maxLng = cLng + spanLng * 0.62;

    const proj = (lat: number, lng: number) => ({
      x: pad + ((lng - minLng) / (maxLng - minLng)) * (width - pad * 2),
      y: height - pad - ((lat - minLat) / (maxLat - minLat)) * (height - pad * 2),
    });

    return { project: proj, centerLat: cLat, centerLng: cLng, spanDeg: Math.max(spanLat, spanLng) };
  }, [markers, route, height]);

  const routePath = route
    .map((p) => project(p.lat, p.lng))
    .map((pt, i) => `${i === 0 ? 'M' : 'L'} ${pt.x.toFixed(1)} ${pt.y.toFixed(1)}`)
    .join(' ');

  return (
    <div
      style={{
        borderRadius: 12,
        overflow: 'hidden',
        border: '1px solid var(--border)',
        background: 'linear-gradient(180deg, #f8fafc 0%, #eef2f6 100%)',
      }}
    >
      <div
        className="row-between"
        style={{
          padding: '8px 14px',
          background: '#fff',
          borderBottom: '1px solid var(--border)',
          fontSize: 12,
        }}
      >
        <span style={{ fontWeight: 700 }}>{title ?? 'Live City Dispatch Map'}</span>
        <span className="mono muted">
          {centerLat.toFixed(4)}, {centerLng.toFixed(4)} · ~{(spanDeg * 111).toFixed(1)} km span
        </span>
      </div>
      <svg
        viewBox={`0 0 ${width} ${height}`}
        style={{ width: '100%', height, display: 'block' }}
        role="img"
        aria-label={title ?? 'Live city tracking map'}
      >
        {/* Subtle city grid */}
        {Array.from({ length: 10 }).map((_, i) => {
          const x = (width / 10) * i;
          return (
            <line key={`v-${i}`} x1={x} y1={0} x2={x} y2={height} stroke="#dbe2ea" strokeWidth="1" />
          );
        })}
        {Array.from({ length: 6 }).map((_, i) => {
          const y = (height / 6) * i;
          return (
            <line key={`h-${i}`} x1={0} y1={y} x2={width} y2={y} stroke="#dbe2ea" strokeWidth="1" />
          );
        })}

        {/* Route polyline */}
        {routePath && (
          <path
            d={routePath}
            fill="none"
            stroke="#e23744"
            strokeWidth="3"
            strokeDasharray="7 5"
            strokeLinecap="round"
            opacity={0.75}
          />
        )}

        {/* Markers */}
        {markers.map((m) => {
          const { x, y } = project(m.lat, m.lng);
          const color =
            m.kind === 'restaurant'
              ? '#d97706'
              : m.kind === 'customer'
                ? '#2563eb'
                : m.kind === 'rider-online'
                  ? '#059669'
                  : '#9ca3af';
          return (
            <g key={m.id} transform={`translate(${x.toFixed(1)}, ${y.toFixed(1)})`}>
              {m.kind === 'rider-online' && (
                <circle r={8} fill={color} opacity={0.35} className="pulse-ring" />
              )}
              <circle r={m.kind === 'rider-online' ? 8 : 7} fill={color} stroke="#fff" strokeWidth="2.5" />
              <g transform="translate(0, -14)">
                <rect
                  x={-Math.max(24, m.label.length * 3.4 + 8)}
                  y={-12}
                  width={Math.max(48, m.label.length * 6.8 + 16)}
                  height={16}
                  rx={5}
                  fill="rgba(17,24,39,0.86)"
                />
                <text
                  textAnchor="middle"
                  y={-1}
                  fill="#fff"
                  fontSize="9.5"
                  fontWeight="600"
                >
                  {m.label}
                </text>
              </g>
            </g>
          );
        })}
      </svg>
      <div className="row" style={{ padding: '7px 14px', background: '#fff', borderTop: '1px solid var(--border)', fontSize: 11.5, color: 'var(--text-muted)', gap: 16 }}>
        <span>● <strong style={{ color: '#d97706' }}>Restaurant</strong></span>
        <span>● <strong style={{ color: '#2563eb' }}>Customer Drop-off</strong></span>
        <span>● <strong style={{ color: '#059669' }}>Rider Online</strong></span>
        <span>● <strong style={{ color: '#9ca3af' }}>Rider Offline (&gt;60s)</strong></span>
      </div>
    </div>
  );
}
