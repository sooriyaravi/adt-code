import React, {useEffect,useRef,useState} from 'react';
import {apiCall,getCurrentUser} from '../../utils/api';
import './SalaryCredit.css';

// Account values are write-only; reopen/edit requires re-entering the account number.
export default function PayrollBankDetails(props) {
  if (!getCurrentUser()?.roles?.includes('Admin')) return null;
  return <PayrollBankDetailsAdmin {...props}/>;
}
function PayrollBankDetailsAdmin({userId,employeeId,name,onClose,onSaved}) {
  const [original,setOriginal]=useState(null),[form,setForm]=useState(null),[error,setError]=useState(''),[busy,setBusy]=useState(false);
  const lock=useRef(false);
  useEffect(()=>{let alive=true;setOriginal(null);setForm(null);setError('');
    apiCall(`/payroll-bank/${userId?'user/'+userId:'employee/'+employeeId}`).then(r=>{if(!alive)return;setOriginal(r);setForm({holderName:r.holderName||name||'',bankName:r.bankName||'',accountNumber:'',confirmAccountNumber:'',ifsc:r.ifsc||'',accountType:r.accountType||'SAVINGS',reviewed:false,expectedVersion:r.version||null});}).catch(e=>{if(alive)setError(e.message);});
    return()=>{alive=false;};},[userId,employeeId,name]);
  const update=(field,value)=>setForm(f=>({...f,[field]:value,...(field==='reviewed'?{}:{reviewed:false})}));
  async function save(e){e.preventDefault();if(lock.current||!form||!original)return;setError('');
    if(!/^\d{6,34}$/.test(form.accountNumber)||form.accountNumber!==form.confirmAccountNumber||!(/^[A-Z]{4}0[A-Z0-9]{6}$/.test(form.ifsc))){setError('Check the account number, confirmation and IFSC.');return;}
    lock.current=true;setBusy(true);
    try{await apiCall(`/payroll-bank/employee/${original.employeeId}`,'PUT',form);setForm(null);onSaved?.();onClose();}catch(e){setError(e.message||'Could not save bank details. Reopen before retrying if the request timed out.');}finally{lock.current=false;setBusy(false);}
  }
  return <div className="sc-page sc-bank-details"><h3>Bank Details — {name}</h3><p>Account numbers are encrypted on the server and never returned. Enter new details only in the authorized company application. Manual review is not bank verification.</p>
    {error&&<div className="sc-error" role="alert">{error}</div>}
    {!form&&!error&&<p>Loading bank details...</p>}
    {form&&<form className="sc-payment-form" onSubmit={save} autoComplete="off">
      {original.last4&&<div className="sc-note">Existing account: {original.bankName} •••• {original.last4} · {original.reviewed?'Reviewed':'Not reviewed'}. Re-enter the full account number to update.</div>}
      <label>Account holder name<input required maxLength={150} disabled={busy} value={form.holderName} onChange={e=>update('holderName',e.target.value)}/></label>
      <label>Bank name<input required maxLength={100} disabled={busy} value={form.bankName} onChange={e=>update('bankName',e.target.value)} placeholder="Indian Bank / other bank"/></label>
      <label>Account number<input required type="password" inputMode="numeric" autoComplete="new-password" minLength={6} maxLength={34} pattern="[0-9]{6,34}" disabled={busy} value={form.accountNumber} onChange={e=>update('accountNumber',e.target.value)}/></label>
      <label>Confirm account number<input required type="password" inputMode="numeric" autoComplete="new-password" minLength={6} maxLength={34} pattern="[0-9]{6,34}" disabled={busy} value={form.confirmAccountNumber} onChange={e=>update('confirmAccountNumber',e.target.value)}/></label>
      <label>IFSC<input required maxLength={11} minLength={11} disabled={busy} value={form.ifsc} onChange={e=>update('ifsc',e.target.value.toUpperCase())}/></label>
      <label>Account type<select disabled={busy} value={form.accountType} onChange={e=>update('accountType',e.target.value)}><option value="SAVINGS">Savings</option><option value="CURRENT">Current</option></select></label>
      <label className="sc-confirm"><input type="checkbox" disabled={busy} checked={form.reviewed} onChange={e=>update('reviewed',e.target.checked)}/> I manually reviewed these details against an authorized employee bank document.</label>
      <div className="sc-actions"><button type="button" disabled={busy} onClick={onClose}>Cancel</button><button className="sc-record" disabled={busy}>{busy?'Saving...':'Save Bank Details'}</button></div>
    </form>}{!form&&<button disabled={busy} onClick={onClose}>Close</button>}
  </div>;
}
