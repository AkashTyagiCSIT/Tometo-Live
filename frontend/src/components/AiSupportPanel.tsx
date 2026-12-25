import { useState } from 'react';
import { Bot, Send, Sparkles, Wrench } from 'lucide-react';
import { api, ApiClientError } from '../api/client';
import type { SupportResponse } from '../types';
import { DelayReasonBadge, OrderStatusBadge } from './StatusBadge';

export function AiSupportPanel({ orderId }: { orderId: number }) {
  const [question, setQuestion] = useState('Where is my order?');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [history, setHistory] = useState<{ q: string; resp: SupportResponse }[]>([]);

  const quickPrompts = ['Where is my order?', 'Why is my order late?', 'Is a rider assigned yet?'];

  const handleAsk = async (text?: string) => {
    const q = (text ?? question).trim();
    if (!q) return;
    setLoading(true);
    setError(null);
    try {
      const resp = await api.askSupport(orderId, q);
      setHistory((prev) => [{ q, resp }, ...prev]);
      setQuestion('');
    } catch (e) {
      setError(e instanceof ApiClientError ? e.message : 'Support request failed');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="card stack">
      <div className="row-between">
        <div className="row">
          <Bot size={18} color="var(--tomato)" />
          <div>
            <h3 className="card-title">AI Order Support (Grounded)</h3>
            <p className="card-subtitle">Backed by live DB/Redis tool calls for order #{orderId}</p>
          </div>
        </div>
        <span className="badge badge-purple"><Sparkles size={11} /> Tool-Verified</span>
      </div>

      <div className="row" style={{ flexWrap: 'wrap', gap: 6 }}>
        {quickPrompts.map((p) => (
          <button
            key={p}
            type="button"
            className="btn btn-secondary btn-sm"
            disabled={loading}
            onClick={() => handleAsk(p)}
          >
            {p}
          </button>
        ))}
      </div>

      <form
        className="row"
        onSubmit={(e) => {
          e.preventDefault();
          handleAsk();
        }}
      >
        <input
          className="input"
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          placeholder="Ask about your order status or delay..."
        />
        <button className="btn btn-primary" type="submit" disabled={loading || !question.trim()}>
          <Send size={14} /> {loading ? 'Checking...' : 'Ask'}
        </button>
      </form>

      {error && <div className="alert alert-error">{error}</div>}

      <div className="stack" style={{ maxHeight: 280, overflowY: 'auto' }}>
        {history.length === 0 ? (
          <p className="card-subtitle">No questions asked yet. Responses never invent an order status.</p>
        ) : (
          history.map((item, idx) => (
            <div
              key={idx}
              style={{
                background: 'var(--surface-muted)',
                borderRadius: 10,
                padding: 12,
                border: '1px solid var(--border)',
              }}
              className="stack"
            >
              <div style={{ fontSize: 12.5, fontWeight: 700 }}>You: {item.q}</div>
              <div style={{ fontSize: 13.5, lineHeight: 1.5 }}>{item.resp.answer}</div>
              <div className="row" style={{ flexWrap: 'wrap', gap: 6 }}>
                <OrderStatusBadge status={item.resp.actualStatus} />
                <DelayReasonBadge reason={item.resp.delayReason} />
                <span className="badge badge-gray">{item.resp.mode}</span>
              </div>
              <div className="row muted" style={{ flexWrap: 'wrap', gap: 6, fontSize: 11 }}>
                <Wrench size={11} />
                {item.resp.toolCalls.map((tc) => (
                  <span key={tc} className="mono" style={{ background: '#fff', padding: '1px 6px', borderRadius: 4, border: '1px solid var(--border)' }}>
                    {tc}
                  </span>
                ))}
              </div>
            </div>
          ))
        )}
      </div>
    </div>
  );
}
