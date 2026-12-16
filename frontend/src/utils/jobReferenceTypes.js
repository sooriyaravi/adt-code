import { useCallback, useEffect, useRef, useState } from 'react';
import { apiCall } from './api';

export const referenceTypeOptions = (types, current = '', includeDash = false) =>
  [...new Set([...(includeDash ? ['-'] : []), ...types, ...(current ? [current] : [])])];

export const referenceTypeStyle = (colors, value) => {
  const code = String(value || '').trim().toUpperCase();
  const color = colors?.[code];
  return /^#[0-9a-f]{6}$/i.test(color || '')
    ? { backgroundColor: `${color}20`, borderColor: `${color}80`, color: '#1e293b' }
    : undefined;
};

const parseCatalog = result => {
  if (!Array.isArray(result) || result.some(item => !item || typeof item.code !== 'string' || typeof item.active !== 'boolean')) {
    throw new Error('Invalid Ref Type catalogue response.');
  }
  return result;
};

export function useJobReferenceTypes() {
  const [entries, setEntries] = useState([]);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const sequence = useRef(0);
  const refresh = useCallback(async () => {
    const request = ++sequence.current;
    setLoading(true);
    try {
      const result = parseCatalog(await apiCall('/jobs/reference-types?includeColors=true'));
      if (request === sequence.current) { setEntries(result); setError(''); }
    } catch (e) {
      if (request === sequence.current) setError(e.message);
    } finally {
      if (request === sequence.current) setLoading(false);
    }
  }, []);
  useEffect(() => {
    refresh();
    window.addEventListener('focus', refresh);
    return () => { window.removeEventListener('focus', refresh); sequence.current += 1; };
  }, [refresh]);
  const update = useCallback(async (code, remove = false, color = '#0f766e', editing = false) => {
    const path = '/jobs/reference-types';
    const query = new URLSearchParams({ includeColors: 'true', ...(remove ? { code } : {}) });
    const result = parseCatalog(await apiCall(`${path}?${query}`,
      remove ? 'DELETE' : editing ? 'PUT' : 'POST', remove ? undefined : { code, color }));
    sequence.current += 1;
    setEntries(result); setError(''); setLoading(false);
    return result;
  }, []);
  const types = entries.filter(entry => entry.active).map(entry => entry.code);
  const colors = Object.fromEntries(entries.map(entry => [entry.code, entry.color]));
  return { types, colors, error, loading, refresh, update };
}
