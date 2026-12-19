import React, {
  useState, useMemo, useEffect, useLayoutEffect, useRef, useCallback
} from 'react';
import './Attendance.css';

import { apiCall, getCurrentUser } from '../../utils/api';

// ── Constants ─────────────────────────────────────────────────────
const STATUS = {
  P: { code: 'P', label: 'Present', short: 'P', color: '#16a34a' },
  A: { code: 'A', label: 'Absent', short: 'A', color: '#dc2626' },
  H: { code: 'H', label: 'Half Day', short: 'H', color: '#d97706' },
  PH: { code: 'PH', label: 'Paid Holiday', short: 'PH', color: '#7c3aed' },
  WO: { code: 'WO', label: 'Week Off (Sun)', short: 'WO', color: '#64748b' },
  '-': { code: '-', label: 'Not Applicable', short: '-', color: '#cbd5e0' },
};

const CATEGORIES = [
  'Management', 'Admin', 'Vendor Management',
  'Senior Operator', 'Operator', 'Coordinator',
  'Employee', 'Team Leader', 'Manager',
];

const MONTHS = [
  'January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December',
];

const CURRENT_YEAR = new Date().getFullYear();
const CURRENT_MONTH = new Date().getMonth();
const DOW_NAMES = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];

const formatUserCode = (code) => {
  if (!code) return '—';
  return code.replace(/^ADT-/i, '');
};

const getNumericId = (userCode) => {
  if (!userCode) return Infinity;
  const match = userCode.match(/\d+/);
  return match ? parseInt(match[0], 10) : Infinity;
};

// ── Local helpers (no API) ────────────────────────────────────────
const getDaysInMonth = (y, m) => new Date(y, m + 1, 0).getDate();
const getDayOfWeek = (y, m, d) => new Date(y, m, d).getDay();

function buildDays(year, month) {
  const total = getDaysInMonth(year, month);
  return Array.from({ length: total }, (_, i) => {
    const d = i + 1;
    const dow = getDayOfWeek(year, month, d);
    return { day: d, dow, isSunday: dow === 0 };
  });
}

function countWorkingDays(year, month) {
  return buildDays(year, month).filter(d => !d.isSunday).length;
}

// Initialize local attendance map with PH on Sundays
function initLocalRecord(year, month, employees) {
  const days = buildDays(year, month);
  const rec = {};
  employees.forEach(emp => {
    rec[emp.id] = {};
    days.forEach(({ day, isSunday }) => {
      rec[emp.id][day] = isSunday ? 'PH' : '';
    });
  });
  return rec;
}

function computeSummary(empRecord, year, month) {
  const days = buildDays(year, month);
  let present = 0, absent = 0, half = 0, ph = 0, wo = 0;
  days.forEach(({ day, isSunday }) => {
    const s = empRecord[day] ?? (isSunday ? 'PH' : '');
    if (s === 'P') present++;
    else if (s === 'A') absent++;
    else if (s === 'H') { present += 0.5; half++; }
    else if (s === 'PH') ph++;
    else if (s === 'WO') wo++;
  });
  const workingDays = countWorkingDays(year, month);
  const totalForWages = present + ph + wo;
  return { present, absent, half, ph, wo, workingDays, totalForWages };
}

// ── Modal wrapper ─────────────────────────────────────────────────
const Modal = ({ onClose, children, wide }) => (
  <div className="att-modal-overlay" onClick={onClose}>
    <div
      className={`att-modal-box${wide ? ' att-modal-wide' : ''}`}
      onClick={e => e.stopPropagation()}
    >
      {children}
    </div>
  </div>
);

// ── Status Cell ───────────────────────────────────────────────────
const CYCLE_WEEKDAY = {
  '': 'P', P: 'A', A: 'H', H: 'PH', PH: '',
};
const CYCLE_SUNDAY = {
  '': 'PH', PH: 'WO', WO: 'P', P: 'A', A: 'H', H: 'PH',
};

const formatAttendanceTime = value => new Date(value).toLocaleString('en-IN', { timeZone:'Asia/Kolkata', hour:'2-digit', minute:'2-digit', second:'2-digit', hour12:true });
const StatusCell = ({ value, onChange, isSunday, disabled, times }) => {
  const cycle = isSunday ? CYCLE_SUNDAY : CYCLE_WEEKDAY;
  const s = STATUS[value] || STATUS['-'];
  const tooltip = value==='H' ? [s.label] : [];
  if (value==='H' && times?.checkInTime) {
    tooltip.push(`Check-in: ${formatAttendanceTime(times.checkInTime)} IST`);
    if (times.checkOutTime) tooltip.push(`Check-out: ${formatAttendanceTime(times.checkOutTime)} IST`);
  }
  return (
    <button
      className={`att-cell att-cell-${(value || 'empty').toLowerCase()}`}
      style={{ color: s.color, borderColor: s.color + '40', cursor: disabled ? 'default' : 'pointer' }}
      onClick={() => !disabled && onChange(cycle[value] ?? (isSunday ? 'PH' : ''))}
      aria-label={value ? s.label : "Not yet marked"}
      title={value==='H' ? tooltip.join("\n") : undefined}
      disabled={disabled}
    >
      {value || ''}
    </button>
  );
};

const attendanceDate = (year,month,day) => `${year}-${String(month+1).padStart(2,'0')}-${String(day).padStart(2,'0')}`;
const todayIST = () => { const parts=new Intl.DateTimeFormat('en-GB',{timeZone:'Asia/Kolkata',year:'numeric',month:'2-digit',day:'2-digit'}).formatToParts(new Date()); const get=t=>parts.find(p=>p.type===t).value; return `${get('year')}-${get('month')}-${get('day')}`; };
const istClock = value => value ? new Intl.DateTimeFormat('en-GB',{timeZone:'Asia/Kolkata',hour:'2-digit',minute:'2-digit',second:'2-digit',hourCycle:'h23'}).format(new Date(value)) : '';
const isoTime = (date,time) => time ? `${date}T${time.length===5?time+':00':time}+05:30` : null;

