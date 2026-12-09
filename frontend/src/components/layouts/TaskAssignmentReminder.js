import React, { useEffect, useRef, useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { API_BASE, apiCall, getAccessToken, getCurrentUser, getRolePrefix } from '../../utils/api';
import { mergeNotifications, newNotifications, notificationSocketUrl } from '../../utils/taskNotificationSocket';
import { playBeep } from './HourlyReminder';
import './HourlyReminder.css';
import './TaskAssignmentReminder.css';

const ENDPOINT = '/notifications/task-assignments';
const PING_MS = 25000;
// Recovery for missed frames, temporary disconnects and a different server replica.
const RECOVERY_MS = 60000;
const GROUP_MS = 450;
const SEEN_LIMIT = 500;

export default function TaskAssignmentReminder() {
  const navigate = useNavigate();
  const location = useLocation();
  const navigateRef = useRef(navigate);
  navigateRef.current = navigate;
  // The router changes on login/logout. Key the connection by employee, not by page.
  const userId = location.pathname.startsWith('/workwise/') && !location.pathname.endsWith('/login')
    ? getCurrentUser()?.userId : null;
  const [popup, setPopup] = useState({ userId: null, items: [] });
  const items = popup.userId === userId ? popup.items : [];

  useEffect(() => {
    setPopup({ userId, items: [] });
    if (!userId || !getAccessToken()) return undefined;
    let stopped = false, socket, retryTimer, groupTimer, heartbeat, recovery;
    let fetching = false, fetchAgain = false, retryDelay = 1000, lastPong = 0, lastBeep = 0, connectingSince = 0;
    const storageKey = `adt.task-notification.seen.${userId}`;
    const seen = new Set();
    try {
      const stored = JSON.parse(sessionStorage.getItem(storageKey) || '[]');
      if (Array.isArray(stored)) stored.forEach(id => seen.add(id));
    } catch (_) { /* storage is optional */ }
    const active = () => !stopped && getCurrentUser()?.userId === userId && !!getAccessToken();
    const openWorkwise = () => {
      if (!active()) return;
      window.focus();
      navigateRef.current(`/workwise/${getRolePrefix(getCurrentUser()?.roles)}/workwise`);
      window.dispatchEvent(new Event('adt-open-assigned-task'));
      setPopup({ userId, items: [] });
    };
    const present = (fresh) => {
      if (!fresh.length || !active()) return;
      setPopup(previous => ({ userId, items: mergeNotifications(previous.userId === userId ? previous.items : [], fresh) }));
      // Keep a displayed batch from replaying on navigation/reload if acknowledgement must retry.
      try { sessionStorage.setItem(storageKey, JSON.stringify([...seen].slice(-SEEN_LIMIT))); } catch (_) { /* optional */ }
      window.dispatchEvent(new Event('adt-task-assigned'));
      if (Date.now() - lastBeep >= 3000) {
        lastBeep = Date.now();
        playBeep();
      }
      if ('Notification' in window && Notification.permission === 'granted') {
        try {
          const desktop = new Notification(fresh.length === 1 ? 'New Task Assigned' : `${fresh.length} New Tasks Assigned`, {
            body: fresh.length === 1 ? (fresh[0].message || 'You have a new task.') : 'Open Workwise to view your new tasks.',
            tag: `adt-task-assigned-${userId}`,
            requireInteraction: true,
          });
          desktop.onclick = () => { openWorkwise(); desktop.close(); };
        } catch (_) { /* in-app popup still works */ }
      }
    };
    const fetchUnread = async () => {
      if (!active()) return;
      if (fetching) { fetchAgain = true; return; }
      fetching = true;
      try {
        do {
          fetchAgain = false;
          const data = await apiCall(ENDPOINT);
          if (!active()) break;
          const batch = Array.isArray(data) ? data.filter(item => item?.id) : [];
          present(newNotifications(batch, seen));
          // Acknowledge only the current user's returned IDs. Retried after failures.
          if (batch.length) await apiCall(`${ENDPOINT}/acknowledge`, 'POST', batch.map(item => item.id));
          if (!active()) break;
          if (batch.length === 100) fetchAgain = true;
        } while (fetchAgain && active());
      } catch (error) {
        if (active()) console.warn('Task notification recovery failed:', error.message);
      } finally { fetching = false; }
    };
    const queueFetch = () => {
      clearTimeout(groupTimer);
      groupTimer = window.setTimeout(fetchUnread, GROUP_MS);
    };
    const reconnect = () => {
      if (!active() || retryTimer) return;
      retryTimer = window.setTimeout(async () => {
        retryTimer = null;
        // Refresh an expired access token through the existing authenticated API helper.
        await fetchUnread();
        if (active()) connect();
      }, retryDelay);
      retryDelay = Math.min(retryDelay * 2, 30000);
    };
    const connect = () => {
      if (!active() || (socket && socket.readyState <= WebSocket.OPEN)) return;
      try {
        const current = new WebSocket(notificationSocketUrl(API_BASE, window.location.origin),
          ['adt-notifications-v1', `adt-auth.${getAccessToken()}`]);
        socket = current;
        connectingSince = Date.now();
        current.onopen = () => {
          if (!active() || socket !== current) { current.close(); return; }
          retryDelay = 1000;
          lastPong = Date.now();
          queueFetch(); // closes the race between initial unread fetch and socket registration
        };
        current.onmessage = event => {
          if (!active() || socket !== current) return;
          if (event.data === 'pong') lastPong = Date.now();
          if (event.data === 'task-assigned') queueFetch();
        };
        current.onerror = () => { current.close(); };
        current.onclose = () => {
          if (socket === current) { socket = null; reconnect(); }
        };
      } catch (_) { reconnect(); }
    };
    connect();
    queueFetch();
    heartbeat = window.setInterval(() => {
      if (!active()) { socket?.close(); return; }
      if (socket?.readyState === WebSocket.OPEN) {
        if (Date.now() - lastPong > PING_MS * 2) socket.close();
        else socket.send('ping');
      } else if (socket?.readyState === WebSocket.CONNECTING && Date.now() - connectingSince > PING_MS * 2) socket.close();
      else if (!socket) reconnect();
    }, PING_MS);
    recovery = window.setInterval(fetchUnread, RECOVERY_MS);
    const onFocus = () => { if (active()) { queueFetch(); if (!socket) reconnect(); } };
    window.addEventListener('online', onFocus);
    window.addEventListener('focus', onFocus);
    return () => {
      stopped = true;
      clearTimeout(retryTimer); clearTimeout(groupTimer);
      clearInterval(heartbeat); clearInterval(recovery);
      window.removeEventListener('online', onFocus);
      window.removeEventListener('focus', onFocus);
      if (socket) { socket.onclose = null; socket.onmessage = null; socket.onerror = null; socket.onopen = null; socket.close(); }
    };
  }, [userId]);

  if (!items.length) return null;
  const dismiss = () => setPopup({ userId, items: [] });
  const go = () => {
    navigate(`/workwise/${getRolePrefix(getCurrentUser()?.roles)}/workwise`);
    window.dispatchEvent(new Event('adt-open-assigned-task'));
    window.dispatchEvent(new Event('adt-task-assigned'));
    dismiss();
  };
  return (
    <section className="global-popup-notification task-assignment-popup" aria-label="New task notification" role="status">
      <button type="button" className="global-popup-close task-assignment-close" aria-label="Dismiss task notification" onClick={dismiss}>✕</button>
      <div className="global-popup-content">
        <p className="task-assignment-title">🔔 {items.length === 1 ? 'New Task Assigned' : `${items.length} New Tasks Assigned`}</p>
        <p className="global-popup-text">{items.length === 1 ? 'You have been assigned a new task.' : 'You have been assigned new tasks.'}</p>
        <div className="task-assignment-list">
          {items.map(item => <div className="task-assignment-details" key={item.id}>
            {item.message ? item.message.split('\n').map((line, i) => {
              const colon = line.indexOf(': ');
              return colon < 0 ? <p key={i}>{line}</p> : <div className="task-assignment-field" key={i}><span>{line.slice(0, colon)}</span><strong>{line.slice(colon + 2)}</strong></div>;
            }) : <p>{item.title}</p>}
          </div>)}
        </div>
        <button type="button" className="global-popup-action task-assignment-action" onClick={go}>Go to Workwise ➔</button>
      </div>
    </section>
  );
}
