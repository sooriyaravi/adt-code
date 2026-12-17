import React, { useCallback, useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import { apiCall } from '../../utils/api';

const DriveIcon = () => <svg width="23" height="23" viewBox="0 0 48 48" aria-hidden="true" focusable="false">
  <path fill="#00832d" d="M6 34 0 44h12l6-10z"/>
  <path fill="#34a853" d="M18 3 0 34l6 10L24 13z"/>
  <path fill="#ffba00" d="M18 3h12l18 31H36z"/>
  <path fill="#4285f4" d="M12 34h36l-6 10H6z"/>
  <path fill="#0066da" d="M36 34h12l-6 10z"/>
  <path fill="#ea4335" d="M18 3h12l-6 10z"/>
</svg>;

// Mirror server's URL restrictions for immediate feedback. Server remains authoritative.
export const isGoogleDriveUrl = value => {
  const text = String(value || '').trim();
  if (!text || text.length > 4096 || /[\\\u0000-\u0020\u007f-\u009f]/.test(text)) return false;
  if (!/^https:\/\/drive\.google\.com(?::443)?\//i.test(text)) return false;
  try {
    const url = new URL(text);
    return url.protocol === 'https:' && url.hostname === 'drive.google.com' && !url.username && !url.password && !url.port && url.pathname.length > 1;
  } catch { return false; }
};

const ProductionDriveLink = ({jobId, jobCode}) => {
  const path = `/jobs/${jobId}/production/work-details/drive-link`;
  const [view,setView] = useState(null);
  const [loadError,setLoadError] = useState('');
  const [retry,setRetry] = useState(0);
  const [open,setOpen] = useState(false);
  const [draft,setDraft] = useState('');
  const [busy,setBusy] = useState(false);
  const [error,setError] = useState('');
  const trigger = React.useRef(null);
  const input = React.useRef(null);
  useEffect(() => {
    let live = true;
    setLoadError('');
    apiCall(path).then(data => { if (live) setView(data); }).catch(e => { if (live) setLoadError(e.message || 'Could not load Drive link.'); });
    return () => { live = false; };
  }, [path,retry]);
  const close = useCallback(() => { if (!busy) { setOpen(false); trigger.current?.focus(); } }, [busy]);
  useEffect(() => { if (open) input.current?.focus(); }, [open]);
  const savedUrl = isGoogleDriveUrl(view?.url) ? view.url : '';
  const manage = () => { setDraft(savedUrl); setError(''); setOpen(true); };
  const save = async (remove = false) => {
    if (busy || !view?.canManage || (!remove && !isGoogleDriveUrl(draft))) return;
    if (remove && !window.confirm('Remove the saved Drive link for this job? Drive files will not be deleted.')) return;
    setBusy(true); setError('');
    try {
      const next = await apiCall(path,remove?'DELETE':'PUT',remove?null:{url:draft.trim()});
      setView(next); setOpen(false); trigger.current?.focus();
    } catch (e) { setError(e.message || 'Could not save Drive link.'); }
    finally { setBusy(false); }
  };
  const title = loadError ? 'Could not load Drive link — click to retry' : !view ? 'Loading Google Drive link' : view.canManage ? 'Manage Google Drive link' : savedUrl ? 'Open Google Drive' : 'Google Drive link not available';
  return <>
    {view && !view.canManage && savedUrl
      ? <a ref={trigger} className="prod-drive-link-icon" href={savedUrl} target="_blank" rel="noopener noreferrer" title={title} aria-label={title}><DriveIcon/></a>
      : <button ref={trigger} type="button" className="prod-drive-link-icon" title={title} aria-label={title} disabled={!loadError && (!view || !view.canManage)} onClick={loadError?()=>setRetry(n=>n+1):manage}><DriveIcon/></button>}
    {loadError && <span className="prod-drive-load-error" role="alert">{loadError}</span>}
    {open && view?.canManage && createPortal(<div className="modal-overlay prod-work-modal-overlay" onClick={close}>
      <div className="tm-modal prod-drive-link-modal" role="dialog" aria-modal="true" aria-label="Manage Google Drive link" onClick={e=>e.stopPropagation()} onKeyDown={e=>{if(e.key==='Escape'){e.stopPropagation();close();}}}>
        <div className="tm-modal-header"><h2 className="tm-modal-title">Manage Google Drive Link</h2><button type="button" className="tm-modal-close" aria-label="Close" disabled={busy} onClick={close}>✕</button></div>
        <form onSubmit={e=>{e.preventDefault();save();}}>
          <div className="tm-modal-body">
            <div className="prod-drive-job"><DriveIcon/><strong>Job ID: {jobCode || jobId}</strong></div>
            <label htmlFor="prod-drive-url">Google Drive URL</label>
            <input id="prod-drive-url" ref={input} type="url" className="tm-form-input" maxLength={4096} placeholder="https://drive.google.com/drive/folders/..." value={draft} disabled={busy} onChange={e=>{setDraft(e.target.value);setError('');}}/>
            <span className="prod-bulk-hint">Use a shared file or folder link. Employees need permission in Google Drive.</span>
            {savedUrl && <a href={savedUrl} target="_blank" rel="noopener noreferrer" className="prod-drive-open-saved">Open saved link ↗</a>}
            {error && <div className="tm-form-error" role="alert">{error}</div>}
          </div>
          <div className="tm-modal-footer">
            {savedUrl && <button type="button" className="btn-cancel prod-drive-remove" disabled={busy} onClick={()=>save(true)}>Remove Link</button>}
            <button type="button" className="btn-cancel" disabled={busy} onClick={close}>Cancel</button>
            <button type="submit" className="btn-create-task" disabled={busy || !isGoogleDriveUrl(draft) || draft.trim()===savedUrl}>{busy?'Saving...':'Save Link'}</button>
          </div>
        </form>
      </div>
    </div>,document.body)}
  </>;
};
export default ProductionDriveLink;