// Keep the existing click-to-cycle status control; a small pencil opens time correction.
const AttendanceCorrectionModal = ({target,onClose,onSaved}) => {
  const {emp,date,times}=target;
  const [action,setAction]=useState(times?.checkOutTime?'RESET_OUT':times?.checkInTime?'RESET_IN':'MANUAL');
  const [checkIn,setCheckIn]=useState(istClock(times?.checkInTime));
  const [checkOut,setCheckOut]=useState(istClock(times?.checkOutTime));
  const [reason,setReason]=useState('');
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState('');
  const submitting=useRef(false);
  const save=async e=>{
    e.preventDefault();if(submitting.current)return;
    if(!reason.trim()){setError('Enter a reason.');return;}
    if(action==='MANUAL'&&(!checkIn||(checkOut&&checkOut<checkIn))){setError('Enter valid check-in and check-out times.');return;}
    if(action!=='MANUAL'&&!window.confirm('Confirm attendance reset for '+emp.name+' on '+date+'?'))return;
    submitting.current=true;setBusy(true);setError('');
    try{
      const result=await apiCall(`/attendance/admin/correction/${emp.id}/${date}`,'POST',{
        action,reason:reason.trim(),checkIn:action==='MANUAL'?isoTime(date,checkIn):null,checkOut:action==='MANUAL'?isoTime(date,checkOut):null,
        expectedCheckIn:times?.checkInTime||null,expectedCheckOut:times?.checkOutTime||null
      });
      onSaved(result);
    }catch(err){setError(err.message||'Unable to correct attendance.');}finally{submitting.current=false;setBusy(false);}
  };
  return <Modal onClose={()=>{if(!submitting.current)onClose();}}>
    <form onSubmit={save}>
      <h2 className="att-modal-title">ATTENDANCE CORRECTION</h2>
      <p className="att-modal-sub">{emp.name} · {date} · IST</p>
      <div className="att-correction-times"><div><small>Check-in</small><strong>{times?.checkInTime?formatAttendanceTime(times.checkInTime):'—'}</strong></div><div><small>Check-out</small><strong>{times?.checkOutTime?formatAttendanceTime(times.checkOutTime):'—'}</strong></div></div>
      <div className="att-form-group"><label htmlFor="att-correct-action">Action</label><select id="att-correct-action" className="att-select" value={action} disabled={busy} onChange={e=>setAction(e.target.value)}>
        <option value="RESET_IN" disabled={!times?.checkInTime}>Reset Check-in</option><option value="RESET_OUT" disabled={!times?.checkInTime||!times?.checkOutTime}>Reset Check-out</option><option value="RESET_BOTH" disabled={!times?.checkInTime&&!times?.checkOutTime}>Reset Both</option><option value="MANUAL">Manually Correct Time</option>
      </select></div>
      {action==='RESET_IN'&&times?.checkOutTime&&<p className="att-correction-hint">Check-out will also be cleared because it requires a check-in.</p>}
      {action==='MANUAL'&&<div className="att-correction-times"><div className="att-form-group"><label htmlFor="att-correct-in">Check-in (IST)</label><input id="att-correct-in" className="att-input" type="time" step="1" required value={checkIn} disabled={busy} onChange={e=>setCheckIn(e.target.value)}/></div><div className="att-form-group"><label htmlFor="att-correct-out">Check-out (IST)</label><input id="att-correct-out" className="att-input" type="time" step="1" value={checkOut} disabled={busy} onChange={e=>setCheckOut(e.target.value)}/></div></div>}
      {date<todayIST()&&(action==='RESET_OUT'||(action==='MANUAL'&&!checkOut))&&<p className="att-correction-hint">An open past date follows the existing attendance rule (duration capped at midnight). Enter the actual checkout to correct the hours.</p>}
      <div className="att-form-group"><label htmlFor="att-correct-reason">Reason for correction</label><textarea id="att-correct-reason" className="att-input" rows={2} required maxLength={500} value={reason} disabled={busy} onChange={e=>setReason(e.target.value)}/></div>
      {error&&<p role="alert" className="att-correction-error">{error}</p>}
      <div className="att-modal-actions"><button type="button" className="att-btn-cancel" disabled={busy} onClick={onClose}>Cancel</button><button type="submit" className="att-btn-primary" disabled={busy||(action==='RESET_OUT'&&!times?.checkOutTime)}>{busy?'Saving…':action==='MANUAL'?'Save Correction':'Reset Attendance'}</button></div>
    </form>
  </Modal>;
};

