import { useCallback, useEffect, useRef, useState } from 'react';
import { apiCall } from './api';

export const referenceTypeOptions = (types, current = '', includeDash = false) =>
  [...new Set([...(includeDash ? ['-'] : []), ...types, ...(current ? [current] : [])])];

export function useJobReferenceTypes() {
  const [types, setTypes] = useState([]);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const sequence = useRef(0);
  const refresh = useCallback(async () => {
    const request = ++sequence.current;
    setLoading(true);
    try {
      const result = await apiCall('/jobs/reference-types');
      if (!Array.isArray(result)) throw new Error('Invalid Ref Type response.');
      if (request === sequence.current) { setTypes(result); setError(''); }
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
  const update = useCallback(async (code, remove = false) => {
    const path = '/jobs/reference-types';
    const result = await apiCall(remove ? `${path}?${new URLSearchParams({ code })}` : path,
      remove ? 'DELETE' : 'POST', remove ? undefined : { code });
    if (!Array.isArray(result)) throw new Error('Invalid Ref Type response. Refresh before retrying.');
    sequence.current += 1;
    setTypes(result); setError(''); setLoading(false);
    return result;
  }, []);
  return { types, error, loading, refresh, update };
}
