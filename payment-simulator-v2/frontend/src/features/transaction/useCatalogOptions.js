import { useEffect, useState } from 'react';
import { apiRequest } from '../../shared/api/client.js';
export function useCatalogOptions(path) {
  const [items, setItems] = useState([]);
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(true);
  const [version, setVersion] = useState(0);
  useEffect(() => {
    const abort = new AbortController();
    setLoading(true);
    setError(null);
    setItems([]);
    (async () => {
      try {
        const rows = [];
        let page = 0,
          total;
        do {
          const response = await apiRequest(
            path + (path.includes('?') ? '&' : '?') + 'size=100&page=' + page,
            { signal: abort.signal }
          );
          rows.push(...response.data.items);
          total = response.data.totalPages;
          page++;
        } while (page < total && !abort.signal.aborted);
        if (!abort.signal.aborted) setItems(rows);
      } catch (failure) {
        if (!abort.signal.aborted) setError(failure);
      } finally {
        if (!abort.signal.aborted) setLoading(false);
      }
    })();
    return () => abort.abort();
  }, [path, version]);
  return { items, error, loading, refresh: () => setVersion((v) => v + 1) };
}
