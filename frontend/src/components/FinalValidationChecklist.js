import React, { useState } from 'react';
import { createPortal } from 'react-dom';
import { apiCall } from '../utils/api';
import { downloadReport } from '../utils/downloadReport';
import '../pages/admin/TaskManagement.css';
import '../pages/admin/Production.css';

export default function FinalValidationChecklist({jobId,jobCode,clientName,projectName,view,onUpdate,onClose,onRetry,loadError}) {
  const [busy,setBusy]=useState(false),[error,setError]=useState('');
  const save=async(entry,mask,approve)=>{if(busy)return;setBusy(true);setError('');try{const next=await apiCall(`/validation-checklists/${jobId}`,'PUT',{assignmentId:entry.assignmentId,checkedMask:mask,approve,templateVersion:view.templateVersion});onUpdate(next);}catch(e){setError(e.message);}finally{setBusy(false);}};
  const download=async()=>{if(busy)return;setBusy(true);setError('');try{const result=await apiCall(`/validation-checklists/${jobId}/report`);downloadReport(result);}catch(e){setError(e.message||'Could not download the checklist.');}finally{setBusy(false);}};
  const total=view?.items.length||0,fullMask=(1<<total)-1;
  return createPortal(<div className="modal-overlay" onClick={()=>!busy&&onClose()}><div className="tm-modal prod-validation-modal prod-validation-review-modal" role="dialog" aria-modal="true" aria-label="Final Validation Checklist" onClick={e=>e.stopPropagation()} onKeyDown={e=>{if(e.key==='Escape'&&!busy)onClose();}}>
    <div className="tm-modal-header"><div className="prod-validation-title-group"><h2 className="tm-modal-title">FINAL VALIDATION CHECKLIST</h2><div className="prod-validation-title-meta"><span><b>Client:</b> {view?.clientName||clientName||'—'}</span><span><b>Project:</b> {view?.projectName||projectName||'—'}</span></div></div><button type="button" className="tm-modal-close" disabled={busy} aria-label="Close" onClick={onClose}>✕</button></div>
    <div className="tm-modal-body prod-validation-content">
      {error&&!view?.entries.length&&<p role="alert" className="error-text">{error}</p>}
      {loadError&&<div role="alert"><p className="error-text">{loadError}</p><button type="button" className="btn-cancel" onClick={onRetry}>Retry</button></div>}
      {!view&&!loadError&&<p role="status">Loading Final Checklist...</p>}
      {view&&!view.entries.length&&<p>No Valid process assignments available for your account in this job.</p>}
      {view?.entries.map(entry=>{
        const count=view.items.filter((_,i)=>Boolean(entry.checkedMask&(1<<i))).length;
        const state=entry.approved?'Approved':entry.ready?'Awaiting Approval':'Pending';
        return <section className="prod-validation-entry" key={entry.assignmentId}>
          <div className="prod-validation-file-header"><div><span className="prod-validation-field-label">Job ID</span><strong>{jobCode||'—'}</strong></div><div><span className="prod-validation-field-label">File Name</span><strong>{entry.fileName||'—'}</strong></div></div>
          <div className="prod-validation-review-body">
            <div className="prod-validation-review-meta"><div><strong className="prod-validation-employee-name">{entry.employeeName||'—'}</strong><small>{entry.processName||'Valid'}</small></div><span className={`prod-validation-state ${entry.approved?'approved':'pending'}`}>{state}</span></div>
            {!entry.ready&&!entry.approved&&<p className="prod-validation-notice">Stop Valid work in Workwise after completing all assigned pages.</p>}
            <div className="prod-validation-progress-label"><span>Checklist progress</span><strong>{count} / {total}</strong></div>
            <div className="prod-validation-progress" role="progressbar" aria-label="Checklist progress" aria-valuemin={0} aria-valuemax={total||1} aria-valuenow={count}><span style={{width:`${total?count/total*100:0}%`}}/></div>
            <div className="prod-validation-items">{view.items.map((item,i)=><label key={item} className={`prod-validation-item ${entry.checkedMask&(1<<i)?'checked':''}`}><input type="checkbox" checked={Boolean(entry.checkedMask&(1<<i))} disabled={busy||!entry.canEdit} onChange={e=>save(entry,e.target.checked?entry.checkedMask|(1<<i):entry.checkedMask&~(1<<i),false)}/><span>{item}</span></label>)}</div>
            <div className="prod-validation-actions" style={{gap:8,flexWrap:'wrap'}}>{entry.approved?<span className="prod-validation-approved">Approved{entry.approvedAt?` · ${new Date(entry.approvedAt).toLocaleString()}`:''}</span>:<button type="button" className="btn-create-task" disabled={busy||!entry.canEdit||entry.checkedMask!==fullMask} onClick={()=>save(entry,entry.checkedMask,true)}>Approve</button>}</div>
          </div>
        </section>;
      })}
    </div>
    {Boolean(view?.entries.length)&&<div className="tm-modal-footer prod-validation-download-footer">
      {error&&<span className="prod-validation-download-error" role="alert">{error}</span>}
      <button type="button" className="btn-cancel" disabled={busy} onClick={download}>Save Checklist (PDF)</button>
    </div>}
  </div></div>,document.body);
}