// ═════════════════════════════════════════════════════════════════
// MAIN COMPONENT
// ═════════════════════════════════════════════════════════════════
const Attendance = () => {
  const [employees, setEmployees] = useState([]);
  const [attendance, setAttendance] = useState({});
  const [attendanceTimes, setAttendanceTimes] = useState({});
  const edits = useRef({});
  const requestVersion = useRef(0);
  const savingRef = useRef(false);
  const loadingRef = useRef(false);
  const [salaryDetails, setSalaryDetails] = useState({});

  const currentUser = getCurrentUser();
  const hasPermission = (perm) => currentUser?.roles?.includes('Admin') || currentUser?.permissions?.includes(perm);

  const [selYear, setSelYear] = useState(CURRENT_YEAR);
  const [selMonth, setSelMonth] = useState(CURRENT_MONTH);

  const [filterCat, setFilterCat] = useState('');
  const [filterName, setFilterName] = useState('');
  const [activeView, setActiveView] = useState('monthly');
  const [modal, setModal] = useState(null);
  const [correction,setCorrection]=useState(null);
  const isAdmin=currentUser?.roles?.includes('Admin');

  const [loading, setLoading] = useState(true);
  const [savingAttendance, setSavingAttendance] = useState(false);

  // Scroll sync refs
  const monthlyTopRef = useRef(null);
  const monthlyTableRef = useRef(null);
  const summaryTopRef = useRef(null);
  const summaryTableRef = useRef(null);
  const yearlyTableRef = useRef(null);
  const [monthlyW, setMonthlyW] = useState(0);
  const [summaryW, setSummaryW] = useState(0);

  const syncScroll = (src, tgt) => {
    if (src.current && tgt.current) {
      tgt.current.scrollLeft = src.current.scrollLeft;
    }
  };

  // ── Load monthly data from backend ───────────────────────────
  const loadMonth = useCallback(async (year, month, refresh = false) => {
    if (refresh && (savingRef.current || loadingRef.current)) return;
    const version = ++requestVersion.current;
    try {
      if (!refresh) { loadingRef.current = true; setLoading(true); }
      const data = await apiCall(
        `/attendance/monthly?year=${year}&month=${month}`);

      if (version !== requestVersion.current || (refresh && savingRef.current)) return;
      if (!refresh) setEmployees(data.employees || []);

      // Merge backend records with Sunday defaults
      const days = buildDays(year, month);
      const att = {};
      (data.employees || []).forEach(emp => {
        att[emp.id] = {};
        days.forEach(({ day, isSunday }) => {
          const backendVal = data.attendance?.[emp.id]?.[day];
          att[emp.id][day] = backendVal !== undefined
            ? backendVal
            : (isSunday ? 'PH' : '');
        });
      });
      Object.entries(edits.current).forEach(([id, values]) => {
        if (att[id]) Object.assign(att[id], values);
      });
      setAttendance(att);
      setAttendanceTimes(data.attendanceTimes || {});
      if (refresh) {
        // Only merge newly credited rows; never overwrite unsaved ordinary salary edits.
        setSalaryDetails(prev => {
          const next = {...prev};
          Object.entries(data.salaryDetails || {}).forEach(([id, detail]) => {
            if (detail.paymentAmount != null) next[id] = detail;
          });
          return next;
        });
        return;
      }

      // Salary details: keyed by employeeId
      const sal = {};
      if (data.salaryDetails) {
        Object.entries(data.salaryDetails).forEach(([empId, detail]) => {
          sal[empId] = detail;
        });
      }
      setSalaryDetails(sal);

    } catch (err) {
      console.error('Failed to load attendance:', err.message);
      if (!refresh && version === requestVersion.current) { setAttendance({}); setAttendanceTimes({}); setSalaryDetails({}); }
    } finally {
      if (!refresh && version === requestVersion.current) { loadingRef.current = false; setLoading(false); }
    }
  }, []);

  useEffect(() => {
    edits.current = {};
    loadMonth(selYear, selMonth);
    const timer = window.setInterval(() => {
      const today = new Date();
      if (selYear === today.getFullYear() && selMonth === today.getMonth()) loadMonth(selYear, selMonth, true);
    }, 30000);
    return () => { window.clearInterval(timer); ++requestVersion.current; };
  }, [selYear, selMonth, loadMonth]);

  // Measure the real table columns, rather than guessing sticky offsets from
  // nominal CSS widths. Observe header cells as well as the scroll viewport:
  // employee names, role labels, filters and fonts can change column sizes.
  useLayoutEffect(() => {
    if (loading) return;
    const el = activeView === 'monthly' ? monthlyTableRef.current
      : activeView === 'summary' ? summaryTableRef.current
        : yearlyTableRef.current;
    const table = el?.querySelector('table');
    if (!table) return;
    const count = activeView === 'summary' ? 5 : 3;
    const headers = Array.from(table.tHead?.rows[0]?.cells || []);
    const frozenHeaders = headers.slice(0, count);
    const measure = () => {
      let offset = 0;
      frozenHeaders.forEach((cell, index) => {
        table.style.setProperty(`--att-freeze-${index + 1}`, `${offset}px`);
        offset += cell.getBoundingClientRect().width;
      });
      if (activeView === 'monthly') setMonthlyW(el.scrollWidth);
      if (activeView === 'summary') setSummaryW(el.scrollWidth);
    };
    measure();
    const observer = typeof ResizeObserver === 'function'
      ? new ResizeObserver(measure) : null;
    observer?.observe(el);
    observer?.observe(table);
    headers.forEach(cell => observer?.observe(cell));
    window.addEventListener('resize', measure);
    return () => {
      observer?.disconnect();
      window.removeEventListener('resize', measure);
    };
  }, [activeView, loading, selYear, selMonth]);

  const sortedEmployees = useMemo(() => {
    return [...employees].sort((a, b) => {
      const numA = getNumericId(a.userCode);
      const numB = getNumericId(b.userCode);
      if (numA !== numB) return numA - numB;
      return (a.userCode || '').localeCompare(b.userCode || '');
    });
  }, [employees]);

  // ── Filtered employees ────────────────────────────────────────
  const filtered = useMemo(() =>
    sortedEmployees.filter(e =>
      (!filterCat || e.category === filterCat) &&
      (!filterName || e.name.toLowerCase()
        .includes(filterName.toLowerCase()))
    ), [sortedEmployees, filterCat, filterName]);

  const days = useMemo(
    () => buildDays(selYear, selMonth),
    [selYear, selMonth]
  );

  // ── Update single cell (local state only) ──────────────────────
  const updateCell = useCallback((empId, day, val) => {
    if (savingRef.current) return;
    edits.current = {...edits.current, [empId]: {...edits.current[empId], [day]: val}};
    setAttendance(prev => ({
      ...prev,
      [empId]: { ...prev[empId], [day]: val },
    }));
  }, []);

  // ── Quick mark all employees for a day (local state only) ──────
  const quickMarkDay = useCallback((day, status) => {
    if (savingRef.current) return;
    const isSunday = days.find(d => d.day === day)?.isSunday;
    const finalStatus = status === 'CLEAR' ? (isSunday ? 'PH' : '') : status;

    employees.forEach(emp => { edits.current = {...edits.current, [emp.id]: {...edits.current[emp.id], [day]: finalStatus}}; });
    setAttendance(prev => {
      const next = { ...prev };
      employees.forEach(emp => {
        next[emp.id] = { ...next[emp.id], [day]: finalStatus };
      });
      return next;
    });
  }, [employees, days]);

  const handleSaveAttendance = useCallback(async () => {
    if (savingRef.current) return;
    savingRef.current = true;
    ++requestVersion.current;
    const changes = edits.current;
    setSavingAttendance(true);
    try {
      await apiCall('/attendance/monthly/save', 'POST', {
        year: selYear,
        month: selMonth,
        attendance: changes,
      });
      if (edits.current === changes) edits.current = {};
      alert('Attendance updated successfully!');
    } catch (err) {
      console.error('Save failed:', err.message);
      alert('Failed to save attendance: ' + err.message);
    } finally {
      savingRef.current = false;
      setSavingAttendance(false);
    }
  }, [selYear, selMonth]);

  const handleClearMonthData = useCallback(async () => {
    if (!window.confirm(`Are you sure you want to permanently clear all attendance records and salary details for ${MONTHS[selMonth]} ${selYear}? This will delete everything for this month in the database and cannot be undone.`)) {
      return;
    }

    try {
      await apiCall(`/attendance/monthly?year=${selYear}&month=${selMonth}`, 'DELETE');
      alert('Attendance month data cleared successfully!');
      edits.current = {};
      loadMonth(selYear, selMonth);
    } catch (err) {
      alert('Failed to clear month data: ' + err.message);
    }
  }, [selYear, selMonth, loadMonth]);

  // ── Salary detail helpers ─────────────────────────────────────
  const getSalaryDetail = (empId, field, fallback = '') => {
    const detail = salaryDetails[empId];
    const val = detail?.[field];
    if (val === undefined || val === null || val === '') return fallback;
    return val;
  };

  const updateSalaryDetail = useCallback(async (empId, field, val) => {
    if (salaryDetails[empId]?.salaryStatus === 'credited' && field !== 'isHidden') return;
    // Optimistic
    setSalaryDetails(prev => ({
      ...prev,
      [empId]: { ...prev[empId], [field]: val },
    }));

    // Persist to backend
    try {
      const emp = employees.find(e => e.id === empId);
      const payload = {
        employeeId: empId,
        year: selYear,
        month: selMonth,
        baseSalary: field === 'baseSalary'
          ? Number(val)
          : (salaryDetails[empId]?.baseSalary ?? emp?.baseSalary),
        incentive: field === 'incentive'
          ? Number(val)
          : Number(salaryDetails[empId]?.incentive ?? 0),
        advance: field === 'advance'
          ? Number(val)
          : Number(salaryDetails[empId]?.advance ?? 0),
        salaryStatus: field === 'salaryStatus'
          ? val
          : (salaryDetails[empId]?.salaryStatus ?? 'pending'),
        isHidden: field === 'isHidden'
          ? val
          : (salaryDetails[empId]?.isHidden ?? false),
      };
      await apiCall('/attendance/salary-detail', 'POST',
        salaryDetails[empId]?.salaryStatus === 'credited' && field === 'isHidden'
          ? { employeeId: empId, year: selYear, month: selMonth, isHidden: val } : payload);
    } catch (err) {
      console.error('Salary detail save failed:', err.message);
      window.alert(err.message || 'Salary detail save failed.');
      await loadMonth(selYear, selMonth);
    }
  }, [employees, salaryDetails, selYear, selMonth, loadMonth]);

  const toggleHide = useCallback(async (empId) => {
    const current = salaryDetails[empId]?.isHidden ?? false;
    await updateSalaryDetail(empId, 'isHidden', !current);
  }, [salaryDetails, updateSalaryDetail]);

  // ── Summaries ─────────────────────────────────────────────────
  const summaries = useMemo(() =>
    sortedEmployees.map(emp => ({
      emp,
      ...computeSummary(attendance[emp.id] || {}, selYear, selMonth),
    })), [sortedEmployees, attendance, selYear, selMonth]);

  const totalMonthlySalary = useMemo(() =>
    summaries.reduce((sum, s) => {
      const detail = salaryDetails[s.emp.id];
      if (detail?.paymentAmount != null) return sum + Number(detail.paymentAmount);
      const basic = Number(detail?.baseSalary ?? s.emp.baseSalary ?? 5000);
      const perDay = basic / 31;
      const net = perDay * s.totalForWages;
      const incentive = Number(detail?.incentive ?? 0);
      const advance = Number(detail?.advance ?? 0);
      return sum + net + incentive - advance;
    }, 0),
    [summaries, salaryDetails]);

  // ── Yearly summary ────────────────────────────────────────────
  const yearlySummary = useMemo(() =>
    sortedEmployees.map(emp => {
      let totalPresent = 0, totalAbsent = 0, totalWorking = 0;
      for (let m = 0; m < 12; m++) {
        const s = computeSummary(
          attendance[emp.id] || {}, selYear, m);
        totalPresent += s.present;
        totalAbsent += s.absent;
        totalWorking += s.workingDays;
      }
      return { emp, totalPresent, totalAbsent, totalWorking };
    }), [sortedEmployees, attendance, selYear]);

  const workingDaysCount = useMemo(
    () => countWorkingDays(selYear, selMonth),
    [selYear, selMonth]
  );

  // ── Add Employee Modal ────────────────────────────────────────
  const AddEmpModal = () => {
    const [form, setForm] = useState({
      name: '', category: CATEGORIES[0], salary: '5000', gpay: ''
    });
    const [saving, setSaving] = useState(false);

    const submit = async () => {
      if (!form.name.trim()) { alert('Name is required'); return; }
      setSaving(true);
      try {
        const emp = await apiCall('/attendance/employees', 'POST', {
          name: form.name.trim(),
          category: form.category,
          gpayNumber: form.gpay.trim() || null,
          baseSalary: Number(form.salary) || 5000,
        });
        setEmployees(prev => [...prev, emp]);
        setAttendance(prev => {
          const rec = initLocalRecord(selYear, selMonth, [emp]);
          return { ...prev, [emp.id]: rec[emp.id] };
        });
        setModal(null);
      } catch (e) { alert('Error: ' + e.message); }
      finally { setSaving(false); }
    };

    return (
      <Modal onClose={() => setModal(null)}>
        <h2 className="att-modal-title">Add Employee</h2>
        <div className="att-form-group">
          <label>Name <span className="att-req">*</span></label>
          <input className="att-input" placeholder="Full name"
            value={form.name}
            onChange={e => setForm(p => ({ ...p, name: e.target.value }))} />
        </div>
        <div className="att-form-group">
          <label>Category</label>
          <select className="att-select" value={form.category}
            onChange={e => setForm(p => ({ ...p, category: e.target.value }))}>
            {CATEGORIES.map(c => <option key={c}>{c}</option>)}
          </select>
        </div>
        <div className="att-form-group">
          <label>GPay Number</label>
          <input className="att-input" placeholder="GPay Number"
            value={form.gpay}
            onChange={e => setForm(p => ({ ...p, gpay: e.target.value }))} />
        </div>
        <div className="att-form-group">
          <label>Salary <span className="att-req">*</span></label>
          <div className="att-input-with-icon">
            <span className="att-input-icon">₹</span>
            <input type="number"
              className="att-input att-input-icon-padded"
              placeholder="Monthly Salary"
              value={form.salary}
              onChange={e => setForm(p =>
                ({ ...p, salary: e.target.value }))} />
          </div>
        </div>
        <div className="att-modal-actions">
          <button className="att-btn-cancel"
            onClick={() => setModal(null)}>Cancel</button>
          <button className="att-btn-primary"
            onClick={submit} disabled={saving}>
            {saving ? 'Adding...' : 'Add Employee'}
          </button>
        </div>
      </Modal>
    );
  };

  // ── Employee Detail Modal ─────────────────────────────────────
  const EmpDetailModal = ({ emp }) => {
    const s = computeSummary(
      attendance[emp.id] || {}, selYear, selMonth);
    const pct = s.workingDays > 0
      ? Math.round((s.present / s.workingDays) * 100) : 0;
    return (
      <Modal onClose={() => setModal(null)}>
        <h2 className="att-modal-title">📋 {emp.name}</h2>
        <p className="att-modal-sub">
          {emp.category} · {MONTHS[selMonth]} {selYear}
        </p>
        <div className="att-detail-grid">
          {[
            ['green', s.present, 'Present'],
            ['red', s.absent, 'Absent'],
            ['amber', s.half, 'Half Days'],
            ['purple', s.ph, 'Paid Holidays'],
            ['blue', s.workingDays, 'Working Days'],
            ['teal', s.totalForWages, 'Days for Wages'],
          ].map(([color, val, lbl]) => (
            <div key={lbl} className={`att-detail-card ${color}`}>
              <span className="att-detail-val">{val}</span>
              <span className="att-detail-lbl">{lbl}</span>
            </div>
          ))}
        </div>
        <div className="att-pct-bar-wrap">
          <div className="att-pct-label">Attendance: {pct}%</div>
          <div className="att-pct-track">
            <div className="att-pct-fill" style={{
              width: `${pct}%`,
              background: pct >= 75 ? '#16a34a'
                : pct >= 50 ? '#d97706' : '#dc2626'
            }} />
          </div>
        </div>
        <div className="att-modal-actions">
          <button className="att-btn-cancel"
            onClick={() => setModal(null)}>Close</button>
        </div>
      </Modal>
    );
  };

  // ── Edit Employee Modal ───────────────────────────────────────
  const EditEmpModal = ({ emp }) => {
    const [salary, setSalary] = useState(
      String(getSalaryDetail(emp.id, 'baseSalary', emp.baseSalary ?? 5000)));
    const [gpay, setGpay] = useState(emp.gpayNumber || '');
    const [saving, setSaving] = useState(false);

    const submit = async () => {
      setSaving(true);
      try {
        const updated = await apiCall(
          `/attendance/employees/${emp.id}`, 'PUT', {
          name: emp.name,
          category: emp.category,
          gpayNumber: gpay.trim() || null,
          baseSalary: Number(salary) || 5000,
        });
        setEmployees(prev =>
          prev.map(e => e.id === emp.id ? updated : e));
        // Also update salary detail override
        await updateSalaryDetail(emp.id, 'baseSalary', Number(salary));
        setModal(null);
      } catch (e) { alert('Error: ' + e.message); }
      finally { setSaving(false); }
    };

    return (
      <Modal onClose={() => setModal(null)}>
        <h2 className="att-modal-title">Edit Employee Details</h2>
        <div className="att-form-group">
          <label>Name</label>
          <div className="att-read-only-text" style={{ padding: '8px 12px', background: '#f3f4f6', borderRadius: '6px', color: '#374151', fontWeight: 500 }}>
            {emp.name}
          </div>
        </div>
        <div className="att-form-group">
          <label>Role</label>
          <div className="att-read-only-text" style={{ padding: '8px 12px', background: '#f3f4f6', borderRadius: '6px', color: '#374151', fontWeight: 500 }}>
            {emp.category}
          </div>
        </div>
        <div className="att-form-group">
          <label>GPay Number</label>
          <input className="att-input" placeholder="GPay Number"
            value={gpay}
            onChange={e => setGpay(e.target.value)} />
        </div>
        <div className="att-form-group">
          <label>Base Salary <span className="att-req">*</span></label>
          <div className="att-input-with-icon">
            <span className="att-input-icon">₹</span>
            <input type="number"
              className="att-input att-input-icon-padded"
              value={salary}
              onChange={e => setSalary(e.target.value)} />
          </div>
        </div>
        <div className="att-modal-actions">
          <button className="att-btn-cancel"
            onClick={() => setModal(null)}>Cancel</button>
          <button className="att-btn-primary"
            onClick={submit} disabled={saving}>
            {saving ? 'Saving...' : 'Save Changes'}
          </button>
        </div>
      </Modal>
    );
  };

  // ── Delete Confirm Modal ──────────────────────────────────────
  const DeleteConfirmModal = ({ emp }) => {
    const [deleting, setDeleting] = useState(false);
    const confirm = async () => {
      setDeleting(true);
      try {
        await apiCall(`/attendance/employees/${emp.id}`, 'DELETE');
        setEmployees(prev => prev.filter(e => e.id !== emp.id));
        setModal(null);
      } catch (e) { alert('Error: ' + e.message); }
      finally { setDeleting(false); }
    };
    return (
      <Modal onClose={() => setModal(null)}>
        <h2 className="att-modal-title">Delete Employee</h2>
        <p className="att-modal-sub" style={{
          margin: '12px 0 20px', fontSize: '0.88rem', color: '#4b5563'
        }}>
          Are you sure you want to delete <strong>{emp.name}</strong>?
          This action cannot be undone.
        </p>
        <div className="att-modal-actions" style={{ marginTop: 0 }}>
          <button className="att-btn-cancel"
            onClick={() => setModal(null)}>Cancel</button>
          <button className="att-btn-primary"
            style={{ backgroundColor: '#dc2626' }}
            onClick={confirm} disabled={deleting}>
            {deleting ? 'Deleting...' : 'Delete'}
          </button>
        </div>
      </Modal>
    );
  };

  // ── Render ────────────────────────────────────────────────────
  return (
    <div className="att-container">

      {/* ── Header ── */}
      <div className="att-page-header">
        <div className="att-page-title">
          <span className="att-page-icon">🗓️</span>
          <h2>Attendance Management</h2>
        </div>
        <div className="att-header-actions" style={{ display: 'flex', gap: '10px' }}>
          {activeView === 'monthly' && (
            <>
              {hasPermission('attendance.update') && (
                <button
                  className="att-btn-mark"
                  style={{ backgroundColor: '#dc2626', borderColor: '#b91c1c' }}
                  onClick={handleClearMonthData}
                >
                  🗑️ Clear Month Data
                </button>
              )}
              {hasPermission('attendance.update') && (
                <button
                  className="att-btn-mark"
                  onClick={handleSaveAttendance}
                  disabled={savingAttendance}
                >
                  {savingAttendance ? 'Saving...' : '💾 Update Attendance'}
                </button>
              )}
            </>
          )}
        </div>
      </div>

      {/* ── Controls ── */}
      <div className="att-controls">
        <div className="att-date-selectors">
          <select className="att-select-ctrl" value={selMonth}
            onChange={e => setSelMonth(Number(e.target.value))}>
            {MONTHS.map((m, i) => (
              <option key={m} value={i}>{m}</option>
            ))}
          </select>
          <select className="att-select-ctrl" value={selYear}
            onChange={e => setSelYear(Number(e.target.value))}>
            {[2024, 2025, 2026, 2027].map(y => (
              <option key={y} value={y}>{y}</option>
            ))}
          </select>
        </div>

        <div className="att-filters">
          <input className="att-filter-input"
            placeholder="Search employee..."
            value={filterName}
            onChange={e => setFilterName(e.target.value)} />
          <select className="att-select-ctrl" value={filterCat}
            onChange={e => setFilterCat(e.target.value)}>
            <option value="">All Roles</option>
            {CATEGORIES.map(c => (
              <option key={c} value={c}>{c}</option>
            ))}
          </select>
        </div>

        <div className="att-view-tabs">
          {[
            ['monthly', '📅 Monthly'],
            ['summary', '📊 Summary'],
            ['yearly', '📈 Yearly'],
          ].map(([v, l]) => (
            <button key={v}
              className={`att-view-tab${activeView === v ? ' active' : ''}`}
              onClick={() => setActiveView(v)}>
              {l}
            </button>
          ))}
        </div>
      </div>

      {/* ── Info bar ── */}
      <div className="att-info-bar">
        <span>📅 <strong>{MONTHS[selMonth]} {selYear}</strong></span>
        <span>⚙️ Working Days: <strong>{workingDaysCount}</strong></span>
        <span>👥 Employees: <strong>{filtered.length}</strong></span>
        <div className="att-legend">
          {Object.values(STATUS).filter(s => s.code !== '-').map(s => (
            <span key={s.code} className="att-legend-item"
              style={{ color: s.color }}>
              <span className="att-legend-dot"
                style={{ background: s.color }} />
              {s.short} = {s.label}
            </span>
          ))}
        </div>
      </div>

      {/* Loading */}
      {loading && (
        <div style={{
          padding: '40px', textAlign: 'center', color: '#888'
        }}>
          Loading attendance data...
        </div>
      )}

      {/* ══ MONTHLY VIEW ══════════════════════════════════════════ */}
      {!loading && activeView === 'monthly' && (
        <div className="att-table-card">
          <div ref={monthlyTopRef} className="att-top-scroll-wrapper"
            onScroll={() => syncScroll(monthlyTopRef, monthlyTableRef)}>
            <div style={{ width: `${monthlyW}px`, height: '1px' }} />
          </div>
          <div ref={monthlyTableRef} className="att-table-scroll"
            onScroll={() => syncScroll(monthlyTableRef, monthlyTopRef)}>
            <table className="att-table">
              <thead>
                <tr>
                  <th className="att-th-sticky att-th-sno">ID</th>
                  <th className="att-th-sticky att-th-name">Employee</th>
                  <th className="att-th-sticky att-th-cat">Role</th>
                  {days.map(({ day, dow, isSunday }) => (
                    <th key={day}
                      className={`att-th-day${isSunday ? ' att-th-sunday' : ''}`}
                      title={DOW_NAMES[dow]}>
                      <div className="att-th-day-inner">
                        <span className="att-th-day-num">{day}</span>
                        <span className="att-th-day-name">
                          {DOW_NAMES[dow].slice(0, 2)}
                        </span>
                      </div>
                    </th>
                  ))}
                  <th className="att-th-total">P</th>
                  <th className="att-th-total">A</th>
                  <th className="att-th-total">H</th>
                  <th className="att-th-total">PH</th>
                  <th className="att-th-total att-th-wages">Wages Days</th>
                </tr>

                {/* Quick mark row */}
                {hasPermission('attendance.update') && (
                  <tr className="att-mark-row">
                    <td colSpan={3} className="att-mark-label">
                      Quick Mark Day →
                    </td>
                    {days.map(({ day, isSunday }) => (
                      <td key={day}
                        className={isSunday ? 'att-sunday-col' : ''}>
                        <div className="att-quick-btns">
                          <select className="att-quick-select"
                            onChange={e => {
                              const v = e.target.value;
                              if (v) {
                                quickMarkDay(day, v);
                                e.target.value = '';
                              }
                            }}>
                            <option value="">▼</option>
                            <option value="P">Present (P)</option>
                            <option value="A">Absent (A)</option>
                            <option value="PH">Paid Holiday (PH)</option>
                            <option value="H">Half Day (H)</option>
                            <option value="CLEAR">Clear</option>
                          </select>
                        </div>
                      </td>
                    ))}
                    <td colSpan={5} />
                  </tr>
                )}
              </thead>
              <tbody>
                {filtered.map((emp, idx) => {
                  const s = computeSummary(
                    attendance[emp.id] || {}, selYear, selMonth);
                  return (
                    <tr key={emp.id} className="att-row">
                      <td className="att-td-sno">{formatUserCode(emp.userCode)}</td>
                      <td className="att-td-name col-left">
                        <button className="att-emp-name-btn"
                          onClick={() =>
                            setModal({ type: 'detail', emp })}>
                          {emp.name}
                        </button>
                      </td>
                      <td className="att-td-cat">
                        <span className={`att-cat-badge att-cat-${emp.category.toLowerCase().replace(/\s+/g, '-')
                          }`}>
                          {emp.category}
                        </span>
                      </td>
                      {days.map(({ day, isSunday }) => (
                        <td key={day}
                          className={isSunday ? 'att-sunday-col' : ''}>
                          <div className="att-correction-cell"><StatusCell
                            value={attendance[emp.id]?.[day]
                              ?? (isSunday ? 'PH' : '')}
                            times={attendanceTimes[emp.id]?.[day]}
                            onChange={val =>
                              updateCell(emp.id, day, val)}
                            isSunday={isSunday}
                            disabled={savingAttendance||!hasPermission('attendance.update')}
                          />
                          {isAdmin&&attendanceDate(selYear,selMonth,day)<=todayIST()&&<button type="button" className="att-correction-trigger" title="Correct check-in / check-out" aria-label={`Correct attendance for ${emp.name}, ${attendanceDate(selYear,selMonth,day)}`} disabled={savingAttendance} onClick={()=>{
                            if(Object.prototype.hasOwnProperty.call(edits.current[emp.id]||{},day)&&!window.confirm('This correction replaces the unsaved attendance status for this cell. Continue?'))return;
                            setCorrection({emp,day,date:attendanceDate(selYear,selMonth,day),times:attendanceTimes[emp.id]?.[day]});
                          }}>✎</button>}
                          </div>
                        </td>
                      ))}
                      <td className="att-td-total att-td-p">{s.present}</td>
                      <td className="att-td-total att-td-a">{s.absent}</td>
                      <td className="att-td-total att-td-h">{s.half}</td>
                      <td className="att-td-total att-td-ph">{s.ph}</td>
                      <td className="att-td-total att-td-wages">
                        {s.totalForWages}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <div className="att-table-hint">
            💡 Click any cell to cycle: Present → Absent → Half Day → Paid Holiday → Empty.
            Click employee name for details. {isAdmin&&'Use the pencil on a cell to correct check-in or check-out.'}
          </div>
        </div>
      )}

      {/* ══ SUMMARY VIEW ══════════════════════════════════════════ */}
      {!loading && activeView === 'summary' && (
        <div className="att-table-card">
          <h3 className="att-section-title">
            <span>📊 Monthly Summary — {MONTHS[selMonth]} {selYear}</span>
            <span className="att-overall-salary">
              Total: <strong>₹{totalMonthlySalary.toLocaleString(
                'en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }
              )}</strong>
            </span>
          </h3>

          <div ref={summaryTopRef} className="att-top-scroll-wrapper"
            onScroll={() => syncScroll(summaryTopRef, summaryTableRef)}>
            <div style={{ width: `${summaryW}px`, height: '1px' }} />
          </div>

          <div ref={summaryTableRef} className="att-table-scroll"
            onScroll={() => syncScroll(summaryTableRef, summaryTopRef)}>
            <table className="att-summary-table">
              <thead>
                <tr>
                  <th className="att-sum-sticky-id">ID</th>
                  <th className="att-sum-sticky-emp">Employee</th>
                  <th className="att-sum-sticky-role">Role</th>
                  <th className="att-sum-sticky-gpay">GPay</th>
                  <th className="att-sum-sticky-salary">Base Salary (₹)</th>
                  <th>Actions</th>
                  <th>Working Days</th>
                  <th>Present</th>
                  <th>Absent</th>
                  <th>Half Days</th>
                  <th>Paid Holidays</th>
                  <th>Days for Wages</th>
                  <th>Per Day (₹)</th>
                  <th>Loss of Pay (₹)</th>
                  <th>Net Salary (₹)</th>
                  <th>Incentive (₹)</th>
                  <th>Advance (₹)</th>
                  <th>Total (₹)</th>
                  <th>Status</th>
                </tr>
              </thead>
              <tbody>
                {summaries
                  .filter(s =>
                    (!filterCat || s.emp.category === filterCat) &&
                    (!filterName || s.emp.name.toLowerCase()
                      .includes(filterName.toLowerCase())))
                  .map((s, idx) => {
                    const detail = salaryDetails[s.emp.id];
                    const basic = Number(
                      detail?.baseSalary ?? s.emp.baseSalary ?? 5000);
                    const perDay = basic / 31;
                    const lop = Number(detail?.paymentLossOfPay ?? perDay * s.absent);
                    const net = Number(detail?.paymentNetSalary ?? perDay * s.totalForWages);
                    const incVal = Number(detail?.incentive ?? 0);
                    const advVal = Number(detail?.advance ?? 0);
                    const total = Number(detail?.paymentAmount ?? net + incVal - advVal);
                    const isHidden = Boolean(detail?.isHidden);
                    const statusVal = detail?.salaryStatus ?? 'pending';

                    return (
                      <tr key={s.emp.id}
                        className="att-summary-row">
                        <td className="att-sum-sticky-id">{formatUserCode(s.emp.userCode)}</td>
                        <td className="col-left att-sum-sticky-emp">
                          {s.emp.name}
                        </td>
                        <td className="att-sum-sticky-role">
                          <span className={`att-cat-badge att-cat-${s.emp.category.toLowerCase().replace(/\s+/g, '-')
                            }`}>
                            {s.emp.category}
                          </span>
                        </td>
                        <td className="att-sum-sticky-gpay">
                          {s.emp.gpayNumber || '—'}
                        </td>
                        <td className="att-sum-sticky-salary">
                          {isHidden ? (
                            <span className="att-hidden-placeholder">—</span>
                          ) : (
                            <input type="number"
                              className="att-summary-input"
                              style={{ width: '90px' }}
                              value={detail?.baseSalary ?? s.emp.baseSalary ?? 5000}
                              placeholder="5000"
                              disabled={statusVal === 'credited' || !hasPermission('attendance.update')}
                              onChange={e =>
                                updateSalaryDetail(
                                  s.emp.id, 'baseSalary', e.target.value)} />
                          )}
                        </td>
                        <td>
                          <div className="att-actions-cell">
                            {statusVal !== 'credited' && hasPermission('attendance.update') && (
                              <button className="att-action-btn edit"
                                onClick={() =>
                                  setModal({ type: 'edit', emp: s.emp })}
                                title="Edit">✏️</button>
                            )}
                            {hasPermission('attendance.update') && (
                              <button className="att-action-btn hide"
                                onClick={() => toggleHide(s.emp.id)}
                                title={isHidden
                                  ? 'Show Base Salary and Per Day Salary' : 'Hide Base Salary and Per Day Salary'}>
                                {isHidden ? '👁️‍🗨️' : '👁️'}
                              </button>
                            )}
                          </div>
                        </td>
                        <td className="td-center">{s.workingDays}</td>
                        <td className="td-center att-text-green">
                          {s.present}
                        </td>
                        <td className="td-center att-text-red">
                          {s.absent}
                        </td>
                        <td className="td-center att-text-amber">
                          {s.half}
                        </td>
                        <td className="td-center att-text-purple">
                          {s.ph}
                        </td>
                        <td className="td-center att-text-blue">
                          <strong>{s.totalForWages}</strong>
                        </td>
                        <td className="td-center">
                          {isHidden ? <span className="att-hidden-placeholder">—</span>
                            : `₹${perDay.toFixed(2)}`}
                        </td>
                        <td className="td-center att-text-red">
                          {`₹${lop.toFixed(2)}`}
                        </td>
                        <td className="td-center att-text-green">
                          {`₹${net.toFixed(2)}`}
                        </td>
                        <td className="td-center">
                          <input type="number"
                            className="att-summary-input"
                            value={detail?.incentive ?? ''}
                            placeholder="0"
                            disabled={statusVal === 'credited' || !hasPermission('attendance.update')}
                            onChange={e =>
                              updateSalaryDetail(
                                s.emp.id, 'incentive', e.target.value)} />
                        </td>
                        <td className="td-center">
                          <input type="number"
                            className="att-summary-input"
                            value={detail?.advance ?? ''}
                            placeholder="0"
                            disabled={statusVal === 'credited' || !hasPermission('attendance.update')}
                            onChange={e =>
                              updateSalaryDetail(
                                s.emp.id, 'advance', e.target.value)} />
                        </td>
                        <td className="td-center"
                          style={{ fontWeight: 700, color: '#111827' }}
                          title={detail?.paymentAmount != null ? 'Recorded salary amount (locked)' : undefined}>
                          {`₹${total.toFixed(2)}`}
                        </td>
                        <td className="td-center">
                          <select
                            title="Record credited payments in Salary Credit"
                            className={`att-summary-select status-${statusVal}`}
                            value={statusVal}
                            disabled={statusVal === 'credited' || !hasPermission('attendance.update')}
                            onChange={e =>
                              updateSalaryDetail(
                                s.emp.id, 'salaryStatus', e.target.value)}>
                            {statusVal === 'credited' && <option value="credited">Credited</option>}
                            <option value="pending">Pending</option>
                            <option value="wip">WIP</option>
                          </select>
                        </td>
                      </tr>
                    );
                  })}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* ══ YEARLY VIEW ═══════════════════════════════════════════ */}
      {!loading && activeView === 'yearly' && (
        <div className="att-table-card">
          <h3 className="att-section-title">
            📈 Yearly Overview — {selYear}
          </h3>

          <div className="att-yearly-months">
            {MONTHS.map((m, mi) => {
              const wd = countWorkingDays(selYear, mi);
              const totalP = employees.reduce((sum, emp) => {
                const s = computeSummary(
                  attendance[emp.id] || {}, selYear, mi);
                return sum + s.present;
              }, 0);
              const avg = employees.length > 0
                ? Math.round((totalP / (wd * employees.length)) * 100) : 0;
              return (
                <div key={m}
                  className={`att-month-card${mi === selMonth ? ' current' : ''}`}
                  onClick={() => {
                    setSelMonth(mi);
                    setActiveView('monthly');
                  }}>
                  <div className="att-month-name">{m.slice(0, 3)}</div>
                  <div className="att-month-wd">{wd} days</div>
                  <div className="att-month-pct" style={{
                    color: avg >= 75 ? '#16a34a'
                      : avg >= 50 ? '#d97706' : '#dc2626'
                  }}>
                    {avg}%
                  </div>
                </div>
              );
            })}
          </div>

          <div ref={yearlyTableRef} className="att-table-scroll" style={{ marginTop: 20 }}>
            <table className="att-summary-table att-yearly-table">
              <thead>
                <tr>
                  <th>ID</th>
                  <th>Employee</th>
                  <th>Role</th>
                  <th>Total Working Days ({selYear})</th>
                  <th>Total Present</th>
                  <th>Total Absent</th>
                  <th>Annual Attendance %</th>
                </tr>
              </thead>
              <tbody>
                {yearlySummary
                  .filter(s =>
                    (!filterCat || s.emp.category === filterCat) &&
                    (!filterName || s.emp.name.toLowerCase()
                      .includes(filterName.toLowerCase())))
                  .map((s, idx) => {
                    const pct = s.totalWorking > 0
                      ? Math.round(
                        (s.totalPresent / s.totalWorking) * 100) : 0;
                    return (
                      <tr key={s.emp.id}>
                        <td>{formatUserCode(s.emp.userCode)}</td>
                        <td className="col-left">{s.emp.name}</td>
                        <td>
                          <span className={`att-cat-badge att-cat-${s.emp.category.toLowerCase().replace(/\s+/g, '-')
                            }`}>
                            {s.emp.category}
                          </span>
                        </td>
                        <td className="td-center">{s.totalWorking}</td>
                        <td className="td-center att-text-green">
                          <strong>{s.totalPresent}</strong>
                        </td>
                        <td className="td-center att-text-red">
                          {s.totalAbsent}
                        </td>
                        <td>
                          <div className="att-pct-inline">
                            <div className="att-pct-track sm">
                              <div className="att-pct-fill" style={{
                                width: `${pct}%`,
                                background: pct >= 75 ? '#16a34a'
                                  : pct >= 50 ? '#d97706'
                                    : '#dc2626'
                              }} />
                            </div>
                            <span style={{
                              color: pct >= 75 ? '#16a34a'
                                : pct >= 50 ? '#d97706' : '#dc2626',
                              fontWeight: 700
                            }}>
                              {pct}%
                            </span>
                          </div>
                        </td>
                      </tr>
                    );
                  })}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* ── Modals ── */}
      {correction&&<AttendanceCorrectionModal target={correction} onClose={()=>setCorrection(null)} onSaved={result=>{
        const {emp,day}=correction;
        const pending={...edits.current[emp.id]};delete pending[day];
        const next={...edits.current};if(Object.keys(pending).length)next[emp.id]=pending;else delete next[emp.id];edits.current=next;
        setAttendance(prev=>({...prev,[emp.id]:{...prev[emp.id],[day]:result.status}}));
        setAttendanceTimes(prev=>({...prev,[emp.id]:{...prev[emp.id],[day]:result}}));
        setCorrection(null);loadMonth(selYear,selMonth,true);
      }}/>}
      {modal === 'add' && <AddEmpModal />}
      {modal?.type === 'detail' && <EmpDetailModal emp={modal.emp} />}
      {modal?.type === 'edit' && <EditEmpModal emp={modal.emp} />}
      {modal?.type === 'delete_confirm' && (
        <DeleteConfirmModal emp={modal.emp} />
      )}
    </div>
  );
};

export default Attendance;
