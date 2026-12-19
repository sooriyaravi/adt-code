import React, {
  useState, useEffect, useCallback, useRef
} from 'react';
import './EmpWorkwise.css';
import { apiCall, getCurrentUser, getRolePrefix } from '../../utils/api';
import { useNavigate } from 'react-router-dom';
import FinalValidationChecklist from '../../components/FinalValidationChecklist';
import { workwiseTaskLabel } from '../../utils/workwiseTaskLabel';

// ── Constants ─────────────────────────────────────────────────────
const BREAK_REASONS = ['Tea Break', 'Lunch Break', 'Restroom', 'Other'];
const ON_HOLD_REASONS = ['Client query', 'Rework', 'Need update', 'Continue Tomorrow', 'Others'];

// Must match time_logs.status DB CHECK constraint
const LOG_STATUSES = [
  'Running', 'On Break', 'FINISH', 'WIP',
  'HOLD', 'PENDING', 'YTS', 'RTU', 'UPLOADED', 'QUERY',
];

// ── Helpers ───────────────────────────────────────────────────────
const fmt = (s) => {
  if (!s && s !== 0) return '00 : 00 : 00';
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const sec = s % 60;
  return `${String(h).padStart(2, '0')} : `
    + `${String(m).padStart(2, '0')} : `
    + `${String(sec).padStart(2, '0')}`;
};

const fmtDate = (d) => {
  if (!d) return '-';
  try {
    return new Date(d).toLocaleDateString('en-GB', {
      day: '2-digit', month: 'short', year: 'numeric',
    });
  } catch { return d; }
};

const formatTime = (isoString) => {
  if (!isoString) return '—';
  try {
    const d = new Date(isoString);
    let h = d.getHours();
    const m = String(d.getMinutes()).padStart(2, '0');
    const ap = h >= 12 ? 'pm' : 'am';
    h = h % 12 || 12;
    return `${String(h).padStart(2, '0')}:${m} ${ap}`;
  } catch {
    return '—';
  }
};

const chipClass = (s) => {
  const v = (s || '').toUpperCase();
  if (['FINISH', 'COMPLETED'].includes(v)) return 'chip-finish';
  if (['WIP', 'RUNNING'].includes(v)) return 'chip-wip';
  if (v === 'ON BREAK') return 'chip-break';
  if (v === 'HOLD') return 'chip-hold';
  if (['PENDING', 'YTS'].includes(v)) return 'chip-pending';
  return 'chip-default';
};

// ── Read-only display field ───────────────────────────────────────
const ReadOnly = ({ label, icon, value, placeholder = '—' }) => (
  <div className="ww-field">
    <label className="ww-label">
      <span>{icon}</span> {label}
      <span className="ww-readonly-badge">auto-filled</span>
    </label>
    <div className="ww-readonly-value">
      {value || (
        <span className="ww-readonly-placeholder">{placeholder}</span>
      )}
    </div>
  </div>
);

