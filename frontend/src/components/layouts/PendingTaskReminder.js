import React, { useEffect, useRef, useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { apiCall, getCurrentUser, getRolePrefix } from '../../utils/api';
import { pendingReminderSlot, pendingAssignmentTasks, pendingPages, groupPendingTasks } from '../../utils/pendingTaskReminder';
import { playBeep } from './HourlyReminder';
import './TaskAssignmentReminder.css';

export default function PendingTaskReminder() {
  const location = useLocation(), navigate = useNavigate();
  const userId = location.pathname.startsWith('/workwise/') && !location.pathname.endsWith('/login') ? getCurrentUser()?.userId : null;
  const [popup, setPopup] = useState(null);
  const lastSlot = useRef('');
  const listRef = useRef(null);
  const navigateRef = useRef(navigate);
  navigateRef.current = navigate;
  useEffect(() => {
    setPopup(null);
    lastSlot.current = '';
    if (!userId) return undefined;
    let stopped = false, busy = false;
    const active = () => !stopped && getCurrentUser()?.userId === userId;
    const storageKey = `adt.pending-task-hour.${userId}`;
    const check = async () => {
      if (busy || !active()) return;
      busy = true;
      try {
        const loginKey = 'adt.pending-task-login';
        const loginPending = () => sessionStorage.getItem(loginKey) === String(userId);
        const onLogin = loginPending();
        // Login reminder is independent of attendance/check-in. If the hourly
        // reminder is also due, deliver a single combined reminder.
        const attendance = await apiCall('/attendance/today').catch(error => { if (!onLogin) throw error; return null; });
        if (!active()) return;
        const slot = pendingReminderSlot(attendance);
        const key = slot ? `${slot.shift}:${slot.hour}` : null;
        const alreadyShown = () => { try { return !!key && localStorage.getItem(storageKey) === key; } catch (_) { return false; } };
        if (!onLogin && (!key || lastSlot.current === key || alreadyShown())) return;
        const tasks = pendingAssignmentTasks(await apiCall('/workwise/my-tasks'));
        if (!active() || (onLogin ? !loginPending() : alreadyShown())) return;
        if (onLogin) sessionStorage.removeItem(loginKey);
        if (key) {
          lastSlot.current = key;
          try { localStorage.setItem(storageKey, key); } catch (_) { /* optional */ }
        }
        setPopup(tasks.length ? { userId, tasks } : null);
        if (tasks.length) {
          playBeep();
          if ('Notification' in window && Notification.permission === 'granted') {
            try {
              const desktop = new Notification('Pending Task Reminder', {body:`You have ${tasks.length} pending ${tasks.length===1?'task':'tasks'}. Open Workwise to view them.`,tag:`adt-pending-tasks-${userId}`});
              desktop.onclick = () => { if (active()) { window.focus(); navigateRef.current(`/workwise/${getRolePrefix(getCurrentUser()?.roles)}/workwise`); setPopup(null); } desktop.close(); };
            } catch (_) { /* in-app reminder remains available */ }
          }
        }
      } catch (error) { if (active()) console.warn('Pending task reminder:', error.message); }
      finally { busy = false; }
    };
    check();
    const timer = window.setInterval(check, 60000);
    window.addEventListener('focus', check);
    return () => { stopped = true; window.clearInterval(timer); window.removeEventListener('focus', check); };
  }, [userId]);
  // Keep wheel scrolling local to the hidden-scrollbar list, including at
  // its boundaries. A native non-passive listener permits preventDefault;
  // touch and keyboard scrolling continue to use the browser's scroll region.
  useEffect(() => {
    const list = listRef.current;
    if (!list) return undefined;
    const wheel = event => {
      if (event.ctrlKey || !event.deltaY) return;
      event.stopPropagation();
      if (!event.cancelable) return;
      event.preventDefault();
      const unit = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? list.clientHeight : 1;
      list.scrollTop += event.deltaY * unit;
    };
    list.addEventListener('wheel', wheel, { passive: false });
    return () => list.removeEventListener('wheel', wheel);
  }, [popup, userId]);
  if (!popup || popup.userId !== userId) return null;
  const {tasks} = popup;
  const known = tasks.map(pendingPages);
  const total = known.reduce((n,p) => n + (p ?? 0), 0);
  const go = () => { navigate(`/workwise/${getRolePrefix(getCurrentUser()?.roles)}/workwise`); setPopup(null); };
  return <div className="global-popup-notification task-assignment-popup pending-task-popup" role="status">
    <button type="button" className="global-popup-close task-assignment-close" aria-label="Dismiss pending tasks" onClick={()=>setPopup(null)}>✕</button>
    <div className="global-popup-content">
      <h3 className="task-assignment-title">Pending Task Reminder</h3>
      <p className="global-popup-text">You have {tasks.length} pending {tasks.length===1?'task':'tasks'}.</p>
      <div ref={listRef} className="task-assignment-list pending-task-list" tabIndex={0} role="region" aria-label="Pending tasks by job, scroll to view all">
        {groupPendingTasks(tasks).map(group=><section key={group.key} className="pending-task-group">
          <div className="pending-task-group-heading">
            <div className="pending-task-group-top"><strong>{group.jobs.map(job=>job.code).filter(Boolean).join(', ') || 'Task'}</strong><span>{group.project || '—'}</span></div>
            {group.jobs.map((job,i)=><div className="pending-task-isbn" key={i}>{group.jobs.length>1&&job.code?`${job.code} · `:''}{job.isbn?`ISBN: ${job.isbn}`:job.title?`Title: ${job.title}`:'ISBN: —'}</div>)}
          </div>
          <div className="pending-task-group-body">{group.tasks.map(task=><div key={task.taskId} className="pending-task-row">
            <div className="pending-task-description"><strong>{task.chapterArticleBatch || (task.taskTitle || 'Task').replace(/\s*\|\s*/g,' · ')}</strong><span>{task.processName || '—'}</span>{task.chapterArticleBatch&&(!task.processName||!group.project)&&task.taskTitle&&task.taskTitle!==task.chapterArticleBatch&&<span>{task.taskTitle.replace(/\s*\|\s*/g,' · ')}</span>}</div>
            <span className="pending-task-pages" title="Remaining pages">{pendingPages(task) ?? '—'} pg</span>
          </div>)}</div>
        </section>)}
      </div>
      <p className="global-popup-text">Total pending pages: {total}{known.some(p=>p===null)?' (known pages only)':''}</p>
      <button type="button" className="global-popup-action task-assignment-action" onClick={go}>Go to Workwise ➔</button>
    </div>
  </div>;
}
