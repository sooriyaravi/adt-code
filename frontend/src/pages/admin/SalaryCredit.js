import React, { useCallback, useEffect, useRef, useState } from 'react';
import { apiCall, getCurrentUser } from '../../utils/api';
import './SalaryCredit.css';
import PayrollTestTransfers from './PayrollTestTransfers';

const money = value => value == null ? '-' : Number(value).toLocaleString('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: 2 });
const todayIST = () => {
  const parts = new Intl.DateTimeFormat('en-GB', {timeZone:'Asia/Kolkata', year:'numeric', month:'2-digit', day:'2-digit'}).formatToParts(new Date());
  const p = Object.fromEntries(parts.map(x => [x.type, x.value]));
  return `${p.year}-${p.month}-${p.day}`;
};
const previousMonth = () => {
  const [y,m] = todayIST().split('-').map(Number);
  return `${m === 1 ? y-1 : y}-${String(m === 1 ? 12 : m-1).padStart(2,'0')}`;
};
const isPending = row => ['PENDING','WIP'].includes(row.status);
const methodLabel = method => ({GPAY:'GPay', BANK_TRANSFER:'Bank transfer', CASH:'Cash'}[method] || '-');
const statusLabel = status => ({CREDITED:'CREDITED', LEGACY_CREDITED:'CREDITED (LEGACY)', WIP:'WIP', PENDING:'PENDING'}[status] || status);
// Prevent text entered by users from becoming spreadsheet formulas.
const csvCell = (v, numeric = false) => {
  let s = String(v ?? '');
  if (!numeric && /^[\s\u0000-\u001f]*[=+\-@]/.test(s)) s = "'" + s;
  return '"' + s.replace(/"/g,'""') + '"';
};
const sumPaise = rows => rows.reduce((sum,row) => sum + Math.round(Number(row.totalSalary || 0)*100),0)/100;

export default function SalaryCredit() {
  if (!getCurrentUser()?.roles?.includes('Admin')) return null;
  return <SalaryCreditAdmin />;
}

function SalaryCreditAdmin() {
  const canRecord = true;
  const [period,setPeriod] = useState(previousMonth);
  const [tab,setTab] = useState('BANK');
  const [rows,setRows] = useState([]);
  const [loadedPeriod,setLoadedPeriod] = useState('');
  const [loading,setLoading] = useState(true);
  const [error,setError] = useState('');
  const [notice,setNotice] = useState('');
  const [search,setSearch] = useState('');
  const [filter,setFilter] = useState('ALL');
  const [form,setForm] = useState(null);
  const [saving,setSaving] = useState(false);
  const requestVersion = useRef(0);
  const submitLock = useRef(false);
  const formRef = useRef(null);
  const formOpen = !!form;
  useEffect(() => { if (formOpen) formRef.current?.scrollIntoView({block:'nearest', behavior:'smooth'}); }, [formOpen]);
  const [year,month] = period.split('-').map(Number);
  const validPeriod = /^\d{4}-\d{2}$/.test(period) && year >= 2000 && month >= 1 && month <= 12 && period <= todayIST().slice(0,7);
  const ready = !loading && loadedPeriod === period;
  const load = useCallback(async (value) => {
    const version = ++requestVersion.current;
    setLoading(true); setLoadedPeriod(''); setError('');
    const [y,m] = value.split('-').map(Number);
    try {
      const data = await apiCall(`/salary-credit?year=${y}&month=${m-1}`);
      if (version === requestVersion.current) {setRows(data || []); setLoadedPeriod(value);}
    } catch (e) {
      if (version === requestVersion.current) {setRows([]); setError(e.message || 'Could not load salary records.');}
    } finally {if (version === requestVersion.current) setLoading(false);}
  }, []);
  useEffect(() => {
    setForm(null); setNotice('');
    if (validPeriod) load(period); else {setRows([]); setLoadedPeriod(''); setLoading(false);}
    return () => { requestVersion.current++; };
  }, [period, validPeriod, load]);
  const credited = rows.filter(r => r.status==='CREDITED');
  const legacy = rows.filter(r => r.status==='LEGACY_CREDITED');
  const pending = rows.filter(isPending);
  const payable = pending.filter(r=>Number(r.totalSalary)>0);
  const pendingAmount = sumPaise(payable);
  const creditedAmount = sumPaise(credited);
  const shown = rows.filter(r => (filter==='ALL' || (filter==='PENDING' ? isPending(r) : r.status===filter)) &&
    `${r.userCode || ''} ${r.name || ''} ${r.category || ''}`.toLowerCase().includes(search.toLowerCase().trim()));
  function exportReport() {
    if (!ready) return;
    const headings=['Employee ID','Employee Name','Role','GPay','Base Salary','Loss of Pay','Net Salary','Incentive','Advance','Total Salary (legacy estimated)','Status','Payment Method','Credited Date','Transaction ID','Recorded By','Recorded At'];
    const lines=rows.map(r=>[r.userCode,r.name,r.category,r.gpayNumber,r.baseSalary,r.lossOfPay,r.netSalary,r.incentive,r.advance,r.totalSalary,statusLabel(r.status),methodLabel(r.paymentMethod),r.creditedDate,r.transactionId,r.recordedBy,r.recordedAt].map((v,i)=>csvCell(v,i>=4&&i<=9)).join(','));
    const url=URL.createObjectURL(new Blob(['\ufeff'+[headings.map(v=>csvCell(v)).join(','),...lines].join('\r\n')],{type:'text/csv;charset=utf-8;'}));
    const a=document.createElement('a'); a.href=url; a.download=`Salary_Credit_${period}.csv`; document.body.appendChild(a); a.click(); a.remove(); setTimeout(()=>URL.revokeObjectURL(url),1000);
  }
  const openRecord = row => {setError('');setNotice('');setForm({row,method:'BANK_TRANSFER',date:todayIST(),reference:'',confirmed:false});};
  const updateForm = patch => setForm(prev=>({...prev,...patch}));
  async function recordPayment(e) {
    e.preventDefault();
    if (!canRecord || !ready || !form?.confirmed || submitLock.current) return;
    submitLock.current=true; setSaving(true); setError(''); setNotice('');
    let failure='';
    try {
      await apiCall('/salary-credit','POST',{employeeId:form.row.employeeId,year,month:month-1,expectedAmount:form.row.totalSalary,
        paymentMethod:form.method,creditedDate:form.date,transactionId:form.reference.trim(),confirmed:true});
      setNotice(`Payment recorded for ${form.row.name}. No money was transferred by Workwise.`);
    } catch (e) {
      failure=`${e.message || 'Could not confirm payment record.'} Check the refreshed records and actual bank payment before retrying. Do not transfer money again.`;
    } finally {
      setForm(null); await load(period); if (failure) setError(failure);
      submitLock.current=false;setSaving(false);
    }
  }
  return <section className="sc-page">
    <header className="sc-header"><div><h2>SALARY CREDIT</h2><p>Monthly payroll · Bank transfer preparation and real payment history</p></div><div className="sc-actions">
      <button onClick={()=>load(period)} disabled={!validPeriod||loading||saving||!!form}>Refresh</button>
      <button onClick={exportReport} disabled={!ready||saving||!!form}>Download Real Payment Report (CSV)</button>
    </div></header>
    <div className="sc-actions"><button className={tab==='BANK'?'sc-record':''} disabled={saving||!!form} onClick={()=>setTab('BANK')}>Bank Transfer (Test)</button><button className={tab==='HISTORY'?'sc-record':''} disabled={saving||!!form} onClick={()=>setTab('HISTORY')}>Real Payment Records</button></div><div className="sc-note">Live bank transfers are disabled. Test batches never change real payment history or Attendance. Use Real Payment Records only after an actual external payment.</div>
    <div className="sc-controls"><label>Salary Month <input type="month" value={period} min="2000-01" max={todayIST().slice(0,7)} disabled={saving||!!form} onChange={e=>setPeriod(e.target.value)}/></label>
      {tab==='HISTORY'&&<><label>Search <input value={search} placeholder="Employee ID / Name / Role" onChange={e=>setSearch(e.target.value)}/></label>
      <label>Status <select value={filter} onChange={e=>setFilter(e.target.value)}><option value="ALL">All</option><option value="PENDING">Pending / WIP</option><option value="CREDITED">Credited</option><option value="LEGACY_CREDITED">Legacy credited</option></select></label></>}</div>
    {error && <div className="sc-error" role="alert">{error}</div>}
    {notice && <div className="sc-success" role="status">{notice}</div>}
    {!validPeriod && <div className="sc-note">Select a valid current or past salary month.</div>}
    {loading && <p role="status">Loading salary records...</p>}
    {tab==='BANK'&&<PayrollTestTransfers key={period} period={period} rows={rows} ready={ready} onRefresh={()=>load(period)}/>}
    {ready && tab==='HISTORY' && <>
      <div className="sc-totals">
        <div><span>Total (known + pending)</span><strong>{money(pendingAmount+creditedAmount)}</strong><small>{payable.length+credited.length} payable / recorded</small></div>
        <div><span>Credited (recorded)</span><strong className="sc-green">{money(creditedAmount)}</strong><small>{credited.length} employees</small></div>
        <div><span>Pending payable</span><strong className="sc-amber">{money(pendingAmount)}</strong><small>{payable.length} employees</small></div>
        <div><span>Legacy credited</span><strong>{legacy.length}</strong><small>Actual amounts unverified</small></div>
      </div>
      {legacy.length>0 && <div className="sc-note">Legacy credited rows retain the existing Attendance status. Their calculated amounts are estimates, not confirmed payments, and are excluded from the totals above. Do not pay these rows again without reconciliation.</div>}
      <div className="sc-scroll"><table className="sc-table"><thead><tr>{['Employee ID','Employee Name','Role','Payable / Paid Salary','Payment Method','Credited Date','Transaction ID','Status','Action'].map(h=><th key={h}>{h}</th>)}</tr></thead><tbody>
        {shown.map(r=><tr key={r.employeeId}><td>{r.userCode?.replace(/^ADT-/i,'')||'-'}</td><td>{r.name}</td><td className="sc-role">{r.category||'-'}</td><td className="sc-total-cell">{money(r.totalSalary)}{r.status==='LEGACY_CREDITED'&&<small>Estimate</small>}</td>
          <td>{methodLabel(r.paymentMethod)}</td><td>{r.creditedDate||'-'}</td><td>{r.transactionId||'-'}</td><td><span className={`sc-status sc-${r.status.toLowerCase()}`}>{statusLabel(r.status)}</span></td>
          <td>{isPending(r)&&canRecord&&Number(r.totalSalary)>0?<button className="sc-record" disabled={saving||!!form} onClick={()=>openRecord(r)}>Mark as Credited</button>:r.status==='CREDITED'?<span title={`Recorded by ${r.recordedBy} at ${r.recordedAt}`}>Recorded 🔒</span>:isPending(r)&&Number(r.totalSalary)<=0?'Review amount':'-'}</td></tr>)}
        {!shown.length&&<tr><td colSpan={9}>No matching salary records.</td></tr>}
      </tbody></table></div>
    </>}
    {form && <form ref={formRef} className="sc-payment-form" onSubmit={recordPayment}>
      <h3>Record completed payment</h3><p>{form.row.name} · {period} · <strong>{money(form.row.totalSalary)}</strong></p>
      <p>Only confirm if this exact amount has already been paid outside Workwise.</p>
      <label>Payment method <select value={form.method} disabled={saving} onChange={e=>updateForm({method:e.target.value,confirmed:false})}><option value="GPAY">GPay</option><option value="BANK_TRANSFER">Bank transfer</option><option value="CASH">Cash</option></select></label>
      <label>Actual credited date <input required type="date" min={`${period}-01`} max={todayIST()} value={form.date} disabled={saving} onChange={e=>updateForm({date:e.target.value,confirmed:false})}/></label>
      <label>Transaction reference {form.method==='CASH'?'(optional)':'(required)'} <input maxLength={150} required={form.method!=='CASH'} value={form.reference} disabled={saving} onChange={e=>updateForm({reference:e.target.value,confirmed:false})}/></label>
      <label className="sc-confirm"><input type="checkbox" required checked={form.confirmed} disabled={saving} onChange={e=>updateForm({confirmed:e.target.checked})}/> I confirm this payment has already been completed externally and the amount/date are correct.</label>
      <div className="sc-actions"><button type="button" disabled={saving} onClick={()=>setForm(null)}>Cancel</button><button className="sc-record" type="submit" disabled={saving||!form.confirmed||(form.method!=='CASH'&&!form.reference.trim())}>{saving?'Recording...':'Confirm and Record'}</button></div>
    </form>}
  </section>;
}