// ═════════════════════════════════════════════════════════════════
export default function EmpWorkwise() {
  const navigate = useNavigate();
  const [checklistTarget,setChecklistTarget]=useState(null);
  const [checklistView,setChecklistView]=useState(null);
  const [checklistError,setChecklistError]=useState('');
  const [checklistReload,setChecklistReload]=useState(0);
  useEffect(()=>{
    if(!checklistTarget)return;
    let active=true;
    setChecklistView(null);setChecklistError('');
    apiCall(`/validation-checklists/${checklistTarget.jobId}`)
      .then(data=>{if(active)setChecklistView(data);})
      .catch(e=>{if(active)setChecklistError(e.message||'Could not load Final Checklist.');});
    return()=>{active=false;};
  },[checklistTarget,checklistReload]);

  // ── Timer state ──────────────────────────────────────────────
  const [status, setStatus] = useState('stopped');
  const [context, setContext] = useState(null);
  const [elapsed, setElapsed] = useState(0);
  const [timeLogId, setTimeLogId] = useState(null);
  const [breakEl, setBreakEl] = useState(0);
  const breakRef = useRef(null);
  const sessionStartRef = useRef(null);
  const [toast, setToast] = useState(null);
  const lastBeepTimeRef = useRef(0);
  const contextRef = useRef(null);

  useEffect(() => {
    contextRef.current = context;
  }, [context]);

  // Auto-close info/warning toasts after 5 seconds
  useEffect(() => {
    if (toast && toast.type !== 'error') {
      const timer = setTimeout(() => setToast(null), 5000);
      return () => clearTimeout(timer);
    }
  }, [toast]);

  // ── Break limits helper functions ──────────────────────────────
  const getBreakLimitSeconds = (reason) => {
    if (reason === 'Tea Break') return 15 * 60; // 15 mins
    if (reason === 'Lunch Break') return 50 * 60; // 50 mins
    return null;
  };

  const playBeep = () => {
    try {
      const audioCtx = new (window.AudioContext || window.webkitAudioContext)();
      const playTone = (time, duration) => {
        const osc = audioCtx.createOscillator();
        const gain = audioCtx.createGain();
        osc.connect(gain);
        gain.connect(audioCtx.destination);
        osc.type = 'sine';
        osc.frequency.setValueAtTime(880, time); // A5 note
        gain.gain.setValueAtTime(0.08, time);
        gain.gain.exponentialRampToValueAtTime(0.0001, time + duration);
        osc.start(time);
        osc.stop(time + duration);
      };
      playTone(audioCtx.currentTime, 0.25);
      playTone(audioCtx.currentTime + 0.3, 0.25);
    } catch (err) {
      console.warn('Could not play break alert beep:', err);
    }
  };

  const sendDesktopNotification = (reason, limitMinutes) => {
    if ('Notification' in window && Notification.permission === 'granted') {
      try {
        new Notification('Break Limit Exceeded!', {
          body: `Your ${reason} has exceeded the limit of ${limitMinutes} minutes. Please resume your work.`,
          tag: 'break-limit-alert',
          requireInteraction: true
        });
      } catch (e) {
        console.warn('Desktop notification failed:', e);
      }
    }
  };

  // ── Task data ─────────────────────────────────────────────────
  const [myTasks, setMyTasks] = useState([]);

  // ── Task selection state ──────────────────────────────────────
  // selTask = taskId string
  // selectedTask = full MyTaskOption object
  const [selTask, setSelTask] = useState('');
  const [selectedTask, setSelectedTask] = useState(null);

  // Auto-filled display values (derived from selectedTask)
  const [autoProject, setAutoProject] = useState('');
  const [autoProcess, setAutoProcess] = useState('');
  const [autoJob, setAutoJob] = useState('');
  const [autoProjectId, setAutoProjectId] = useState(null);
  const [autoProcessId, setAutoProcessId] = useState(null);
  const [autoJobId, setAutoJobId] = useState(null);

  // ── Dropdown data (for log filters only) ─────────────────────
  const [projects, setProjects] = useState([]);
  const [processes, setProcesses] = useState([]);
  const [clients, setClients] = useState([]);
  const [workflows, setWorkflows] = useState([]);

  // ── Stop popup ────────────────────────────────────────────────
  const [showStop, setShowStop] = useState(false);
  const [stopVal, setStopVal] = useState(null);
  const [pagesDone, setPagesDone] = useState('');
  const [stopStatus, setStopStatus] = useState('stopped');
  const [holdReason, setHoldReason] = useState('');
  const [holdOther, setHoldOther] = useState('');

  // ── Break popup ───────────────────────────────────────────────
  const [showBreak, setShowBreak] = useState(false);
  const [bReason, setBReason] = useState('');
  const [bCustom, setBCustom] = useState('');
  const [bDesc, setBDesc] = useState('');

  // ── Time logs ─────────────────────────────────────────────────
  const [logs, setLogs] = useState([]);
  const [logPage, setLogPage] = useState(0);
  const [logTotal, setLogTotal] = useState(0);
  const [logPages, setLogPages] = useState(0);
  const [logSize, setLogSize] = useState(100);
  const [logF, setLogF] = useState({
    clientId: '', projectId: '', workflowId: '', processId: '', status: '',
    startDate: '', endDate: '',
  });

  const [busy, setBusy] = useState(false);

  // ── Data loaders ─────────────────────────────────────────────

  // BUG FIX: tasks come from /workwise/my-tasks (user-scoped endpoint).
  // Backend filters by JWT userId — no cross-user leakage possible.
  const loadTasks = useCallback(async () => {
    try {
      const data = await apiCall('/workwise/my-tasks');
      setMyTasks(data || []);
    } catch (e) {
      console.warn('Could not load tasks:', e.message);
    }
  }, []);

  const loadDropdowns = useCallback(async () => {
    try {
      const [proj, proc, cl, wf] = await Promise.all([
        apiCall('/projects'),
        apiCall('/processes'),
        apiCall('/clients'),
        apiCall('/projects/workflows'),
      ]);
      setProjects(proj || []);
      setProcesses(proc || []);
      setClients(cl || []);
      setWorkflows(wf || []);
    } catch (e) {
      console.warn('Could not load dropdowns:', e.message);
    }
  }, []);

  const loadCurrent = useCallback(async () => {
    try {
      const data = await apiCall('/workwise/current');
      if (data) {
        setContext(data);
        setTimeLogId(data.timeLogId);
        const workSec = (data.workingSeconds !== undefined && data.workingSeconds !== null)
          ? data.workingSeconds
          : Math.max(0, (data.elapsedSeconds || 0) - (data.breakSeconds || 0));
        setElapsed(workSec);
        sessionStartRef.current = Date.now() - (workSec * 1000);
        if (data.status === 'On Break') {
          setStatus('break');
          if (data.breakStartedAt || data.breakStart) {
            const breakStartIso = data.breakStartedAt || data.breakStart;
            breakRef.current = new Date(breakStartIso);
            const calculatedBreakEl = Math.floor(
              (Date.now() - breakRef.current.getTime()) / 1000
            );
            setBreakEl(calculatedBreakEl);

            // Show toast on page load if break is active
            const limit = getBreakLimitSeconds(data.breakReason);
            if (limit) {
              if (calculatedBreakEl > limit) {
                setToast({
                  type: 'error',
                  message: `⚠️ Active ${data.breakReason} limit (${limit / 60} mins) is exceeded!`
                });
              } else {
                setToast({
                  type: 'info',
                  message: `ℹ️ Active ${data.breakReason}. Limit: ${limit / 60} mins. Remaining: ${fmt(limit - calculatedBreakEl)}`
                });
              }
            }
          }
        } else {
          setStatus('running');
        }
      }
    } catch { /* no running task — fine */ }
  }, []);

  // BUG FIX: pass filter snapshot to avoid React batching delay
  const loadLogs = useCallback(async (pg = 0, filter = null, sizeVal = logSize) => {
    try {
      const f = filter !== null ? filter : logF;
      const p = new URLSearchParams({ page: pg, size: sizeVal });
      if (f.clientId) p.set('clientId', f.clientId);
      if (f.projectId) p.set('projectId', f.projectId);
      if (f.workflowId) p.set('workflowId', f.workflowId);
      if (f.processId) p.set('processId', f.processId);
      if (f.status) p.set('status', f.status);
      if (f.startDate) p.set('startDate', f.startDate);
      if (f.endDate) p.set('endDate', f.endDate);

      const [logsData, attendanceToday] = await Promise.all([
        apiCall(`/workwise/logs?${p}`),
        apiCall('/attendance/today').catch(() => null)
      ]);

      let contentList = logsData.content || [];

      // Prepend today's check-in if present and no task log exists for today yet
      if (pg === 0 && attendanceToday && attendanceToday.checkInTime) {
        // Use IST-aware local date (not UTC ISO) to avoid wrong date after 6:30 PM IST
        const todayStr = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata' }).format(new Date());
        const hasTodayLog = contentList.some(l => l.logDate === todayStr);
        if (!hasTodayLog) {
          contentList = [
            {
              id: attendanceToday.id || 'today-checkin-placeholder',
              logDate: todayStr,
              projectName: 'No Active Task',
              processName: '—',
              isbnTitle: '—',
              pagesCompleted: 0,
              breakSeconds: 0,
              workingSeconds: 0,
              status: attendanceToday.checkOutTime ? 'FINISH' : 'RUNNING',
              startTime: null,
              endTime: null,
              manualCheckIn: attendanceToday.checkInTime,
              manualCheckOut: attendanceToday.checkOutTime
            },
            ...contentList
          ];
        }
      }

      setLogs(contentList);
      setLogTotal(logsData.totalElements || contentList.length);
      setLogPages(logsData.totalPages || 1);
      setLogPage(pg);
    } catch (e) {
      console.warn('Could not load logs:', e.message);
    }
  }, [logF, logSize]);

  useEffect(() => {
    loadTasks();
    loadDropdowns();
    loadCurrent();
    // eslint-disable-next-line
  }, []);

  // Real-time assignments update the dropdown without disturbing the active timer.
  useEffect(() => {
    window.addEventListener('adt-task-assigned', loadTasks);
    return () => window.removeEventListener('adt-task-assigned', loadTasks);
  }, [loadTasks]);

  // Auto-search logs when filter changes
  useEffect(() => {
    const handler = setTimeout(() => {
      loadLogs(0, logF);
    }, 300);
    return () => clearTimeout(handler);
  }, [logF, loadLogs]);

  // ── Auto-populate from selected task ─────────────────────────
  // When user selects a task, ALL other fields fill from task data.
  // Employee cannot edit project/process/job — they are read-only.
  useEffect(() => {
    if (!selTask) {
      setSelectedTask(null);
      setAutoProject(''); setAutoProcess(''); setAutoJob('');
      setAutoProjectId(null); setAutoProcessId(null); setAutoJobId(null);
      return;
    }
    const t = myTasks.find(x => x.taskId === selTask);
    if (!t) return;

    setSelectedTask(t);
    setAutoProject(t.projectName || '');
    setAutoProcess(t.processName || '');
    setAutoProjectId(t.projectId || null);
    setAutoProcessId(t.processId || null);

    // Auto-fill first job from task's job list
    if (t.jobs && t.jobs.length > 0) {
      const j = t.jobs[0];
      setAutoJobId(j.jobId);
      setAutoJob([j.jobIdCode, j.titleName, j.xmlIsbn]
        .filter(Boolean).join(' / '));
    } else {
      setAutoJobId(null);
      setAutoJob('');
    }
  }, [selTask, myTasks]);

  // ── Timers ───────────────────────────────────────────────────
  useEffect(() => {
    let iv = null;
    if (status === 'running') {
      iv = setInterval(() => {
        setElapsed(() => {
          const now = Date.now();
          const start = sessionStartRef.current || now;
          return Math.floor((now - start) / 1000);
        });
      }, 1000);
    }
    return () => clearInterval(iv);
  }, [status]);

  useEffect(() => {
    let iv = null;
    if (status === 'break') {
      lastBeepTimeRef.current = 0;
      iv = setInterval(() => {
        setBreakEl(() => {
          const now = Date.now();
          const start = breakRef.current ? breakRef.current.getTime() : now;
          const newEl = Math.floor((now - start) / 1000);
          const reason = contextRef.current?.breakReason;
          const limit = getBreakLimitSeconds(reason);
          if (limit && newEl > limit) {
            if (lastBeepTimeRef.current === 0 || now - lastBeepTimeRef.current >= 30000) {
              lastBeepTimeRef.current = now;
              playBeep();
              sendDesktopNotification(reason, limit / 60);
              setToast({
                type: 'error',
                message: `⚠️ ${reason} limit (${limit / 60} mins) exceeded!`
              });
            }
          }
          return newEl;
        });
      }, 1000);
    } else {
      setBreakEl(0);
      breakRef.current = null;
      lastBeepTimeRef.current = 0;
    }
    return () => clearInterval(iv);
  }, [status]);

  // ── Fetch stop validation when popup opens ────────────────────
  useEffect(() => {
    if (!showStop || !timeLogId) return;
    apiCall(`/workwise/stop-validation/${timeLogId}`)
      .then(d => {
        setStopVal(d);
        if (d.assignedPagesStr === "All Pages" && d.assignedPages != null) {
          const remaining = Math.max(0, d.assignedPages - (d.pagesCompletedSoFar || 0));
          setPagesDone(remaining.toString());
          setStopStatus('completed');
        } else {
          setPagesDone('');
          setStopStatus('stopped');
        }
      })
      .catch(() => setStopVal(null));
  }, [showStop, timeLogId]);

  // Page completion check (cumulative)
  const canComplete = () => {
    if (!stopVal || stopVal.assignedPages == null) return true;
    const entered = parseInt(pagesDone) || 0;
    const already = stopVal.pagesCompletedSoFar || 0;
    return (already + entered) >= stopVal.assignedPages;
  };

  // Remaining pages this session can cover
  const remainingPages = () => {
    if (!stopVal || stopVal.assignedPages == null) return null;
    const already = stopVal.pagesCompletedSoFar || 0;
    return Math.max(0, stopVal.assignedPages - already);
  };

  // Task is selectable only if active (not completed)
  const isFormValid = () =>
    !!(selectedTask && !selectedTask.isCompleted);

  // ── Handlers ─────────────────────────────────────────────────



  // Prefer Work Details only when the current user has both page grants.
  const openValidationChecklist = async target => {
    if (!target?.jobId || !target.taskId || !target.assignmentId) return false;
    const user = getCurrentUser();
    if (target.jobCode && (user?.roles?.includes('Admin') || user?.permissions?.includes('production.view'))) {
      try {
        const access=await apiCall('/jobs/production/work-details/access');
        if(access?.canManage || user?.roles?.includes('Admin')) {
          const query = new URLSearchParams({validationJob:target.jobId,jobCode:target.jobCode,task:target.taskId,assignment:target.assignmentId});
          navigate(`/workwise/${getRolePrefix(user.roles)}/production?${query}`);
          return true;
        }
      } catch(e) { /* A missing page grant must not block the checklist. */ }
    }
    setChecklistView(null);setChecklistError('');setChecklistTarget(target);
    return false;
  };

  const handleStart = async () => {
    if (!isFormValid()) {
      alert('Please select an active assigned task to start.');
      return;
    }
    if (selectedTask.validationTarget) {
      await openValidationChecklist(selectedTask.validationTarget);
      return;
    }
    if (!autoProjectId || !autoProcessId) {
      alert('Selected task has no project or process assigned. Contact admin.');
      return;
    }
    setBusy(true);
    try {
      // Backend derives project/process/job from task.
      // We send them for logging convenience but backend overwrites from task.
      const data = await apiCall('/workwise/start', 'POST', {
        taskId: selectedTask.taskId,
        projectId: autoProjectId,
        processId: autoProcessId,
        jobId: autoJobId || null,
      });
      setContext(data);
      setTimeLogId(data.timeLogId);
      setElapsed(0);
      sessionStartRef.current = Date.now();
      setStatus('running');
    } catch (e) {
      alert('Error starting task: ' + e.message);
    } finally {
      setBusy(false);
    }
  };

  const handleStop = async () => {
    if (!pagesDone.toString().trim()) {
      alert('Please enter the number of pages completed this session.');
      return;
    }
    const pages = Number(pagesDone);
    if (!Number.isSafeInteger(pages) || pages < 0 ||
        (remainingPages() !== null && pages > remainingPages())) {
      alert('Enter a valid whole number of pages within the remaining assigned pages.');
      return;
    }

    // BUG FIX: >= check
    if (stopStatus === 'completed' && !canComplete()) {
      const assigned = stopVal?.assignedPages ?? '?';
      const already = stopVal?.pagesCompletedSoFar ?? 0;
      alert(
        `Cannot mark as Completed.\n\n` +
        `Previously completed: ${already}\n` +
        `This session: ${pages}\n` +
        `Total: ${already + pages} / ${assigned} assigned pages.\n\n` +
        `Complete all assigned pages before marking Completed.`
      );
      return;
    }
    if (stopStatus === 'on-hold' && !holdReason) {
      alert('Please select an on-hold reason.');
      return;
    }
    setBusy(true);
    try {
      const result = await apiCall('/workwise/stop', 'POST', {
        timeLogId: timeLogId,
        pagesCompleted: pages,
        markTaskCompleted: stopStatus === 'completed',
        status: stopStatus,
        onHoldReason: holdReason === "Others" && holdOther.trim() ? holdOther.trim() : holdReason || null,
      });

      // Reset all state
      setStatus('stopped');
      setContext(null);
      setTimeLogId(null);
      setElapsed(0);
      setBreakEl(0);
      setShowStop(false);
      setPagesDone('');
      setStopStatus('stopped');
      setHoldReason('');
      setHoldOther('');
      setStopVal(null);
      setSelTask('');
      setSelectedTask(null);
      setAutoProject(''); setAutoProcess(''); setAutoJob('');
      setAutoProjectId(null); setAutoProcessId(null); setAutoJobId(null);

      // A successful Valid stop returns an authoritative job/task/assignment target.
      if (result.validationTarget && await openValidationChecklist(result.validationTarget)) return;
      // Refresh data — both employee log and task list update
      await Promise.all([loadLogs(0), loadTasks()]);

      if (result.message && !result.validationTarget) {
        alert(`✅ ${result.message}`);
      }

    } catch (e) {
      alert('Error stopping task: ' + e.message);
    } finally {
      setBusy(false);
    }
  };

  const handleBreakStart = async () => {
    if (!bReason) {
      alert('Please select a break reason.');
      return;
    }
    if (bReason === 'Other' && !bCustom.trim()) {
      alert('Please specify the reason for break.');
      return;
    }
    // Request desktop notification permission if supported and not asked yet
    if ('Notification' in window && Notification.permission === 'default') {
      Notification.requestPermission();
    }
    setBusy(true);
    try {
      const data = await apiCall('/workwise/break/start', 'POST', {
        timeLogId: timeLogId || null,
        breakReason: bReason,       // DB enum value
        customReason: bReason === 'Other' ? bCustom : null,
        description: bDesc || null,
      });
      setContext(data);
      if (data) {
        setTimeLogId(data.timeLogId);
        const workSec = (data.workingSeconds !== undefined && data.workingSeconds !== null)
          ? data.workingSeconds
          : Math.max(0, (data.elapsedSeconds || 0) - (data.breakSeconds || 0));
        setElapsed(workSec);
      }
      setStatus('break');
      breakRef.current = new Date();
      setBreakEl(0);
      setShowBreak(false);

      // Trigger break start toast
      const limit = getBreakLimitSeconds(bReason);
      if (limit) {
        setToast({
          type: 'info',
          message: `☕ ${bReason} started. Limit is ${limit / 60} minutes.`
        });
      } else {
        setToast({
          type: 'info',
          message: `☕ Break (${bReason}) started.`
        });
      }

      setBReason(''); setBCustom(''); setBDesc('');
    } catch (e) {
      alert('Error starting break: ' + e.message);
    } finally {
      setBusy(false);
    }
  };

  const handleResume = async () => {
    setBusy(true);
    try {
      const data = await apiCall('/workwise/break/end', 'POST',
        { timeLogId });
      if (data) {
        setContext(data);
        setTimeLogId(data.timeLogId);
        setStatus('running');
        const workSec = (data.workingSeconds !== undefined && data.workingSeconds !== null)
          ? data.workingSeconds
          : Math.max(0, (data.elapsedSeconds || 0) - (data.breakSeconds || 0));
        setElapsed(workSec);
        sessionStartRef.current = Date.now() - (workSec * 1000);
      } else {
        setContext(null);
        setTimeLogId(null);
        setStatus('stopped');
        setElapsed(0);
        sessionStartRef.current = null;
        setSelTask('');
        setSelectedTask(null);
        setAutoProject(''); setAutoProcess(''); setAutoJob('');
        setAutoProjectId(null); setAutoProcessId(null); setAutoJobId(null);
        await Promise.all([loadLogs(0), loadTasks()]);
      }
      setBreakEl(0);
      breakRef.current = null;
    } catch (e) {
      alert('Error resuming: ' + e.message);
    } finally {
      setBusy(false);
    }
  };

  const handleOpenPathLocally = async (path) => {
    if (!path || path === '-') return;
    try {
      await apiCall(`/tasks/server-path/open?path=${encodeURIComponent(path)}`, 'POST');
    } catch (err) {
      alert(`Could not open locally: ${err.message}`);
    }
  };

  const handleCopyPath = (e, path) => {
    e.stopPropagation();
    navigator.clipboard.writeText(path)
      .then(() => {
        setToast({
          type: 'info',
          message: '📋 Path copied to clipboard!'
        });
      })
      .catch((err) => {
        setToast({
          type: 'error',
          message: 'Failed to copy path: ' + err.message
        });
      });
  };

  // Split tasks for dropdown display
  const activeTasks = myTasks.filter(t => !t.isCompleted);

  // ── Render ────────────────────────────────────────────────────
  return (
    <div className="workwise-page">
      {checklistTarget&&<FinalValidationChecklist jobId={checklistTarget.jobId} jobCode={checklistTarget.jobCode}
        view={checklistView?{...checklistView,entries:checklistView.entries.filter(e=>String(e.assignmentId)===String(checklistTarget.assignmentId))}:null}
        loadError={checklistError} onRetry={()=>setChecklistReload(n=>n+1)} onClose={()=>setChecklistTarget(null)}
        onUpdate={next=>{setChecklistView(next);if(next.entries.some(e=>String(e.assignmentId)===String(checklistTarget.assignmentId)&&e.approved)){setChecklistTarget(null);setToast({type:'success',message:'Final Checklist approved. Task completed.'});Promise.all([loadLogs(0),loadTasks()]);}}}/>}

      {/* ══ TOAST NOTIFICATIONS ═════════════════════════════════ */}
      {toast && (
        <div className={`ww-toast ${toast.type}`}>
          <span className="ww-toast-icon">
            {toast.type === 'error' ? '🚨' : toast.type === 'warning' ? '⚠️' : 'ℹ️'}
          </span>
          <span className="ww-toast-message">{toast.message}</span>
          <button className="ww-toast-close" onClick={() => setToast(null)}>✕</button>
        </div>
      )}

      {/* ══ STOP POPUP ══════════════════════════════════════════ */}
      {showStop && (
        <div className="ww-popup-overlay">
          <div className="ww-popup-box">
            <div className="ww-popup-header">
              <h3 className="ww-popup-title">⏹ Stop Timer</h3>
              <button className="ww-popup-close" onClick={() => {
                setShowStop(false); setPagesDone('');
                setStopStatus('stopped'); setHoldReason('');
                setStopVal(null);
              }}>✕</button>
            </div>

            {/* Page progress banner */}
            {stopVal?.assignedPages != null && (
              <div className="ww-page-progress-banner">
                <div className="ww-ppb-row">
                  <span className="ww-ppb-label">Task</span>
                  <strong>{stopVal.taskTitle}</strong>
                </div>
                <div className="ww-ppb-row">
                  <span className="ww-ppb-label">Assigned Pages</span>
                  <strong>{stopVal.assignedPages}</strong>
                </div>
                <div className="ww-ppb-row">
                  <span className="ww-ppb-label">Previously Completed</span>
                  <strong>{stopVal.pagesCompletedSoFar}</strong>
                </div>
                <div className="ww-ppb-progress">
                  <div className="ww-ppb-fill" style={{
                    width: `${Math.min(
                      ((stopVal.pagesCompletedSoFar || 0) /
                        stopVal.assignedPages) * 100, 100
                    )}%`
                  }} />
                </div>
              </div>
            )}

            <div className="ww-popup-field">
              <label className="ww-popup-label">
                📄 Pages Completed This Session
                <span className="ww-req">*</span>
              </label>
              {stopVal?.assignedPages != null && (
                <div style={{
                  fontSize: '0.78rem',
                  marginBottom: '6px',
                  color: remainingPages() > 0 ? '#1e40af' : '#16a34a',
                  fontWeight: 600,
                }}>
                  {remainingPages() > 0
                    ? `📌 Remaining: ${remainingPages()} pages (max you can enter)`
                    : '✅ All pages completed — mark as Completed'}
                </div>
              )}
              <input
                type="number" min="0"
                max={remainingPages() !== null ? remainingPages() : undefined}
                className="ww-popup-input"
                placeholder={stopVal?.assignedPages != null
                  ? `Enter pages done this session (max ${remainingPages()})`
                  : 'Enter pages completed this session'}
                value={pagesDone}
                onChange={e => {
                  // Clamp to max remaining so employee can't exceed total
                  let val = e.target.value;
                  const maxPages = remainingPages();
                  if (maxPages !== null && parseInt(val) > maxPages) {
                    val = maxPages.toString();
                  }
                  setPagesDone(val);
                  // Auto-select 'completed' when threshold met
                  if (stopVal?.assignedPages != null) {
                    const entered = parseInt(val) || 0;
                    const already = stopVal.pagesCompletedSoFar || 0;
                    const assigned = stopVal.assignedPages;
                    if ((already + entered) >= assigned) {
                      setStopStatus('completed');
                    } else if (stopStatus === 'completed') {
                      setStopStatus('stopped');
                    }
                  }
                }}
              />

              {/* Live cumulative feedback */}
              {stopVal?.assignedPages != null && pagesDone !== '' && (
                <div className={`ww-popup-hint ${canComplete() ? 'hint-success' : 'hint-warn'
                  }`}>
                  {(() => {
                    const entered = parseInt(pagesDone) || 0;
                    const already = stopVal.pagesCompletedSoFar || 0;
                    const total = already + entered;
                    const assigned = stopVal.assignedPages;
                    return canComplete()
                      ? `✅ ${total} / ${assigned} — ${/valid/i.test(context?.processName || autoProcess || '') ? 'Ready for checklist' : 'Can mark as Completed'}`
                      : `⚠️ ${total} / ${assigned} — ${assigned - total} more needed to complete`;
                  })()}
                </div>
              )}
            </div>

            <div className="ww-popup-radio-group">

              {/* Completed — disabled until pages met */}
              <label className={`ww-popup-radio-option ${stopStatus === 'completed' ? 'selected' : ''
                } ${!canComplete() ? 'option-disabled' : ''}`}>
                <input type="radio" name="st" value="completed"
                  checked={stopStatus === 'completed'}
                  disabled={!canComplete()}
                  onChange={e => setStopStatus(e.target.value)} />
                <span className="ww-radio-content">
                  <span className="ww-radio-icon">✅</span>
                  <span className="ww-radio-text">
                    <strong>{/valid/i.test(context?.processName || autoProcess || '') ? 'Complete & Review Checklist' : 'Completed'}</strong>
                    <span className="ww-radio-subtext">
                      {canComplete()
                        ? (/valid/i.test(context?.processName || autoProcess || '') ? 'All pages done — task stays WIP until checklist approval' : 'All pages done — task will be marked complete')
                        : `Disabled — enter ${stopVal?.assignedPages ?? '?'} total pages to unlock`}
                    </span>
                  </span>
                </span>
              </label>

              {/* On Hold */}
              <label className={`ww-popup-radio-option ${stopStatus === 'on-hold' ? 'selected' : ''
                }`}>
                <input type="radio" name="st" value="on-hold"
                  checked={stopStatus === 'on-hold'}
                  onChange={e => setStopStatus(e.target.value)} />
                <span className="ww-radio-content">
                  <span className="ww-radio-icon">⏸️</span>
                  <span className="ww-radio-text">
                    <strong>On-Hold</strong>
                    <span className="ww-radio-subtext">
                      Work paused — can resume later
                    </span>
                  </span>
                </span>
              </label>

              {stopStatus === 'on-hold' && (
                <div className="ww-onhold-details">
                  <div className="ww-select-wrap">
                    <select className="ww-popup-select"
                      value={holdReason}
                      onChange={e => setHoldReason(e.target.value)}>
                      <option value="">Select Reason</option>
                      {ON_HOLD_REASONS.map(r => (
                        <option key={r} value={r}>{r}</option>
                      ))}
                    </select>
                    <span className="ww-arrow">▾</span>
                  </div>
                  {holdReason === 'Others' && (
                    <input type="text"
                      className="ww-popup-input ww-onhold-other-input"
                      placeholder="Describe the reason"
                      value={holdOther}
                      onChange={e => setHoldOther(e.target.value)} />
                  )}
                </div>
              )}

              {/* Stopped */}
              <label className={`ww-popup-radio-option ${stopStatus === 'stopped' ? 'selected' : ''
                }`}>
                <input type="radio" name="st" value="stopped"
                  checked={stopStatus === 'stopped'}
                  onChange={e => setStopStatus(e.target.value)} />
                <span className="ww-radio-content">
                  <span className="ww-radio-icon">⏹️</span>
                  <span className="ww-radio-text">
                    <strong>Stopped</strong>
                    <span className="ww-radio-subtext">
                      Work stopped — can restart later
                    </span>
                  </span>
                </span>
              </label>
            </div>

            <div className="ww-popup-actions">
              <button className="ww-popup-btn ww-popup-btn-cancel"
                onClick={() => {
                  setShowStop(false); setPagesDone('');
                  setStopStatus('stopped'); setHoldReason('');
                  setStopVal(null);
                }}>
                Cancel
              </button>
              <button className="ww-popup-btn ww-popup-btn-submit"
                onClick={handleStop}
                disabled={busy || !pagesDone.toString().trim()}>
                {busy ? 'Stopping...' : 'Stop Timer'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* ══ BREAK POPUP ═════════════════════════════════════════ */}
      {showBreak && (
        <div className="ww-popup-overlay">
          <div className="ww-popup-box">
            <div className="ww-popup-header">
              <h3 className="ww-popup-title">☕ Take a Break</h3>
              <button className="ww-popup-close" onClick={() => {
                setShowBreak(false);
                setBReason(''); setBCustom(''); setBDesc('');
              }}>✕</button>
            </div>

            <div className="ww-break-note">
              <span>ℹ️</span>
              Task work time will pause during break and resume when you complete the break. Break time is not added to task work time.
            </div>

            <div className="ww-popup-field">
              <label className="ww-popup-label">
                ☕ Break Reason <span className="ww-req">*</span>
              </label>
              <div className="ww-select-wrap">
                <select className="ww-popup-select"
                  value={bReason}
                  onChange={e => setBReason(e.target.value)}>
                  <option value="">Select a reason</option>
                  {BREAK_REASONS.map(r => (
                    <option key={r} value={r}>{r}</option>
                  ))}
                </select>
                <span className="ww-arrow">▾</span>
              </div>
            </div>

            {bReason === 'Other' && (
              <div className="ww-popup-field">
                <label className="ww-popup-label">
                  📝 Specify Reason <span className="ww-req">*</span>
                </label>
                <input type="text" className="ww-popup-input"
                  placeholder="Describe your reason"
                  value={bCustom}
                  onChange={e => setBCustom(e.target.value)} />
              </div>
            )}

            <div className="ww-popup-field">
              <label className="ww-popup-label">
                💬 Description (Optional)
              </label>
              <textarea className="ww-popup-textarea" rows="3"
                placeholder="Optional notes about this break"
                value={bDesc}
                onChange={e => setBDesc(e.target.value)} />
            </div>

            <div className="ww-popup-actions">
              <button className="ww-popup-btn ww-popup-btn-cancel"
                onClick={() => {
                  setShowBreak(false);
                  setBReason(''); setBCustom(''); setBDesc('');
                }}>
                Cancel
              </button>
              <button className="ww-popup-btn ww-popup-btn-submit"
                onClick={handleBreakStart} disabled={busy}>
                {busy ? 'Starting...' : 'Start Break'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* ══ MAIN CARD ══════════════════════════════════════════ */}
      <div className="ww-card ww-top-card">
        <div className="ww-card-header">
          <h2 className="ww-section-title">WorkWise</h2>
          <div className={`ww-status-pill ${status}`}>
            {status === 'running' ? '▶ Running'
              : status === 'break' ? '☕ On Break'
                : '⏸ Stopped'}
          </div>
        </div>



        <div className="ww-form">

          {/* ── STOPPED: selection form ── */}
          {status === 'stopped' && (
            <div className="ww-fields-group">

              {/* Task selector */}
              <div className="ww-field">
                <label className="ww-label">
                  <span>✅</span> Task
                  <span className="ww-label-desc">
                    (Select — other fields auto-fill, read-only)
                  </span>
                </label>
                <div className="ww-select-wrap">
                  <select className="ww-select" value={selTask}
                    onChange={e => setSelTask(e.target.value)}>
                    <option value="">— Select a task —</option>
                    {activeTasks.length > 0 && (
                      <optgroup label="📋 Active Tasks">
                        {activeTasks.map(t => (
                          <option key={t.taskId} value={t.taskId}>
                            {workwiseTaskLabel(t)}
                            {t.assignedPages != null
                              ? ` [${t.pagesCompleted ?? 0}/${t.assignedPages} pg]`
                              : ''}
                            {t.dueDate
                              ? ` · Due: ${fmtDate(t.dueDate)}`
                              : ''}
                          </option>
                        ))}
                      </optgroup>
                    )}
                  </select>
                  <span className="ww-arrow">▾</span>
                </div>

                {activeTasks.length === 0 && (
                  <span className="ww-sub-hint">
                    No active tasks assigned to you yet.
                  </span>
                )}

                {/* Task chips */}
                {selectedTask && !selectedTask.isCompleted && (
                  <div className="ww-task-chip-row">
                    {selectedTask.complexity && (
                      <span className="ww-chip-complexity">
                        {selectedTask.complexity}
                      </span>
                    )}
                    {selectedTask.dueDate && (
                      <span className="ww-chip-due">
                        📅 Due: {fmtDate(selectedTask.dueDate)}
                      </span>
                    )}
                    {selectedTask.chapterArticleBatch && (
                      <span className="ww-chip-chapter">
                        📑 {selectedTask.chapterArticleBatch}
                      </span>
                    )}
                  </div>
                )}
              </div>

              {/* Auto-filled read-only fields */}
              {selectedTask && !selectedTask.isCompleted ? (
                <>
                  <ReadOnly label="Project" icon="📁"
                    value={autoProject}
                    placeholder="Auto-filled from task" />
                  <ReadOnly label="Process" icon="⚙️"
                    value={autoProcess}
                    placeholder="Auto-filled from task" />
                  <ReadOnly label="Book / Job" icon="📚"
                    value={autoJob}
                    placeholder="No job assigned to this task" />
                  {selectedTask.assignedPages != null && (
                    <ReadOnly label="Assigned Pages" icon="📄"
                      value={`${selectedTask.pagesCompleted ?? 0} / ${selectedTask.assignedPages} pages completed`}
                    />
                  )}
                  {selectedTask.validationTarget && <div className="ww-manual-hint" role="status">Work saved. Task remains WIP until you approve the Final Checklist.</div>}
                  {selectedTask.assignedPagesStr && <ReadOnly label="Page Range" icon="📄" value={selectedTask.assignedPagesStr}/>}
                  {selectedTask.priorWorkingSeconds > 0 && <ReadOnly label="Previous Process Time" icon="⏱️" value={fmt(selectedTask.priorWorkingSeconds)}/>}
                  {selectedTask.serverPath && (
                    <div className="ww-field">
                      <label className="ww-label">
                        <span>📁</span> Server Path
                        <span className="ww-readonly-badge">auto-filled</span>
                      </label>
                      <div className="ww-readonly-value" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', width: '100%', gap: '10px' }}>
                        <button
                          onClick={() => handleOpenPathLocally(selectedTask.serverPath)}
                          style={{
                            background: 'none',
                            border: 'none',
                            color: '#4f46e5',
                            textDecoration: 'underline',
                            cursor: 'pointer',
                            padding: 0,
                            fontFamily: 'monospace',
                            fontSize: '11px',
                            textAlign: 'left',
                            wordBreak: 'break-all',
                            flex: 1
                          }}
                          title="Click to open folder locally in Windows Explorer"
                        >
                          {selectedTask.serverPath}
                        </button>
                        <button
                          onClick={(e) => handleCopyPath(e, selectedTask.serverPath)}
                          style={{
                            background: '#f1f5f9',
                            border: '1px solid #cbd5e1',
                            borderRadius: '4px',
                            color: '#475569',
                            cursor: 'pointer',
                            padding: '4px 8px',
                            fontSize: '11px',
                            fontWeight: '600',
                            whiteSpace: 'nowrap'
                          }}
                          title="Copy path to clipboard"
                        >
                          📋 Copy
                        </button>
                      </div>
                    </div>
                  )}
                </>
              ) : selectedTask && selectedTask.isCompleted ? (
                <div className="ww-manual-hint" style={{ color: '#16a34a' }}>
                  <span>✅</span>
                  This task is already completed. Select another task.
                </div>
              ) : (
                <div className="ww-manual-hint">
                  <span>💡</span>
                  Select an assigned task above to auto-populate
                  task details and start the timer.
                </div>
              )}

              {/* Action buttons */}
              <div className="ww-btn-container" style={{ display: 'flex', gap: '14px', width: '100%', justifyContent: 'center' }}>
                <button
                  className={`ww-toggle-btn ${isFormValid() ? 'ww-btn-start' : 'ww-btn-disabled'
                    }`}
                  onClick={handleStart}
                  disabled={!isFormValid() || busy}>
                  {busy ? 'Starting...' : selectedTask?.validationTarget ? 'Open Final Checklist' : selectedTask?.assignmentStatus === 'In Progress' ? '▶ Resume Task' : '▶ Start Task'}
                </button>
                <button
                  className="ww-btn-break ww-toggle-btn"
                  onClick={() => setShowBreak(true)}
                  disabled={busy}
                  style={{ display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                  ☕ Take Break
                </button>
              </div>
            </div>
          )}

          {/* ── BREAK state ── */}
          {status === 'break' && (
            <div className="ww-dynamic-running-section">
              <h2 className="ww-working-title">
                <span>☕</span> On Break
              </h2>

              <div className="ww-timers-row">
                {context?.projectName && (
                  <div className="ww-timer-banner ww-timer-running"
                    style={{ flex: 1 }}>
                    <div className="ww-timer-display">{fmt(elapsed)}</div>
                    <div className="ww-timer-label">TASK WORK TIME (PAUSED)</div>
                  </div>
                )}
                <div className="ww-timer-banner ww-timer-break"
                  style={{ flex: 1 }}>
                  <div className="ww-timer-display">{fmt(breakEl)}</div>
                  <div className="ww-timer-label">BREAK DURATION</div>
                </div>
              </div>

              {/* Real-time Break Limit Progress UI */}
              {(() => {
                const reason = context?.breakReason;
                const limit = getBreakLimitSeconds(reason);
                if (!limit) return null;
                const isExceeded = breakEl > limit;
                const pct = Math.min((breakEl / limit) * 100, 100);
                const remaining = Math.max(0, limit - breakEl);
                return (
                  <div className={`ww-break-progress-container ${isExceeded ? 'exceeded' : ''}`}>
                    <div className="ww-break-progress-header">
                      <span className="ww-bp-limit-label">
                        ⏱️ Limit: {limit / 60} mins ({reason})
                      </span>
                      <span className={`ww-bp-time-label ${isExceeded ? 'danger' : ''}`}>
                        {isExceeded
                          ? `Exceeded by ${fmt(breakEl - limit)}`
                          : `Remaining: ${fmt(remaining)}`}
                      </span>
                    </div>
                    <div className="ww-break-progress-bar">
                      <div
                        className={`ww-break-progress-fill ${isExceeded ? 'exceeded' : ''}`}
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                    {isExceeded && (
                      <div className="ww-break-exceeded-warning">
                        🚨 Please resume your work! Break limit exceeded.
                      </div>
                    )}
                  </div>
                );
              })()}

              <div className="ww-break-info">
                <p className="ww-break-text">
                  {context?.breakReason
                    ? `☕ Break reason: ${context.breakReason}`
                    : 'Timer is paused. Resume when ready.'}
                </p>
                <p className="ww-break-subtext">
                  {context?.projectName
                    ? 'Task timer keeps running. Break time is subtracted from your productive time.'
                    : 'Shift break is tracked separately and will be recorded in your time logs.'}
                </p>
              </div>

              {context && context.projectName && (
                <div className="ww-break-task-info">
                  <span className="ww-bti-item">
                    <span className="ww-bti-label">Project</span>
                    <span>{context.projectName || '-'}</span>
                  </span>
                  <span className="ww-bti-item">
                    <span className="ww-bti-label">Process</span>
                    <span>{context.processName || '-'}</span>
                  </span>
                  {context.isbnBookTitle && (
                    <span className="ww-bti-item">
                      <span className="ww-bti-label">Book/Job</span>
                      <span>{context.isbnBookTitle}</span>
                    </span>
                  )}
                </div>
              )}

              <div className="ww-running-buttons">
                <button className="ww-btn-resume"
                  onClick={handleResume} disabled={busy}>
                  {busy ? 'Resuming...' : '▶ Resume Work'}
                </button>
                {context?.projectName && (
                  <button className="ww-btn-stop-large"
                    onClick={() => setShowStop(true)}>
                    ⏹ Stop Task
                  </button>
                )}
              </div>
            </div>
          )}

          {/* ── RUNNING state ── */}
          {status === 'running' && context && (
            <div className="ww-dynamic-running-section">
              <div className="ww-timer-banner ww-timer-running">
                <div className="ww-timer-display">{fmt(elapsed)}</div>
                <div className="ww-timer-label">CURRENT SESSION</div>
                <div className="ww-timer-label">TOTAL PROCESS TIME: {fmt((context.priorWorkingSeconds || 0) + elapsed)}</div>
              </div>

              {/* Page progress bar */}
              {context.assignedPages != null && (
                <div className="ww-page-progress">
                  <div className="ww-pp-header">
                    <span className="ww-pp-label">Page Progress</span>
                    <span className="ww-pp-count">
                      {context.pagesCompletedSoFar || 0} /{' '}
                      {context.assignedPages} assigned pages completed
                    </span>
                  </div>
                  <div className="ww-progress-bar">
                    <div className="ww-progress-fill" style={{
                      width: `${Math.min(
                        ((context.pagesCompletedSoFar || 0) /
                          context.assignedPages) * 100, 100
                      )}%`
                    }} />
                  </div>
                </div>
              )}

              <div className="ww-running-grid">
                {[
                  ['⏱️', 'bg-purple', 'border-blue', 'STARTED AT',
                    context.startedAt
                      ? new Date(context.startedAt).toLocaleTimeString('en-IN')
                      : '-'],
                  ['📁', 'bg-green', 'border-green', 'PROJECT',
                    context.projectName || '-'],
                  ['⚙️', 'bg-orange', 'border-orange', 'PROCESS',
                    context.processName || '-'],
                  ['📚', 'bg-blue', 'border-blue', 'ISBN / BOOK TITLE',
                    context.isbnBookTitle || '-'],
                  ['📅', 'bg-pink', 'border-pink', 'DUE DATE',
                    fmtDate(context.dueDate)],
                  ['📄', 'bg-teal', 'border-teal', 'ASSIGNED PAGES',
                    context.assignedPagesAndChapter || '-'],
                  ['🕘', 'bg-purple', 'border-lightpurple', 'SHIFT',
                    context.shift || '-'],
                  ['🧩', 'bg-orange', 'border-orange', 'COMPLEXITY',
                    context.complexity || '-'],
                  ['📄', 'bg-teal', 'border-teal', 'TOTAL PAGES',
                    context.totalPages?.toString() || '-'],
                  ['📁', 'bg-blue', 'border-blue', 'SERVER PATH',
                    context.serverPath || '-'],
                ].map(([icon, iconBg, border, label, val]) => {
                  const isPath = label === 'SERVER PATH' && val && val !== '-';
                  return (
                    <div
                      key={label}
                      className={`ww-run-card ${border}`}
                      onClick={isPath ? () => handleOpenPathLocally(val) : undefined}
                      style={isPath ? { cursor: 'pointer' } : undefined}
                      title={isPath ? 'Click to open folder locally in Windows Explorer' : undefined}
                    >
                      <div className="ww-run-card-header" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', width: '100%' }}>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                          <span className={`ww-run-icon ${iconBg}`}>{icon}</span>
                          <span className="ww-run-label">{label}</span>
                        </div>
                        {isPath && (
                          <button
                            onClick={(e) => handleCopyPath(e, val)}
                            style={{
                              background: 'none',
                              border: 'none',
                              color: '#64748b',
                              cursor: 'pointer',
                              padding: '2px 6px',
                              fontSize: '11px',
                              fontWeight: '600',
                              borderRadius: '4px',
                            }}
                            title="Copy path to clipboard"
                            onMouseEnter={(e) => e.target.style.color = '#4f46e5'}
                            onMouseLeave={(e) => e.target.style.color = '#64748b'}
                          >
                            📋 Copy
                          </button>
                        )}
                      </div>
                      <div
                        className="ww-run-value"
                        style={isPath ? { textDecoration: 'underline', color: '#4f46e5', wordBreak: 'break-all', fontSize: '11px', fontFamily: 'monospace' } : {}}
                      >
                        {val}
                      </div>
                    </div>
                  );
                })}
              </div>

              {context.taskDescription && (
                <div className="ww-field"
                  style={{ marginTop: '8px', width: '100%' }}>
                  <label className="ww-label">
                    <span>📝</span> Task Description
                  </label>
                  <div className="ww-task-desc-display">
                    {context.taskDescription}
                  </div>
                </div>
              )}

              <div className="ww-running-buttons">
                <button className="ww-btn-break"
                  onClick={() => setShowBreak(true)}>
                  ☕ Take Break
                </button>
                <button className="ww-btn-stop-large"
                  onClick={() => setShowStop(true)}>
                  ⏹ Stop Task
                </button>
              </div>
            </div>
          )}
        </div>
      </div>

      {/* ══ TIME LOGS ═══════════════════════════════════════════ */}
      <div className="ww-card ww-bottom-card">
        <div className="ww-logs-header">
          <h3 className="ww-logs-title">📋 My Time Logs</h3>
          <span className="ww-logs-count">{logTotal} records</span>
        </div>

        <div className="ww-filters">
          {/* Client */}
          <div className="ww-filter-col">
            <label>Client</label>
            <select className="ww-filter-select"
              value={logF.clientId}
              onChange={e => {
                const nextClient = e.target.value;
                setLogF(f => ({ ...f, clientId: nextClient, projectId: '' }));
              }}>
              <option value="">All Clients</option>
              {clients.map(c => (
                <option key={c.id} value={c.id}>{c.companyName}</option>
              ))}
            </select>
          </div>

          {/* Project */}
          <div className="ww-filter-col">
            <label>Project</label>
            <select className="ww-filter-select"
              value={logF.projectId}
              onChange={e => setLogF(f =>
                ({ ...f, projectId: e.target.value }))}>
              <option value="">All Projects</option>
              {(logF.clientId
                ? projects.filter(p => p.clientId === logF.clientId)
                : projects
              ).map(p => (
                <option key={p.id} value={p.id}>{p.name}</option>
              ))}
            </select>
          </div>

          {/* Task Name */}
          <div className="ww-filter-col">
            <label>Task Name</label>
            <select className="ww-filter-select"
              value={logF.workflowId}
              onChange={e => setLogF(f =>
                ({ ...f, workflowId: e.target.value }))}>
              <option value="">All Task Names</option>
              {workflows.map(w => (
                <option key={w.id} value={w.id}>{w.name}</option>
              ))}
            </select>
          </div>

          {/* Process */}
          <div className="ww-filter-col">
            <label>Process</label>
            <select className="ww-filter-select"
              value={logF.processId}
              onChange={e => setLogF(f =>
                ({ ...f, processId: e.target.value }))}>
              <option value="">All Processes</option>
              {processes.map(p => (
                <option key={p.id} value={p.id}>{p.name}</option>
              ))}
            </select>
          </div>

          {/* Status */}
          <div className="ww-filter-col">
            <label>Status</label>
            <select className="ww-filter-select"
              value={logF.status}
              onChange={e => setLogF(f =>
                ({ ...f, status: e.target.value }))}>
              <option value="">All Status</option>
              {LOG_STATUSES.map(s => (
                <option key={s} value={s}>{s}</option>
              ))}
            </select>
          </div>

          {/* Dates */}
          <div className="ww-filter-col">
            <label>Start Date</label>
            <input type="date" className="ww-filter-date"
              value={logF.startDate}
              onChange={e => setLogF(f =>
                ({ ...f, startDate: e.target.value }))} />
          </div>
          <div className="ww-filter-col">
            <label>End Date</label>
            <input type="date" className="ww-filter-date"
              value={logF.endDate}
              onChange={e => setLogF(f =>
                ({ ...f, endDate: e.target.value }))} />
          </div>

          {/* Actions */}
          <div className="ww-filter-col ww-clear-col">
            <button className="ww-clear-btn"
              style={{ width: '100%' }}
              onClick={() => {
                setLogF({
                  clientId: '', projectId: '', workflowId: '', processId: '', status: '',
                  startDate: '', endDate: ''
                });
              }}>
              Clear Filters
            </button>
          </div>
        </div>

        {/* Pagination Header */}
        <div className="ww-pagination" style={{ borderBottom: '1px solid var(--ww-border)', borderTop: 'none', paddingBottom: '12px', marginBottom: '12px' }}>
          <div className="ww-page-items">
            <div style={{ display: 'flex', alignItems: 'center', gap: '8px', marginRight: '16px' }}>
              <label style={{ fontSize: '0.75rem', fontWeight: 600, color: 'var(--ww-text-muted)' }}>Items per page:</label>
              <select
                value={logSize}
                onChange={e => {
                  const newSize = Number(e.target.value);
                  setLogSize(newSize);
                  loadLogs(0, logF, newSize);
                }}
                style={{
                  padding: '3px 6px',
                  border: '1.5px solid var(--ww-border)',
                  borderRadius: 'var(--ww-radius-sm)',
                  outline: 'none',
                  fontSize: '0.75rem',
                  background: 'var(--ww-surface)',
                  color: 'var(--ww-text)'
                }}
              >
                {[10, 25, 50, 100].map(n => (
                  <option key={n} value={n}>{n}</option>
                ))}
              </select>
            </div>
            <span>Showing {logs.length} of {logTotal} records</span>
          </div>
          {logPages > 1 && (
            <div className="ww-page-controls">
              <button className="ww-page-btn"
                disabled={logPage === 0}
                onClick={() => loadLogs(logPage - 1)}>‹</button>
              {Array.from(
                { length: Math.min(logPages, 7) }, (_, i) => i
              ).map(n => (
                <button key={n}
                  className={`ww-page-btn ${logPage === n ? 'active' : ''}`}
                  onClick={() => loadLogs(n)}>
                  {n + 1}
                </button>
              ))}
              {logPages > 7 && (
                <span className="ww-page-ellipsis">…</span>
              )}
              <button className="ww-page-btn"
                disabled={logPage >= logPages - 1}
                onClick={() => loadLogs(logPage + 1)}>›</button>
            </div>
          )}
        </div>

        <div className="ww-table-container">
          <table className="ww-table">
            <thead>
              <tr>
                <th>Date</th>
                <th>Start </th>
                <th>End</th>
                <th>Client</th>
                <th>Project</th>
                <th>Task Name</th>
                <th>Process</th>
                <th>ISBN / Book</th>
                <th>A.Page</th>
                <th>Pages</th>
                <th>Break Time</th>
                <th>Working Time</th>
                <th>Status</th>
              </tr>
            </thead>
            <tbody>
              {logs.length === 0 ? (
                <tr>
                  <td colSpan={13} className="ww-table-empty">
                    No time logs found.
                  </td>
                </tr>
              ) : logs.map(log => (
                <tr key={log.id}>
                  <td>{fmtDate(log.logDate)}</td>
                  <td className="ww-td-mono">{formatTime(log.startTime || log.manualCheckIn)}</td>
                  <td className="ww-td-mono">{formatTime(log.endTime || log.manualCheckOut)}</td>
                  <td>{log.clientName || '-'}</td>
                  <td>{log.projectName || '-'}</td>
                  <td>{log.workflowName || '-'}</td>
                  <td>{log.processName || '-'}</td>
                  <td>{log.isbnTitle || '-'}</td>
                  <td>
                    {(() => {
                      const str = log.assignedPagesStr;
                      const num = log.assignedPages;
                      const total = log.totalPages;
                      if (!str && num == null) return '-';
                      // "all pages" when str says so, or assigned equals total
                      const isAll = (str && str.toLowerCase().includes('all'))
                        || (num != null && total != null && num === total);
                      if (isAll) return `All Page (${total ?? num})`;
                      return str || num;
                    })()}
                  </td>
                  <td className="ww-td-center">
                    {log.pagesCompleted ?? '0'}
                  </td>
                  <td className="ww-td-mono">
                    {log.breakSeconds
                      ? fmt(log.breakSeconds)
                      : '-'}
                  </td>
                  <td className="ww-td-mono">
                    {log.workingSeconds != null
                      ? fmt(log.workingSeconds)
                      : '-'}
                  </td>
                  <td>
                    <span className={`ww-status-chip ${chipClass(log.status)}`}>
                      {log.status}
                    </span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

      </div>
    </div>
  );
}

























































































