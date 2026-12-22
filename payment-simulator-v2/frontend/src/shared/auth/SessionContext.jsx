import React, { createContext, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { createTransactionEvents } from '../../features/transaction/TransactionEvents.js';
import { createConnectionEvents } from '../../features/connection/ConnectionEvents.js';
import { apiRequest, onSessionExpired, resetApiSession } from '../api/client.js';
const Context = createContext(null);
export function SessionProvider({ children }) {
  const [user, setUser] = useState(null);
  const [ready, setReady] = useState(false);
  const [startupError, setStartupError] = useState(null);
  const [socketStatus, setSocketStatus] = useState('connecting');
  const generation = useRef(0);
  const changingPassword = useRef(false);
  const transactionEvents = useMemo(() => createTransactionEvents(), [user?.id]);
  const connectionEvents = useMemo(() => createConnectionEvents(), [user?.id]);
  async function refresh(signal) {
    const at = ++generation.current;
    setStartupError(null);
    try {
      const result = await apiRequest('/auth/me', { signal });
      if (at === generation.current) setUser(result.data);
    } catch (error) {
      if (error.name === 'AbortError') return;
      if (at === generation.current) {
        setUser(null);
        if (error.status !== 401) setStartupError(error);
      }
    } finally {
      if (at === generation.current && !signal?.aborted) setReady(true);
    }
  }
  useEffect(() => {
    const off = onSessionExpired(() => {
      generation.current++;
      setUser(null);
      setReady(true);
    });
    const controller = new AbortController();
    refresh(controller.signal);
    return () => {
      controller.abort();
      off();
      generation.current++;
    };
  }, []);
  async function login(username, password) {
    const result = await apiRequest('/auth/login', {
      method: 'POST',
      body: { username: username.trim(), password }
    });
    resetApiSession();
    generation.current++;
    setUser(result.data.user);
    setReady(true);
  }
  async function logout() {
    await apiRequest('/auth/logout', { method: 'POST' });
    resetApiSession();
    generation.current++;
    setUser(null);
  }
  async function changePassword(currentPassword, newPassword) {
    changingPassword.current = true;
    try {
      await apiRequest('/auth/password', { method: 'POST', body: { currentPassword, newPassword } });
      resetApiSession(); generation.current++; setUser(null);
    } finally { changingPassword.current = false; }
  }
  useEffect(() => {
    if (!user) {
      setSocketStatus('disconnected');
      return;
    }
    if (typeof WebSocket !== 'function') {
      setSocketStatus('unavailable');
      return;
    }
    let stopped = false,
      socket,
      retry,
      attempts = 0;
    function connect() {
      if (stopped) return;
      setSocketStatus('connecting');
      try {
        socket = new WebSocket((location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + '/ws');
      } catch {
        setSocketStatus('unavailable');
        return;
      }
      socket.onopen = () => {
        if (!stopped) {
          attempts = 0;
          setSocketStatus('connected');
        }
      };
      socket.onmessage = (event) => {
        if (stopped) return;
        try {
          const message = JSON.parse(event.data);
          transactionEvents.receive(message);
          if (user.role === 'ADMIN') connectionEvents.receive(message);
        } catch {
          /* malformed notifications never change state */
        }
      };
      socket.onclose = (event) => {
        if (stopped) return;
        setSocketStatus('disconnected');
        if (event.code === 1008) {
          if (changingPassword.current) return;
          resetApiSession();
          generation.current++;
          setUser(null);
          return;
        }
        retry = setTimeout(connect, Math.min(30000, 1000 * 2 ** attempts++));
      };
      // No automatic /auth/me heartbeat: WS traffic must not extend HTTP session idle time.
    }
    connect();
    return () => {
      stopped = true;
      clearTimeout(retry);
      socket?.close();
    };
  }, [user?.id, transactionEvents, connectionEvents]);
  return (
    <Context.Provider
      value={{
        user,
        ready,
        startupError,
        refresh,
        login,
        logout,
        changePassword,
        socketStatus,
        transactionEvents,
        connectionEvents
      }}
    >
      {children}
    </Context.Provider>
  );
}
export function useSession() {
  return useContext(Context);
}
