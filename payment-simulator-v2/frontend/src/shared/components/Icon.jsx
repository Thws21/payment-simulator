import React from 'react';
const paths = {
  brand: <svg viewBox="0 0 32 32"><path d="M4 25 16 5l12 20M9 18h14M19 25h9" strokeWidth="3" /></svg>,
  merchant: <><path d="M3 10h18l-2-6H5l-2 6Zm1 0v11h16V10M9 21v-7h6v7M3 10a3 3 0 006 0 3 3 0 006 0 3 3 0 006 0" /></>,
  sun: <><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5"/></>,
  moon: <path d="M20 14.3A8.5 8.5 0 019.7 4 8.5 8.5 0 1020 14.3Z"/>,
  terminal: <><rect x="5" y="2" width="14" height="20" rx="2"/><path d="M8 6h8v5H8zM8 15h1m3 0h1m3 0h0M8 18h1m3 0h1m3 0h0"/></>,
  atm: <><rect x="3" y="2" width="18" height="20" rx="2"/><path d="M6 6h12v6H6zM7 17h10m-9 0v3m8-3v3"/></>,
  users: <><circle cx="9" cy="8" r="3"/><path d="M3 21v-3a6 6 0 0112 0v3m1-16a3 3 0 010 6m3 10v-3a6 6 0 00-3-5"/></>,
  card: <><rect x="2" y="4" width="20" height="16" rx="2"/><path d="M2 9h20M6 15h4"/></>,
  history: <><path d="M3 10a9 9 0 1 1 2.5 8.4M3 4v6h6M12 7v5l3.5 2"/></>,
  connection: <><rect x="8" y="3" width="8" height="5" rx="1"/><rect x="2" y="16" width="8" height="5" rx="1"/><rect x="14" y="16" width="8" height="5" rx="1"/><path d="M12 8v4M6 16v-4h12v4"/></>,
  plus: <path d="M12 5v14M5 12h14"/>, close: <path d="m6 6 12 12M6 18 18 6"/>, refresh: <><path d="M20 10a8 8 0 1 0-.7 6M20 4v6h-6"/></>,
  chevron: <path d="m9 5 7 7-7 7"/>, menu: <path d="M4 6h16M4 12h16M4 18h16"/>, more: <><circle cx="12" cy="5" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="12" cy="19" r="1"/></>,
  eye: <><path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12Z"/><circle cx="12" cy="12" r="3"/></>,
  copy: <><rect x="8" y="8" width="13" height="13" rx="2"/><path d="M16 8V3H3v13h5"/></>, logout: <><path d="M9 4H3v16h6m6-12 4 4-4 4m-6-4h10"/></>, search: <><circle cx="10" cy="10" r="6"/><path d="m15 15 6 6"/></>, shield: <><path d="m12 2 9 4v6c0 6-9 10-9 10S3 18 3 12V6l9-4Z"/><path d="m8 12 3 3 5-6"/></>,
};
export function Icon({ name, size = 20, ...props }) { return <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.65" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" {...props}>{paths[name] || paths.terminal}</svg>; }
