import React, {useEffect, useRef, useState} from 'react';
import {createPortal} from 'react-dom';
import {apiCall} from '../../utils/api';

// All editor values use the same explicit timezone, regardless of the browser or server timezone.
export function istInput(value) {
    if (!value) return '';
    const timestamp = new Date(value).getTime();
    return Number.isFinite(timestamp) ? new Date(timestamp + 330*60000).toISOString().slice(0,19) : '';
}
export function correctedTimestamp(input, original) {
    if (input === istInput(original)) return original;
    return input ? `${input.length===16 ? input+':00' : input}+05:30` : null;
}
export function correctionPayload(original, draft, reason, clearKnownRanges) {
    const attendance = draft.attendance && original.attendanceEditable &&
        (draft.attendance.checkIn!==istInput(original.attendance.checkIn) || draft.attendance.checkOut!==istInput(original.attendance.checkOut))
        ? {checkIn:correctedTimestamp(draft.attendance.checkIn,original.attendance.checkIn),checkOut:correctedTimestamp(draft.attendance.checkOut,original.attendance.checkOut)} : null;
    const sessions = draft.sessions.filter(s=>{
        const old=original.sessions.find(o=>o.id===s.id);
        return s.start!==istInput(old.start)||s.end!==istInput(old.end)||s.pages!==String(old.pages)||s.breaks.some(b=>{
            const prev=old.breaks.find(o=>o.id===b.id);
            return b.start!==istInput(prev.start)||b.end!==istInput(prev.end);
        });
    }).map(s=>{
        const old=original.sessions.find(o=>o.id===s.id);
        if(!/^\d+$/.test(s.pages)||!Number.isSafeInteger(Number(s.pages))||Number(s.pages)>2147483647) throw new Error('Enter a valid non-negative whole page count.');
        return {id:s.id,start:correctedTimestamp(s.start,old.start),end:correctedTimestamp(s.end,old.end),pages:Number(s.pages),breaks:s.breaks.map(b=>{
            const prev=old.breaks.find(o=>o.id===b.id);
            return {id:b.id,start:correctedTimestamp(b.start,prev.start),end:correctedTimestamp(b.end,prev.end)};
        })};
    });
    return {version:original.version,reason:reason.trim(),attendance,sessions,clearKnownRanges};
}
export function makeCorrectionDraft(day) {
    return {attendance:day.attendance?{checkIn:istInput(day.attendance.checkIn),checkOut:istInput(day.attendance.checkOut)}:null,
        sessions:day.sessions.map(s=>({...s,start:istInput(s.start),end:istInput(s.end),pages:String(s.pages),breaks:s.breaks.map(b=>({...b,start:istInput(b.start),end:istInput(b.end)}))}))};
}
const spanSeconds=(start,end)=>start&&end?Math.round((Date.parse(end+'+05:30')-Date.parse(start+'+05:30'))/1000):NaN;
function duration(seconds) {
    if(!Number.isFinite(seconds)||seconds<0)return 'Invalid time';
    return `${Math.floor(seconds/3600)}h ${String(Math.floor(seconds%3600/60)).padStart(2,'0')}m ${String(seconds%60).padStart(2,'0')}s`;
}
function TimeField({label,value,onChange,disabled}) {
    return <label className="tl-correction-field"><span>{label}</span><input type="datetime-local" step="1" value={value} onChange={e=>onChange(e.target.value)} disabled={disabled}/></label>;
}
export default function TimeLogCorrection({record,onClose,onSaved}) {
    const [original,setOriginal]=useState(null), [draft,setDraft]=useState(null), [tab,setTab]=useState('attendance');
    const [reason,setReason]=useState(''),[clearKnownRanges,setClearKnownRanges]=useState(false),[busy,setBusy]=useState(false),[error,setError]=useState('');
    const [history,setHistory]=useState(null),[historyBusy,setHistoryBusy]=useState(false),[reload,setReload]=useState(0);
    const saving=useRef(false);
    const endpoint=`/workwise/admin/corrections/${encodeURIComponent(record.userId)}/${encodeURIComponent(record.date)}`;
    useEffect(()=>{
        let live=true;setOriginal(null);setDraft(null);setError('');setHistory(null);
        apiCall(endpoint).then(day=>{if(live){setOriginal(day);setDraft(makeCorrectionDraft(day));}}).catch(e=>{if(live)setError(e.message||'Could not load correction details.');});
        return ()=>{live=false;};
    },[endpoint,reload]);
    const disabled=busy||!original?.editable;
    const editAttendance=(key,value)=>setDraft(d=>({...d,attendance:{...d.attendance,[key]:value}}));
    const editSession=(id,key,value)=>setDraft(d=>({...d,sessions:d.sessions.map(s=>s.id===id?{...s,[key]:value}:s)}));
    const editBreak=(id,bid,key,value)=>setDraft(d=>({...d,sessions:d.sessions.map(s=>s.id===id?{...s,breaks:s.breaks.map(b=>b.id===bid?{...b,[key]:value}:b)}:s)}));
    const loadHistory=async()=>{if(historyBusy)return;setHistoryBusy(true);try{setHistory(await apiCall(endpoint+'/history'));}catch(e){setError(e.message);}finally{setHistoryBusy(false);}};
    const close=()=>{if(saving.current)return;onClose();};
    const submit=async()=>{
        if(saving.current||disabled||!draft)return;
        setError('');
        let body;
        try {
            body=correctionPayload(original,draft,reason,clearKnownRanges);
            if(!body.reason)throw new Error('Enter a reason for this correction.');
            if(!body.attendance&&!body.sessions.length)throw new Error('No changes to save.');
        }catch(e){setError(e.message);return;}
        saving.current=true;setBusy(true);
        try {await apiCall(endpoint,'PUT',body);onSaved();}
        catch(e){setError(e.message||'Correction failed. Reload to confirm the current state before retrying.');}
        finally{saving.current=false;setBusy(false);}
    };
    return createPortal(<div className="tl-correction-overlay" onKeyDown={e=>{if(e.key==='Escape')close();}}>
        <section className="tl-correction-modal" role="dialog" aria-modal="true" aria-labelledby="tl-correction-title">
            <header className="tl-correction-header"><h2 id="tl-correction-title">Edit Time Log</h2><button type="button" autoFocus aria-label="Close" disabled={busy} onClick={close}>×</button></header>
            <div className="tl-correction-body">
                <div className="tl-correction-identity"><strong>{record.employee}</strong><span>{record.date}</span><span>All times: IST (UTC+05:30)</span></div>
                {error&&<p className="tl-correction-error" role="alert">{error}</p>}
                {!original&&!error&&<p role="status">Loading individual records…</p>}
                {draft&&<>
                    {!original.editable&&<p className="tl-correction-note">This day has an active or unfinished timer/break, or no editable record. Stop the timer before making corrections.</p>}
                    <nav className="tl-correction-tabs" aria-label="Correction section">
                        {[['attendance','Attendance'],['breaks','Break / Lunch'],['sessions','Task Sessions'],['history','History']].map(([key,label])=><button type="button" key={key} aria-pressed={tab===key} className={tab===key?'active':''} onClick={()=>{setTab(key);if(key==='history'&&history===null)loadHistory();}}>{label}</button>)}
                    </nav>
                    {tab==='attendance'&&(draft.attendance?<>
                        {!original.attendanceEditable&&<p className="tl-correction-note">Attendance is open today. Existing live attendance must finish first.</p>}
                        <div className="tl-correction-grid">
                            <TimeField label="Check In" value={draft.attendance.checkIn} disabled={disabled||!original.attendanceEditable} onChange={v=>editAttendance('checkIn',v)}/>
                            <TimeField label="Check Out" value={draft.attendance.checkOut} disabled={disabled||!original.attendanceEditable} onChange={v=>editAttendance('checkOut',v)}/>
                        </div>
                        <p className="tl-correction-total">Shift duration: <strong>{duration(spanSeconds(draft.attendance.checkIn,draft.attendance.checkOut))}</strong></p>
                    </>:<p>No linked Attendance record exists for this day. Session corrections remain separate; no attendance record is invented.</p>)}
                    {tab==='breaks'&&<>
                        {!draft.sessions.some(s=>s.breaks.length)&&<p>No break or lunch records for this day.</p>}
                        {draft.sessions.filter(s=>s.breaks.length).map(s=><article className="tl-correction-session" key={s.id}><strong>{s.title}</strong><small>{s.start.replace('T',' ')} — {s.end.replace('T',' ')}</small>
                            {s.breaks.map(b=><div className="tl-correction-break" key={b.id}><strong>{b.reason}</strong><div className="tl-correction-grid">
                                <TimeField label="Start" value={b.start} onChange={v=>editBreak(s.id,b.id,'start',v)} disabled={disabled}/>
                                <TimeField label="End" value={b.end} onChange={v=>editBreak(s.id,b.id,'end',v)} disabled={disabled}/>
                            </div><span>Duration: {duration(spanSeconds(b.start,b.end))}</span></div>)}
                        </article>)}
                    </>}
                    {tab==='sessions'&&<>
                        {!draft.sessions.length&&<p>No task sessions recorded.</p>}
                        {draft.sessions.map(s=>{const elapsed=spanSeconds(s.start,s.end),breakTime=s.breaks.reduce((n,b)=>n+spanSeconds(b.start,b.end),0);return <article className="tl-correction-session" key={s.id}>
                            <div className="tl-correction-session-heading"><strong>{s.title}</strong><span className="status-badge">{s.status}</span></div>
                            <div className="tl-correction-grid"><TimeField label="Session Start" value={s.start} onChange={v=>editSession(s.id,'start',v)} disabled={disabled}/><TimeField label="Session End" value={s.end} onChange={v=>editSession(s.id,'end',v)} disabled={disabled}/></div>
                            <label className="tl-correction-field"><span>Pages Completed (this session)</span><input type="number" min="0" step="1" value={s.pages} disabled={disabled||!s.taskId||s.assignmentCompleted==null} onChange={e=>editSession(s.id,'pages',e.target.value)}/></label>
                            {s.assignmentCompleted!=null&&<p className="tl-correction-note">Assignment total before correction: {s.assignmentCompleted}{s.assignedPages!=null?` / ${s.assignedPages}`:''} pages.{s.knownPageRange?' Exact completed range recorded.':''}</p>}
                            <div className="tl-correction-total">Elapsed: {duration(elapsed)} · Break/Lunch: {duration(breakTime)} · <strong>Net work: {duration(elapsed-breakTime)}</strong></div>
                        </article>;})}
                    </>}
                    {tab==='history'&&<div className="tl-correction-history">
                        {historyBusy?<p>Loading correction history…</p>:!history?.length?<p>No corrections recorded.</p>:history.map(h=><article className="tl-correction-session" key={h.id}><strong>{istInput(h.corrected_at).replace('T',' ')} IST</strong><p>{h.reason}</p><small>Corrected by: {h.corrected_by}</small><details><summary>Original and corrected values</summary><div className="tl-correction-grid"><pre>{JSON.stringify(JSON.parse(h.before_values),null,2)}</pre><pre>{JSON.stringify(JSON.parse(h.after_values),null,2)}</pre></div></details></article>)}
                    </div>}
                    {tab!=='history'&&<><label className="tl-correction-field"><span>Reason for correction *</span><textarea rows="2" maxLength="2000" value={reason} onChange={e=>setReason(e.target.value)} disabled={disabled}/></label>
                    <label className="tl-correction-confirm"><input type="checkbox" checked={clearKnownRanges} onChange={e=>setClearKnownRanges(e.target.checked)} disabled={disabled}/> If a page reduction invalidates exact page ranges, clear the active range and retain the original in correction history.</label>
                    <p className="tl-correction-note">Changes across all tabs are saved together. Running timers and task identities cannot be changed.</p></>}
                </>}
            </div>
            <footer className="tl-correction-footer"><button type="button" className="tl-correction-cancel" disabled={busy} onClick={close}>Cancel</button><button type="button" className="tl-correction-cancel" disabled={busy||historyBusy} onClick={()=>{setReason('');setClearKnownRanges(false);setReload(n=>n+1);}}>Reload</button><button type="button" className="tl-correction-save" disabled={disabled||!reason.trim()} onClick={submit}>{busy?'Saving…':'Save Changes'}</button></footer>
        </section></div>,document.body);
}
