// src/pages/admin/Production.js
import React, { useState, useEffect, useCallback, useLayoutEffect } from 'react';
import './Production.css';
import ProductionDriveLink from './ProductionDriveLink';
import './TaskManagement.css';
import { createPortal } from 'react-dom';
import { useLocation } from 'react-router-dom';
import { apiCall, getCurrentUser } from '../../utils/api';
import { referenceTypeOptions, referenceTypeStyle, useJobReferenceTypes } from '../../utils/jobReferenceTypes';
import productionIcon from '../../img/production.png';
import workTaskImage from '../../img/work-task-pencil.png';
import {TaskModal,mapTask} from './TaskManagement';
import {runBulkOperation,uncertainBulkError} from '../../utils/productionBulkOperation';
import {linkedTaskChoices,canEditProductionLinkedTask,linkedTaskEditPayload,linkedTaskSharedChanges,prepareLinkedProcessEdit} from '../../utils/productionLinkedTask';
import MultiSelectDropdown from '../../components/MultiSelectDropdown';
import FinalValidationChecklist from '../../components/FinalValidationChecklist';
import { downloadReport } from '../../utils/downloadReport';
import { readWorkLookup, mergeWorkProgress, mergeProgressRows, mergeProgressOriginal, sameChecklistView } from '../../utils/productionLoading';
import {loadNoteEditor,serializeNoteEditor} from '../../utils/workNoteFormatting';
import {pageLabelOptions,workPagePair} from '../../utils/productionPageLabels';
import {parseSourceImport,parseSingleSource,readSelectedPdfs,sourceImportEntry,validateSourceEntries} from '../../utils/productionSourceImport';
export {parseSourceImport} from '../../utils/productionSourceImport';
const STATUS_OPTIONS = [
  'FINISH', 'WIP', 'YTS', 'RTU', 'PENDING', 'HOLD', 'QUERY', 'REVERT'
];

const QC_STATUS_OPTIONS = [
  'FINISH', 'WIP', 'YTS', 'RTU', 'UPLOADED', 'PENDING', 'HOLD', 'QUERY', 'REVERT'
];


// ── Bulk Edit Modal (Production) ────────────────────────────────────────────
const PROD_BULK_FIELDS = [
  { key: 'processStatus', label: 'Process Status', type: 'select', options: STATUS_OPTIONS },
  { key: 'qcStatus', label: 'QC/Final Status', type: 'select', options: QC_STATUS_OPTIONS },
  { key: 'endDate', label: 'End Date', type: 'date' },
];

const BulkEditProductionModal = ({ selectedIds, selectedCount, jobs, onClose, onDone }) => {
  const [fields, setFields] = useState(() =>
    Object.fromEntries(PROD_BULK_FIELDS.map(f => [f.key, { enabled: false, value: '' }]))
  );
  const [saving, setSaving] = useState(false);

  const toggleField = key => {
    if (key === 'endDate' && (!fields.qcStatus.enabled || fields.qcStatus.value !== 'UPLOADED')) {
      return;
    }
    setFields(prev => ({ ...prev, [key]: { enabled: !prev[key].enabled, value: prev[key].enabled ? '' : prev[key].value } }));
  };

  const setValue = (key, value) =>
    setFields(prev => {
      const next = { ...prev, [key]: { ...prev[key], value } };
      if (key === 'qcStatus' && value !== 'UPLOADED') {
        next.endDate = { enabled: false, value: '' };
      }
      return next;
    });

  const activeFields = PROD_BULK_FIELDS.filter(f => fields[f.key].enabled);

  const handleApply = async () => {
    if (activeFields.length === 0) { alert('Please enable at least one field to update.'); return; }
    if (activeFields.some(f => !fields[f.key].value)) { alert('Please set a value for every enabled field.'); return; }

    const uploading=fields.qcStatus.enabled&&fields.qcStatus.value==='UPLOADED';
    const confirmed=uploading?window.confirm('Have all checklist items been completed and approved for every selected job? OK = Yes, Cancel = No (Pending).'):undefined;
    setSaving(true);
    let successCount = 0;
    let failCount = 0;
    try {
      await Promise.all(
        selectedIds.map(async jobId => {
          const job = jobs.find(j => j.id === jobId);
          const payload = {
            processStatus: fields.processStatus.enabled ? fields.processStatus.value : job?.processStatus,
            qcStatus: fields.qcStatus.enabled ? (uploading&&!confirmed?'PENDING':fields.qcStatus.value) : undefined,
            uploadConfirmed:confirmed,
            endDate: uploading&&!confirmed?null:fields.endDate.enabled ? fields.endDate.value : job?.endDate,
          };
          try {
            await apiCall(`/jobs/${jobId}/production`, 'PUT', payload);
            successCount++;
          } catch {
            failCount++;
          }
        })
      );
      if (failCount > 0) {
        alert(`Done: ${successCount} updated, ${failCount} failed.`);
      } else {
        alert(`✅ Successfully updated ${successCount} job${successCount !== 1 ? 's' : ''}.`);
      }
      await onDone();
      onClose();
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="prod-bulk-overlay" onClick={onClose}>
      <div className="prod-bulk-modal" onClick={e => e.stopPropagation()}>
        <h3 className="prod-bulk-title">✏️ Bulk Edit — {selectedCount} Job{selectedCount !== 1 ? 's' : ''}</h3>
        <p className="prod-bulk-hint">Toggle the fields you want to update. Only enabled fields will be changed.</p>
        <div className="prod-bulk-fields">
          {PROD_BULK_FIELDS.map(f => {
            const { enabled, value } = fields[f.key];
            const isDisabledField = f.key === 'endDate' && (!fields.qcStatus.enabled || fields.qcStatus.value !== 'UPLOADED');
            return (
              <div key={f.key} className={`prod-bulk-row${enabled ? ' active' : ''}`} style={isDisabledField ? { opacity: 0.5, pointerEvents: 'none' } : {}}>
                <label className="prod-bulk-toggle">
                  <input type="checkbox" checked={enabled} disabled={isDisabledField} onChange={() => toggleField(f.key)} />
                  <span className="prod-bulk-label">{f.label}</span>
                </label>
                <div className="prod-bulk-control">
                  {f.type === 'select' ? (
                    <select value={value} disabled={!enabled || isDisabledField} onChange={e => setValue(f.key, e.target.value)}>
                      <option value="">-- Select --</option>
                      {f.options.map(o => <option key={o} value={o}>{o}</option>)}
                    </select>
                  ) : (
                    <input type="date" value={value} disabled={!enabled || isDisabledField} onChange={e => setValue(f.key, e.target.value)} />
                  )}
                </div>
              </div>
            );
          })}
        </div>
        <div className="prod-bulk-actions">
          <button className="prod-bulk-cancel" onClick={onClose}>Cancel</button>
          <button
            className="prod-bulk-apply"
            onClick={handleApply}
            disabled={saving || activeFields.length === 0}
          >
            {saving ? 'Applying...' : `Apply to ${selectedCount} Job${selectedCount !== 1 ? '' : ''}`}
          </button>
        </div>
      </div>
    </div>
  );
};

// ── Bulk Delete Modal (Production) ─────────────────────────────────
const BulkDeleteProductionModal = ({ selectedCount, onClose, onDelete }) => (
  <div className="prod-bulk-overlay" onClick={onClose}>
    <div className="prod-bulk-modal" onClick={e => e.stopPropagation()} style={{ maxWidth: '400px', textAlign: 'center' }}>
      <div style={{ fontSize: '2.5rem', marginBottom: '14px' }}>🗑️</div>
      <h3 className="prod-bulk-title">Bulk Delete</h3>
      <p style={{ fontSize: '0.9rem', color: '#475569', margin: '14px 0 24px' }}>
        Are you sure you want to delete <strong>{selectedCount}</strong> selected jobs?<br />
        This action cannot be undone.
      </p>
      <div className="prod-bulk-actions" style={{ justifyContent: 'center' }}>
        <button className="prod-bulk-cancel" onClick={onClose}>Cancel</button>
        <button
          className="prod-bulk-apply"
          onClick={onDelete}
          style={{ background: '#dc2626' }}
          onMouseEnter={e => e.target.style.background = '#b91c1c'}
          onMouseLeave={e => e.target.style.background = '#dc2626'}
        >
          Delete
        </button>
      </div>
    </div>
  </div>
);

// ── Bulk Reconfirm Delete Modal (Production) ──────────────────────────
const BulkReconfirmDeleteProductionModal = ({ selectedIds, selectedCount, onClose, onDelete, workDetails=false, sourceFiles=false }) => {
  const [inputText, setInputText] = useState('');
  const [deleting, setDeleting] = useState(false);

  const [deleteError,setDeleteError]=useState('');
  const isValid = typedDeleteAllowed(inputText,workDetails||sourceFiles);

  const handleDelete = async () => {
    if(!isValid||deleting)return;
    setDeleteError('');setDeleting(true);
    try {
      await onDelete(selectedIds);
      onClose();
    } catch (e) {
      if(workDetails||sourceFiles)setDeleteError(e.message||'Could not delete records.');else alert('Error deleting: ' + e.message);
    } finally {
      setDeleting(false);
    }
  };

  return (
    <div className="prod-bulk-overlay" onClick={()=>{if(!deleting)onClose();}}>
      <div className="prod-bulk-modal" role="dialog" aria-modal="true" aria-label={sourceFiles?'Delete All Source Files':workDetails?'Delete All Work Details':'Final Confirmation'} onClick={e => e.stopPropagation()} style={{ maxWidth: '400px', textAlign: 'center' }}>
        <div style={{ fontSize: '2.5rem', marginBottom: '14px' }}>⚠️</div>
        <h3 className="prod-bulk-title">{sourceFiles?'Delete All Source Files':workDetails?'Delete All Work Details':'Final Confirmation'}</h3>
        <p style={{ fontSize: '0.9rem', color: '#475569', margin: '14px 0 8px' }}>
          You are about to delete <strong>{selectedCount}</strong> {sourceFiles?'registered source files for this book':workDetails?'Work Details records for this book':'selected jobs'}.
        </p>
        {sourceFiles&&<p className="prod-bulk-hint">Associated saved and unsaved Work Details will also be removed. The book, actual PDFs, linked tasks and employee work history remain unchanged. This action cannot be undone.</p>}
        {workDetails&&<p className="prod-bulk-hint">All local records and unsaved rows will be removed. Source files, the book, linked tasks and employee work history remain unchanged. This action cannot be undone.</p>}
        <p style={{ fontSize: '0.85rem', color: '#64748b', margin: '0 0 16px' }}>
          To confirm, type <code style={{ background: '#fee2e2', color: '#b91c1c', padding: '2px 6px', borderRadius: '4px', fontFamily: 'monospace', fontWeight: 'bold' }}>DELETE</code>:
        </p>
        <div style={{ margin: '14px 0' }}>
          <input
            type="text"
            style={{
              width: '100%',
              padding: '10px 12px',
              border: '1.5px solid #cbd5e1',
              borderRadius: '6px',
              fontSize: '0.9rem',
              outline: 'none',
              textAlign: 'center',
              boxSizing: 'border-box'
            }}
            placeholder="Type DELETE to confirm"
            value={inputText}
            disabled={deleting}
            onChange={e => setInputText(e.target.value)}
            autoFocus
          />
        </div>
        {deleteError&&<p className="error-text" role="alert">{deleteError}</p>}
        <div className="prod-bulk-actions" style={{ justifyContent: 'center' }}>
          <button className="prod-bulk-cancel" disabled={deleting} onClick={onClose}>Cancel</button>
          <button
            className="prod-bulk-apply"
            disabled={!isValid || deleting}
            onClick={handleDelete}
            style={{ background: '#dc2626', opacity: isValid ? 1 : 0.5 }}
          >
            {deleting ? 'Deleting...' : 'Delete Permanently'}
          </button>
        </div>
      </div>
    </div>
  );
};

const fmtDate = (d) => {
  if (!d) return '—';
  try {
    const date = new Date(d);
    if (isNaN(date.getTime())) return d;
    const day = String(date.getDate()).padStart(2, '0');
    const months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
    const month = months[date.getMonth()];
    const year = date.getFullYear();
    return `${day}-${month}-${year}`;
  } catch {
    return d;
  }
};

const calculateNoOfDays = (start, end) => {
  if (!start || !end) return '—';
  try {
    const s = new Date(start);
    const e = new Date(end);
    if (isNaN(s.getTime()) || isNaN(e.getTime())) return '—';
    s.setHours(0, 0, 0, 0);
    e.setHours(0, 0, 0, 0);
    const diff = e.getTime() - s.getTime();
    const days = Math.round(diff / (1000 * 60 * 60 * 24));
    return days >= 0 ? days + 1 : '—';
  } catch {
    return '—';
  }
};

const ComplexityBadge = ({ value }) => {
  if (!value) return <span className="cell-dash">-</span>;
  const complexityKey = value.toLowerCase().replace(/\s+/g, '');
  return (
    <span className={`complexity-badge complexity-${complexityKey}`}>
      {value}
    </span>
  );
};

// Keep job order intact. Only the existing table viewport scrolls.
export const alignProductionRow = (wrapper, row, spacer, smooth) => {
  if (!wrapper || !row || !spacer) return;
  const headerHeight = wrapper.querySelector('thead')?.getBoundingClientRect().height || 0;
  const top = Math.max(0, wrapper.scrollTop + row.getBoundingClientRect().top
    - wrapper.getBoundingClientRect().top - wrapper.clientTop - headerHeight);
  // Add just enough scroll room to align even the last row; keep it on collapse.
  const table = wrapper.querySelector('.production-table');
  const contentHeight = table.getBoundingClientRect().height - spacer.getBoundingClientRect().height;
  spacer.style.height = `${Math.max(0, Math.ceil(top + wrapper.clientHeight - contentHeight + 1))}px`;
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  wrapper.scrollTo({ top, behavior: smooth && !reduceMotion ? 'smooth' : 'instant' });
};

export const workDisplayStatus = status => {
  const value=String(status??'').trim().toLowerCase();
  return value==='completed'||value==='finish'?'Completed':!value||value==='pending'?'Pending':'In Progress';
};
const workStatusClass = status => ({Completed:'completed','In Progress':'inprogress',Pending:'pending'})[workDisplayStatus(status)];

export const workSelection = (ids,id) => [...new Set((Array.isArray(ids)?ids:id?[id]:[]).filter(Boolean).map(String))];
// Same QC/VALID classification as JobService.isQcProductionProcess.
export const workQcEmployees = (row, processName, employeeName) => {
  const qcProcesses=workSelection(row.processIds,row.processId).filter(id=>/qc|valid|\bprocess\b/i.test(processName(id)||''));
  const ids=row.processEmployeeIds&&!row.pendingTaskChanges?[...new Set(qcProcesses.flatMap(id=>row.processEmployeeIds[id]||[]))]:qcProcesses.length?workSelection(row.employeeIds,row.employeeId):[];
  return ids.map(id=>String(employeeName(id)||'').trim()).filter(name=>name&&name!=='—'&&name!=='-').filter((name,i,all)=>all.findIndex(x=>x.toLowerCase()===name.toLowerCase())===i).join(' | ');
};
export const normalizePdfName = value => String(value ?? '').trim().replace(/(?:\.pdf)+$/i, '').trim();
// Note revisions never mark ordinary Work Details fields as changed.
const workAllocationJson = row => JSON.stringify({...row,displayOrder:undefined,note:undefined,workwiseStartedAt:undefined,workwiseEndedAt:undefined,processSeconds:undefined,handoverProtected:undefined,transferred:undefined,transferredEmployeeIds:undefined,remainingPages:undefined,progressColor:undefined,liveStatus:undefined,validationRequired:undefined,processEmployeeIds:undefined});
export const pdfNameOnlyChange = (row, base) => !!base && normalizePdfName(row.pdfName) !== normalizePdfName(base.pdfName)
  && workAllocationJson({...row,pdfName:base.pdfName})===workAllocationJson(base);
const plainPage=x=>/^\d+$/.test(String(x??'').trim());
const readWorkRange=value=>String(value||'').trim().match(/^(.+?)\s+[-–]\s+(.+)$/)||String(value||'').trim().match(/^(\d+)\s*[-–]\s*(\d+)$/);

export const defaultWorkStatus = status => String(status ?? '').trim() ? status : 'Pending';

// Date-only fields are calendar dates; timestamp fields are rendered in the report's IST zone.
const workDateTimeParts = value => {
  if (!value) return null;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return null;
  const parts = Object.fromEntries(new Intl.DateTimeFormat('en-US', {
    timeZone:'Asia/Kolkata', day:'2-digit', month:'short', year:'numeric',
    hour:'2-digit', minute:'2-digit', second:'2-digit', hourCycle:'h23'
  }).formatToParts(date).map(p=>[p.type,p.value]));
  return {date:`${parts.day}-${parts.month}-${parts.year}`,time:`${parts.hour}:${parts.minute}:${parts.second}`};
};
export const workTimestampDisplay = (assignedDate, timestamp, completion=false) => {
  const parts=workDateTimeParts(timestamp);
  const match=typeof assignedDate==='string' && /^(\d{4})-(\d{2})-(\d{2})$/.exec(assignedDate);
  const date=completion?parts?.date:match?`${match[3]}-${['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'][Number(match[2])-1]}-${match[1]}`:null;
  return {date:date||'',time:completion&&date&&parts?parts.time:''};
};
// Display-only marker: do not write a hyphen into page values or saved records.
const workCellValue = value => value == null || ['','—','–','-'].includes(String(value).trim()) ? '-' : value;
export const workDurationDisplay = seconds => Number.isSafeInteger(seconds)&&seconds>=0
  ? [Math.floor(seconds/3600),Math.floor(seconds%3600/60),seconds%60].map(n=>String(n).padStart(2,'0')).join(':') : '';
const WorkTimestamp = ({date, timestamp, completion=false, processSeconds}) => {
  const value=workTimestampDisplay(date,timestamp,completion);
  const duration=value.time?workDurationDisplay(processSeconds):'';
  const [position,setPosition]=useState(null);
  const tooltipId=React.useId();
  const show=e=>{if(!duration)return;const rect=e.currentTarget.getBoundingClientRect();setPosition({left:Math.max(65,Math.min(window.innerWidth-65,rect.left+rect.width/2)),top:rect.top>=40?rect.top-6:rect.bottom+6,below:rect.top<40});};
  useEffect(()=>{if(!position)return;const hide=()=>setPosition(null);window.addEventListener('scroll',hide,true);window.addEventListener('resize',hide);return()=>{window.removeEventListener('scroll',hide,true);window.removeEventListener('resize',hide);};},[position]);
  return <span className="prod-work-timestamp" tabIndex={duration?0:undefined} aria-describedby={position&&duration?tooltipId:undefined} onMouseEnter={show} onMouseLeave={()=>setPosition(null)} onFocus={show} onBlur={()=>setPosition(null)} onKeyDown={e=>{if(e.key==='Escape')setPosition(null);}}>{workCellValue(value.date)}{value.time&&<span className="prod-work-timestamp-time"> ⏱️ {value.time}</span>}{position&&duration&&createPortal(<span id={tooltipId} role="tooltip" className={`prod-work-duration-tooltip${position.below?' below':''}`} style={{left:position.left,top:position.top}}><svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><circle cx="12" cy="14" r="8"/><path d="M12 10v4l3 2M9 2h6M12 2v4M18 6l2-2"/></svg>{duration}</span>,document.body)}</span>;
};

export const blankWorkRecord = key => ({key,draft:true,chapterArticleBatch:'',isbn:'',pdfName:'',startPage:'',endPage:'',employeeId:'',processId:'',employeeIds:[],processIds:[],taskCreatorId:'',assignedDate:'',dueDate:'',remarks:'',status:'Pending',pagesCompleted:0});

export const allocationDraft = row => {
  const match = readWorkRange(row.assignedPagesStr);
  const {clientKey, ...record} = row;
  return { ...record, key: row.assignmentId, startPage: row.draft || row.pendingTaskChanges ? String(row.draftStartPageLabel ?? row.draftStartPage ?? '') : match ? match[1] : '',
    endPage: row.draft || row.pendingTaskChanges ? String(row.draftEndPageLabel ?? row.draftEndPage ?? '') : match ? match[2] : '',
    status: defaultWorkStatus(row.status), taskCreatorId: row.taskCreatorId || '', employeeId: row.employeeId || '', processId: row.processId || '', employeeIds:workSelection(row.employeeIds,row.employeeId), processIds:workSelection(row.processIds,row.processId),
    chapterArticleBatch: row.chapterArticleBatch || '', isbn: row.isbn || '', pdfName: normalizePdfName(row.pdfName), dueDate: row.dueDate || '', remarks: row.remarks || '' };
};

// Legacy whole-book assignments are not a default for editable page inputs.
export const untouchedWholeBook = row => !row.draft && !row.pendingTaskChanges && !row.rangeEdited && !row.startPage && !row.endPage && /^all pages$/i.test(String(row.assignedPagesStr || '').trim());
export const workRangePayload = (row,total) => {
  const pair=workPagePair(row.startPage,row.endPage),startPage=pair?.a?.n??null,endPage=pair?.b?.n??null;
  const result={startPage,endPage};
  if(startPage!==null&&String(row.startPage).trim()!==String(startPage))result.startPageLabel=String(row.startPage).trim();
  if(endPage!==null&&String(row.endPage).trim()!==String(endPage))result.endPageLabel=String(row.endPage).trim();
  return result;
};

const localWorkDate = () => {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}`;
};
const workLabel = r => String(r.chapterArticleBatch || '').trim().toLowerCase();
const pageOrder = (a,b) => (Number(a.startPage)||Infinity)-(Number(b.startPage)||Infinity);
// Change only the array position; row objects, stable keys and allocation data are untouched.
export const moveWorkRecord = (rows,fromKey,toKey) => {
  const from=rows.findIndex(r=>r.key===fromKey),to=rows.findIndex(r=>r.key===toKey);
  if(from<0||to<0||from===to)return rows;
  const next=[...rows];const [record]=next.splice(from,1);next.splice(to,0,record);return next;
};
export const activeSplitPrefixes = catalog => catalog.filter(x=>x.active&&!x.deleted);
const prefixStyle = (catalog,code) => {const color=catalog.find(x=>x.code===code)?.color;return color?{color,backgroundColor:color+'20',borderColor:color+'40'}:undefined;};
// Legacy shortcuts stay readable; all new toolbar choices come from the saved catalogue.
const WORK_SUFFIX_OPTIONS = [['ch','Ch(n)'],['ref','Ref'],['index','Index']];
export const suffixKind = option => option.category==='FM'&&option.code==='fm'?'':option.code;
export const suffixChoice = option => ({prefix:option.category,kind:suffixKind(option),numbering:option.numbering});
export const suffixFamily = option => option.category+(suffixKind(option)?'-'+suffixKind(option):'');
export const splitCategory = label => {
  if(!String(label||'').trim())return '';
  const p=articleParts(label); if(p)return p.prefix;
  const old=workSplitType(label);return old==='F/M'?'FM':['Ref','Index'].includes(old)?'BKM':'BDM';
};
const activeSuffixes = (catalog,category) => catalog.filter(x=>x.active&&!x.deleted&&x.category===category);
export const isPlainFmOption = x => x.category==='FM'&&x.code==='fm';
export const managedSplitSuffixes = (catalog,category) => catalog.filter(x=>x.category===category&&!x.deleted&&!isPlainFmOption(x));
export const visibleSplitSuffixes = (catalog,category) => activeSuffixes(catalog,category).filter(x=>!isPlainFmOption(x));
export const splitCheckboxState = label => {
  const p=articleParts(label);
  if(p)return {category:p.prefix,kind:p.suffix.replace(/\d+$/,'')};
  if(!String(label||'').trim())return {category:'',kind:''};
  const old=workSplitType(label);
  return {category:splitCategory(label),kind:old==='F/M'?'':old==='Chapter'?'ch':old.toLowerCase()};
};
export const typedDeleteAllowed = (text,strict=false) => {
  const value=String(text||'').trim().toUpperCase();
  return value==='DELETE'||(!strict&&value==='YES');
};
// Delete only the saved snapshot. New local rows have no backend identifier.
export const savedWorkDeleteRows = original => Object.values(original).filter(r=>!!r.assignmentId);

export const currentSuffix = (catalog,category,code) => {
  const options=activeSuffixes(catalog,category);
  return options.find(x=>x.code===code)||options.find(x=>x.code===({FM:'fm',BDM:'chap',BKM:'ref'}[category]))||options[0];
};
export const recordSuffix = (catalog,label,selectedBdmSuffix='ch') => {
  const parts=articleParts(label);
  const shortcut=parts?.prefix==='BDM'&&!parts.suffix.replace(/\d+$/,'')
    ? {prefix:'BDM',kind:selectedBdmSuffix}:!parts&&workSplitType(label)==='Part'?{prefix:'BDM',kind:'part'}:splitShortcut(label,selectedBdmSuffix);
  if(shortcut.prefix==='FM'&&!shortcut.kind)return {...shortcut,numbering:'repeat',active:true};
  const option=catalog.find(x=>x.category===shortcut.prefix&&suffixKind(x)===shortcut.kind);
  return option?{...suffixChoice(option),active:option.active&&!option.deleted}:{...shortcut,active:true};
};
// Undefined means the ordinary split shortcut is unavailable. Null means add an
// unclassified section of the same imported source, with no inherited page range.
export const workAddSplitChoice = (row,prefixes,catalog) => {
  const {category,kind}=splitCheckboxState(row.chapterArticleBatch);
  const active=activeSplitPrefixes(prefixes).some(x=>x.code===category);
  const shortcut=recordSuffix(catalog,row.chapterArticleBatch,'chap');
  if(row.importedFile&&row.sourceFileId){
    if(!active||!row.chapterArticleBatch)return null;
    if(category==='BDM'&&!kind){
      const options=visibleSplitSuffixes(catalog,category);
      const option=options.find(x=>x.code==='chap')||options.find(x=>x.code==='ch')||options[0];
      return option?suffixChoice(option):null;
    }
    return shortcut.active===false?null:shortcut;
  }
  return active&&row.chapterArticleBatch&&shortcut.active!==false&&(category!=='BDM'||kind)?shortcut:undefined;
};
export const toolbarSplitChoice = (prefix, selectedBdmSuffix = 'ch') => ({
  prefix, kind: prefix==='BDM' ? (WORK_SUFFIX_OPTIONS.some(([kind])=>kind===selectedBdmSuffix)?selectedBdmSuffix:'ch') : ''
});
// The saved split label carries the naming structure; older labels remain valid.
const displaySuffix = suffix => String(suffix||'').replace(/^([a-z]+)(\d+)$/i,'$1-$2').toUpperCase();
export const articleParts = label => {
  const m = /^([A-Z]{1,12})(?:-([a-z]{1,30}(?:[1-9]\d*)?|[2-9]|[1-9]\d+))?$/.exec(String(label || '').trim());
  return m ? {prefix:m[1],suffix:m[2]||''} : null;
};
// A default may have been saved by an older release as a full (or nested)
// File/Article. Unwrap only recognized prefix layers; never strip a suffix from
// an unprefixed base such as Book-ch1 or Book-7.
export const cleanArticleDefault = value => {
  let name=normalizePdfName(value);
  let match;
  while ((match=/^(FM|BDM|BKM)_(.*)$/i.exec(name))) {
    const suffix=match[1].toUpperCase()==='FM'
      ? /-(?:(?:copy|toc|ack|forw|dedi)(?:-?[1-9]\d*)?|[2-9]|[1-9]\d+)$/i
      : /-(?:(?:ch|chap|part|ref|app|index|con)(?:-?[1-9]\d*)?|[2-9]|[1-9]\d+)$/i;
    name=normalizePdfName(match[2].replace(suffix,''));
  }
  return name;
};
const exactArticleBase = (name,parts) => {
  const head=parts.prefix+'_';
  const tails=parts.suffix?['-'+displaySuffix(parts.suffix),'-'+parts.suffix]:[''];
  for(const tail of tails)if(name.startsWith(head)&&name.length>=head.length+tail.length&&name.slice(name.length-tail.length).toLowerCase()===tail.toLowerCase())return name.slice(head.length,tail?-tail.length:undefined);
  return null;
};
export const articleBase = row => {
  if(row?.sourceFileId) return normalizePdfName(row.sourceFileName);
  const name=normalizePdfName(row?.pdfName), parts=articleParts(row?.chapterArticleBatch);
  if (!parts || !name) return name;
  const exact=exactArticleBase(name,parts);
  return cleanArticleDefault(exact===null?name:exact);
};
// A full displayed name, an inherited name of a different split, or a plain
// filename can be pasted into the popup. The current split remains authoritative.
export const articleInputBase = (label, input) => {
  const name=normalizePdfName(input), parts=articleParts(label);
  if(!parts || !name) return name;
  const exact=exactArticleBase(name,parts);
  if(exact!==null) return cleanArticleDefault(exact);
  // Also tolerate an incomplete suffix while the user is typing.
  const kind=parts.suffix.replace(/\d+$/,'');
  if(kind && name.startsWith(parts.prefix+'_')) {
    const partial=name.slice(parts.prefix.length+1).replace(new RegExp(`-${kind}(?:-?\\d*)$`,'i'),'');
    if(partial!==name.slice(parts.prefix.length+1)) return cleanArticleDefault(partial);
  }
  return cleanArticleDefault(name);
};
export const articleName = (label, base) => {
  const parts=articleParts(label), name=parts?cleanArticleDefault(base):normalizePdfName(base);
  return !name||!parts?name:`${parts.prefix}_${name}${parts.suffix?'-'+displaySuffix(parts.suffix):''}`;
};
const savedNameNumber = (name,plain) => {
  name=normalizePdfName(name).toLowerCase();plain=normalizePdfName(plain).toLowerCase();
  if(!plain||!name.startsWith(plain))return 0;
  const rest=name.slice(plain.length);
  return rest===''?1:/^-?[1-9]\d*$/.test(rest)?Number(rest.replace('-','')):0;
};
export const nextArticleSplit = (rows, prefix, kind, base, numbering) => {
  const family=kind||'';
  const normalized=cleanArticleDefault(base).toLowerCase();
  const used=rows.filter(r=>articleBase(r).toLowerCase()===normalized)
    .map(r=>articleParts(r.chapterArticleBatch)).filter(p=>p?.prefix===prefix);
  const suffixPattern=family?new RegExp(`^${family}(\\d*)$`):/^(\d*)$/;
  const numbers=used.map(p=>suffixPattern.exec(p.suffix)).filter(Boolean).map(m=>Number(m[1]||1));
  // Check actual saved/displayed names too, including legacy labels and other families.
  const names=new Set(rows.map(r=>normalizePdfName(r.pdfName).toLowerCase()).filter(Boolean));
  let n=Math.max(0,...numbers,...(family?rows.map(r=>savedNameNumber(r.pdfName,articleName(`${prefix}-${family}`,base))):[]))+1;
  const labelFor=i=>{
    const suffix=family?(family+(i>1?i:'')):(i>1?String(i):'');
    return prefix+(suffix?'-'+suffix:'');
  };
  let label=labelFor(n);
  while(normalized&&(names.has(articleName(label,base).toLowerCase())||names.has(articleName(label,base).replace(/([A-Z]+)-(\d+)$/,'$1$2').toLowerCase()))) label=labelFor(++n);
  return label;
};
export const articleDuplicate = (row, rows) => (!!row.sourceFileId || !!articleParts(row.chapterArticleBatch)) && !!normalizePdfName(row.pdfName)
  && rows.some(x=>x.key!==row.key && normalizePdfName(x.pdfName).toLowerCase()===normalizePdfName(row.pdfName).toLowerCase());
export const splitShortcut = (label, selectedBdmSuffix = 'ch') => {
  const p=articleParts(label);
  if(p) {
    const kind=p.suffix.replace(/\d+$/,'');
    return p.prefix==='BDM'&&!kind?toolbarSplitChoice('BDM',selectedBdmSuffix):{prefix:p.prefix,kind};
  }
  const legacy=workSplitType(label);
  return legacy==='F/M'?{prefix:'FM',kind:''}:legacy==='Ref'||legacy==='Index'?{prefix:'BKM',kind:legacy.toLowerCase()}:toolbarSplitChoice('BDM',legacy==='Chapter'?'ch':selectedBdmSuffix);
};
export const changeArticleBase = (row,value,rows,renumber=false,numbering) => {
  const p=articleParts(row.chapterArticleBatch);
  const label=renumber&&p?nextArticleSplit(rows.filter(r=>r.key!==row.key),p.prefix,p.suffix.replace(/\d+$/,''),value,numbering):row.chapterArticleBatch;
  return {...row,chapterArticleBatch:label,pdfName:articleName(label,value)};
};
// Derive the split type from the saved/edited label; no new database field is required.
export const workSplitType = label => {
  const value = String(label || '').trim();
  const article=articleParts(value); if(article) return article.prefix;
  if (/^(?:f\s*\/\s*m|fm|front\s+matter)(?:\s|$)/i.test(value)) return 'F/M';
  if (/^part(?:\s|$)/i.test(value)) return 'Part';
  if (/^ref(?:erences?)?(?:\s|$)/i.test(value)) return 'Ref';
  if (/^index(?:\s|$)/i.test(value)) return 'Index';
  return 'Chapter'; // Legacy chapter ranges retain their original labels.
};
export const insertWorkSplit = (rows, type, key, total, afterKey = null, assignedDate = localWorkDate(), defaultPdfName = '', isProtected) => {
  const structured=typeof type==='object';
  const legacyType=structured?'':type;
  const numbers = rows.map(r => new RegExp(`^${legacyType} (\\d+)$`, 'i').exec(r.chapterArticleBatch || ''))
    .filter(Boolean).map(m => Number(m[1]));
  const label = structured?nextArticleSplit(rows,type.prefix,type.prefix==='BDM'?(type.kind||'ch'):type.kind,defaultPdfName,type.numbering):['Chapter', 'Part'].includes(type) ? `${type} ${Math.max(0, ...numbers) + 1}` : type;
  const position = afterKey == null ? rows.length : rows.findIndex(r => r.key === afterKey) + 1;
  if (afterKey != null && position === 0) return rows;
  // New allocations never inherit the book's total pages or adjacent ranges.
  const draft = {key, chapterArticleBatch:label, isbn:'', pdfName:structured?articleName(label,defaultPdfName):normalizePdfName(defaultPdfName), startPage:'', endPage:'',
    employeeId:'', processId:'', employeeIds:[], processIds:[], taskCreatorId:'', assignedDate, dueDate:'', remarks:'', status:'Pending', pagesCompleted:0};
  const next=[...rows.slice(0, position), draft, ...rows.slice(position)];
  return structured?reconcileWorkSuffixes(rows,next,isProtected):next;
};
// Repeated split labels (F/M, Ref, Index, etc.) can be distinct sections.
// Only protect ambiguous parallel allocations, rather than rejecting every duplicate label.
export const previousSection = (rows, index) => {
  if (index < 1 || index >= rows.length) return null;
  const current = rows[index];
  const previous = current.sourceFileId?rows.slice(0,index).reverse().find(r=>sameWorkSource(r,current)):rows[index-1];
  if(!previous||current.importedFile||previous.importedFile)return null;
  const a = workLabel(current), b = workLabel(previous);
  if (!a || !b || !sameWorkSource(current,previous)) return null;
  const sameStart = (x,y) => {const p=workPagePair(x.startPage,y.startPage);return !!(p?.a&&p?.b&&p.a.n===p.b.n);};
  if (sameStart(current,previous)) return null;
  const parallel = r => rows.some(x=>x!==r && sameWorkSource(x,r) && workLabel(x)===workLabel(r) && sameStart(x,r));
  if (parallel(current) || parallel(previous)) return null;
  const cp=workSelection(current.processIds,current.processId).sort().join(','), pp=workSelection(previous.processIds,previous.processId).sort().join(',');
  if (a===b && cp && pp && cp!==pp) return null;
  return previous;
};
export const workBoundary = (rows, index, total, isLocked = () => false) => {
  const current = rows[index];
  total=workPageLimit(current,total);
  if (!current || !pageLabelOptions(current.startPage).length || (!current.sourceFileId&&plainPage(current.startPage)&&Number(total)>0&&Number(current.startPage)>Number(total))) return null;
  const previous=previousSection(rows,index);
  if(!previous||(previous.endPage!=null&&String(previous.endPage).trim()!==''))return null;
  if(!pageLabelOptions(previous.startPage).length)return {blocked:true};
  const pair=workPagePair(previous.startPage,current.startPage);
  if(!pair?.a||!pair?.b)return null; // Different printed sequences need explicit boundaries.
  const end=pair.b.n-1;
  if(isLocked(previous)||end<pair.a.n||(total>0&&end-pair.a.n+1>total))return {blocked:true};
  const label=pair.a.format(end);
  return previous.endPage===label?null:{key:previous.key,endPage:label};
};

export const sameWorkSource = (a,b) => a?.sourceFileId || b?.sourceFileId
  ? !!a?.sourceFileId && a.sourceFileId===b?.sourceFileId : articleBase(a)===articleBase(b);
export const workPageLimit = (row,bookTotal) => {
  return row?.sourceFileId ? Number(row.sourcePageCount)||0 : Number(bookTotal)||0;
};
export const sourceArticleName = (label,name) => {
  const p=articleParts(label), base=normalizePdfName(name);
  return !p||!base?base:`${p.prefix}_${base}${p.suffix?'-'+displaySuffix(p.suffix):''}`;
};
export const splitFamily = label => {
  const p=articleParts(label);
  return p?p.prefix+(p.suffix.replace(/\d+$/,'')?'-'+p.suffix.replace(/\d+$/,''):''):'';
};
export const sourceSplitLabel = (rows,source,prefix,kind,imported=false,numbering) => {
  const family=kind||'';
  // A whole imported file already has its own filename. A parent-only split
  // must not introduce a numeric suffix from other imported files.
  if(imported&&!family)return prefix;
  const used=rows.filter(r=>imported?r.importedFile:r.sourceFileId===source.id);
  const pattern=family?new RegExp(`^${family}(\\d*)$`):/^(\d*)$/;
  const numbers=used.map(r=>articleParts(r.chapterArticleBatch)).filter(p=>p?.prefix===prefix).map(p=>pattern.exec(p.suffix)).filter(Boolean).map(m=>Number(m[1]||1));
  const names=new Set(rows.map(r=>normalizePdfName(r.pdfName).toLowerCase()));
  let n=Math.max(0,...numbers,...(family?rows.map(r=>savedNameNumber(r.pdfName,sourceArticleName(`${prefix}-${family}`,source.filename))):[]))+1;
  const label=i=>prefix+(family?'-'+family+(i>1?i:''):i>1?'-'+i:'');
  while(names.has(sourceArticleName(label(n),source.filename).toLowerCase())||names.has(sourceArticleName(label(n),source.filename).replace(/([A-Z]+)-(\d+)$/,'$1$2').toLowerCase()))n++;
  return label(n);
};
export const sourceRow = (source,key,rows,type=null,imported=!type) => {
  const label=type?sourceSplitLabel(rows,source,type.prefix,type.kind,false,type.numbering):'';
  return {key,sourceFileId:source.id,sourceFileName:source.filename,sourcePageCount:source.pageCount??null,importedFile:imported,
    chapterArticleBatch:label,isbn:'',pdfName:type?sourceArticleName(label,source.filename):source.filename,
    startPage:imported&&source.pageCount?'1':'',endPage:imported&&source.pageCount?String(source.pageCount):'',employeeId:'',processId:'',employeeIds:[],processIds:[],taskCreatorId:'',assignedDate:'',dueDate:'',remarks:'',status:'Pending',pagesCompleted:0};
};
const namedSuffix = row => {const p=articleParts(row?.chapterArticleBatch);return p&&/^[a-z]/.test(p.suffix)?{...p,kind:p.suffix.replace(/\d+$/,''),number:Number(p.suffix.match(/\d+$/)?.[0]||0)}:null;};
const generatedSuffixName = (row,label) => row.sourceFileId?sourceArticleName(label,row.sourceFileName):articleName(label,articleBase(row));
const isGeneratedSuffixName = row => {
  const p=namedSuffix(row); if(!p)return false;
  const current=normalizePdfName(row.pdfName).toLowerCase(), canonical=generatedSuffixName(row,row.chapterArticleBatch).toLowerCase();
  return !!current&&(current===canonical||current===canonical.replace(/([a-z]+)-(\d+)$/,'$1$2'));
};
export const relatedNamedSuffix = (a,b) => {
  const x=namedSuffix(a),y=namedSuffix(b);
  if(!x||!y||x.prefix!==y.prefix||x.kind!==y.kind)return false;
  if(a.sourceFileId||b.sourceFileId)return !!a.sourceFileId&&!!b.sourceFileId&&(a.sourceFileId===b.sourceFileId||(a.importedFile&&b.importedFile));
  return articleBase(a).toLowerCase()===articleBase(b).toLowerCase();
};
const suffixIdentityChanged = (a,b) => !a||!b||a.chapterArticleBatch!==b.chapterArticleBatch||a.pdfName!==b.pdfName||a.sourceFileId!==b.sourceFileId;
// Reconcile only groups touched by a naming operation. Do not renumber linked tasks,
// custom names or untouched historical records; existing numeric identities stay stable.
export const reconcileWorkSuffixes = (before,after,isProtected=r=>!!r.taskCreated) => {
  const oldByKey=new Map(before.map(r=>[r.key,r])),newByKey=new Map(after.map(r=>[r.key,r]));
  const touched=[...before.filter(r=>suffixIdentityChanged(r,newByKey.get(r.key))),...after.filter(r=>suffixIdentityChanged(oldByKey.get(r.key),r))];
  if(!touched.length)return after;
  const next=after.slice();
  for(let i=0;i<next.length;i++){
    const row=next[i],p=namedSuffix(row);
    if(!p||isProtected(row)||!isGeneratedSuffixName(row)||!touched.some(r=>relatedNamedSuffix(r,row)))continue;
    const peers=next.filter((r,j)=>i!==j&&relatedNamedSuffix(row,r));
    let n=p.number;
    if(peers.length&&!n){const used=new Set(peers.map(r=>namedSuffix(r).number));n=1;while(used.has(n))n++;}
    if(!peers.length&&n){
      // A legacy/colliding name outside the group may reserve the plain name.
      const plain=generatedSuffixName(row,`${p.prefix}-${p.kind}`);
      if(!next.some((r,j)=>i!==j&&savedNameNumber(r.pdfName,plain)))n=0;
    }
    const label=`${p.prefix}-${p.kind}${n||''}`,pdfName=generatedSuffixName(row,label);
    if(next.some((r,j)=>i!==j&&normalizePdfName(r.pdfName).toLowerCase()===pdfName.toLowerCase()))continue;
    if(label!==row.chapterArticleBatch||pdfName!==row.pdfName)next[i]={...row,chapterArticleBatch:label,pdfName};
  }
  return next;
};
export const classifyWorkRow = (row,choice,rows,numbering) => {
  // The registered source stays immutable; File/Article is the derived allocation name.
  if(!choice)return row.importedFile&&row.chapterArticleBatch?{...row,chapterArticleBatch:'',pdfName:normalizePdfName(row.sourceFileName)}:row;
  if(splitFamily(row.chapterArticleBatch)===choice){
    // Repair previously generated numeric-only suffixes on explicit parent
    // reassignment, but never overwrite an independently edited article name.
    const parts=articleParts(row.chapterArticleBatch);
    if(row.importedFile&&row.sourceFileId&&parts?.prefix===choice&&/^\d+$/.test(parts.suffix)){
      const oldGenerated=sourceArticleName(row.chapterArticleBatch,row.sourceFileName);
      const current=normalizePdfName(row.pdfName);
      return {...row,chapterArticleBatch:choice,pdfName:current===oldGenerated||current===normalizePdfName(row.sourceFileName)?sourceArticleName(choice,row.sourceFileName):row.pdfName};
    }
    // Repair old imported rows on explicit reassignment without renumbering or
    // overwriting an intentionally edited File/Article name on a no-op.
    if(row.importedFile&&row.sourceFileId&&normalizePdfName(row.pdfName)===normalizePdfName(row.sourceFileName)){
      const pdfName=sourceArticleName(row.chapterArticleBatch,row.sourceFileName);
      if(pdfName!==row.pdfName)return {...row,pdfName};
    }
    // Reformat an explicitly selected generated name, never an independent custom name.
    const generated = generatedSuffixName(row,row.chapterArticleBatch);
    if(parts?.suffix && generated && isGeneratedSuffixName(row) && generated!==normalizePdfName(row.pdfName))return {...row,pdfName:generated};
    return row;
  }
  const [prefix,kind='']=choice.split('-'), others=rows.filter(r=>r.key!==row.key);
  const label=row.sourceFileId?sourceSplitLabel(others,{id:row.sourceFileId,filename:row.sourceFileName},prefix,kind,row.importedFile,numbering):nextArticleSplit(others,prefix,kind,articleBase(row),numbering);
  return {...row,chapterArticleBatch:label,pdfName:row.sourceFileId?sourceArticleName(label,row.sourceFileName):articleName(label,articleBase(row))};
};
export const initialBulkSplit = (row,rows,prefix,suffix,catalog) => {
  if(!prefix)return row;
  const option=visibleSplitSuffixes(catalog,prefix).find(x=>x.code===suffix);
  return classifyWorkRow(row,option?suffixFamily(option):prefix,rows,option?.numbering||'repeat');
};
// Range positions are the same one-based serial numbers shown by the Work Details table.
export const planWorkSplitRanges = (rows,ranges,prefixes,catalog,all=false,isProtected=r=>!!r.taskCreated) => {
  const fail=error=>({error,rows,changedKeys:[],selectedCount:0,skipped:0});
  if(!rows.length||!ranges.length)return fail('Add at least one assignment range.');
  const active=activeSplitPrefixes(prefixes), targets=new Map();
  let skipped=0;
  const entries=all?[{...ranges[0],from:'1',to:String(rows.length)}]:ranges;
  for(const [i,range] of entries.entries()) {
    const from=Number(range.from),to=Number(range.to),label=`Range ${i+1}`;
    if(!/^\d+$/.test(String(range.from))||!/^\d+$/.test(String(range.to))||!Number.isSafeInteger(from)||!Number.isSafeInteger(to)||from<1||to<from||to>rows.length)return fail(`${label}: enter record numbers between 1 and ${rows.length}, in ascending order.`);
    if(!active.some(p=>p.code===range.prefix))return fail(`${label}: select an active File Split prefix.`);
    const option=range.suffix?visibleSplitSuffixes(catalog,range.prefix).find(x=>x.code===range.suffix):null;
    if(range.suffix&&!option)return fail(`${label}: select an active suffix for this prefix.`);
    for(let n=from-1;n<to;n++) {
      if(isProtected(rows[n])) {
        if(all){skipped++;continue;}
        return fail(`${label}: record ${n+1} has a linked or protected task. Exclude it from the range.`);
      }
      if(targets.has(n))return fail(`Overlapping ranges at record ${n+1}. Each record can be assigned only once.`);
      targets.set(n,{choice:option?suffixFamily(option):range.prefix,numbering:option?.numbering||'repeat'});
    }
  }
  if(!targets.size)return fail('There are no eligible records to assign.');
  // Allocate each label against the already updated rows, in table order, to avoid duplicate suffix numbers.
  const next=rows.slice(),changedKeys=[];
  for(const [index,{choice,numbering}] of [...targets].sort((a,b)=>a[0]-b[0])) {
    const before=next[index],after=classifyWorkRow(before,choice,next,numbering);
    if(after!==before){next[index]=after;changedKeys.push(before.key);}
  }
  const reconciled=reconcileWorkSuffixes(rows,next,isProtected);
  return {error:'',rows:reconciled,changedKeys:reconciled.filter((r,i)=>r!==rows[i]).map(r=>r.key),selectedCount:targets.size,skipped};
};
// Fill a missing previous end after the start input is committed, not on each keystroke.
export const commitWorkStart = (rows,key,total,isLocked=()=>false) => {
  const i=rows.findIndex(r=>r.key===key);
  if(i<1)return rows;
  const prev=previousSection(rows,i);
  if(!prev)return rows.map(r=>r.autoEndFrom===key&&!isLocked(r)?{...r,endPage:'',rangeEdited:true}:r);
  const generated=prev.autoEndFrom===key&&!isLocked(prev);
  const candidate=generated?rows.map(r=>r.key===prev.key?{...r,endPage:''}:r):rows;
  const boundary=workBoundary(candidate,i,total,isLocked);
  if(boundary&&!boundary.blocked)return rows.map(r=>r.key===boundary.key?{...r,endPage:boundary.endPage,rangeEdited:true,autoEndFrom:key}:r);
  if(generated)return rows.map(r=>r.key===prev.key?{...r,endPage:'',rangeEdited:true,autoEndFrom:key}:r);
  return rows;
};
// Reconcile page boundaries before the atomic save; include any auto-filled predecessor.
export const prepareWorkBoundaries = (rows,keys,original,total,isLocked=()=>false) => {
  let next=rows.map(r=>({...r})); const saveKeys=new Set(keys); let blocked=false;
  for(let i=1;i<next.length;i++) {
    const row=next[i];
    const previous=previousSection(next,i);
    if(!previous){
      if(saveKeys.has(row.key))next.filter(r=>r.autoEndFrom===row.key&&!isLocked(r)).forEach(r=>saveKeys.add(r.key));
      continue;
    }
    if(!(saveKeys.has(row.key)&&row.startPage!==original[row.key]?.startPage)&&!(saveKeys.has(previous.key)&&previous.startPage!==original[previous.key]?.startPage))continue;
    if(previous.autoEndFrom===row.key&&saveKeys.has(row.key)&&!isLocked(previous))saveKeys.add(previous.key);
    const boundary=workBoundary(next,i,total,isLocked);
    if(boundary?.blocked) {blocked=true;continue;}
    if(boundary) {next=next.map(r=>r.key===boundary.key?{...r,endPage:boundary.endPage,rangeEdited:true}:r);saveKeys.add(boundary.key);}
  }
  return {rows:next,keys:[...saveKeys],blocked};
};
export const sourceCoverage = (source,rows) => {
  const matching=rows.filter(r=>r.sourceFileId===source.id);
  const ranges=matching.map(r=>workPagePair(r.startPage,r.endPage)).filter(p=>p?.a&&p?.b&&p.b.n>=p.a.n);
  const groups=new Map();for(const {a,b} of ranges){const list=groups.get(a.sequence)||[];list.push([a.n,b.n]);groups.set(a.sequence,list);}
  let covered=0,overlap=false,outOfRange=false;
  for(const [sequence,list] of groups){let last=0;for(const [start,end] of list.sort((a,b)=>a[0]-b[0])){
    if(start<=last)overlap=true;
    covered+=Math.max(0,end-Math.max(start,last+1)+1);last=Math.max(last,end);
  }}
  if(source.pageCount&&covered>source.pageCount)outOfRange=true;
  return {covered,overlap,incomplete:matching.length-ranges.length,uncovered:source.pageCount?Math.max(0,source.pageCount-covered):null,outOfRange};
};
export const taskAllocationIssue = (r,total) => optionalWorkIssue(r,total) || (!r.chapterArticleBatch?'Select File Split.':!r.startPage||!r.endPage?'Enter Start and End Page.':!workSelection(r.employeeIds,r.employeeId).length?'Select Employee Assigned.':!workSelection(r.processIds,r.processId).length?'Select Process.':!r.assignedDate?'Enter Assign Date.':r.sourceFileId&&!r.pdfName?'Enter File/Article.':normalizePdfName(r.pdfName).length>200?'File/Article must be 200 characters or fewer to create a task.':'');

export const formatWorkRange = (start, end) => start || end ? `${start || '…'}-${end || '…'}` : 'Enter range';
export const visibleProductionJobs = (jobs, expandedId) => expandedId == null ? jobs : jobs.filter(job => job.id === expandedId);

// Blank values are allowed; only invalid supplied values are rejected.
export const optionalWorkIssue = (r,total) => {
  total=workPageLimit(r,total);
  const pair=workPagePair(r.startPage,r.endPage);
  const invalid=value=>value!==''&&value!=null&&(!pageLabelOptions(value).length||(!r.sourceFileId&&plainPage(value)&&Number(total)>0&&Number(value)>Number(total)));
  if(invalid(r.startPage)||invalid(r.endPage)||!pair||(pair.a&&pair.b&&(pair.b.n<pair.a.n||(Number(total)>0&&pair.b.n-pair.a.n+1>Number(total)))))
    return r.sourceFileId?'Enter a valid page range within the source file or book total.':'Enter a valid page range within the book total.';
  if (r.assignedDate && r.dueDate && r.dueDate<r.assignedDate) return 'Due date cannot precede assign date.';
  return '';
};
export const workTaskAction = row => row.pendingTaskChanges ? 'Update Tasks' : row.taskCreated ? 'Task Created' : 'Create Task';
// Creation state is independent of unpublished edits and comes from the saved backend row.
export const workTaskIconState = row => ({created:!!row.taskCreated, label:row.taskCreated?'Task created':'Create Task'});
const WorkTaskIcon = () => <img className="prod-work-task-image" src={workTaskImage} alt="" aria-hidden="true" draggable={false}/>;
// Local editing/removal is independent of publication to executable tasks.
export const workTaskUpdateBlocked = row => !!(row.multiJob || row.groupConflict || row.pendingTaskConflict || (row.pendingTaskChanges && row.taskUpdateProtected && !row.pendingTaskStatusOnly));
// Only saved, unlinked rows with a valid file scope can participate in bulk creation.
export const bulkTaskRowIssue = (row,total) => !row.assignmentId?'Save this record first.':row.taskCreated?'Task already created.':workTaskUpdateBlocked(row)?'Review existing tasks first.':!row.chapterArticleBatch||!row.startPage||!row.endPage?'Select File Split and enter Start and End Page.':optionalWorkIssue({...row,assignedDate:'',dueDate:''},total)||(row.sourceFileId&&!row.pdfName?'Enter File/Article.':normalizePdfName(row.pdfName).length>200?'File/Article must be 200 characters or fewer to create a task.':'');
export const bulkLinkedTaskRowIssue = row => !row.assignmentId||!row.taskCreated||!linkedTaskChoices(row).length?'Create task first.':row.pendingTaskChanges||row.pendingTaskConflict||row.groupConflict||row.multiJob||row.handoverProtected||(!row.grouped&&row.sharedAssignment)?'Protected or shared allocations cannot be bulk edited.':'';
export const workTaskAllocation = (row,form) => ({...row,employeeIds:form.employeeAssignments.map(x=>x.userId),processIds:form.processIds,employeeId:form.employeeAssignments[0]?.userId||'',processId:form.processIds[0]||'',taskCreatorId:form.assignedBy||'',assignedDate:form.assignedDate||'',dueDate:form.dueDate||'',status:({PENDING:'Pending',WIP:'In Progress',FINISH:'Completed'})[form.status]||'Pending'});
export const workTaskOptions = form => ({title:form.taskTitle,description:form.description,estimateHours:form.estimateHours,serverPath:form.serverPath,complexity:form.complexity});
// One submission uses the existing idempotent per-record endpoint. Each confirmed
// response is reconciled before the next request; stop on the first failure.
export const runBulkWorkTasks = async (allocations,send,accept) => {
  let completed=0;
  for(const allocation of allocations){
    try {const result=await send(allocation);accept(result,allocation);completed++;}
    catch(error){return {completed,error,failed:allocation};}
  }
  return {completed,error:null,failed:null};
};
const WORK_STATUS_OPTIONS = [['Pending','PENDING'],['In Progress','WIP'],['Completed','FINISH']];
// Share the main Production row's existing save interaction and styling.
export const rowSaveState = ({isSaving=false,isSuccess=false,isModified=false,busy=false}) =>
  isSaving?'saving':isModified&&!busy?'ready':isSuccess&&!isModified?'saved':'disabled';
const ProductionRowSave = ({isSaving,isSuccess,isModified,busy=false,onSave,label='Save Changes',buttonText='Save'}) => {
  const state=rowSaveState({isSaving,isSuccess,isModified,busy});
  if(state==='saving') return <span className="row-spinner" role="status" aria-label="Saving"/>;
  if(state==='saved') return <span className="save-success-icon" title="Saved Successfully" role="status" aria-label="Saved Successfully">✅</span>;
  return <button type="button" className={`btn-save-row${buttonText?'':' prod-work-save-icon-only'}`} disabled={state!=='ready'} onClick={onSave} title={label} aria-label={label}>💾{buttonText?` ${buttonText}`:''}</button>;
};
export const workStatusOptions = () => WORK_STATUS_OPTIONS.map(([value,label])=>[value,label,false]);
const WorkStatusChoices = ({status}) => {
  const stored=defaultWorkStatus(status);
  const options=workStatusOptions();
  // Preserve a legacy/Mixed value until the user explicitly chooses a new status.
  // The hidden selected option displays its mapped label but never appears in the menu.
  return <>{!options.some(([value])=>value===stored)&&<option value={stored} hidden disabled>{options.find(([value])=>value===workDisplayStatus(stored))?.[1]}</option>}{options.map(([value,label])=><option key={value} value={value}>{label}</option>)}</>;
};

// Source metadata is the physical PDF count, not a printed page-label range.
export const knownWorkSourcePages = row => {
  const count=Number(row.sourcePageCount);
  return row.sourceFileId&&Number.isSafeInteger(count)&&count>0?count:null;
};
export const workTotalPages = row => {
  if (row.multiJob && !row.pendingTaskChanges && !row.rangeEdited) return null;
  const pair=workPagePair(row.startPage,row.endPage);
  return pair?.a&&pair?.b&&pair.b.n>=pair.a.n?pair.b.n-pair.a.n+1:null;
};
export const workPageTotals = rows => rows.map(workTotalPages);
export const workSelectedPageCount = rows => rows.reduce((sum,row)=>sum+(workTotalPages(row)??0),0);
// The footer inherits the parent Production Pages field, never source metadata.
export const workProductionPageCount = total => {
  if(total==null || (typeof total==='string' && !total.trim()))return null;
  const n=Number(total);
  return (typeof total==='number'||typeof total==='string')&&Number.isSafeInteger(n)&&n>=0?n:null;
};
// Calculate from saved Work Details rows, not unsaved edits or individual tasks.
export const workRemainingPages = (savedRows,total) => {
  const pages=workProductionPageCount(total);
  const finished=savedRows.reduce((sum,row)=>sum+(workDisplayStatus(row.liveStatus||row.status)==='Completed'?(workTotalPages(row)??0):0),0);
  return {total:pages,remaining:pages==null?null:Math.max(0,pages-finished),excess:pages==null?0:Math.max(0,finished-pages)};
};
const isWorkPageHeading = label => ['Start Page','End Page','Total Pages','Remaining Pages'].includes(label);
const WorkPageHeading = ({label}) => <>{label.split(' ')[0]}<br/>Pages</>;
const workStackedHeadings = {'Employee Assigned':['Employee','Assigned'],'QC / VALID Employee':['QC / VALID','Employee'],'Task Creator':['Task','Creator'],'Assigned Date':['Assigned','Date'],'Create Task':['Create','Task']};
const WorkColumnHeading = ({label}) => isWorkPageHeading(label)?<WorkPageHeading label={label}/>:workStackedHeadings[label]?<>{workStackedHeadings[label][0]}<br/>{workStackedHeadings[label][1]}</>:label;
const WorkPageFooter = ({counts,bulk=false,readOnly=false}) => <tfoot><tr>
  <td colSpan={bulk&&!readOnly?7:6} className="prod-work-count-spacer" aria-hidden="true"/>
  <td className="prod-work-count-footer">
    <div className="prod-work-count-group">
      <span className="prod-work-total-label">TOTAL PAGE COUNT</span>
      <span className="prod-work-total-number" aria-label="Total Page Count">{workCellValue(counts.total)}</span>
      <span className="prod-work-count-tail">
        <span className="prod-work-count-pair"><span>TOTAL REMAINING PAGES</span><span className="prod-work-remaining-number" aria-label="Total Remaining Pages">{workCellValue(counts.remaining)}</span></span>
        <RemainingLegend/>
      </span>
    </div>
  </td>
  <td colSpan={readOnly?11:15} className="prod-work-count-spacer" aria-hidden="true"/>
</tr></tfoot>;

export const mergeAfterSourceDelete = (rows, original, fresh, ids) => {
  const removed=new Set(ids), byKey=new Map(fresh.map(r=>[r.key,r]));
  const next=rows.flatMap(r=>{
    if(removed.has(r.sourceFileId))return [];
    if(!original[r.key] || workAllocationJson(r)!==workAllocationJson(original[r.key]))return [r];
    const saved=byKey.get(r.key);return saved?[saved]:[];
  });
  const shown=new Set(next.map(r=>r.key));
  fresh.forEach(r=>{if(!shown.has(r.key))next.push(r);});
  return next;
};

const ArticleNameCell = ({row,disabled,onChange}) => {
  const [editing,setEditing]=useState(false);
  const [value,setValue]=useState('');
  const base=row.sourceFileId?row.pdfName:articleBase(row), parts=row.sourceFileId?null:articleParts(row.chapterArticleBatch);
  if(!editing) return <button type="button" className="prod-article-name-display" disabled={disabled} title={row.sourceFileId?"Edit File/Article":"Edit base filename"} onClick={()=>{setValue(base);setEditing(true);}}>{workCellValue(row.pdfName)}</button>;
  return <div className="prod-article-cell">{parts&&<span>{parts.prefix}_</span>}<input className="inline-select prod-article-base" autoFocus aria-label="File/Article base filename" disabled={disabled} placeholder="-" value={value} maxLength={255} style={{width:`${Math.max(7,Math.min(40,value.length+1))}ch`}} onChange={e=>{setValue(e.target.value);onChange(e.target.value);}} onBlur={()=>setEditing(false)} onKeyDown={e=>{if(e.key==='Enter'){e.preventDefault();e.currentTarget.blur();}}}/>{parts?.suffix&&<span>-{displaySuffix(parts.suffix)}</span>}</div>;
};

const WorkDetailsDeleteModal = ({ row, saving, error, onClose, onDelete, sourceFile=false }) => {
  const cancelRef=React.useRef(null);
  useEffect(()=>{
    const previous=document.activeElement;
    cancelRef.current?.focus();
    return ()=>previous?.focus();
  },[]);
  return createPortal(<div className="modal-overlay">
    <div className="tm-modal tm-modal--confirm" role="dialog" aria-modal="true" aria-labelledby="prod-work-delete-title" onKeyDown={e=>{
      if(e.key==='Escape'&&!saving){e.preventDefault();onClose();}
      if(e.key==='Tab'){const buttons=[...e.currentTarget.querySelectorAll('button:not(:disabled)')];if(!buttons.length){e.preventDefault();return;}if(e.shiftKey&&document.activeElement===buttons[0]){e.preventDefault();buttons[buttons.length-1].focus();}else if(!e.shiftKey&&document.activeElement===buttons[buttons.length-1]){e.preventDefault();buttons[0].focus();}}
    }}>
      <div className="tm-modal-header">
        <div className="tm-modal-header-left"><h2 id="prod-work-delete-title" className="tm-modal-title">{sourceFile?'Delete Source File':'Delete Work Details'}</h2></div>
        <button type="button" className="tm-modal-close" aria-label="Close" disabled={saving} onClick={onClose}>✕</button>
      </div>
      <div className="tm-confirm-body">
        <div className="tm-confirm-icon">🗑️</div>
        <p className="tm-confirm-text">Are you sure you want to delete<br/><strong>{row.pdfName||row.chapterArticleBatch||'this record'}</strong>?<br/>{sourceFile?'The source registration and its associated Work Details will be removed. Actual PDFs, linked tasks, employee assignments and work history will remain unchanged.':row.taskCreated?'Only Work Details will be removed. Linked tasks, employee assignments and work history will remain in Task Management.':row.assignmentId?'This action cannot be undone.':'This unsaved record will be removed.'}</p>
        {error&&<p className="error-text" role="alert">{error}</p>}
      </div>
      <div className="tm-modal-footer" style={{justifyContent:'center'}}>
        <button type="button" className="btn-cancel" ref={cancelRef} disabled={saving} onClick={onClose}>Cancel</button>
        <button type="button" className="btn-danger-modal" disabled={saving} onClick={onDelete}>{saving?'Deleting...':'Delete'}</button>
      </div>
    </div>
  </div>,document.body);
};

const FileSplitDropdown = ({row,catalog,prefixes,disabled,onSelect}) => {
  const [open,setOpen]=useState(false),[position,setPosition]=useState(null);
  const [expandedCategory,setExpandedCategory]=useState('');
  const trigger=React.useRef(null),menu=React.useRef(null);
  const state=splitCheckboxState(row.chapterArticleBatch);
  const close=useCallback(()=>setOpen(false),[]);
  useEffect(()=>{if(disabled)setOpen(false);},[disabled]);
  useEffect(()=>{
    if(!open)return;
    (menu.current?.querySelector("input:checked:not(:disabled)")||menu.current?.querySelector("input:not(:disabled)"))?.focus({preventScroll:true});
    const outside=e=>{if(!trigger.current?.contains(e.target)&&!menu.current?.contains(e.target))close();};
    const escape=e=>{if(e.key==='Escape'){close();trigger.current?.focus();}};
    // Keep the menu anchored; close when the table scrolls, but not when the menu itself scrolls.
    const scroll=e=>{if(!menu.current?.contains(e.target))close();};
    document.addEventListener('mousedown',outside);document.addEventListener('keydown',escape);
    window.addEventListener('scroll',scroll,true);window.addEventListener('resize',close);
    return()=>{document.removeEventListener('mousedown',outside);document.removeEventListener('keydown',escape);window.removeEventListener('scroll',scroll,true);window.removeEventListener('resize',close);};
  },[open,close]);
  const toggle=()=>{
    if(open){close();return;}
    const rect=trigger.current.getBoundingClientRect(), width=190;
    const below=window.innerHeight-rect.bottom, above=rect.top;
    const up=below<260&&above>below;
    setPosition({left:Math.max(4,Math.min(rect.left,window.innerWidth-width-4)),width,maxHeight:Math.max(80,Math.min(340,(up?above:below)-8)),...(up?{bottom:window.innerHeight-rect.top+3}:{top:rect.bottom+3})});
    setExpandedCategory('');
    setOpen(true);
  };
  const selectParent=(category,reapply=false)=>{
    setExpandedCategory(current=>current===category?'':category);
    // Expanding the menu preserves existing suffixes. Explicitly clicking a
    // selected parent without a suffix can repair an old imported label.
    if(state.category!==category||(reapply&&row.importedFile&&!state.kind))onSelect(category,'repeat');
  };
  const selectChild=(category,option)=>{onSelect(state.category===category&&state.kind===suffixKind(option)?category:suffixFamily(option),option.numbering);};
  return <>
    <button ref={trigger} type="button" className="inline-select prod-work-chapter prod-work-split-trigger" data-split={state.category} style={prefixStyle(prefixes,state.category)} title={row.chapterArticleBatch||'Select Split'} aria-label="File Split" aria-haspopup="true" aria-expanded={open&&!disabled} disabled={disabled} onClick={toggle}><span>{workCellValue(state.category)}</span><span aria-hidden="true">▾</span></button>
    {open&&!disabled&&position&&createPortal(<div ref={menu} className="prod-record-split-menu" style={position} role="group" aria-label="File Split and suffix options">
      {state.category&&!activeSplitPrefixes(prefixes).some(x=>x.code===state.category)&&<div className="prod-record-split-child">{state.category} (existing)</div>}
      {activeSplitPrefixes(prefixes).map(({code:category})=>{
        const expanded=expandedCategory===category;
        const options=visibleSplitSuffixes(catalog,category);
        return <div key={category} className="prod-record-split-group" data-split={category} style={{color:prefixes.find(x=>x.code===category)?.color}}>
          <div className="prod-record-split-heading">
            <label className="prod-record-split-parent"><input type="checkbox" checked={state.category===category} onChange={()=>selectParent(category,true)}/><span>{category}</span></label>
            <button type="button" className="prod-record-split-expand" aria-label={`${expanded?'Collapse':'Expand'} ${category} suffixes`} aria-expanded={expanded} onClick={()=>selectParent(category)}><span aria-hidden="true">{expanded?'▴':'▾'}</span></button>
          </div>
          {expanded&&<div className="prod-record-split-children">
            {options.map(option=><label key={option.id} className="prod-record-split-child"><input type="checkbox" checked={state.category===category&&state.kind===suffixKind(option)} onChange={()=>selectChild(category,option)}/><span>{option.name.toUpperCase()}</span></label>)}
            {state.category===category&&state.kind&&!options.some(o=>suffixKind(o)===state.kind)&&<label className="prod-record-split-child"><input type="checkbox" checked disabled/><span>{state.kind.toUpperCase()} (existing)</span></label>}
            {row.importedFile&&state.category===category&&<button type="button" className="prod-record-split-clear" onClick={()=>{onSelect('','repeat');setExpandedCategory('');}}>Unclassified</button>}
          </div>}
        </div>;
      })}
    </div>,document.body)}
  </>;
};

const WorkSplitRangeModal = ({rows,prefixes,catalog,isProtected,onClose,onApply}) => {
  const nextId=React.useRef(1);
  const [ranges,setRanges]=useState([{id:0,from:'1',to:'',prefix:'',suffix:''}]);
  const [all,setAll]=useState(false);
  const protectedCount=rows.filter(isProtected).length;
  const plan=planWorkSplitRanges(rows,ranges,prefixes,catalog,all,isProtected);
  const update=(id,field,value)=>setRanges(old=>old.map(r=>r.id===id?{...r,[field]:value,...(field==='prefix'?{suffix:''}:{})}:r));
  const toggleAll=e=>{const checked=e.target.checked;setAll(checked);if(checked)setRanges(old=>[{...old[0],from:'1',to:String(rows.length)}]);};
  const addRange=()=>setRanges(old=>[...old,{id:nextId.current++,from:'',to:'',prefix:'',suffix:''}]);
  useEffect(()=>{const key=e=>{if(e.key==='Escape'){e.stopPropagation();onClose();}};document.addEventListener('keydown',key);return()=>document.removeEventListener('keydown',key);},[onClose]);
  return createPortal(<div className="modal-overlay prod-work-modal-overlay"><div className="tm-modal prod-work-modal prod-split-range-modal" role="dialog" aria-modal="true" aria-label="Assign File Split" onClick={e=>e.stopPropagation()}>
    <div className="tm-modal-header"><h2 className="tm-modal-title">Assign File Split</h2><button type="button" className="tm-modal-close" aria-label="Close" onClick={onClose}>✕</button></div>
    <div className="tm-modal-body">
      <div className="prod-split-range-meta"><span>Total records: <strong>{rows.length}</strong></span><label><input type="checkbox" checked={all} onChange={toggleAll}/> Select All Records</label></div>
      <p className="prod-bulk-hint">Use the S.No values in Work Details, not PDF page numbers. {protectedCount>0?`${protectedCount} linked/protected record(s) cannot be changed in bulk. Select All excludes them.`:''}</p>
      <div className="prod-split-range-list"><table className="prod-work-table"><thead><tr>{['From','To','File Split','Suffix',''].map((h,i)=><th key={i}>{h}</th>)}</tr></thead><tbody>{ranges.map((r,i)=><tr key={r.id}>
        <td><input autoFocus={i===0} aria-label={`From record range ${i+1}`} className="tm-form-input" type="number" min="1" max={rows.length} step="1" disabled={all} value={r.from} onChange={e=>update(r.id,'from',e.target.value)}/></td>
        <td><input aria-label={`To record range ${i+1}`} className="tm-form-input" type="number" min="1" max={rows.length} step="1" disabled={all} value={r.to} onChange={e=>update(r.id,'to',e.target.value)}/></td>
        <td><select aria-label={`File Split range ${i+1}`} className="tm-form-select" value={r.prefix} style={prefixStyle(prefixes,r.prefix)} onChange={e=>update(r.id,'prefix',e.target.value)}><option value="">Select</option>{activeSplitPrefixes(prefixes).map(p=><option key={p.code} value={p.code}>{p.code}</option>)}</select></td>
        <td><select aria-label={`Suffix range ${i+1}`} className="tm-form-select" disabled={!r.prefix} value={r.suffix} onChange={e=>update(r.id,'suffix',e.target.value)}><option value="">No suffix</option>{visibleSplitSuffixes(catalog,r.prefix).map(x=><option key={x.id} value={x.code}>{x.name.toUpperCase()}</option>)}</select></td>
        <td><button type="button" className="prod-work-icon" aria-label={`Remove range ${i+1}`} title="Remove range" disabled={all||ranges.length===1} onClick={()=>setRanges(old=>old.filter(x=>x.id!==r.id))}>🗑️</button></td>
      </tr>)}</tbody></table></div>
      <button type="button" className="prod-bulk-edit-btn prod-split-range-add" disabled={all} onClick={addRange}>+ Add Range</button>
      {plan.error?<p className="prod-bulk-hint" role="status">{plan.error}</p>:<p className="prod-bulk-hint" role="status">{plan.selectedCount} selected · {plan.changedKeys.length} to update{plan.skipped?` · ${plan.skipped} protected skipped`:''}. Apply locally, then Save All.</p>}
    </div>
    <div className="tm-modal-footer"><button type="button" className="btn-cancel" onClick={onClose}>Cancel</button><button type="button" className="btn-create-task" disabled={!!plan.error||!plan.changedKeys.length} onClick={()=>onApply(plan)}>Apply Split</button></div>
  </div></div>,document.body);
};

const SourceFileDropdown = ({sources, value, disabled, onSelect, onDelete, onDeleteAll}) => {
  const [open,setOpen]=useState(false),[position,setPosition]=useState(null);
  const trigger=React.useRef(null),menu=React.useRef(null);
  const close=useCallback(()=>setOpen(false),[]);
  useEffect(()=>{if(disabled)close();},[disabled,close]);
  useEffect(()=>{
    if(!open)return;
    menu.current?.querySelector('button')?.focus({preventScroll:true});
    const outside=e=>{if(!trigger.current?.contains(e.target)&&!menu.current?.contains(e.target))close();};
    const escape=e=>{if(e.key==='Escape'){close();trigger.current?.focus();}};
    const scroll=e=>{if(!menu.current?.contains(e.target))close();};
    document.addEventListener('mousedown',outside);document.addEventListener('keydown',escape);
    window.addEventListener('scroll',scroll,true);window.addEventListener('resize',close);
    return()=>{document.removeEventListener('mousedown',outside);document.removeEventListener('keydown',escape);window.removeEventListener('scroll',scroll,true);window.removeEventListener('resize',close);};
  },[open,close]);
  const toggle=()=>{
    if(open){close();return;}
    const rect=trigger.current.getBoundingClientRect(),width=Math.min(360,Math.max(240,rect.width),window.innerWidth-8);
    const below=window.innerHeight-rect.bottom,above=rect.top,up=below<260&&above>below;
    setPosition({width,left:Math.max(4,Math.min(rect.left,window.innerWidth-width-4)),maxHeight:Math.max(80,Math.min(340,(up?above:below)-8)),...(up?{bottom:window.innerHeight-rect.top+3}:{top:rect.bottom+3})});setOpen(true);
  };
  const label=f=>f.filename+(f.pageCount?` (${f.pageCount} pages)`:'');
  const selected=sources.find(f=>f.id===value);
  return <>
    <button type="button" ref={trigger} className="inline-select prod-source-trigger" disabled={disabled} aria-label="Source file" aria-haspopup="true" aria-expanded={open&&!disabled} onClick={toggle}><span>{selected?label(selected):'Legacy / manual filename'}</span><span aria-hidden="true">▾</span></button>
    {open&&!disabled&&position&&createPortal(<div ref={menu} className="prod-record-split-menu prod-source-menu" role="group" aria-label="Source files" style={position}>
      <button type="button" className="prod-source-choice" aria-pressed={!value} onClick={()=>{onSelect('');close();}}>Legacy / manual filename</button>
      {sources.map(f=><div key={f.id} className="prod-source-option"><button type="button" className="prod-source-choice" aria-pressed={value===f.id} title={label(f)} onClick={()=>{onSelect(f.id);close();}}>{label(f)}</button><button type="button" className="prod-work-icon prod-source-delete" title={`Delete ${f.filename}`} aria-label={`Delete source file ${f.filename}`} onClick={()=>{close();onDelete(f);}}>🗑️</button></div>)}
      {!!sources.length&&<button type="button" className="prod-source-delete-all" onClick={()=>{close();onDeleteAll();}}>🗑️ Delete All</button>}
    </div>,document.body)}
  </>;
};

const ManagePrefixModal=({catalog,onChange,onClose})=>{
 const empty={code:'',color:'#0f766e',active:true};
 const [form,setForm]=useState(empty),[editing,setEditing]=useState(null),[remove,setRemove]=useState(null),[busy,setBusy]=useState(false),[error,setError]=useState('');
 const code=form.code.trim().toUpperCase(), duplicate=catalog.some(x=>!x.deleted&&x.code===code&&x.code!==editing), valid=/^[A-Z]{1,12}$/.test(code)&&!duplicate;
 const path='/jobs/production/work-details/prefixes';
 const reset=()=>{setForm(empty);setEditing(null);setError('');};
 const submit=async()=>{if(busy||(!remove&&!valid))return;setBusy(true);setError('');try{const result=await apiCall(remove?`${path}/${remove}`:editing?`${path}/${editing}`:path,remove?'DELETE':editing?'PUT':'POST',remove?undefined:{...form,code});await onChange(result);setRemove(null);reset();}catch(e){setError(e.message);}finally{setBusy(false);}};
 return createPortal(<div className="modal-overlay prod-work-modal-overlay"><div className="tm-modal prod-work-modal" role="dialog" aria-modal="true" aria-label="Manage Split Prefix" onKeyDown={e=>{if(e.key==='Escape'&&!busy){if(remove)setRemove(null);else onClose();}}}><div className="tm-modal-header"><h2 className="tm-modal-title">Manage Split Prefix</h2><button className="tm-modal-close" disabled={busy} onClick={onClose}>✕</button></div><div className="tm-modal-body">
 <div className="prod-suffix-list" tabIndex={0}><table className="prod-work-table"><thead><tr>{['Prefix Name','Colour','Status','Edit','Delete'].map(h=><th key={h}>{h}</th>)}</tr></thead><tbody>{catalog.filter(x=>!x.deleted).map(x=><tr key={x.code}><td><span style={prefixStyle(catalog,x.code)}>{x.code}</span></td><td><span style={{color:x.color}}>● {x.color}</span></td><td>{x.active?'Active':'Inactive'}</td><td><button type="button" className="prod-work-icon" disabled={busy} aria-label={`Edit ${x.code}`} onClick={()=>{setEditing(x.code);setForm(x);setRemove(null);setError('');}}>✏️</button></td><td><button type="button" className="prod-work-icon" disabled={busy} aria-label={`Delete ${x.code}`} onClick={()=>setRemove(x.code)}>🗑️</button></td></tr>)}</tbody></table></div>
 {remove?<p role="alert">Delete {remove}? Existing records and tasks will remain unchanged.</p>:<><h3>{editing?'Edit Prefix':'Add New Prefix'}</h3><div className="tm-two-col"><label><span className="tm-field-label">Prefix Name</span><input className="tm-form-input" maxLength={12} value={form.code} onChange={e=>setForm(f=>({...f,code:e.target.value.toUpperCase()}))}/></label><label><span className="tm-field-label">Prefix Colour</span><input className="prod-prefix-color-picker" type="color" value={form.color} title="Choose prefix colour" onChange={e=>setForm(f=>({...f,color:e.target.value}))}/></label></div><label className="prod-suffix-active"><input type="checkbox" checked={form.active} onChange={e=>setForm(f=>({...f,active:e.target.checked}))}/> Active</label>{duplicate&&<p className="error-text">Prefix already exists.</p>}</>}{error&&<p className="error-text" role="alert">{error}</p>}</div><div className="tm-modal-footer"><button className="btn-cancel" disabled={busy} onClick={()=>remove?setRemove(null):editing?reset():onClose()}>{remove||editing?'Cancel':'Close'}</button><button className="btn-create-task" disabled={busy||(!remove&&!valid)} onClick={submit}>{busy?'Saving...':remove?'Delete':editing?'Save':'+ Add Prefix'}</button></div></div></div>,document.body);
};

const ManageSuffixModal = ({catalog,prefixes,onChange,onClose}) => {
  const [category,setCategory]=useState(prefixes[0]?.code||'');
  const [form,setForm]=useState({id:null,name:'',numbering:'repeat',active:true});
  const [busy,setBusy]=useState(false), [error,setError]=useState(''), [remove,setRemove]=useState(null);
  const reset=()=>{setForm({id:null,name:'',numbering:'repeat',active:true});setError('');};
  const changeCategory=c=>{setCategory(c);reset();};
  const valid=!!category&&/^[A-Za-z]{1,30}$/.test(form.name.trim())&&!(category==='FM'&&form.name.trim().toLowerCase()==='fm');
  const code=form.name.trim().toLowerCase();
  const duplicate=managedSplitSuffixes(catalog,category).some(x=>x.code===code&&x.id!==form.id);
  const path='/jobs/production/work-details/suffixes';
  const submit=async()=>{
    if(busy||!valid||duplicate)return;
    setBusy(true);setError('');
    try{const result=await apiCall(form.id?`${path}/${form.id}`:path,form.id?'PUT':'POST',{category,name:form.name.trim().toUpperCase(),numbering:'repeat',active:form.active});onChange(result);reset();}
    catch(e){setError(e.message);}finally{setBusy(false);}
  };
  const deleteSuffix=async()=>{
    if(busy||!remove)return;
    setBusy(true);setError('');
    try{const result=await apiCall(`${path}/${remove.id}`,'DELETE');onChange(result);setRemove(null);reset();}
    catch(e){setError(e.message);}finally{setBusy(false);}
  };
  return createPortal(<div className="modal-overlay prod-work-modal-overlay"><div className={`tm-modal ${remove?'tm-modal--confirm':'prod-work-modal'}`} role="dialog" aria-modal="true" aria-label={remove?'Delete Split Suffix':'Manage Split Suffix'} onKeyDown={e=>{if(e.key==='Escape'&&!busy){if(remove)setRemove(null);else onClose();}}}>
    <div className="tm-modal-header"><h2 className="tm-modal-title">{remove?'Delete Split Suffix':'Manage Split Suffix'}</h2><button type="button" className="tm-modal-close" disabled={busy} aria-label="Close" onClick={()=>remove?setRemove(null):onClose()}>✕</button></div>
    {remove?<><div className="tm-confirm-body"><div className="tm-confirm-icon">🗑️</div><p className="tm-confirm-text">Are you sure you want to remove <strong>{remove.name.toUpperCase()}</strong> from {remove.category}?<br/>Existing records and task names will remain unchanged. You can add the same suffix again later.</p>{error&&<p className="error-text" role="alert">{error}</p>}</div><div className="tm-modal-footer" style={{justifyContent:'center'}}><button type="button" className="btn-cancel" disabled={busy} onClick={()=>{setRemove(null);setError('');}}>Cancel</button><button type="button" className="btn-danger-modal" disabled={busy} onClick={deleteSuffix}>{busy?'Deleting...':'Delete'}</button></div></>:<>
      <div className="tm-modal-body"><div className="prod-work-toolbar prod-suffix-tabs">{prefixes.map(({code:c})=><button key={c} type="button" className={c===category?'prod-bulk-edit-btn prod-suffix-tab-selected':'prod-bulk-deselect-btn'} data-split={c} style={c===category?prefixStyle(prefixes,c):undefined} disabled={busy} onClick={()=>changeCategory(c)} aria-pressed={category===c}>{c}</button>)}</div>
      <div key={category} className="prod-suffix-list" role="region" aria-label={`${category} suffix table`} tabIndex={0}><table className="prod-work-table"><thead><tr>{['Suffix Name','Numbering','Status','Edit','Delete'].map(h=><th key={h}>{h}</th>)}</tr></thead><tbody>{managedSplitSuffixes(catalog,category).map(x=><tr key={x.id}><td>{x.name.toUpperCase()}</td><td>On repeat</td><td>{x.active?'Active':'Inactive'}</td><td><button type="button" className="prod-work-icon" aria-label={`Edit ${x.name}`} disabled={busy} onClick={()=>{setForm({id:x.id,name:x.name.toUpperCase(),numbering:x.numbering,active:x.active});setError('');}}>✏️</button></td><td><button type="button" className="prod-work-icon" aria-label={`Delete ${x.name}`} disabled={busy} onClick={()=>{setRemove(x);setError('');}}>🗑️</button></td></tr>)}</tbody></table></div>
      <h3>{form.id?'Edit Suffix':'Add New Suffix'}</h3><div className="tm-two-col"><label><span className="tm-field-label">Suffix Name</span><input className="tm-form-input" maxLength={30} placeholder="e.g. PREF" value={form.name} disabled={busy} onChange={e=>setForm(f=>({...f,name:e.target.value.toUpperCase()}))}/></label><label><span className="tm-field-label">Numbering Type</span><input className="tm-form-input" value="Number only when repeated" readOnly/></label></div>
      <label className="prod-suffix-active"><input type="checkbox" checked={form.active} disabled={busy} onChange={e=>setForm(f=>({...f,active:e.target.checked}))}/> Active</label>
      {valid&&<p className="prod-work-meta">Example: {sourceArticleName(sourceSplitLabel([],{id:'example',filename:'Book'},category,category==='FM'&&code==='fm'?'':code,false,form.numbering),'Book')}</p>}
      {duplicate&&<p className="error-text" role="alert">This suffix already exists. Edit or reactivate it instead.</p>}{!valid&&form.name&&<p className="error-text">Use 1–30 letters and select an existing prefix.</p>}{error&&<p className="error-text" role="alert">{error}</p>}</div>
      <div className="tm-modal-footer"><button type="button" className="btn-cancel" disabled={busy} onClick={form.id?reset:onClose}>{form.id?'Cancel Edit':'Close'}</button><button type="button" className="btn-create-task" disabled={busy||!valid||duplicate} onClick={submit}>{busy?'Saving...':form.id?'Save':'+ Add Suffix'}</button></div></>}
  </div></div>,document.body);
};

const WorkDetailsReportModal = ({jobId,unsaved,onClose}) => {
  const choices=[['xlsx','Work Details Report (.xlsx)','Editable spreadsheet','📊'],['pdf','Work Details Report (.pdf)','Printable Production report','📄'],['checklist','Checklist Report (.pdf)','Separate Final Validation Checklist PDF','📋']];
  const [selected,setSelected]=useState({xlsx:true,pdf:true,checklist:true});
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState('');
  const downloading=React.useRef(false);
  const active=choices.filter(([key])=>selected[key]);
  const download=async()=>{
    if(unsaved||downloading.current||!active.length)return;
    downloading.current=true;setBusy(true);setError('');
    try {
      // Each file is independent: a failed report must not block the others.
      const failures=[];
      const requested=[];
      for(const [key,label] of active) {
        try {
          const report=await apiCall(key==='checklist'?`/validation-checklists/${jobId}/report`:`/jobs/${jobId}/production/work-details/report?format=${key}&includeChecklist=false`);
          downloadReport(report);
          requested.push(label);
          // Leave only failed selections checked for retry; avoid duplicate downloads.
          setSelected(prev=>({...prev,[key]:false}));
        } catch(e) {
          failures.push(`${label}: ${e.message||'Could not generate or download this report.'}`);
        }
      }
      if(failures.length) {
        setError([...failures,...(requested.length?[`Download requested: ${requested.join(', ')}. Check your browser downloads. Retry the remaining selected reports.`]:[])].join('\n'));
      } else onClose();
    } finally {downloading.current=false;setBusy(false);}
  };
  return createPortal(<div className="modal-overlay prod-work-modal-overlay" onClick={()=>{if(!downloading.current)onClose();}}>
    <div className="tm-modal prod-work-report-modal" role="dialog" aria-modal="true" aria-label="Save Work Details Report" onClick={e=>e.stopPropagation()} onKeyDown={e=>{if(e.key==='Escape'&&!downloading.current)onClose();}}>
      <div className="tm-modal-header"><h2 className="tm-modal-title">Save Work Details Report</h2><button type="button" className="tm-modal-close" disabled={busy} onClick={onClose} aria-label="Close">✕</button></div>
      <div className="tm-modal-body">
        <p className="prod-bulk-hint">Select the reports to download as separate files. Allow multiple downloads in your browser if prompted.</p>
        {unsaved&&<p className="tm-form-error" role="alert">There are unsaved Work Details changes. Close this popup and click Save All (or save the changed records) before downloading.</p>}
        <div className="prod-report-formats" role="group" aria-label="Reports to download">
          {choices.map(([key,label,description,icon])=><label key={key} className={`prod-report-format ${selected[key]?'selected':''}`}>
            <input type="checkbox" checked={selected[key]} disabled={busy} onChange={e=>{const checked=e.target.checked;setSelected(prev=>({...prev,[key]:checked}));}} autoFocus={key==='xlsx'}/><span className="prod-report-format-icon" aria-hidden="true">{icon}</span><span><strong>{label}</strong><small>{description}</small></span>
          </label>)}
        </div>
        {error&&<div className="tm-form-error" role="alert">{error}</div>}
      </div>
      <div className="tm-modal-footer"><button type="button" className="btn-cancel" disabled={busy} onClick={onClose}>{unsaved?'Close':'Cancel'}</button><button type="button" className="btn-create-task prod-work-report-btn" disabled={busy||unsaved||!active.length} onClick={download}>{busy?'Generating...':`Download (${active.length})`}</button></div>
    </div>
  </div>,document.body);
};

  const getProjectBadgeClass = (projectName) => {
    if (!projectName) return 'proj-badge-default';
    let hash = 0;
    for (let i = 0; i < projectName.length; i++) {
      hash = projectName.charCodeAt(i) + ((hash << 5) - hash);
    }
    const index = Math.abs(hash) % 8;
    return `proj-badge proj-badge-${index}`;
  };

// The same allocation display is used in both permission modes. It never edits a record.
const WorkAllocationDisplay = ({value,label,kind=''}) => (
  <div className={`employee-input-wrapper prod-work-employee-display${kind?` prod-work-${kind}-display`:''}`}>
    <span className="inline-employee-input prod-work-allocation-text" title={String(workCellValue(value))} aria-label={`${label}: ${workCellValue(value)}`}>{workCellValue(value)}</span>
  </div>
);

// A single plain-text document per Work Details record, not a comment thread.
const WorkNoteIcon = ({row,index,onOpen}) => <button type="button" className="prod-work-note-button" data-has-note={!!row.note?.content?.trim()} title={row.note?.content?.trim()?'Open saved note':'Open sticky note'} aria-label={`Open note row ${index+1}`} onClick={e=>onOpen(row,e.currentTarget.getBoundingClientRect())}><svg viewBox="0 0 24 24" width="19" height="19" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M4 3h16v11l-7 7H4zM13 21v-7h7M7 7h9M7 11h6"/></svg></button>;

// Prefer the space above the clicked note; keep the entire floating panel visible.
const workNotePosition = (anchor,width,height,viewportWidth,viewportHeight) => {
  const edge=8,gap=8;
  const maxLeft=Math.max(edge,viewportWidth-width-edge),maxTop=Math.max(edge,viewportHeight-height-edge);
  const above=anchor.top-gap-height,below=anchor.bottom+gap;
  const top=above>=edge?above:below<=maxTop?below:Math.max(edge,Math.min(above,maxTop));
  return {left:Math.max(edge,Math.min(anchor.left+anchor.width/2-width/2,maxLeft)),top};
};
const WorkNoteModal = ({job,row,anchor,canManage,onClose,onSaved,persistRecord,guardRef}) => {
  const [recordId,setRecordId]=useState(row.assignmentId||null);
  const [saved,setSaved]=useState({content:'',revision:0});
  const [content,setContent]=useState('');
  const [loading,setLoading]=useState(!!row.assignmentId);
  const [loadFailed,setLoadFailed]=useState(false);
  const [saving,setSaving]=useState(false);
  const [error,setError]=useState('');
  const [retry,setRetry]=useState(0);
  const editor=React.useRef(null),busy=React.useRef(false);
  const panel=React.useRef(null),drag=React.useRef(null);
  const [position,setPosition]=useState(null);
  useLayoutEffect(()=>{
    if(!anchor||!panel.current)return;
    const rect=panel.current.getBoundingClientRect();
    setPosition(workNotePosition(anchor,rect.width,rect.height,window.innerWidth,window.innerHeight));
  },[anchor]);
  const startDrag=e=>{
    if(e.button!==0||e.target.closest('button'))return;
    const rect=panel.current.getBoundingClientRect();
    drag.current={id:e.pointerId,x:e.clientX-rect.left,y:e.clientY-rect.top};
    e.currentTarget.setPointerCapture(e.pointerId);
  };
  const moveDrag=e=>{
    if(drag.current?.id!==e.pointerId)return;
    const rect=panel.current.getBoundingClientRect();
    setPosition({left:Math.max(0,Math.min(e.clientX-drag.current.x,window.innerWidth-rect.width)),top:Math.max(0,Math.min(e.clientY-drag.current.y,window.innerHeight-rect.height))});
  };
  const stopDrag=()=>{drag.current=null;};
  useEffect(()=>{
    const fit=()=>setPosition(old=>{
      if(!old||!panel.current)return old;
      const left=Math.max(0,Math.min(old.left,window.innerWidth-panel.current.offsetWidth));
      const top=Math.max(0,Math.min(old.top,window.innerHeight-panel.current.offsetHeight));
      return left===old.left&&top===old.top?old:{left,top};
    });
    const observer=typeof ResizeObserver==='undefined'?null:new ResizeObserver(fit);
    if(panel.current)observer?.observe(panel.current);
    window.addEventListener('resize',fit);
    return()=>{observer?.disconnect();window.removeEventListener('resize',fit);};
  },[]);
  const dirty=content!==saved.content;
  const endpoint=id=>`/jobs/${job.id}/production/work-details/${id}/note`;
  useEffect(()=>{
    if(!row.assignmentId)return;
    let active=true;setLoading(true);setLoadFailed(false);setError('');
    apiCall(`/jobs/${job.id}/production/work-details/${row.assignmentId}/note`).then(note=>{if(active){setSaved(note);setContent(note.content||'');onSaved(row.assignmentId,note);}}).catch(e=>{if(active){setError(e.message||'Could not load note.');setLoadFailed(true);}}).finally(()=>{if(active)setLoading(false);});
    return()=>{active=false;};
    // The popup is keyed by record and only reloads on explicit request.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  },[job.id,row.assignmentId,retry]);
  useLayoutEffect(()=>{
    if(!loading&&!loadFailed&&editor.current){loadNoteEditor(editor.current,content);if(canManage)editor.current.focus();}
    // Only seed the editor when loading finishes; typing must not reset the selection/undo stack.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  },[loading,loadFailed]);
  const syncEditor=()=>{if(editor.current)setContent(serializeNoteEditor(editor.current));};
  const formatNote=(command,value)=>{
    if(!editor.current||!canManage||saving||loading||loadFailed)return;
    editor.current.focus();
    const selection=window.getSelection();
    if(!selection?.anchorNode||!editor.current.contains(selection.anchorNode))return;
    document.execCommand(command,false,value??null);syncEditor();
  };
  const noteToolGroups=[
    {label:'Font',rows:[[['bold','B','Bold (Ctrl+B)'],['italic','I','Italic (Ctrl+I)'],['underline','U','Underline (Ctrl+U)'],['strikeThrough','abc','Strikethrough'],['removeFormat','Aₓ','Clear formatting']], [['foreColor','A','Black text','#000000'],['foreColor','A','Red text','#b91c1c'],['foreColor','A','Blue text','#1d4ed8'],['hiliteColor','ab','Yellow highlight','#fef08a']]]},
    {label:'Paragraph',rows:[[['insertUnorderedList','☷','Bullet list']], [['insertOrderedList','≡','Numbered list']]]},
    {label:'History',rows:[[['undo','↶','Undo']], [['redo','↷','Redo']]]}
  ];
  const canClose=()=>!busy.current&&(!dirty||window.confirm('Discard unsaved note changes?'));
  useLayoutEffect(()=>{guardRef.current=canClose;return()=>{guardRef.current=null;};});
  const close=()=>{if(canClose())onClose();};
  const saveNote=async()=>{
    if(!canManage||busy.current||loading||loadFailed||!dirty)return;
    if(content.length>10000){setError('Note is too long including formatting. Shorten it before saving.');return;}
    busy.current=true;setSaving(true);setError('');
    try {
      let id=recordId;
      if(!id){id=await persistRecord(row);if(!id)throw new Error('Could not save the new Work Details record. Check its file details; your note text has been retained.');setRecordId(id);}
      const note=await apiCall(endpoint(id),'PUT',{content,revision:saved.revision});
      setSaved(note);setContent(note.content||'');onSaved(id,note);onClose();
    }catch(e){setError(e.message||'Could not save note.');}finally{busy.current=false;setSaving(false);}
  };
  useEffect(()=>{
    if(!dirty&&!saving)return;
    const warn=e=>{e.preventDefault();e.returnValue='';};window.addEventListener('beforeunload',warn);return()=>window.removeEventListener('beforeunload',warn);
  },[dirty,saving]);
  const reload=async()=>{
    if(!recordId||busy.current||!window.confirm('Discard unsaved text and reload the latest saved note?'))return;
    busy.current=true;setLoading(true);setError('');
    try{const note=await apiCall(endpoint(recordId));setSaved(note);setContent(note.content||'');onSaved(recordId,note);setLoadFailed(false);}catch(e){setError(e.message||'Could not reload note.');}finally{busy.current=false;setLoading(false);}
  };
  return createPortal(<div ref={panel} className="tm-modal prod-work-note-modal prod-work-floating-note" role="dialog" aria-modal="false" aria-labelledby="prod-work-note-title" style={position?{...position,right:'auto',bottom:'auto'}:undefined} onClick={e=>e.stopPropagation()} onKeyDown={e=>{if(e.key==='Escape'){e.stopPropagation();close();}else if((e.ctrlKey||e.metaKey)&&e.key.toLowerCase()==='s'){e.preventDefault();saveNote();}}}>
      <div className="tm-modal-header" onPointerDown={startDrag} onPointerMove={moveDrag} onPointerUp={stopDrag} onPointerCancel={stopDrag} onLostPointerCapture={stopDrag}><span className="prod-work-note-job">{job.jobIdCode}</span><h2 id="prod-work-note-title" className="tm-modal-title">{row.pdfName||row.chapterArticleBatch||'New record'}</h2><button type="button" className="tm-modal-close" aria-label="Close note" disabled={saving} onClick={close}>✕</button></div>
      <div className="tm-modal-body prod-work-note-body">
        {!canManage&&<div className="prod-work-note-meta">Read only</div>}
        {!recordId&&canManage&&<p className="prod-bulk-hint">Saving this note will first save the new Work Details record.</p>}
        {loading?<p role="status">Loading note...</p>:loadFailed?<button type="button" className="btn-retry" onClick={()=>setRetry(n=>n+1)}>Try Again</button>:<>
          <div ref={editor} className="prod-work-note-editor prod-work-note-rich" role="textbox" aria-multiline="true" aria-label="File note" aria-readonly={!canManage||saving} contentEditable={canManage&&!saving} suppressContentEditableWarning spellCheck={false} data-placeholder={canManage?'Write your queries here...':'No note available.'} onInput={syncEditor} onPaste={e=>{e.preventDefault();if(canManage&&!saving){document.execCommand('insertText',false,e.clipboardData.getData('text/plain'));syncEditor();}}} onDrop={e=>e.preventDefault()}/>
          {canManage&&<div className="prod-work-note-toolbar" role="toolbar" aria-label="Note formatting">
            {noteToolGroups.map(group=><div className={`prod-note-tool-group prod-note-group-${group.label.toLowerCase()}`} role="group" aria-label={group.label} key={group.label}>
              <div className="prod-note-tool-rows">{group.rows.map((tools,i)=><div className="prod-note-tool-row" key={i}>{tools.map(([command,label,title,value])=><button key={title} type="button" title={title} aria-label={title} disabled={saving} className={`note-tool-${command}`} style={command==='foreColor'?{'--note-ink':value}:command==='hiliteColor'?{'--note-highlight':value}:undefined} onMouseDown={e=>e.preventDefault()} onClick={()=>formatNote(command,value)}>{command==='insertUnorderedList'||command==='insertOrderedList'?<svg width="17" height="16" viewBox="0 0 18 18" aria-hidden="true">{[4,9,14].map((y,j)=><React.Fragment key={y}>{command==='insertUnorderedList'?<circle cx="3" cy={y} r="1.3" fill="currentColor"/>:<text x="0" y={y+2} fontSize="6" fill="currentColor">{j+1}.</text>}<path d={`M7 ${y} H16`} stroke="currentColor" strokeWidth="1.4" strokeLinecap="round"/></React.Fragment>)}</svg>:label}</button>)}</div>)}</div>
              <span className="prod-note-tool-label">{group.label}</span>
            </div>)}
          </div>}
        </>}
        <div className="prod-work-note-meta"><span>Saved size: {content.length}/10000 (including formatting)</span><span>{dirty?'Unsaved changes':saved.revision?'Saved':'No saved note'}</span></div>
        {saved.updatedAt&&<div className="prod-bulk-hint">Last saved by {saved.updatedBy} · {new Date(saved.updatedAt).toLocaleString('en-IN',{timeZone:'Asia/Kolkata'})} IST</div>}
        {error&&<div className="tm-form-error" role="alert">{error}{recordId&&!loadFailed&&<button type="button" className="btn-retry" disabled={saving||loading} onClick={reload}>Reload saved note</button>}</div>}
        <div className="prod-work-note-actions"><button type="button" className="btn-cancel" disabled={saving} onClick={close}>{canManage?'Cancel':'Close'}</button>{canManage&&<button type="button" className="btn-create-task" disabled={!dirty||saving||loading||loadFailed} onClick={saveNote}>{saving?'Saving...':'Save'}</button>}</div>
      </div>
  </div>,document.body);
};

export const remainingPageDisplay=(row,total)=>{
  if(row.taskCreated){
    // Multi-job legacy tasks have no reliable per-file progress; never reuse a combined count.
    return {value:row.remainingPages??null,color:row.progressColor||'pending'};
  }
  return {value:total??null,color:'pending'};
};
const RemainingPagesCell=({row,total})=>{const {value,color}=remainingPageDisplay(row,total);return <td className={`prod-work-page-cell prod-remaining-cell${value==null?'':` prod-remaining-${color}`}`}>{value==null?'—':value}</td>;};
const RemainingLegend=()=> <span className="prod-remaining-legend" aria-label="Remaining Pages colour legend"><span><i className="prod-remaining-badge pending"/>Pending</span><span><i className="prod-remaining-badge hold"/>Hold / WIP</span><span><i className="prod-remaining-badge finish"/>Finish</span></span>;
const ChecklistButton=({onClick})=><span className="prod-checklist-control"><span>FINAL CHECKLIST</span><button type="button" className="prod-checklist-button" aria-label="Open final checklist" title="Open final checklist" onClick={onClick}><svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path fill="currentColor" stroke="none" d="M5 2h10l4 4v16H5z"/><path stroke="#fff" strokeWidth="1.8" d="m8 10 1.5 1.5 2.5-3m-4 8 1.5 1.5 2.5-3M14 10h2m-2 6h2"/></svg></button></span>;
const QcUploadConfirm=({onAnswer,onClose})=>createPortal(<div className="modal-overlay" onClick={onClose}><div className="tm-modal prod-qc-confirm" role="alertdialog" aria-modal="true" aria-labelledby="prod-qc-confirm-title" onClick={e=>e.stopPropagation()}><div className="tm-modal-header"><h2 className="tm-modal-title" id="prod-qc-confirm-title">Confirm QC Upload</h2><button type="button" className="tm-modal-close" onClick={onClose} aria-label="Close">✕</button></div><div className="tm-modal-body">Have you completed and verified all checklist items?</div><div className="tm-modal-footer"><button type="button" className="btn-cancel" onClick={()=>onAnswer(false)}>No</button><button type="button" className="btn-create-task" onClick={()=>onAnswer(true)}>Yes</button></div></div></div>,document.body);
const ManageChecklistModal=({onClose,onSaved})=>{
  const path='/jobs/production/work-details/checklist-template';
  const [catalog,setCatalog]=useState(null),[text,setText]=useState(''),[editing,setEditing]=useState(null),[remove,setRemove]=useState(null),[busy,setBusy]=useState(false),[error,setError]=useState('');
  useEffect(()=>{let live=true;apiCall(path).then(data=>{if(live)setCatalog(data);}).catch(e=>{if(live)setError(e.message);});return()=>{live=false;};},[]);
  const items=catalog?.items||[],clean=text.trim(),duplicate=items.some((x,i)=>i!==editing&&x.toLowerCase()===clean.toLowerCase());
  const valid=!!catalog&&!!clean&&!duplicate&&(editing!==null||items.length<30);
  const reset=()=>{setText('');setEditing(null);setError('');};
  const cancelRemove=()=>{setRemove(null);setError('');};
  const save=async(next)=>{if(busy||!catalog)return;setBusy(true);setError('');try{const updated=await apiCall(path,'PUT',{version:catalog.version,items:next});setCatalog(updated);setRemove(null);reset();onSaved(updated);}catch(e){setError(e.message);}finally{setBusy(false);}};
  const addOrEdit=()=>{if(valid)save(editing===null?[...items,clean]:items.map((x,i)=>i===editing?clean:x));};
  const close=()=>{if(!busy){if(remove!==null)cancelRemove();else onClose();}};
  return createPortal(<div className="modal-overlay prod-work-modal-overlay"><div className={`tm-modal ${remove!==null?'tm-modal--confirm':'prod-work-modal prod-manage-checklist-modal'}`} role="dialog" aria-modal="true" aria-label={remove!==null?'Delete Checklist Item':'Manage Checklist'} onKeyDown={e=>{if(e.key==='Escape')close();}}>
    <div className="tm-modal-header"><h2 className="tm-modal-title">{remove!==null?'Delete Checklist Item':'Manage Checklist'}</h2><button type="button" className="tm-modal-close" disabled={busy} aria-label="Close" onClick={close}>✕</button></div>
    {remove!==null?<><div className="tm-confirm-body"><div className="tm-confirm-icon">🗑️</div><p className="tm-confirm-text">Are you sure you want to remove <strong>{items[remove]}</strong>?<br/>Existing saved checklists will remain unchanged.</p>{error&&<p className="error-text" role="alert">{error}</p>}</div><div className="tm-modal-footer" style={{justifyContent:'center'}}><button type="button" className="btn-cancel" disabled={busy} onClick={cancelRemove}>Cancel</button><button type="button" className="btn-danger-modal" disabled={busy||items.length<=1} onClick={()=>save(items.filter((_,i)=>i!==remove))}>{busy?'Deleting...':'Delete'}</button></div></>:<>
      <div className="tm-modal-body">
        <p className="prod-work-meta">Changes apply to jobs without saved checklist progress. Existing job checklists retain their original items.</p>
        <div className="prod-suffix-list prod-checklist-table-wrap" role="region" aria-label="Checklist items table" tabIndex={0}><table className="prod-work-table"><thead><tr>{['S.No','Checklist Item','Edit','Delete'].map(h=><th key={h}>{h}</th>)}</tr></thead><tbody>
          {!catalog&&!error&&<tr><td colSpan={4}>Loading items…</td></tr>}
          {items.map((item,i)=><tr key={i}><td>{i+1}</td><td>{item}</td><td><button type="button" className="prod-work-icon" aria-label={`Edit ${item}`} disabled={busy} onClick={()=>{setText(item);setEditing(i);setError('');}}>✏️</button></td><td><button type="button" className="prod-work-icon" aria-label={`Delete ${item}`} disabled={busy||items.length<=1} onClick={()=>{setRemove(i);setError('');}}>🗑️</button></td></tr>)}
        </tbody></table></div>
        <h3>{editing===null?'Add New Checklist Item':'Edit Checklist Item'}</h3><label><span className="tm-field-label">Checklist Item</span><input className="tm-form-input" value={text} maxLength={200} disabled={busy||!catalog} onChange={e=>setText(e.target.value)} placeholder="Enter validation requirement"/></label>
        {duplicate&&<p className="error-text" role="alert">This checklist item already exists.</p>}{editing===null&&items.length>=30&&<p className="prod-work-meta">Maximum 30 checklist items.</p>}{error&&<p className="error-text" role="alert">{error}</p>}
      </div><div className="tm-modal-footer"><button type="button" className="btn-cancel" disabled={busy} onClick={()=>editing!==null?reset():onClose()}>{editing===null?'Close':'Cancel Edit'}</button><button type="button" className="btn-create-task" disabled={busy||!valid} onClick={addOrEdit}>{busy?'Saving...':editing===null?'+ Add Item':'Save'}</button></div></>}
  </div></div>,document.body);
};
const ProductionWorkDetails = ({ job, onSaved, onFinalStatusSaved, dirtyRef, requestQcUpload, focusTarget, focusMode, onToggleFocus, lookupCache }) => {
  const [canManage,setCanManage]=useState(false);
  const panelRef=React.useRef(null),recordAreaRef=React.useRef(null);
  useLayoutEffect(()=>{
    const panel=panelRef.current,records=recordAreaRef.current,outer=panel?.closest('.prod-work-scroll');
    if(!panel||!records||!outer)return;
    const fit=()=>{
      const fixedHeight=panel.getBoundingClientRect().height-records.getBoundingClientRect().height;
      const offset=panel.getBoundingClientRect().top-outer.getBoundingClientRect().top+outer.scrollTop;
      const height=Math.max(110,Math.floor(outer.clientHeight-offset-fixedHeight-5));
      const value=`${height}px`;if(records.style.maxHeight!==value)records.style.maxHeight=value;
      const recordHeight=focusMode?value:'';
      if(records.style.height!==recordHeight)records.style.height=recordHeight;
    };
    fit();
    if(typeof ResizeObserver==='undefined'){window.addEventListener('resize',fit);return()=>window.removeEventListener('resize',fit);}
    const observer=new ResizeObserver(fit);observer.observe(outer);
    [...panel.children].filter(x=>x!==records).forEach(x=>observer.observe(x));
    return()=>observer.disconnect();
  });
  const [rows, setRows] = useState([]);
  const [original, setOriginal] = useState({});
  const [orderDirty,setOrderDirty]=useState(false);
  const dragRecord=React.useRef(null);
  const [dragTarget,setDragTarget]=useState(null);
  const [processes, setProcesses] = useState([]);
  const [employees, setEmployees] = useState([]);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [ready, setReady] = useState(false);
  const [rowsLoaded,setRowsLoaded]=useState(false);
  const focusedRowRef=React.useRef(null);
  const focusedOnce=React.useRef('');
  const focusMatches=rows.filter(r=>focusTarget&&(String(r.assignmentId)===focusTarget.assignmentId || (focusTarget.taskId&&(String(r.taskId)===focusTarget.taskId||r.linkedTasks?.some(t=>String(t.id)===focusTarget.taskId)))));
  const exactFocus=focusMatches.find(r=>String(r.assignmentId)===focusTarget?.assignmentId)||(focusMatches.length===1?focusMatches[0]:null);
  const focusKey=exactFocus?.key;
  useLayoutEffect(()=>{
    if(loading||!ready||!focusKey||!focusedRowRef.current||focusedOnce.current===focusKey)return;
    focusedOnce.current=focusKey;
    const row=focusedRowRef.current, wrap=recordAreaRef.current;
    const frame=requestAnimationFrame(()=>{
      if(!row.isConnected||!wrap)return;
      const rowRect=row.getBoundingClientRect(),wrapRect=wrap.getBoundingClientRect();
      wrap.scrollTop+=rowRect.top-wrapRect.top-(wrap.clientHeight-rowRect.height)/2;
      if(!document.querySelector('.prod-validation-modal'))row.focus({preventScroll:true});
    });
    return()=>{cancelAnimationFrame(frame);focusedOnce.current='';};
  },[loading,ready,focusKey]);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [retry, setRetry] = useState(0);
  const loadedJobRef=React.useRef(null);
  const [modal, setModal] = useState(null);
  const [noteRow,setNoteRow]=useState(null);
  const [noteAnchor,setNoteAnchor]=useState(null);
  const noteGuardRef=React.useRef(null);
  const noteRecordIds=React.useRef(new Map());
  const openNote=(row,anchor)=>{
    if(noteRow?.key===row.key || (noteRow && noteRecordIds.current.get(noteRow.key)===row.assignmentId && row.assignmentId)){setNoteAnchor(anchor);return;}
    if(noteGuardRef.current&&!noteGuardRef.current())return;
    setNoteAnchor(anchor);
    setNoteRow(row);
  };
  const [bulkTaskMode,setBulkTaskMode]=useState(false);
  const bulkEditing=bulkTaskMode==='edit';
  // Measure actual column widths (including the optional Bulk Task checkbox).
  // Sticky offsets must follow the rendered table, not hard-coded widths.
  useLayoutEffect(()=>{
    const wrap=recordAreaRef.current,table=wrap?.querySelector(':scope > .prod-work-table');
    const head=table?.tHead?.rows[0];
    if(!head)return;
    const count=head.cells[0]?.classList.contains('prod-bulk-task-select')?9:8;
    const cells=Array.from(head.cells).slice(0,count);
    const sync=()=>{
      let left=0;
      cells.forEach((cell,i)=>{
        table.style.setProperty(`--prod-freeze-${i+1}`,`${left}px`);
        left+=cell.getBoundingClientRect().width;
      });
      table.style.setProperty('--prod-freeze-total-page',`var(--prod-freeze-${count-1})`);
      // On very narrow screens a full freeze would hide the scrollable pane.
      // Restore ordinary horizontal scrolling until there is usable space.
      table.dataset.freeze=wrap.clientWidth>=left+100?'on':'off';
      table.dataset.freezeCount=String(count);
    };
    sync();
    const observer=typeof ResizeObserver==='undefined'?null:new ResizeObserver(sync);
    observer?.observe(wrap);Array.from(head.cells).forEach(cell=>observer?.observe(cell));
    window.addEventListener('resize',sync);
    return()=>{observer?.disconnect();window.removeEventListener('resize',sync);};
  },[loading,rowsLoaded,canManage,bulkTaskMode,focusMode]);
  const [bulkTaskKeys,setBulkTaskKeys]=useState([]);
  const closeBulkTaskMode=()=>{setBulkTaskMode(false);setBulkTaskKeys([]);};
  const [deleteRow,setDeleteRow]=useState(null);
  const [defaultPdfName, setDefaultPdfName] = useState('');
  const [suffixCatalog,setSuffixCatalog]=useState([]);
  const [prefixes,setPrefixes]=useState([]),[managePrefix,setManagePrefix]=useState(false);
  const [bulkPrefix,setBulkPrefix]=useState(''),[bulkSuffix,setBulkSuffix]=useState('');
  const [validation,setValidation]=useState(null),[checklistOpen,setChecklistOpen]=useState(false),[manageChecklist,setManageChecklist]=useState(false);
  const [checklistTarget,setChecklistTarget]=useState(null),[validationError,setValidationError]=useState('');
  const autoChecklistRef=React.useRef('');
  const validationVersion=React.useRef(0);
  const [checklistReload,setChecklistReload]=useState(0);
  const checklistUser=getCurrentUser();
  const checklistAdmin=!!checklistUser?.roles?.includes('Admin');
  // The API returns only the current employee's assignments (all assignments for Admin).
  // On a failed first load, retain retry access for a known Valid assignee.
  const assignedValidFallback=!!checklistUser?.userId&&Object.values(original).some(row=>{
    if(!row.taskCreated)return false;
    const employeeId=String(checklistUser.userId);
    return workSelection(row.processIds,row.processId).some(id=>{
      const name=row.processNames?.[id]||(id===String(row.processId)?row.processName:'')||processes.find(p=>String(p.id)===id)?.name||'';
      if(!/valid/i.test(name))return false;
      const assignedIds=row.processEmployeeIds?.[id];
      if(Array.isArray(assignedIds))return assignedIds.some(id=>String(id)===employeeId);
      return !row.grouped&&workSelection(row.employeeIds,row.employeeId).includes(employeeId);
    });
  });
  const showChecklist=checklistAdmin||(validation?validation.entries.some(e=>!e.approved):!!focusTarget||assignedValidFallback);
  const requestedEntry=focusTarget&&validation?.entries?.find(e=>String(e.assignmentId)===focusTarget.assignmentId);
  useEffect(()=>{
    // The dialog is independent of table loading and never waits for a visibility flag.
    if(!focusTarget||autoChecklistRef.current===focusTarget.assignmentId)return;
    autoChecklistRef.current=focusTarget.assignmentId;
    setChecklistTarget(focusTarget.assignmentId);setChecklistOpen(true);
  },[focusTarget]);
  useEffect(()=>{
    let active=true,busy=false,timer=null;
    const refresh=async()=>{
      if(!active||busy||(!checklistOpen&&document.hidden))return;
      busy=true;
      const version=validationVersion.current;
      try{
        const data=await apiCall(`/validation-checklists/${job.id}`);
        if(active&&version===validationVersion.current){
          setValidation(old=>sameChecklistView(old,data)?old:data);setValidationError('');
          if(data.qcStatus!==job.qcStatus)onSaved(job.id,job.jobIdCode);
        }
      }catch(e){if(active&&version===validationVersion.current)setValidationError(e.message||'Could not load Final Checklist.');}
      finally{busy=false;}
    };
    refresh();
    // Closed checklists are not on the critical live-timer path. Fetch immediately when opened.
    const schedule=()=>{if(!active||checklistOpen)return;timer=window.setTimeout(async()=>{await refresh();schedule();},15000);};
    const visible=()=>{if(!document.hidden&&!checklistOpen)refresh();};
    schedule();
    window.addEventListener('focus',visible);document.addEventListener('visibilitychange',visible);
    return()=>{active=false;window.clearTimeout(timer);window.removeEventListener('focus',visible);document.removeEventListener('visibilitychange',visible);};
  },[job.id,job.qcStatus,checklistOpen,checklistReload]);
  const closeChecklist=()=>{setChecklistOpen(false);setChecklistTarget(null);};
  const openManualChecklist=()=>{setChecklistTarget(null);setValidationError('');setChecklistOpen(true);};
  useEffect(()=>{
    if(!checklistAdmin&&checklistOpen&&validation&&(!showChecklist||(checklistTarget&&validation.entries.some(e=>String(e.assignmentId)===String(checklistTarget)&&e.approved)))){
      setChecklistOpen(false);setChecklistTarget(null);
    }
  },[checklistAdmin,checklistOpen,validation,showChecklist,checklistTarget]);
  const [finalStatus,setFinalStatus]=useState(job.qcStatus||'PENDING');
  const [savedFinalStatus,setSavedFinalStatus]=useState(job.qcStatus||'PENDING');
  const finalDirty=finalStatus!==savedFinalStatus;
  // The checklist PUT already persists approval, task completion and the returned file status.
  const handleChecklistUpdate=next=>{
    validationVersion.current++;
    setValidation(next);
    const newlyApproved=next.entries.some(e=>e.approved&&!validation?.entries.some(old=>old.assignmentId===e.assignmentId&&old.approved));
    if(newlyApproved){
      if(next.qcStatus&&next.qcStatus!==savedFinalStatus){
        setFinalStatus(next.qcStatus);
        setSavedFinalStatus(next.qcStatus);
      }
      // Refresh persisted rows without discarding unrelated unsaved row edits.
      if(!hasChanges)setRetry(n=>n+1);
      onSaved(job.id,job.jobIdCode);
    }else if(next.qcStatus!==job.qcStatus)onSaved(job.id,job.jobIdCode);
    if(checklistTarget&&next.entries.some(e=>String(e.assignmentId)===checklistTarget&&e.approved)){
      closeChecklist();setMessage('Final Checklist approved. Your Valid assignment is complete.');
    }
  };
  const [taskLookups,setTaskLookups]=useState(null);
  useEffect(()=>{setFinalStatus(job.qcStatus||'PENDING');setSavedFinalStatus(job.qcStatus||'PENDING');},[job.id,job.qcStatus]);
  const [manageSuffix,setManageSuffix]=useState(false);
  const [deleteAllOpen,setDeleteAllOpen]=useState(false);
  const [reportOpen,setReportOpen]=useState(false);
  const [rangeOpen,setRangeOpen]=useState(false);
  const [sources,setSources]=useState([]);
  const [sourceId,setSourceId]=useState('');
  const [sourceModal,setSourceModal]=useState(null);
  const [sourceDelete,setSourceDelete]=useState(null);
  const [sourceText,setSourceText]=useState('');
  const [sourcePages,setSourcePages]=useState('');
  const [sourceMode,setSourceMode]=useState('manual');
  const [selectedPdfs,setSelectedPdfs]=useState([]);
  const [pdfProgress,setPdfProgress]=useState(null);
  const pdfReading=React.useRef(false);
  const pdfInputRef=React.useRef(null);
  const resetPdfSelection=()=>{setSourceMode('manual');setSelectedPdfs([]);setPdfProgress(null);};
  const selectSourcePdfs=async files=>{
    if(pdfReading.current||inFlight.current)return;
    const list=Array.from(files||[]);
    if(!list.length)return;
    if(sourceModal==='single'&&list.length!==1){setError('Select exactly one PDF for Add File.');return;}
    if(list.length>1000){setError('Select at most 1000 PDFs at a time.');return;}
    if(list.some(file=>!/\.pdf$/i.test(file.name))){setError('Select PDF files only.');return;}
    pdfReading.current=true;setSourceMode('pdf');setSelectedPdfs([]);setError('');setPdfProgress({done:0,total:list.length});
    try {
      const entries=await readSelectedPdfs(list,(entry,done)=>{
        setSelectedPdfs(old=>[...old,entry]);setPdfProgress({done,total:list.length});
      });
      if(entries.some(x=>x.error))setError('Some PDFs could not be read. Remove those files or enter their counts manually before importing.');
    }catch(e){setError(e.message||'Could not read the selected PDFs.');}
    finally{pdfReading.current=false;setPdfProgress(null);}
  };
  const closeSourceModal=()=>{if(pdfReading.current||inFlight.current)return;setSourceModal(null);setError('');resetPdfSelection();};
  const sourcePreview=(()=>{
    if(!sourceModal)return {entries:[],error:''};
    try {
      if(sourceMode==='pdf'){const entries=selectedPdfs.filter(x=>!x.error).map(x=>sourceImportEntry(x.filename,x.pageCount));return {entries:entries.length?validateSourceEntries(entries):[],error:''};}
      if(!sourceText.trim())return {entries:[],error:''};
      return {entries:sourceModal==='single'?[parseSingleSource(sourceText,sourcePages)]:parseSourceImport(sourceText),error:''};
    }catch(e){return {entries:[],error:e.message};}
  })();
  const sourcePreviewTotal=sourcePreview.entries.reduce((sum,x)=>sum+(x.pageCount||0),0);
  const [saveAllSuccess,setSaveAllSuccess]=useState(false);
  const [savingAll,setSavingAll]=useState(false);
  useEffect(()=>{if(!saveAllSuccess)return;const timer=setTimeout(()=>setSaveAllSuccess(false),3000);return()=>clearTimeout(timer);},[saveAllSuccess]);
  const [savingKeys,setSavingKeys]=useState([]);
  const [successRows,setSuccessRows]=useState({});
  const successTimers=React.useRef(new Map());
  useEffect(()=>{const timers=successTimers.current;return()=>{timers.forEach(clearTimeout);timers.clear();};},[]);
  const clearRowSuccess=key=>{
    if(successTimers.current.has(key)) {clearTimeout(successTimers.current.get(key));successTimers.current.delete(key);}
    setSuccessRows(prev=>prev[key]?{...prev,[key]:false}:prev);
  };
  const markRowSaved=key=>{
    clearRowSuccess(key);
    setSuccessRows(prev=>({...prev,[key]:true}));
    successTimers.current.set(key,setTimeout(()=>{successTimers.current.delete(key);setSuccessRows(prev=>({...prev,[key]:false}));},3000));
  };
  const nextKey = React.useRef(0);
  const inFlight = React.useRef(false);
  const normalizeRows = data => (data || []).map(r => ({...allocationDraft(r), assignedDate: r.assignedDate || ''}));
  const dirty = r => !original[r.key] || workAllocationJson(r) !== workAllocationJson(original[r.key]);
  const changes = rows.filter(dirty);
  const hasChanges=changes.length>0||orderDirty;
  const moveRecord=(fromKey,toKey)=>{
    if(!canManage||!ready||saving||savingAll||inFlight.current||bulkTaskMode||fromKey===toKey)return;
    if(!rows.some(r=>r.key===fromKey)||!rows.some(r=>r.key===toKey))return;
    setRows(old=>moveWorkRecord(old,fromKey,toKey));setOrderDirty(true);setSaveAllSuccess(false);
    setError('');setMessage('Row order changed. Save All to keep the new order.');
  };
  const endRowDrag=()=>{dragRecord.current=null;setDragTarget(null);};
  const refreshDetails=()=>{
    if(loading||saving||inFlight.current||modal||sourceModal||managePrefix||manageSuffix||manageChecklist||rangeOpen||deleteAllOpen||deleteRow||sourceDelete||reportOpen||noteRow)return;
    if((hasChanges||finalDirty)&&!window.confirm('Discard unsaved Work Details changes and refresh?'))return;
    setFinalStatus(savedFinalStatus);
    lookupCache.current.clear();
    setRetry(n=>n+1);
  };
  const refreshIcon=<button type="button" className="prod-bulk-edit-btn prod-work-refresh-btn" title="Refresh Work Details" aria-label="Refresh Work Details" disabled={loading||saving||!ready} onClick={refreshDetails}><svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" strokeWidth="3.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M20 11a8 8 0 1 0-2 6M20 4v7h-7"/></svg></button>;
  const bulkIssueForRow=r=>bulkEditing?bulkLinkedTaskRowIssue(r):bulkTaskRowIssue(r,job.pageCount);
  const eligibleBulkRows=rows.filter(r=>!bulkIssueForRow(r));
  const selectedBulkRows=eligibleBulkRows.filter(r=>bulkTaskKeys.includes(r.key));
  const selectedBulkPages=bulkTaskMode?workSelectedPageCount(selectedBulkRows):0;
  const bulkTaskBusy=saving||!ready||hasChanges;
  const allBulkSelected=eligibleBulkRows.length>0&&selectedBulkRows.length===eligibleBulkRows.length;
  const toggleBulkRow=(key,checked)=>setBulkTaskKeys(old=>checked?[...new Set([...old,key])]:old.filter(x=>x!==key));
  const bulkSelectAllRef=React.useRef(null);
  useLayoutEffect(()=>{if(bulkSelectAllRef.current)bulkSelectAllRef.current.indeterminate=selectedBulkRows.length>0&&!allBulkSelected;},[selectedBulkRows.length,allBulkSelected,bulkTaskMode]);
  useEffect(() => {
    let current = true;
    setLoading(true);setRowsLoaded(false);setReady(false);setCanManage(false);setEmployees([]);setProcesses([]);setError('');setMessage('');closeBulkTaskMode();
    // Every open checks current server-side access. Only reference catalogues are cached,
    // in memory within this Production page and scoped to the authenticated user.
    const actor=getCurrentUser();
    const identity=JSON.stringify([actor?.userId,actor?.roles,actor?.permissions]);
    const lookup=path=>readWorkLookup(lookupCache.current,identity,path,()=>apiCall(path));
    const access=apiCall('/jobs/production/work-details/access');
    const prefixList=access.then(a=>lookup('/jobs/production/work-details/prefixes').catch(err=>{if(a?.canManage===true)throw err;return [];}));
    // Start editing lookups as soon as access is known, without waiting for the allocation query.
    const editing=access.then(a=>a?.canManage===true?Promise.all([
      lookup('/processes'),lookup('/users'),apiCall(`/jobs/${job.id}/production/work-details/pdf-default`),lookup('/jobs/production/work-details/suffixes')
    ]):[[],[],{},[]]);
    const records=Promise.all([access,apiCall(`/jobs/${job.id}/production/work-details`),apiCall(`/jobs/${job.id}/production/work-details/source-files`),prefixList])
      .then(([permission,data,sourceList,prefixes])=>{
        if(!current)return false;
        const drafts=normalizeRows(data);
        if(drafts.some(r=>r.displayOrder!=null))drafts.sort((a,b)=>(a.displayOrder??Infinity)-(b.displayOrder??Infinity)||0);
        else if (!drafts.some(r=>r.pdfName)&&drafts.every(r=>!r.startPage||plainPage(r.startPage))) drafts.sort(pageOrder);
        else if(drafts.some(r=>r.sourceFileId)) {
          const sourceOrder=new Map((sourceList||[]).map((f,i)=>[f.id,i]));
          const labelledSources=new Set(drafts.filter(r=>r.sourceFileId&&r.startPage&&!plainPage(r.startPage)).map(r=>r.sourceFileId));
          drafts.sort((a,b)=>a.sourceFileId&&b.sourceFileId?((sourceOrder.get(a.sourceFileId)??Infinity)-(sourceOrder.get(b.sourceFileId)??Infinity)||(labelledSources.has(a.sourceFileId)?0:pageOrder(a,b))||0):a.sourceFileId?1:b.sourceFileId?-1:0);
        }
        if(drafts.some(r=>!r.assignmentId))throw new Error('Work details are missing assignment identifiers. Restart the updated backend and reload.');
        setPrefixes(prefixes||[]);setSources(sourceList||[]);
        const sameJob=loadedJobRef.current===job.id;
        setSourceId(old=>sameJob&&(sourceList||[]).some(f=>f.id===old)?old:(sourceList||[]).at(-1)?.id||'');
        loadedJobRef.current=job.id;
        setRows(drafts);setOriginal(Object.fromEntries(drafts.map(r=>[r.key,r])));setOrderDirty(false);endRowDrag();
        setSuccessRows({});setSaveAllSuccess(false);setRowsLoaded(true);setLoading(false);
        return permission?.canManage===true;
      });
    // Display persisted records read-only while the edit catalogues load; never enable edits
    // with incomplete lookups or before a successful permission check.
    Promise.allSettled([records,editing]).then(([recordResult,editingResult])=>{
      if(recordResult.status==='rejected')throw recordResult.reason;
      if(editingResult.status==='rejected')throw editingResult.reason;
      const allowed=recordResult.value;const [p,e,defaults,suffixList]=editingResult.value;
      if(!current)return;
      setDefaultPdfName(cleanArticleDefault(defaults?.pdfName));setSuffixCatalog(suffixList||[]);
      setProcesses((p||[]).filter(x=>x.isActive!==false));setEmployees((e||[]).filter(u=>u.isActive!==false));
      setCanManage(allowed);setReady(true);
    }).catch(err=>{if(current)setError(err.message);}).finally(()=>{if(current)setLoading(false);});
    return()=>{current=false;};
    // eslint-disable-next-line react-hooks/exhaustive-deps
  },[job.id,retry]);
  // Only refresh live display fields. Do not fetch notes, filenames, or pending allocation overlays.
  useEffect(()=>{
    if(!ready||loading||saving||modal||checklistOpen)return;
    let active=true,busy=false,timer=null;
    const refreshTimes=async()=>{
      if(!active||busy||inFlight.current||document.hidden)return;
      busy=true;
      try{
        const data=await apiCall(`/jobs/${job.id}/production/work-details/progress`);
        if(!active||inFlight.current)return;
        const byId=new Map((data||[]).map(r=>[r.assignmentId,r]));
        const merge=r=>mergeWorkProgress(r,byId.get(r.assignmentId));
        setRows(old=>mergeProgressRows(old,merge));
        setOriginal(old=>mergeProgressOriginal(old,merge));
      }catch(e){if(active)console.warn('Work Details timer refresh:',e.message);}
      finally{busy=false;}
    };
    const schedule=()=>{if(!active)return;timer=window.setTimeout(async()=>{await refreshTimes();schedule();},5000);};
    const visible=()=>{if(!document.hidden)refreshTimes();};
    schedule();window.addEventListener('focus',visible);document.addEventListener('visibilitychange',visible);
    return()=>{active=false;window.clearTimeout(timer);window.removeEventListener('focus',visible);document.removeEventListener('visibilitychange',visible);};
  },[job.id,retry,ready,loading,saving,modal,checklistOpen]);
  const locked = r => {
    const base = original[r.key] || r;
    return base.assignmentId && (base.pendingTaskConflict || (base.grouped ? base.groupProtected||base.groupConflict : !base.draft && (base.multiJob || String(base.status).toLowerCase() !== 'pending' || Number(base.pagesCompleted) > 0)));
  };
  const suffixProtected = r => !!r.taskCreated||!!locked(r);
  const statusOnly = r => {
    const base=original[r.key];
    return !!base && base.taskCreated && !!r.status && r.status!=='Mixed' && base.status !== r.status && workAllocationJson({...r,status:base.status,pdfName:base.pdfName})===workAllocationJson(base);
  };
  const issue = r => {
    const label = r.chapterArticleBatch || 'New section';
    if (normalizePdfName(r.pdfName).length > 255) return `${label}: File/Article must be 255 characters or fewer.`;
    if (pdfNameOnlyChange(r,original[r.key])) return '';
    if (statusOnly(r)) return '';
    if (String(r.isbn || '').trim().length > 100) return `${label}: ISBN must be 100 characters or fewer.`;
    if (String(r.chapterArticleBatch || '').trim().length > 200) return `${label}: file split must be 200 characters or fewer.`;
    return optionalWorkIssue(r,job.pageCount);
  };
  const update = (key,field,value) => {
    setError(''); setMessage(''); clearRowSuccess(key);setSaveAllSuccess(false);
    setRows(prev=>prev.map(r=>r.key===key?{...r,[field]:value,...(field==='employeeIds'?{employeeId:value[0]||''}:field==='processIds'?{processId:value[0]||''}:{}),...((field==='startPage'||field==='endPage')?{rangeEdited:true}:{}) ,...(field==='endPage'?{autoEndFrom:undefined}:{})}:r));
  };
  const add = (type, afterKey = null) => {
    if (inFlight.current || !ready) return;
    setError(''); setMessage('');
    const key = `new-${++nextKey.current}`;
    setSaveAllSuccess(false);
    setRows(prev=>{
      const prior=prev.find(r=>r.key===afterKey);
      const source=sources.find(f=>f.id===(prior?prior.sourceFileId:sourceId));
      if(!source)return type?insertWorkSplit(prev,type,key,job.pageCount,afterKey,'',defaultPdfName,suffixProtected):prev;
      const row=type?sourceRow(source,key,prev,type):{...sourceRow(source,key,prev,null,false),pdfName:''};
      const i=afterKey==null?prev.length:prev.findIndex(r=>r.key===afterKey)+1;
      return reconcileWorkSuffixes(prev,[...prev.slice(0,i),row,...prev.slice(i)],suffixProtected);
    });
  };
  const registerSources=async()=>{
    if(inFlight.current||pdfReading.current)return;
    let inputs;
    try {
      if(sourceMode==='pdf'&&selectedPdfs.some(x=>x.error))throw new Error('Remove or correct unreadable PDFs before importing.');
      if(sourcePreview.error)throw new Error(sourcePreview.error);
      inputs=validateSourceEntries(sourcePreview.entries);
    }
    catch(e){setError(e.message);return;}
    inFlight.current=true;dirtyRef.current='saving';setSaving(true);setError('');
    try {
      const registered=await apiCall(`/jobs/${job.id}/production/work-details/source-files`,'POST',inputs);
      setSources(old=>[...old.filter(x=>!registered.some(f=>f.id===x.id)),...registered]);
      setSourceId(registered[registered.length-1].id);
      setRows(old=>{
        const next=old.map(r=>{const f=registered.find(x=>x.id===r.sourceFileId);return f?{...r,sourcePageCount:f.pageCount}:r;});
        for(const f of registered)if(!next.some(r=>r.sourceFileId===f.id)){
          let row=sourceRow(f,`new-${++nextKey.current}`,next,null,sourceModal==='bulk');
          if(sourceModal==='bulk')row=initialBulkSplit(row,next,bulkPrefix,bulkSuffix,suffixCatalog);
          next.push(row);
        }
        return reconcileWorkSuffixes(old,next,suffixProtected);
      });
      setOriginal(old=>Object.fromEntries(Object.entries(old).map(([k,r])=>{const f=registered.find(x=>x.id===r.sourceFileId);return [k,f?{...r,sourcePageCount:f.pageCount}:r];})));
      setSourceModal(null);setSourceText('');setSourcePages('');resetPdfSelection();setSaveAllSuccess(false);
      setMessage(sourceModal==='bulk'?(bulkPrefix?'Source files registered and classified. Review pages and Save All.':'Source files registered. Classify the new rows, review page ranges and Save All.'):'Source file registered. Select File Split in the new row and enter page numbers.');
    } catch(e){setError(e.message||'Could not register source files.');}
    finally{inFlight.current=false;setSaving(false);}
  };
  const deleteSources=async(ids)=>{
    if(inFlight.current||!ready)throw new Error('Work Details is busy. Try again.');
    inFlight.current=true;dirtyRef.current='saving';setSaving(true);setError('');setMessage('');
    try {
      const result=await apiCall(`/jobs/${job.id}/production/work-details/source-files/delete`,'POST',ids);
      const fresh=normalizeRows(result),next=reconcileWorkSuffixes(rows,mergeAfterSourceDelete(rows,original,fresh,ids),suffixProtected);
      const remaining=sources.filter(f=>!ids.includes(f.id));
      setSources(remaining);setSourceId(old=>ids.includes(old)?remaining[0]?.id||'':old);
      setRows(next);setOriginal(Object.fromEntries(fresh.map(r=>[r.key,r])));
      rows.filter(r=>ids.includes(r.sourceFileId)).forEach(r=>clearRowSuccess(r.key));setSaveAllSuccess(false);
      setMessage('Source files and associated Work Details removed. Linked tasks and work history retained.');
      dirtyRef.current=next.some(r=>!fresh.some(f=>f.key===r.key&&workAllocationJson(f)===workAllocationJson(r)));
      onSaved(job.id,job.jobIdCode);
    } finally {inFlight.current=false;setSaving(false);}
  };
  const confirmSourceRemove=async()=>{
    if(!sourceDelete||sourceDelete.all)return;
    try{await deleteSources(sourceDelete.ids);setSourceDelete(null);}catch(e){setError(e.message||'Could not delete source file.');}
  };
  const payload=(r,deleting=false)=>({
        assignmentId:r.assignmentId||null,employeeId:workSelection(r.employeeIds,r.employeeId)[0]||null,processId:workSelection(r.processIds,r.processId)[0]||null,
        employeeIds:workSelection(r.employeeIds,r.employeeId),processIds:workSelection(r.processIds,r.processId),grouped:!!r.grouped,
        taskCreatorId:r.taskCreatorId||null,taskCreatorSpecified:true,
        chapterArticleBatch:r.chapterArticleBatch||null,isbn:String((r.assignmentId?r.isbn:job.xmlIsbn)||'').trim(),pdfName:normalizePdfName(r.pdfName),pdfNameOnly:!deleting&&pdfNameOnlyChange(r,original[r.key]),...workRangePayload(r,job.pageCount),
        assignedDate:r.assignedDate||null,dueDate:r.dueDate||null,remarks:r.remarks||null,delete:deleting,
        draft:!!r.draft,clientKey:r.key,status:defaultWorkStatus(r.status),statusOnly:!deleting&&statusOnly(r),sourceFileId:r.sourceFileId||null,importedFile:r.sourceFileId?!!r.importedFile:null
  });
  const save = async (row, deleting=false, candidateRows=rows, extraKeys=[], onRecordSaved=null) => {
    if (!canManage || inFlight.current || !ready) return false;
    const keys=new Set([row.key,...extraKeys]);
    const selected=deleting?[row]:candidateRows.filter(r=>keys.has(r.key)&&dirty(r));
    if(!deleting&&candidateRows.some(r=>!keys.has(r.key)&&dirty(r)&&suffixIdentityChanged(original[r.key],r)&&selected.some(x=>(suffixIdentityChanged(original[x.key],x)||!!original[r.key])&&(relatedNamedSuffix(x,r)||relatedNamedSuffix(original[x.key],r)||relatedNamedSuffix(x,original[r.key]))))){
      setError('Related suffix numbering has changed. Use Save All to save the related records together.');return false;
    }
    if (!selected.length) {setError('');setMessage('Record is already saved.');return true;}
    const problem=deleting?'':selected.map(r=>articleDuplicate(r,candidateRows)?`${r.pdfName}: File/Article already exists in this book.`:issue(r)).find(Boolean);
    if (problem) {setError(problem);return false;}
    inFlight.current=true; dirtyRef.current='saving'; setSaving(true); setError(''); setMessage('');
    setSavingKeys(deleting?[]:selected.map(r=>r.key));
    selected.forEach(r=>clearRowSuccess(r.key));
    try {
      const result=await apiCall(`/jobs/${job.id}/production/work-details`,'PUT',selected.map(r=>payload(r,deleting)));
      const fresh=normalizeRows(result), byKey=new Map(fresh.map(r=>[r.key,r]));
      const savedKeys=new Map((result||[]).filter(r=>r.clientKey).map(r=>[r.clientKey,r.assignmentId]));
      if(!deleting) savedKeys.forEach((id,key)=>noteRecordIds.current.set(key,id));
      const selectedKeys=new Set(selected.map(r=>r.key));
      const next=candidateRows.flatMap(r=>{
        if(selectedKeys.has(r.key)) {const x=deleting?null:byKey.get(savedKeys.get(r.key)||r.key);return x?[x]:[];}
        if(dirty(r)) return [r];
        const x=byKey.get(r.key);return x?[x]:[];
      });
      const displayed=new Set(next.map(r=>r.key));
      fresh.forEach(r=>{if(!displayed.has(r.key))next.push(r);});
      const displayedRows=deleting?reconcileWorkSuffixes(candidateRows,next,suffixProtected):next;
      setRows(displayedRows); setOriginal(Object.fromEntries(fresh.map(r=>[r.key,r])));
      if(!deleting) selected.forEach(r=>{const savedKey=savedKeys.get(r.key)||r.key;if(byKey.has(savedKey))markRowSaved(savedKey);});
      if(!deleting) {
        const latest=selected.filter(x=>!x.sourceFileId&&(original[x.key]?articleBase(x)!==articleBase(original[x.key]):!!articleBase(x))).at(-1);
        if(latest)setDefaultPdfName(cleanArticleDefault(articleBase(latest)));
      }
      setMessage(deleting?(row.taskCreated?'Work Details removed. Linked tasks and work history retained.':'Record deleted.'):row.taskCreated?'Saved in Work Details only. Task updates are separate.':'Saved in Work Details. Click Create Task when ready.');
      dirtyRef.current=displayedRows.some(r=>!byKey.has(r.key)||workAllocationJson(r)!==workAllocationJson(byKey.get(r.key)));
      await onSaved(job.id,job.jobIdCode);
      if(onRecordSaved)onRecordSaved(savedKeys.get(row.key)||byKey.get(row.key)?.assignmentId||null,displayedRows);
      return true;
    } catch(err) {setError(err.message||'Could not save work details.');return false;}
    finally {inFlight.current=false;setSaving(false);setSavingKeys([]);}
  };
  const persistNoteRecord=async row=>{
    const mappedId=noteRecordIds.current.get(row.key);
    const current=rows.find(r=>r.key===row.key || (mappedId&&r.assignmentId===mappedId));
    if(!current||inFlight.current)return null;
    if(current.assignmentId)return current.assignmentId;
    let id=null;const ok=await save(current,false,rows,[],value=>{id=value;});return ok?id:null;
  };
  const syncNote=(id,note)=>{
    setRows(prev=>prev.map(r=>r.assignmentId===id?{...r,note}:r));
    setOriginal(prev=>Object.fromEntries(Object.entries(prev).map(([key,r])=>[key,r.assignmentId===id?{...r,note}:r])));
  };
  const sendTask = async (r, discard=false, allocation=null, taskOptions=null) => {
    if(inFlight.current || !ready || hasChanges || (modal&&!allocation) || !r.assignmentId) return;
    if(!discard && (workTaskUpdateBlocked(r) || (r.taskCreated && !r.pendingTaskChanges))) return;
    if(discard && !window.confirm('Discard saved changes that have not been sent to Task Management?')) return;
    inFlight.current=true; dirtyRef.current='saving'; setSaving(true); setError(''); setMessage('');
    try {
      const endpoint=`/jobs/${job.id}/production/work-details/${r.assignmentId}/${discard?'pending':'create-task'}`;
      const result=await apiCall(endpoint,discard?'DELETE':'POST',allocation?{...payload(allocation),pdfNameOnly:false,taskOptions}:undefined);
      const fresh=normalizeRows(result), byKey=new Map(fresh.map(x=>[x.key,x]));
      const replacement=(result||[]).find(x=>x.clientKey===r.key);
      const next=rows.flatMap(x=>{const y=byKey.get(x.key)|| (x.key===r.key&&replacement?byKey.get(replacement.assignmentId):null);return y?[y]:[];});
      const shown=new Set(next.map(x=>x.key)); fresh.forEach(x=>{if(!shown.has(x.key))next.push(x);});
      setRows(next); setOriginal(Object.fromEntries(fresh.map(x=>[x.key,x]))); dirtyRef.current=false;
      setMessage(discard?'Saved task changes discarded.':r.taskCreated?'Task Management updated.':'Task created successfully.');
      onSaved(job.id,job.jobIdCode);
      if(allocation)setModal(null);
      return true;
    } catch(err) {setError(err.message||'Could not send task to Task Management.');if(taskOptions)throw err;return false;}
    finally {inFlight.current=false;setSaving(false);}
  };
  const openTaskForm=async (row,bulkRows=null,edit=false,handoverOnly=false)=>{
    if(inFlight.current||!canManage||!ready||hasChanges||!!row.taskCreated!==edit||(edit&&(!canEditProductionLinkedTask(getCurrentUser())||!row.assignmentId)))return;
    setError('');inFlight.current=true;dirtyRef.current='saving';setSaving(true);
    try{
      const [projects,clients,workflows,taskEmployees,taskProcesses]=await Promise.all([apiCall('/projects'),apiCall('/clients'),apiCall('/projects/workflows'),edit?apiCall('/users'):Promise.resolve(employees),edit?apiCall('/processes'):Promise.resolve(processes)]);
      setTaskLookups({projects,clients,workflows,employees:taskEmployees,processes:taskProcesses});
      if(edit){
        const choices=linkedTaskChoices(row);
        if(!choices.length)throw new Error('No linked task ID is available. Refresh Work Details and ensure the updated backend is running.');
        if(choices.length>1){setModal({row,allocate:true,linkedChoices:choices});return;}
        const [task,context]=await Promise.all([apiCall(`/tasks/${choices[0].id}`),apiCall(`/tasks/${choices[0].id}/edit-context`)]);
        if(!task||task.id!==choices[0].id)throw new Error('The linked task is no longer available. Refresh Work Details.');
        setModal({row,allocate:true,linkedTask:mapTask(task),linkedChoices:choices,handoverOnly,processSet:context?.processSet||null});
      }else setModal({row,allocate:true,bulkRows});
    }
    catch(e){setError(e.message||'Could not load task form.');}finally{inFlight.current=false;setSaving(false);}
  };
  const chooseLinkedTask=async taskId=>{
    if(inFlight.current||!modal?.linkedChoices?.some(t=>t.id===taskId)||taskId===modal.linkedTask?.id)return;
    if(modal.linkedTask&&!window.confirm('Switch linked task? Unsaved edits in this form will be discarded.'))return;
    inFlight.current=true;setSaving(true);setError('');
    try{
      const [task,context]=await Promise.all([apiCall(`/tasks/${taskId}`),apiCall(`/tasks/${taskId}/edit-context`)]);
      if(!task||task.id!==taskId)throw new Error('The linked task is no longer available.');
      setModal(old=>({...old,linkedTask:mapTask(task),processSet:context?.processSet||null}));
    }catch(e){setError(e.message||'Could not load linked task.');window.alert(e.message||'Could not load linked task.');}
    finally{inFlight.current=false;setSaving(false);}
  };
  const saveLinkedTask=async (form,existingId)=>{
    if(!canManage||!canEditProductionLinkedTask(getCurrentUser())||inFlight.current||!ready||hasChanges||!modal?.linkedTask||existingId!==modal.linkedTask.id||!modal.linkedChoices.some(t=>t.id===existingId))throw new Error('Reload Work Details before updating the linked task.');
    const prepared=prepareLinkedProcessEdit(form,modal.linkedTask,modal.processSet);
    if(prepared.request&&!window.confirm('Update the process set for this file? Existing selected processes retain their task IDs. Other changed fields apply to the selected processes.'))throw new Error('Update cancelled. No changes were saved.');
    form=prepared.taskPayload;
    const sharedChanges=!prepared.request&&modal.row.grouped&&modal.linkedChoices.length>1&&linkedTaskSharedChanges(form,modal.linkedTask);
    if(sharedChanges&&!window.confirm('These allocation fields are shared by the linked tasks in this Work Details record. Apply the changes to all of those tasks?'))throw new Error('Update cancelled. No changes were saved.');
    inFlight.current=true;dirtyRef.current='saving';setSaving(true);setError('');setMessage('');
    try{
      const result=prepared.request?await runBulkOperation(apiCall,`/jobs/${job.id}/production/work-details`,'bulk-task-edit','PUT',prepared.request):await apiCall(`/jobs/${job.id}/production/work-details/${modal.row.assignmentId}/tasks/${existingId}`,'PUT',linkedTaskEditPayload(form,sharedChanges));
      if(!Array.isArray(result))throw new Error('Update response could not be verified. Refresh Work Details before retrying.');
      const fresh=normalizeRows(result),byKey=new Map(fresh.map(r=>[r.key,r]));
      const next=rows.flatMap(r=>byKey.has(r.key)?[byKey.get(r.key)]:[]);
      const shown=new Set(next.map(r=>r.key));fresh.forEach(r=>{if(!shown.has(r.key))next.push(r);});
      setRows(next);setOriginal(Object.fromEntries(fresh.map(r=>[r.key,r])));dirtyRef.current=!!finalDirty;setMessage('Existing linked task updated successfully.');setModal(null);onSaved(job.id,job.jobIdCode);
    }catch(e){setError(e.message||'Could not update linked task.');if(prepared.request&&uncertainBulkError(e)){setModal(null);setReady(false);}throw e;}
    finally{inFlight.current=false;setSaving(false);}
  };
  const saveLinkedRow=async form=>{
    if(!modal?.linkedTask||!canManage||inFlight.current||!ready)throw new Error('Reload Work Details before saving.');
    const row=rows.find(r=>r.key===modal.row.key);
    if(!row)throw new Error('Work Details record is no longer available.');
    const next=workTaskAllocation(row,form);
    if(form.status===modal.linkedTask.status)next.status=row.status;
    if(modal.linkedChoices.length>1){
      next.processIds=row.processIds;next.processId=row.processId;
      next.employeeIds=row.employeeIds;next.employeeId=row.employeeId;
    }
    if(!await saveRecord(next))throw new Error('Work Details row could not be saved. Check the record or its protected allocation.');
  };
  const reassignLinkedTask=async request=>{
    if(!canManage||!canEditProductionLinkedTask(getCurrentUser())||inFlight.current||!ready||hasChanges||!modal?.linkedTask)throw new Error('Reload Work Details before reassigning.');
    inFlight.current=true;dirtyRef.current='saving';setSaving(true);setError('');setMessage('');
    try {
      const result=await apiCall(`/jobs/${job.id}/production/work-details/${modal.row.assignmentId}/tasks/${modal.linkedTask.id}/handover`,'POST',request);
      if(!Array.isArray(result))throw new Error('Reassignment response could not be verified. Refresh before retrying.');
      const fresh=normalizeRows(result),byKey=new Map(fresh.map(r=>[r.key,r]));
      const next=rows.flatMap(r=>byKey.has(r.key)?[byKey.get(r.key)]:[]);const shown=new Set(next.map(r=>r.key));fresh.forEach(r=>{if(!shown.has(r.key))next.push(r);});
      setRows(next);setOriginal(Object.fromEntries(fresh.map(r=>[r.key,r])));dirtyRef.current=!!finalDirty;setModal(null);setMessage(request.shareMode?'Task shared successfully.':'Task reassigned successfully.');onSaved(job.id,job.jobIdCode);
    }catch(e){setError(e.message||'Could not reassign task.');throw e;}
    finally{inFlight.current=false;setSaving(false);}
  };
  const saveOriginalTask=async form=>{
    const row=modal.row;
    if(row.taskCreated)throw new Error('Task already created. Use the Edit Task pencil.');
    const next=workTaskAllocation(row,form);
    const problem=taskAllocationIssue(next,job.pageCount);if(problem)throw new Error(problem);
    const ok=await sendTask(row,false,next,workTaskOptions(form));if(!ok)throw new Error('Task was not created. Reload Work Details and try again.');
  };
  const openBulkTaskForm=()=>{
    if(bulkTaskBusy||inFlight.current||!selectedBulkRows.length)return;
    const chosen=selectedBulkRows.map(r=>({...r}));
    // Reuse the normal Add Task defaults from the first selected record. Its file
    // scope is never copied to other records, and the description starts blank.
    const first=chosen[0];
    openTaskForm({...first,assignedDate:first.assignedDate||localWorkDate(),status:defaultWorkStatus(first.status)},chosen);
  };
  const openBulkLinkedEdit=async()=>{
    if(bulkTaskBusy||inFlight.current||!canManage||!canEditProductionLinkedTask(getCurrentUser())||!selectedBulkRows.length)return;
    const chosen=selectedBulkRows.map(r=>({...r}));
    setError('');inFlight.current=true;dirtyRef.current='saving';setSaving(true);
    try{
      const [projects,clients,workflows,taskEmployees,taskProcesses]=await Promise.all([apiCall('/projects'),apiCall('/clients'),apiCall('/projects/workflows'),apiCall('/users'),apiCall('/processes')]);
      setTaskLookups({projects,clients,workflows,employees:taskEmployees,processes:taskProcesses});
      const ids=[...new Set(chosen.flatMap(r=>linkedTaskChoices(r).map(t=>t.id)))];
      const existing=(await apiCall(`/jobs/${job.id}/production/work-details/bulk-edit-context`,'POST',chosen.map(r=>({recordId:r.assignmentId,taskIds:linkedTaskChoices(r).map(t=>t.id)})))).map(mapTask);
      if(existing.length!==ids.length||ids.some(id=>!existing.some(t=>t.id===id)))throw new Error('Task linkage changed. Refresh Work Details.');
      const mixedFields=[];
      const same=(values,key)=>{const equal=values.every(v=>JSON.stringify(v)===JSON.stringify(values[0]));if(!equal)mixedFields.push(key);return equal?values[0]:undefined;};
      const common={employeeIds:same(existing.map(t=>t.employees.map(e=>e.id).sort()),'employeeIds')||[],processIds:same(chosen.map(r=>workSelection(r.processIds,r.processId).sort()),'processIds')||[],date:same(existing.map(t=>t.date),'date')||'',dueDate:same(existing.map(t=>t.dueDate),'dueDate')||'',assignedBy:same(existing.map(t=>t.assignedById),'assignedBy')||null,status:same(existing.map(t=>t.status),'status')||'',title:same(existing.map(t=>t.title),'title')||'',estimateHours:same(existing.map(t=>t.estimateHours),'estimateHours')||'',complexity:same(existing.map(t=>t.complexity),'complexity')||'',serverPath:same(existing.map(t=>t.serverPath),'serverPath')||'',description:same(existing.map(t=>{const text=t.description||'',row=chosen.find(r=>linkedTaskChoices(r).some(x=>x.id===t.id)),first=text.split('\n')[0],identity=first===t.chapter||first===`${t.chapter}_${row?.chapterArticleBatch}`;return identity?text.slice(first.length).replace(/^\n/,''):text;}),'description')||''};
      setModal({bulkLinkedRows:chosen,bulkCommon:common,mixedFields});
    }catch(e){setError(e.message||'Could not load task edit form.');}
    finally{inFlight.current=false;dirtyRef.current=!!finalDirty;setSaving(false);}
  };
  const saveBulkLinkedTasks=async request=>{
    if(inFlight.current||!ready||hasChanges||!canManage||!canEditProductionLinkedTask(getCurrentUser())||!modal?.bulkLinkedRows)throw new Error('Reload Work Details before updating selected tasks.');
    inFlight.current=true;dirtyRef.current='saving';setSaving(true);setError('');setMessage('');
    let committed=false;
    try {
      const result=await runBulkOperation(apiCall,`/jobs/${job.id}/production/work-details`,'bulk-task-edit','PUT',request);
      committed=true;
      if(!Array.isArray(result))throw new Error('Update response could not be verified. Refresh Work Details before retrying.');
      const fresh=normalizeRows(result),byKey=new Map(fresh.map(r=>[r.key,r]));
      const next=rows.flatMap(r=>byKey.has(r.key)?[byKey.get(r.key)]:[]);
      const shown=new Set(next.map(r=>r.key));fresh.forEach(r=>{if(!shown.has(r.key))next.push(r);});
      setRows(next);setOriginal(Object.fromEntries(fresh.map(r=>[r.key,r])));
      setModal(null);closeBulkTaskMode();setMessage(`${request.records.length} records updated successfully.`);onSaved(job.id,job.jobIdCode);
    }catch(e){
      setError(e.message||'Could not update linked tasks.');
      // A network error can occur after commit. Force a refresh before retrying.
      if(committed||uncertainBulkError(e)){setModal(null);closeBulkTaskMode();setReady(false);setError(`${e.message||'Update could not be verified.'} Refresh Work Details before retrying.`);}
      throw e;
    }finally{inFlight.current=false;dirtyRef.current=!!finalDirty;setSaving(false);}
  };
  const saveBulkTasks=async form=>{
    if(inFlight.current||!ready||hasChanges||!modal?.bulkRows?.length)throw new Error('Save Work Details changes before creating tasks.');
    const allocations=modal.bulkRows.map(snapshot=>{
      const row=rows.find(r=>r.key===snapshot.key);
      if(!row||bulkTaskRowIssue(row,job.pageCount))throw new Error('A selected record is no longer eligible. Close the form and review Work Details.');
      const next=workTaskAllocation(row,form),problem=taskAllocationIssue(next,job.pageCount);
      if(problem)throw new Error(`${row.pdfName||row.chapterArticleBatch}: ${problem}`);
      return next;
    });
    inFlight.current=true;dirtyRef.current='saving';setSaving(true);setError('');setMessage('');
    try {
      const result=await runBulkOperation(apiCall,`/jobs/${job.id}/production/work-details`,'bulk-create-task','POST',allocations.map(allocation=>({...payload(allocation),pdfNameOnly:false,statusOnly:false,taskOptions:workTaskOptions(form)})));
      if(!Array.isArray(result))throw new Error('Invalid bulk creation response. Refresh Work Details.');
      const fresh=normalizeRows(result),byKey=new Map(fresh.map(r=>[r.key,r]));
      const confirmed=allocations.map(a=>byKey.get(result.find(r=>r.clientKey===a.key)?.assignmentId||a.key));
      if(confirmed.some(r=>!r?.taskCreated||!r.bulkTaskGroupId)||new Set(confirmed.map(r=>r.bulkTaskGroupId)).size!==1)throw new Error('Bulk creation could not be confirmed. Refresh Work Details.');
      const next=rows.flatMap(r=>byKey.has(r.key)?[byKey.get(r.key)]:[]),seen=new Set(next.map(r=>r.key));
      fresh.forEach(r=>{if(!seen.has(r.key))next.push(r);});
      setRows(next);setOriginal(Object.fromEntries(fresh.map(r=>[r.key,r])));setModal(null);closeBulkTaskMode();setMessage(`Tasks created for all ${allocations.length} selected records.`);onSaved(job.id,job.jobIdCode);
    }catch(e){
      // Do not retry blindly after a possible committed request.
      setModal(null);closeBulkTaskMode();setReady(false);setError(`${e.message||'Bulk creation failed.'} Refresh Work Details before retrying.`);throw e;
    }finally{inFlight.current=false;dirtyRef.current=false;setSaving(false);}
  };
  const saveRecord = async (input,isNew=false,afterKey=null) => {
    if(inFlight.current) return false;
    const row={...input,pdfName:normalizePdfName(input.pdfName)};
    let candidate=rows.map(r=>r.key===row.key?row:r);
    if(isNew){const i=afterKey==null?candidate.length:candidate.findIndex(r=>r.key===afterKey)+1;candidate.splice(i,0,row);}
    candidate=reconcileWorkSuffixes(rows,candidate,suffixProtected);
    if(row.startPage!==original[row.key]?.startPage)candidate=commitWorkStart(candidate,row.key,job.pageCount,locked);
    const plan=prepareWorkBoundaries(candidate,[row.key],original,job.pageCount,locked);
    if(await save(row,false,plan.rows,plan.keys)) {
      if(plan.blocked)setMessage('Saved. Previous section could not be adjusted automatically; check its allocation.');
      return true;
    }
    return false;
  };
  const saveAll=async()=>{
    if(!canManage||(!hasChanges&&!finalDirty)||inFlight.current||savingAll)return;
    setError('');setSaveAllSuccess(false);setSavingAll(true);
    try {
      const plan=prepareWorkBoundaries(rows,changes.map(r=>r.key),original,job.pageCount,locked);
      let savedRows=rows;
      if(!changes.length||await save(changes[0],false,plan.rows,plan.keys,(_id,displayed)=>{savedRows=displayed;})){
        if(orderDirty||(rows.some(r=>r.displayOrder!=null)&&changes.some(r=>!r.assignmentId))){
          inFlight.current=true;dirtyRef.current='saving';setSaving(true);
          try {
            const orderedIds=savedRows.map(r=>r.assignmentId);
            if(orderedIds.some(id=>!id))throw new Error('Save all new records before saving their order.');
            const result=await apiCall(`/jobs/${job.id}/production/work-details/display-order`,'PUT',orderedIds);
            const fresh=normalizeRows(result);
            setRows(fresh);setOriginal(Object.fromEntries(fresh.map(r=>[r.key,r])));setOrderDirty(false);
          }catch(e){setError('Could not save row order: '+e.message);return;}
          finally{inFlight.current=false;setSaving(false);}
        }
        if(finalDirty){inFlight.current=true;dirtyRef.current='saving';setSaving(true);try{const updated=await apiCall(`/jobs/${job.id}/production/work-details/file-status`,'PUT',{qcStatus:finalStatus});setSavedFinalStatus(finalStatus);onFinalStatusSaved(updated);}catch(e){setError('Could not save File Status: '+e.message+(changes.length?' (Work Details records were saved.)':''));return;}finally{inFlight.current=false;setSaving(false);}}

        setSaveAllSuccess(true);
        setMessage(plan.blocked?'All changes saved. Check any protected or invalid previous page boundaries.':finalDirty?'File Status and Work Details saved.':'All Work Details changes saved. No tasks created.');
      }
    } finally {setSavingAll(false);}
  };
  const remove = r => {
    if (inFlight.current || !ready) return;
    setError(''); setDeleteRow(r);
  };
  const confirmRemove = async () => {
    if(!deleteRow||inFlight.current||!ready) return;
    if(!deleteRow.assignmentId){setRows(prev=>reconcileWorkSuffixes(prev,prev.filter(x=>x.key!==deleteRow.key),suffixProtected));setDeleteRow(null);return;}
    if(await save(original[deleteRow.key]||deleteRow,true)) setDeleteRow(null);
  };
  const confirmDeleteAll=async()=>{
    if(inFlight.current||!ready)throw new Error('Work Details is busy. Try again.');
    const selected=savedWorkDeleteRows(original);
    if(selected.length>1000)throw new Error('The existing batch endpoint supports at most 1000 records. No records were removed.');
    inFlight.current=true;dirtyRef.current='saving';setSaving(true);setError('');setMessage('');
    try {
      const result=selected.length?await apiCall(`/jobs/${job.id}/production/work-details`,'PUT',selected.map(r=>payload(r,true))):[];
      const fresh=normalizeRows(result);
      // If another user added a record meanwhile, keep it rather than deleting an unseen record.
      setRows(fresh);setOriginal(Object.fromEntries(fresh.map(r=>[r.key,r])));setOrderDirty(false);
      successTimers.current.forEach(clearTimeout);successTimers.current.clear();setSuccessRows({});setSaveAllSuccess(false);
      dirtyRef.current=false;
      setMessage(fresh.length?'Selected records removed. Other newly saved records were retained.':'All Work Details removed. Source files, linked tasks and work history retained.');
      if(selected.length)onSaved(job.id,job.jobIdCode);
    } finally {inFlight.current=false;setSaving(false);}
  };
  useLayoutEffect(()=>{dirtyRef.current=inFlight.current?'saving':!!modal||!!noteRow||!!sourceModal||deleteAllOpen||!!sourceDelete||managePrefix||manageSuffix||manageChecklist||rangeOpen||finalDirty||hasChanges;return()=>{dirtyRef.current=false;};});
  const employeeName=(id,name)=>name||employees.find(u=>String(u.id)===String(id))?.fullName||employees.find(u=>String(u.id)===String(id))?.userCode||'—';
  const activeSource=sources.find(f=>f.id===sourceId);
  const info=[['Client',job.clientName],['Project',job.projectName],['Task Name',job.workflowName],['Receive Date',fmtDate(job.receiveDate)],['Job ID',job.jobIdCode],['ISBN',job.xmlIsbn],['Batch',job.batch],['Title Name',job.titleName],['Page',job.pageCount],['PDF Type',job.pdfInputType],['Complexity',job.complexity]];
  const pageTotals=workPageTotals(rows,job.pageCount);
  const footerCounts=workRemainingPages(Object.values(original),job.pageCount);
  const summaryColors=[['f0fdf4','16a34a'],['ede9fe','6d28d9'],['e0f2fe','0369a1'],['fef3c7','92400e'],['dbeafe','1d4ed8'],['e0e7ff','4338ca'],['ffedd5','9a3412'],['fce7f3','be185d'],['ccfbf1','0f766e'],['fae8ff','86198f'],['ecfccb','3f6212']];
  return <section ref={panelRef} className="prod-work-panel" id={`production-work-${job.id}`} aria-label={`Work allocation — ${job.jobIdCode}`}>
    <div className="prod-work-focus-bar">
      <h3>Work Details <span>{job.jobIdCode}</span></h3>
      <button type="button" className="prod-work-focus-btn" aria-pressed={focusMode} aria-label={focusMode?'Restore Production view':'Expand Work Details'} title={focusMode?'Restore Production view':'Expand Work Details'} onClick={onToggleFocus}>
        <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={focusMode?'M4 10h6V4m10 6h-6V4M4 14h6v6m10-6h-6v6':'M10 4H4v6m10-6h6v6M4 14v6h6m10-6v6h-6'}/></svg>
        {focusMode?'Restore':'Focus Mode'}
      </button>
    </div>
    <div className="prod-wds-summary-wrap"><table className="prod-wds-summary-table" aria-label="Book Details Summary">
      <colgroup>{[8,9,10,11,8,12,5,15,4,8,10].map((width,i)=><col key={i} style={{width:`${width}%`}}/>)}</colgroup>
      <thead><tr>{info.map(([label])=><th scope="col" key={label}>{label}</th>)}</tr></thead>
      <tbody><tr>{info.map(([label,value],i)=>{
        const populated=value!=null&&String(value).trim()!==''&&!['—','-'].includes(String(value).trim());
        const [bg,fg]=summaryColors[i];
        const special=populated&&label==='Project'?getProjectBadgeClass(value):'';
        return <td key={label}><strong className={`prod-wds-value ${special}`} style={!special?{backgroundColor:populated?`#${bg}`:'transparent',color:populated?`#${fg}`:'#64748b'}:undefined} title={String(value??'')}>{populated?value:'-'}</strong></td>;
      })}</tr></tbody>
    </table></div>
    {focusTarget&&requestedEntry?.approved&&<div className="prod-work-state" role="status">Final Checklist approved. Your Valid assignment is complete.</div>}
    {focusTarget&&validationError&&<div className="prod-work-state" role="alert">Final Checklist could not load: {validationError}. The task remains WIP. Use Final Checklist to retry.</div>}
    {focusTarget&&ready&&!loading&&validation&&!validationError&&(!requestedEntry||(!requestedEntry.approved&&(!requestedEntry.ready||!requestedEntry.canEdit)))&&<div className="prod-work-state" role="status">The requested checklist is not available for approval. Confirm the assignment and completed work with your admin.</div>}
    {focusTarget&&ready&&!loading&&!focusKey&&<div className="prod-work-state" role="status">The Valid task is linked to this job, but a unique file row could not be identified. Open the checklist to review your assignment.</div>}
    {(!ready||loading)&&showChecklist&&<div className="prod-work-toolbar"><ChecklistButton onClick={openManualChecklist}/></div>}
    {loading?<div className="prod-work-state" role="status"><span className="row-spinner"/> Loading work details...</div>:!canManage?<>
      {error&&<div className="prod-work-state" role="alert"><span className="error-text">{error}</span><button type="button" className="btn-retry" onClick={()=>setRetry(n=>n+1)}>Try Again</button></div>}
      {rowsLoaded&&!ready&&!error&&<div className="prod-work-state" role="status"><span className="row-spinner"/> Loading editing controls...</div>}
      {rowsLoaded&&<>
        <div className="prod-work-toolbar prod-work-source-toolbar"><ProductionDriveLink key={job.id} jobId={job.id} jobCode={job.jobIdCode}/>{refreshIcon}</div>
        <div className="prod-work-table-wrap" ref={recordAreaRef}><table className="prod-work-table prod-work-view-only" aria-label="Work Details (read only)"><thead><tr>{['S.No','File Split','ISBN','File/Article','Start Page','End Page','Total Pages','Employee Assigned','Process','QC / VALID Employee','Task Creator','Assigned Date','Due Date','Complete Time','Remaining Pages','Status','Note'].map(h=>h==='Complete Time'?<th key={h} colSpan={2} scope="colgroup">{h}</th>:<th key={h} rowSpan={2} className={isWorkPageHeading(h)?'prod-work-page-heading':workStackedHeadings[h]?'prod-work-stacked-heading':['Edit','Save','Delete'].includes(h)?'prod-work-compact-action':undefined}>{<WorkColumnHeading label={h}/>}</th>)}</tr><tr className="prod-work-time-subhead"><th scope="col">Start Time</th><th scope="col">End Time</th></tr></thead>
        <tbody>{!rows.length&&<tr><td colSpan={18}>No Work Details records.</td></tr>}{rows.map((r,i)=>{
          const rowEmployee=id=>employeeName(id,r.employeeNames?.[id]||(id===r.employeeId?r.employeeName:''));
          const rowProcess=id=>r.processNames?.[id]||(id===r.processId?r.processName:'')||'—';
          const qcEmployees=workQcEmployees(r,rowProcess,rowEmployee);
          const displayStatus=r.liveStatus||r.status;const statusLabel=workStatusOptions(displayStatus).find(([value])=>value===workDisplayStatus(displayStatus))?.[1]||displayStatus;
          const splitType=splitCategory(r.chapterArticleBatch);
          return <tr key={r.key} ref={r.key===focusKey?focusedRowRef:null} tabIndex={r.key===focusKey?-1:undefined} className={r.key===focusKey?'prod-validation-target-row':undefined}><td>{i+1}</td><td><span className="inline-select prod-work-chapter prod-work-split-trigger prod-work-static-split" data-split={splitType} style={prefixStyle(prefixes,splitType)} title={r.chapterArticleBatch||''}>{workCellValue(r.chapterArticleBatch)}</span></td><td title={job.xmlIsbn||''}><span className="prod-work-isbn-text">{workCellValue(job.xmlIsbn)}</span></td><td className="prod-work-filename-cell">{workCellValue(r.pdfName)}</td><td className="prod-work-page-cell">{workCellValue(r.startPage)}</td><td className="prod-work-page-cell">{workCellValue(r.endPage)}</td><td className="prod-work-page-cell"><span className="prod-work-total-pages-value">{workCellValue(pageTotals[i])}</span></td><td><WorkAllocationDisplay label={`Assigned employees row ${i+1}`} value={workSelection(r.employeeIds,r.employeeId).map(id=>rowEmployee(id)).join(' | ')||'—'}/></td><td><WorkAllocationDisplay kind="process" label={`Processes row ${i+1}`} value={workSelection(r.processIds,r.processId).map(rowProcess).join(' | ')||'—'}/></td><td><WorkAllocationDisplay label={`QC / VALID employees row ${i+1}`} value={qcEmployees||'—'}/></td><td><WorkAllocationDisplay kind="creator" label={`Task creator row ${i+1}`} value={employeeName(r.taskCreatorId,r.taskCreatorName)}/></td><td><WorkTimestamp date={r.assignedDate}/></td><td>{workCellValue(fmtDate(r.dueDate))}</td><td><WorkTimestamp timestamp={r.workwiseStartedAt} completion/></td><td><WorkTimestamp timestamp={r.workwiseEndedAt} completion processSeconds={r.processSeconds}/></td><RemainingPagesCell row={r} total={pageTotals[i]}/><td><span className={`inline-select prod-work-status prod-work-static-status ${workStatusClass(displayStatus)}`}>{statusLabel}</span></td><td><WorkNoteIcon row={r} index={i} onOpen={openNote}/></td></tr>;
        })}</tbody><WorkPageFooter counts={footerCounts} readOnly/></table></div>
        <div className="prod-work-toolbar"><span className="prod-final-status"><span>FINAL STATUS</span><strong className={`inline-select qc-status-pill qc-sp-${savedFinalStatus.toLowerCase()} prod-work-static-status`}>{savedFinalStatus}</strong></span>{showChecklist&&<ChecklistButton onClick={openManualChecklist}/>}<span className="prod-work-meta">{rows.length} records · Read only</span></div>
      </>}
    </>:<>
      <div className="prod-work-toolbar prod-work-source-toolbar">
        <strong>Source File :</strong><SourceFileDropdown sources={sources} value={sourceId} disabled={saving||!ready} onSelect={setSourceId} onDelete={f=>{setError('');setSourceDelete({file:f,ids:[f.id]});}} onDeleteAll={()=>{setError('');setSourceDelete({all:true,ids:sources.map(f=>f.id)});}}/>
        <ProductionDriveLink key={job.id} jobId={job.id} jobCode={job.jobIdCode}/>
        <button type="button" className="prod-bulk-edit-btn prod-source-add-btn" disabled={saving||!ready} onClick={()=>{const empty=activeSource&&!rows.some(r=>r.sourceFileId===activeSource.id);setSourceText(empty?(activeSource.pageCount==null&&/ [0-9]+$/.test(activeSource.filename)?`"${activeSource.filename}"`:activeSource.filename):'');setSourcePages(empty?String(activeSource.pageCount??''):'');setError('');resetPdfSelection();setSourceModal('single');}}>Add File</button>
        <button type="button" className="prod-bulk-edit-btn prod-source-import-btn" disabled={saving||!ready} onClick={()=>{setSourceText('');setSourcePages('');setBulkPrefix('');setBulkSuffix('');setError('');resetPdfSelection();setSourceModal('bulk');}}>Bulk Import</button>
        {bulkTaskMode?<><span className="prod-bulk-task-count" role="status">{selectedBulkRows.length} selected</span>{bulkEditing&&selectedBulkRows.some(r=>r.taskUpdateProtected)&&selectedBulkRows.some(r=>!r.taskUpdateProtected)&&<button type="button" className="prod-bulk-deselect-btn" disabled={saving} title="Keep only unstarted records for employee/process changes" onClick={()=>setBulkTaskKeys(selectedBulkRows.filter(r=>!r.taskUpdateProtected).map(r=>r.key))}>Exclude protected ({selectedBulkRows.filter(r=>r.taskUpdateProtected).length})</button>}<button type="button" className="prod-bulk-deselect-btn" disabled={saving} onClick={closeBulkTaskMode}>{bulkEditing?'Cancel Bulk Edit':'Cancel Bulk Task'}</button><button type="button" className="prod-bulk-edit-btn prod-bulk-task-btn" disabled={bulkTaskBusy||!selectedBulkRows.length} onClick={bulkEditing?openBulkLinkedEdit:openBulkTaskForm}>{bulkEditing?'Edit Tasks':'Create Task'} ({selectedBulkRows.length})</button></>:<><button type="button" className="prod-bulk-edit-btn prod-bulk-task-btn" disabled={bulkTaskBusy||!eligibleBulkRows.length} title={hasChanges?'Save unsaved edits first':'Select multiple saved records without linked tasks'} onClick={()=>{setBulkTaskKeys([]);setBulkTaskMode(true);setError('');setMessage('');}}>Bulk Task</button>{canEditProductionLinkedTask(getCurrentUser())&&<button type="button" className="prod-bulk-edit-btn prod-bulk-task-btn" disabled={bulkTaskBusy||!rows.some(r=>!bulkLinkedTaskRowIssue(r))} title={hasChanges?'Save unsaved edits first':'Select existing linked tasks to edit'} onClick={()=>{setBulkTaskKeys([]);setBulkTaskMode('edit');setError('');setMessage('');}}>Bulk Edit Task</button>}</>}
        {bulkTaskMode&&selectedBulkRows.length>0&&<span className="prod-bulk-selected-pages" role="status" aria-atomic="true"><span>SELECTED PAGES</span><strong>{selectedBulkPages}</strong></span>}
        {refreshIcon}<button type="button" className="prod-bulk-edit-btn prod-manage-prefix-btn" disabled={saving||!ready} onClick={()=>setManagePrefix(true)}>⚙ Manage Prefix</button><button type="button" className="prod-bulk-edit-btn prod-manage-suffix-btn" disabled={saving||!ready} onClick={()=>setManageSuffix(true)}>⚙ Manage Suffix</button><button type="button" className="prod-bulk-edit-btn" disabled={saving||!ready} onClick={()=>setManageChecklist(true)}>⚙ Manage Checklist</button>
      </div>
      {error&&<div className="prod-work-state" role="alert"><span className="error-text">{error}</span>{!ready&&<button type="button" className="btn-retry" onClick={()=>setRetry(n=>n+1)}>Try Again</button>}</div>}
      <div ref={recordAreaRef} className="prod-work-table-wrap"><table className="prod-work-table" aria-label="Book section assignments"><thead><tr>{bulkTaskMode&&<th rowSpan={2} className="prod-bulk-task-select"><input ref={bulkSelectAllRef} type="checkbox" aria-label="Select all eligible Work Details records" checked={allBulkSelected} disabled={bulkTaskBusy||!eligibleBulkRows.length} onChange={e=>setBulkTaskKeys(e.target.checked?eligibleBulkRows.map(r=>r.key):[])}/></th>}{['S.No','File Split','ISBN','File/Article','Start Page','End Page','Total Pages','Employee Assigned','Process','QC / VALID Employee','Task Creator','Assigned Date','Due Date','Complete Time','Remaining Pages','Status','Create Task','Note','Edit','Save','Delete'].map(h=>h==='Complete Time'?<th key={h} colSpan={2} scope="colgroup">{h}</th>:<th key={h} rowSpan={2} className={isWorkPageHeading(h)?'prod-work-page-heading':workStackedHeadings[h]?'prod-work-stacked-heading':['Edit','Save','Delete'].includes(h)?'prod-work-compact-action':undefined}>{h==='File Split'?<span className="prod-split-range-heading">{h}<button type="button" className="prod-split-range-trigger" title="Assign File Split by record range" aria-label="Assign File Split by record range" aria-haspopup="dialog" disabled={saving||!ready||!rows.length} onClick={()=>setRangeOpen(true)}><svg viewBox="0 0 20 20" width="15" height="15" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" aria-hidden="true"><path d="M3 3h2v5M3 8h4M3 12h4l-4 5h4M10 5h7M10 10h7M10 15h7"/></svg></button></span>:<WorkColumnHeading label={h}/>}</th>)}</tr><tr className="prod-work-time-subhead"><th scope="col">Start Time</th><th scope="col">End Time</th></tr></thead>
        <tbody>{rows.length===0&&<tr><td colSpan={bulkTaskMode?23:22}>Use Add File or Bulk Import to create a Work Details record.</td></tr>}{rows.map((r,i)=>{
          const disabled=saving||!ready;
          const splitType=splitCategory(r.chapterArticleBatch), shortcut=workAddSplitChoice(r,prefixes,suffixCatalog);
          const rowEmployee=id=>employeeName(id,r.employeeNames?.[id]||(id===r.employeeId?r.employeeName:''));
          const rowProcess=id=>r.processNames?.[id]||(id===r.processId?r.processName:'')||processes.find(p=>String(p.id)===id)?.name||'—';
          const qcEmployees=workQcEmployees(r,rowProcess,rowEmployee);
          const bulkIssue=bulkTaskMode?bulkIssueForRow(r):'';
          const moveDisabled=disabled||savingAll||!!bulkTaskMode;
          return <tr key={r.key} ref={r.key===focusKey?focusedRowRef:null} tabIndex={r.key===focusKey?-1:undefined}
            onDragOver={e=>{if(!moveDisabled&&dragRecord.current&&dragRecord.current!==r.key){e.preventDefault();e.dataTransfer.dropEffect='move';setDragTarget(r.key);}}}
            onDrop={e=>{if(!dragRecord.current)return;e.preventDefault();if(!moveDisabled)moveRecord(dragRecord.current,r.key);endRowDrag();}}
            className={[bulkTaskMode&&!bulkIssue&&bulkTaskKeys.includes(r.key)?'prod-bulk-task-selected':'',r.key===focusKey?'prod-validation-target-row':'',dragTarget===r.key?'prod-work-row-drop':''].filter(Boolean).join(' ')}>
            {bulkTaskMode&&<td className="prod-bulk-task-select" title={bulkIssue||(bulkEditing?'Select record for bulk task edit':'Select record for bulk task creation')}><input type="checkbox" aria-label={`Select record ${i+1} for bulk task${bulkEditing?' edit':''}`} checked={!bulkIssue&&bulkTaskKeys.includes(r.key)} disabled={bulkTaskBusy||!!bulkIssue} onChange={e=>toggleBulkRow(r.key,e.target.checked)}/></td>}
            <td><div className="prod-work-row-order">
              <span className="prod-work-drag-handle" draggable={!moveDisabled} title="Drag to move this record" aria-hidden="true" onDragStart={e=>{if(moveDisabled){e.preventDefault();return;}dragRecord.current=r.key;e.dataTransfer.effectAllowed='move';e.dataTransfer.setData('text/plain',String(r.key));}} onDragEnd={endRowDrag}>⠿</span>
              <span>{i+1}</span><span className="prod-work-row-arrows">
                <button type="button" title="Move up" aria-label={`Move record ${i+1} up`} disabled={moveDisabled||i===0} onClick={()=>moveRecord(r.key,rows[i-1]?.key)}>▴</button>
                <button type="button" title="Move down" aria-label={`Move record ${i+1} down`} disabled={moveDisabled||i===rows.length-1} onClick={()=>moveRecord(r.key,rows[i+1]?.key)}>▾</button>
              </span></div></td>
            <td><div className="prod-work-chapter-cell"><FileSplitDropdown row={r} catalog={suffixCatalog} prefixes={prefixes} disabled={disabled} onSelect={(choice,numbering)=>{clearRowSuccess(r.key);setSaveAllSuccess(false);setError('');setMessage('');setRows(old=>reconcileWorkSuffixes(old,old.map(x=>x.key===r.key?classifyWorkRow(x,choice,old,numbering):x),suffixProtected));}}/><button type="button" className="prod-bulk-edit-btn prod-work-add-split" data-split={splitType} style={prefixStyle(prefixes,splitType)} title={shortcut===undefined?'Select an active File Split and suffix first':shortcut===null?'Add a section of this source below':`Add ${shortcut.prefix} section below`} aria-label={`Add section below row ${i+1}`} disabled={disabled||shortcut===undefined} onClick={()=>add(shortcut,r.key)}>+</button></div></td>
            <td title={job.xmlIsbn||''}><span className="prod-work-isbn-text">{workCellValue(job.xmlIsbn)}</span></td>
            <td title={r.sourceFileName?`Source: ${r.sourceFileName}`:r.pdfName||''}><ArticleNameCell row={r} disabled={disabled} onChange={value=>{setError('');setMessage('');clearRowSuccess(r.key);setSaveAllSuccess(false);setRows(prev=>reconcileWorkSuffixes(prev,prev.map(x=>x.key===r.key?(x.sourceFileId?{...x,pdfName:normalizePdfName(value)}:changeArticleBase(x,value,prev,!x.assignmentId,recordSuffix(suffixCatalog,x.chapterArticleBatch).numbering)):x),suffixProtected));}}/></td>
            <td className="prod-work-page-cell"><input className="inline-select prod-work-page-input" aria-label={`Start Page row ${i+1}`} type="text" maxLength={48} placeholder="-" value={r.startPage||''} disabled={disabled} onChange={e=>update(r.key,'startPage',e.target.value)} onBlur={()=>{if(r.startPage!==original[r.key]?.startPage)setRows(prev=>commitWorkStart(prev,r.key,job.pageCount,locked));}}/></td>
            <td className="prod-work-page-cell"><div className="prod-work-end-cell"><input className="inline-select prod-work-page-input" aria-label={`End Page row ${i+1}`} type="text" maxLength={48} placeholder="-" value={r.endPage||''} disabled={disabled} onChange={e=>update(r.key,'endPage',e.target.value)}/>{r.sourcePageCount&&!r.endPage&&(!r.startPage||plainPage(r.startPage))&&<button type="button" className="prod-work-icon" title="Use source file last page" disabled={disabled} onClick={()=>update(r.key,'endPage',String(r.sourcePageCount))}>↧</button>}</div></td>
            <td className="prod-work-page-cell"><span className="prod-work-total-pages-value">{workCellValue(pageTotals[i])}</span></td>
            <td><WorkAllocationDisplay label={`Assigned employees row ${i+1}`} value={workSelection(r.employeeIds,r.employeeId).map(id=>rowEmployee(id)).join(' | ')||'—'}/></td>
            <td><WorkAllocationDisplay kind="process" label={`Processes row ${i+1}`} value={workSelection(r.processIds,r.processId).map(rowProcess).join(' | ')||'—'}/></td>
            <td><WorkAllocationDisplay label={`QC / VALID employees row ${i+1}`} value={qcEmployees||'—'}/></td>
            <td><WorkAllocationDisplay kind="creator" label={`Task creator row ${i+1}`} value={employeeName(r.taskCreatorId,r.taskCreatorName)}/></td>
            <td><WorkTimestamp date={r.assignedDate}/></td><td>{workCellValue(fmtDate(r.dueDate))}</td>
            <td><WorkTimestamp timestamp={r.workwiseStartedAt} completion/></td><td><WorkTimestamp timestamp={r.workwiseEndedAt} completion processSeconds={r.processSeconds}/></td><RemainingPagesCell row={r} total={pageTotals[i]}/>
            <td><select className={`inline-select prod-work-status ${workStatusClass(r.liveStatus||r.status)}`} aria-label={`Status for work details row ${i+1}`} value={defaultWorkStatus(dirty(r)||r.pendingTaskChanges?r.status:r.liveStatus||r.status)} disabled={disabled} onChange={e=>update(r.key,'status',e.target.value)}><WorkStatusChoices status={dirty(r)||r.pendingTaskChanges?r.status:r.liveStatus||r.status}/></select>{r.groupConflict&&!r.pendingTaskChanges&&<small title="Linked assignments changed in Tasks. Local editing is allowed; task updates require review.">Review Tasks</small>}</td>
            <td><div className="prod-work-task-actions">
              <button type="button" className="prod-work-create-task" data-created={workTaskIconState(r).created?'true':'false'}
                disabled={r.taskCreated||bulkTaskMode||saving||!ready||hasChanges||!r.assignmentId||workTaskUpdateBlocked(r)}
                aria-label={`${workTaskIconState(r).label}, row ${i+1}`} aria-haspopup={r.taskCreated?undefined:'dialog'}
                title={r.taskCreated?'Task created':hasChanges?'Save unsaved edits first':workTaskUpdateBlocked(r)?'Review protected or changed allocations in Task Management.':workTaskIconState(r).label}
                onClick={r.taskCreated?undefined:()=>{if(!r.chapterArticleBatch||!r.startPage||!r.endPage||optionalWorkIssue(r,job.pageCount)){setError('Select File Split and enter a valid Start and End Page before creating tasks.');return;}setError('');openTaskForm({...r,assignedDate:r.assignedDate||localWorkDate(),status:defaultWorkStatus(r.status)});}}><WorkTaskIcon/></button>
              {r.pendingTaskChanges&&<button type="button" className="prod-work-icon prod-work-task-update" disabled={bulkTaskMode||saving||!ready||hasChanges||!r.assignmentId||workTaskUpdateBlocked(r)} title="Update linked tasks with saved changes" aria-label={`Update linked tasks row ${i+1}`} onClick={()=>sendTask(r)}><svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M20 11a8 8 0 1 0-2 6M20 4v7h-7"/></svg></button>}
              {r.pendingTaskChanges&&<button type="button" className="prod-work-icon" disabled={bulkTaskMode||saving||hasChanges} title="Discard pending task changes" aria-label={`Discard pending task changes row ${i+1}`} onClick={()=>sendTask(r,true)}>↶</button>}
              {r.pendingTaskChanges&&workTaskUpdateBlocked(r)&&<small>Saved locally · Review Tasks</small>}
            </div></td>
            <td><WorkNoteIcon row={r} index={i} onOpen={openNote}/></td>
            <td className="prod-work-compact-action"><button type="button" className="tm-action-btn prod-work-task-edit" title={!r.taskCreated?"Create task first":!canEditProductionLinkedTask(getCurrentUser())?"Task edit access required":hasChanges?"Save unsaved edits first":"Edit Task"} aria-label={`Edit Task row ${i+1}`} disabled={!r.taskCreated||!canEditProductionLinkedTask(getCurrentUser())||bulkTaskMode||saving||!ready||hasChanges||!r.assignmentId||!linkedTaskChoices(r).length} onClick={()=>openTaskForm(r,null,true)}>✏️</button></td>
            <td className="actions-col prod-work-compact-action"><ProductionRowSave isSaving={savingKeys.includes(r.key)} isSuccess={!!successRows[r.key]} isModified={dirty(r)} busy={disabled} label={`Save work details row ${i+1}`} buttonText="" onSave={()=>saveRecord(r)}/></td>
            <td className="prod-work-compact-action"><button type="button" className="prod-work-icon" title={r.taskCreated?'Remove Work Details only; keep linked tasks and history':'Delete allocation'} aria-label={`Delete allocation row ${i+1}`} disabled={saving||!ready} onClick={()=>remove(r)}>🗑️</button></td>
          </tr>;
        })}</tbody><WorkPageFooter counts={footerCounts} bulk={bulkTaskMode}/></table></div>
      <div className="prod-work-toolbar"><label className="prod-final-status"><span>FINAL STATUS</span><select aria-label="File Status" className={`inline-select qc-status-pill qc-sp-${finalStatus.toLowerCase()}`} value={finalStatus} disabled={saving||!ready} onChange={e=>{const next=e.target.value;if(next==='UPLOADED'&&savedFinalStatus!=='UPLOADED'){if(hasChanges){setError('Save Work Details changes before uploading.');return;}requestQcUpload(job);return;}setFinalStatus(next);setSaveAllSuccess(false);}}>{QC_STATUS_OPTIONS.map(x=><option key={x} value={x}>{x}</option>)}</select></label>{showChecklist&&<ChecklistButton onClick={openManualChecklist}/>}<span className="prod-work-meta" role="status">{saving?'Saving...':message|| (changes.length?`${changes.length} unsaved change(s)`:orderDirty?'Unsaved row order':'')}</span><span className="prod-work-meta">{rows.length} records</span>{(hasChanges||finalDirty)&&<button type="button" className="prod-bulk-deselect-btn" disabled={saving} onClick={()=>{setRows(Object.values(original));setOrderDirty(false);endRowDrag();setFinalStatus(savedFinalStatus);setError('');setMessage('');}}>Cancel Changes</button>}<ProductionRowSave isSaving={savingAll} isSuccess={saveAllSuccess&&!hasChanges&&!finalDirty} isModified={hasChanges||finalDirty} busy={saving||!ready} label="Save All Work Details" buttonText="Save All" onSave={saveAll}/><button type="button" className="prod-bulk-edit-btn prod-work-report-btn" disabled={saving||!ready} onClick={()=>setReportOpen(true)}>📥 Save Report</button><button type="button" className="prod-bulk-edit-btn prod-work-delete-all" disabled={saving||!ready||!rows.length} onClick={()=>setDeleteAllOpen(true)}>🗑️ Delete All</button></div>
    </>}
    {noteRow&&<WorkNoteModal key={noteRow.key} job={job} row={noteRow} anchor={noteAnchor} canManage={canManage} onClose={()=>setNoteRow(null)} onSaved={syncNote} persistRecord={persistNoteRecord} guardRef={noteGuardRef}/>}
    {canManage&&<>
    {sourceModal&&createPortal(<div className="modal-overlay prod-work-modal-overlay"><div className="tm-modal prod-work-modal" role="dialog" aria-modal="true" aria-label={sourceModal==='single'?'Add Source File':'Bulk Import Source Files'}>
      <div className="tm-modal-header"><h2 className="tm-modal-title">{sourceModal==='single'?'Add Source File':'Bulk Import Source Files'}</h2><button type="button" className="tm-modal-close" disabled={saving||!!pdfProgress} onClick={closeSourceModal}>✕</button></div>
      <div className="tm-modal-body">
        <div className="prod-source-mode" role="group" aria-label="Source import method">
          <button type="button" aria-pressed={sourceMode==='manual'} disabled={saving||!!pdfProgress} onClick={()=>{setSourceMode('manual');setError('');}}>{sourceModal==='single'?'Manual Entry':'Paste Filenames'}</button>
          <button type="button" aria-pressed={sourceMode==='pdf'} disabled={saving||!!pdfProgress} onClick={()=>{setSourceMode('pdf');setError('');}}>{sourceModal==='single'?'Select PDF':'Select PDF Files'}</button>
        </div>
        {sourceMode==='manual'?(sourceModal==='single'?<>
          <label><span className="tm-field-label">Filename</span><input className="tm-form-input" value={sourceText} disabled={saving} onChange={e=>{setSourceText(e.target.value);setError('');}} placeholder="Chapter01.pdf"/></label>
          <label><span className="tm-field-label">Total Pages (optional)</span><input className="tm-form-input" type="number" min="1" step="1" value={sourcePages} disabled={saving} onChange={e=>{setSourcePages(e.target.value);setError('');}} placeholder="25"/></label>
          <p className="prod-bulk-hint">Enter the filename and page count separately, or enter filename followed by a space and the page count (e.g. Chapter01.pdf 25). Quote a filename ending in a space and digits when no page count is supplied.</p>
        </>:<>
          <label><span className="tm-field-label">Paste filenames, one per line</span><textarea className="tm-form-input prod-source-paste" rows={8} value={sourceText} disabled={saving} onChange={e=>{setSourceText(e.target.value);setError('');}} placeholder={'Prelims 20\nChapter01 80'}/></label>
          <p className="prod-bulk-hint">Optional page count: separate with a space, comma or tab (two Excel columns). For a filename ending in a space and digits with no page count, use quotes, e.g. &quot;Chapter 02&quot;.</p>
        </>):<>
          <div className="prod-pdf-dropzone" onDragOver={e=>{e.preventDefault();e.dataTransfer.dropEffect=saving||pdfProgress?'none':'copy';}} onDrop={e=>{e.preventDefault();if(!saving&&!pdfProgress)selectSourcePdfs(e.dataTransfer.files);}}>
            <strong>{sourceModal==='single'?'Drag and drop a PDF':'Drag and drop PDF files'}</strong>
            <span className="prod-bulk-hint">Page counts are read on this computer. PDF contents are never uploaded.</span>
            <input ref={pdfInputRef} type="file" accept=".pdf,application/pdf" multiple={sourceModal==='bulk'} hidden disabled={saving||!!pdfProgress} onChange={e=>{const files=Array.from(e.target.files||[]);e.target.value='';selectSourcePdfs(files);}}/>
            <button type="button" className="prod-bulk-edit-btn prod-source-add-btn" disabled={saving||!!pdfProgress} onClick={()=>pdfInputRef.current?.click()}>{sourceModal==='single'?'Browse PDF':'Browse PDF Files'}</button>
            {pdfProgress&&<span role="status" className="prod-pdf-progress">Reading PDFs: {pdfProgress.done} / {pdfProgress.total}</span>}
            {!pdfProgress&&selectedPdfs.length>0&&<span className="prod-bulk-hint">Select again to replace the current selection.</span>}
          </div>
          {sourceModal==='single'&&selectedPdfs.length===1&&!selectedPdfs[0].error&&<div className="tm-two-col"><label><span className="tm-field-label">Filename</span><input className="tm-form-input" readOnly value={selectedPdfs[0].filename}/></label><label><span className="tm-field-label">Total Pages</span><input className="tm-form-input" readOnly value={selectedPdfs[0].pageCount}/></label></div>}
        </>}
        {(sourceMode==='pdf'?selectedPdfs.length>0:sourcePreview.entries.length>0)&&<div className="prod-source-count-preview"><div className="prod-source-count-scroll"><table aria-label="Source import preview"><thead><tr><th>Filename</th><th>Total Pages</th>{sourceMode==='pdf'&&<th>Status / Remove</th>}</tr></thead><tbody>
          {(sourceMode==='pdf'?selectedPdfs:sourcePreview.entries).map((entry,i)=><tr key={i}><td title={entry.filename}>{entry.filename}</td><td>{entry.error?<input className="tm-form-input" type="number" min="1" step="1" placeholder="Count + Enter" aria-label={`Page count for ${entry.filename}`} disabled={saving||!!pdfProgress} onKeyDown={e=>{if(e.key==='Enter'){e.preventDefault();e.currentTarget.blur();}}} onBlur={e=>{const value=e.target.value;try{const parsed=sourceImportEntry(entry.filename,value);if(parsed.pageCount)setSelectedPdfs(old=>old.map((x,j)=>j===i?{...parsed,error:'',manual:true}:x));setError('');}catch(err){setError(err.message);}}}/>:entry.pageCount??'—'}</td>{sourceMode==='pdf'&&<td><div className="prod-source-preview-actions"><span className={entry.error?'prod-pdf-error':'prod-pdf-success'} title={entry.error||''}>{entry.error|| (entry.manual?'Manual':'Detected')}</span><button type="button" disabled={saving||!!pdfProgress} className="prod-work-icon" title="Remove PDF" aria-label={`Remove ${entry.filename}`} onClick={()=>{setSelectedPdfs(old=>old.filter((_,j)=>j!==i));setError('');}}>✕</button></div></td>}</tr>)}
        </tbody></table></div><div className="prod-source-count-total"><span>{sourceMode==='pdf'?selectedPdfs.length:sourcePreview.entries.length} file(s){sourceMode==='pdf'&&selectedPdfs.some(x=>x.error)?' · Unreadable files excluded from count':''}</span><strong>Total Page Count: {sourcePreviewTotal}</strong></div></div>}
        {sourceModal==='bulk'&&<><div className="tm-two-col"><label><span className="tm-field-label">Apply File Split to All Files</span><select className="tm-form-select" disabled={saving||!!pdfProgress} value={bulkPrefix} onChange={e=>{setBulkPrefix(e.target.value);setBulkSuffix('');}}><option value="">None</option>{activeSplitPrefixes(prefixes).map(x=><option key={x.code} value={x.code}>{x.code}</option>)}</select></label><label><span className="tm-field-label">Suffix (optional)</span><select className="tm-form-select" disabled={!bulkPrefix||saving||!!pdfProgress} value={bulkSuffix} onChange={e=>setBulkSuffix(e.target.value)}><option value="">No suffix</option>{visibleSplitSuffixes(suffixCatalog,bulkPrefix).map(x=><option key={x.id} value={x.code}>{x.name.toUpperCase()}</option>)}</select></label></div><p className="prod-bulk-hint">Classification applies only to new records and can be changed individually.</p></>}
        <p className="prod-bulk-hint">{sourceModal==='bulk'?'Each PDF gets its own range (1 to its known page count). Unknown counts leave the range blank.':'Start and End Page remain blank for a single source; enter the section ranges manually.'}</p>
        {(error||sourcePreview.error)&&<div className="tm-form-error" role="alert">{error||sourcePreview.error}</div>}
      </div>
      <div className="tm-modal-footer"><button type="button" className="btn-cancel" disabled={saving||!!pdfProgress} onClick={closeSourceModal}>Cancel</button><button type="button" className="btn-create-task" disabled={saving||!!pdfProgress||!!sourcePreview.error||!sourcePreview.entries.length||(sourceMode==='pdf'&&selectedPdfs.some(x=>x.error))} onClick={registerSources}>{saving?'Saving...':sourceModal==='bulk'?'Import Files':'Add File'}</button></div>
    </div></div>,document.body)}
    {sourceDelete?.all&&createPortal(<BulkReconfirmDeleteProductionModal selectedIds={sourceDelete.ids} selectedCount={sourceDelete.ids.length} sourceFiles onClose={()=>{if(!inFlight.current)setSourceDelete(null);}} onDelete={deleteSources}/>,document.body)}
    {sourceDelete&&!sourceDelete.all&&<WorkDetailsDeleteModal sourceFile row={{pdfName:sourceDelete.file.filename}} saving={saving} error={error} onClose={()=>{if(!inFlight.current){setSourceDelete(null);setError('');}}} onDelete={confirmSourceRemove}/>}
    {rangeOpen&&<WorkSplitRangeModal rows={rows} prefixes={prefixes} catalog={suffixCatalog} isProtected={r=>!!r.taskCreated||!!locked(r)} onClose={()=>setRangeOpen(false)} onApply={plan=>{if(inFlight.current||!ready)return;plan.changedKeys.forEach(clearRowSuccess);setRows(plan.rows);setSaveAllSuccess(false);setError('');setMessage(`${plan.changedKeys.length} record(s) classified. Save All to persist changes.`);setRangeOpen(false);}}/>}
    {reportOpen&&<WorkDetailsReportModal jobId={job.id} unsaved={hasChanges||finalDirty} onClose={()=>setReportOpen(false)}/>}
    {deleteAllOpen&&createPortal(<BulkReconfirmDeleteProductionModal selectedCount={rows.length} workDetails onClose={()=>{if(!inFlight.current)setDeleteAllOpen(false);}} onDelete={confirmDeleteAll}/>,document.body)}
    {managePrefix&&<ManagePrefixModal catalog={prefixes} onChange={async list=>{lookupCache.current.clear();setPrefixes(list);setSuffixCatalog(await apiCall('/jobs/production/work-details/suffixes'));}} onClose={()=>setManagePrefix(false)}/>}
    {manageSuffix&&<ManageSuffixModal catalog={suffixCatalog} prefixes={prefixes.filter(x=>!x.deleted)} onChange={list=>{lookupCache.current.clear();setSuffixCatalog(list);}} onClose={()=>setManageSuffix(false)}/>}
    {deleteRow&&<WorkDetailsDeleteModal row={deleteRow} saving={saving} error={error} onClose={()=>{if(!inFlight.current){setDeleteRow(null);setError('');}}} onDelete={confirmRemove}/>}
    {modal?.bulkLinkedRows&&taskLookups&&createPortal(<TaskModal key="bulk-linked-edit" mode="edit" task={null} productionJob={job} productionBulkEdit={{common:modal.bulkCommon,mixedFields:modal.mixedFields,count:modal.bulkLinkedRows.length,totalPages:modal.bulkLinkedRows.reduce((sum,r)=>sum+(Number(workTotalPages(r))||0),0),files:modal.bulkLinkedRows.map(r=>r.pdfName||r.chapterArticleBatch||r.assignmentId),records:modal.bulkLinkedRows.map(r=>({recordId:r.assignmentId,taskIds:linkedTaskChoices(r).map(t=>t.id)})),protectedRows:modal.bulkLinkedRows.some(r=>r.taskUpdateProtected)}} {...taskLookups} onClose={()=>{if(!inFlight.current){setModal(null);setError('');}}} onSave={saveBulkLinkedTasks}/>,document.body)}
    {modal?.allocate&&modal.linkedChoices?.length>1&&!modal.linkedTask&&createPortal(<div className="modal-overlay"><div className="tm-modal" style={{maxWidth:480}} role="dialog" aria-modal="true" aria-label="Select task to edit"><div className="tm-modal-header"><h2 className="tm-modal-title">Select Task</h2><button className="tm-modal-close" disabled={saving} onClick={()=>setModal(null)} aria-label="Close">✕</button></div><div className="tm-modal-body">{modal.linkedChoices.map(t=><div key={t.id} style={{marginBottom:8}}><button type="button" className="tm-form-input" style={{width:'100%',textAlign:'left',cursor:'pointer'}} disabled={saving} onClick={()=>chooseLinkedTask(t.id)}>{t.label}</button></div>)}{error&&<p role="alert">{error}</p>}</div><div className="tm-modal-footer"><button className="btn-cancel" disabled={saving} onClick={()=>setModal(null)}>Cancel</button></div></div></div>,document.body)}
    {modal?.allocate&&(!modal.linkedChoices||modal.linkedTask)&&taskLookups&&createPortal(<TaskModal key={modal.linkedTask?.id||"new"} mode={modal.linkedTask?"edit":"add"} productionJob={modal.linkedTask?null:job} handoverOnly={!!modal.handoverOnly} processSet={modal.processSet||null} productionTaskCreated={!!modal.row.taskCreated&&!modal.linkedTask} productionBulk={modal.bulkRows?{count:modal.bulkRows.length,totalPages:modal.bulkRows.reduce((sum,r)=>sum+(Number(workTotalPages(r))||0),0)}:null} task={modal.linkedTask||{projectId:job.projectId,jobs:[{id:job.id}],processIds:workSelection(modal.row.processIds,modal.row.processId),employees:workSelection(modal.row.employeeIds,modal.row.employeeId).map(id=>({id})),title:'',description:modal.bulkRows?'':modal.row.pdfName||modal.row.chapterArticleBatch,status:({Pending:'PENDING','In Progress':'WIP',Completed:'FINISH'})[modal.row.status]||'PENDING',date:modal.row.assignedDate,dueDate:modal.row.dueDate||'',estimateHours:'0.0',pages:modal.row.startPage&&modal.row.endPage?`${modal.row.startPage} - ${modal.row.endPage}`:'',chapter:modal.row.pdfName||modal.row.chapterArticleBatch,assignedById:modal.row.taskCreatorId||null,totalPages:workTotalPages(modal.row),complexity:job.complexity||'',serverPath:''}} {...taskLookups} onClose={()=>{if(!inFlight.current){setModal(null);setError('');if(modal.bulkRows)closeBulkTaskMode();}}} onSave={modal.linkedTask?saveLinkedTask:modal.bulkRows?saveBulkTasks:saveOriginalTask} onSaveRow={modal.linkedTask?saveLinkedRow:null} onHandover={modal.linkedTask&&modal.row.grouped?reassignLinkedTask:null}/>,document.body)}
    </>}
    {manageChecklist&&<ManageChecklistModal onClose={()=>setManageChecklist(false)} onSaved={()=>{validationVersion.current++;setChecklistReload(n=>n+1);}}/>}
    {checklistOpen&&<FinalValidationChecklist jobId={job.id} jobCode={job.jobIdCode} clientName={job.clientName} projectName={job.projectName} loadError={validationError} onRetry={()=>{setValidationError('');setChecklistReload(n=>n+1);}} view={validationError?null:checklistTarget&&validation?{...validation,entries:validation.entries.filter(e=>String(e.assignmentId)===String(checklistTarget))}:validation} onClose={closeChecklist} onUpdate={handleChecklistUpdate}/>}

  </section>;
};

// One-based display pages; the API continues to use zero-based page indexes.
export const productionPaginationItems = (currentPage, totalPages) => {
  if (totalPages <= 0) return [];
  const active = Math.max(1, Math.min(totalPages, currentPage + 1));
  const pages = new Set();
  for (let n = 1; n <= Math.min(4, totalPages); n++) pages.add(n);
  for (let n = Math.max(1, totalPages - 3); n <= totalPages; n++) pages.add(n);
  for (let n = Math.max(1, active - 1); n <= Math.min(totalPages, active + 1); n++) pages.add(n);
  const sorted = [...pages].sort((a, b) => a - b);
  const items = [];
  sorted.forEach((n, i) => {
    if (i > 0) {
      const previous = sorted[i - 1];
      if (n - previous === 2) items.push(previous + 1);
      else if (n - previous > 2) items.push(`gap-${previous}-${n}`);
    }
    items.push(n);
  });
  return items;
};

const Production = () => {
  const location=useLocation();
  const [focusTarget]=useState(()=>{const q=new URLSearchParams(location.search);const jobId=q.get('validationJob'),jobCode=q.get('jobCode'),assignmentId=q.get('assignment'),taskId=q.get('task');return jobId&&jobCode&&assignmentId&&taskId?{jobId,jobCode,assignmentId,taskId}:null;});
  const initialFocusPending=React.useRef(Boolean(focusTarget));
  const refCatalog = useJobReferenceTypes();
  // Lists
  const [projects, setProjects] = useState([]);
  const [clients, setClients] = useState([]);
  const [workflows, setWorkflows] = useState([]);
  const [jobs, setJobs] = useState([]);

  // Loading & Error States
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  // Filters State
  const [isFilterOpen, setIsFilterOpen] = useState(true);
  const [filters, setFilters] = useState({
    clientId: '',
    projectId: '',
    workflowId: '',
    jobId: focusTarget?.jobCode || '',
    complexity: [],
    processStatus: [],
    qcStatus: [],
    startDate: '',
    endDate: '',
  });


  // Pagination
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [totalItems, setTotalItems] = useState(0);
  const [pageSize, setPageSize] = useState(100);

  // Unsaved Edits State: { [jobId]: { processStatus, qcStatus, endDate } }
  const [edits, setEdits] = useState({});
  const [savingRows, setSavingRows] = useState({}); // { [jobId]: boolean }
  const [successRows, setSuccessRows] = useState({}); // { [jobId]: boolean }

  // Bulk selection state
  const [selectedIds, setSelectedIds] = useState(new Set());
  const [showBulkEdit, setShowBulkEdit] = useState(false);
  const [bulkDeleteModalState, setBulkDeleteModalState] = useState(null); // null | 'delete' | 'reconfirm'
  const hasActiveFilters = Object.values(filters).some(val => val !== '' && val !== null);

  const _user = getCurrentUser();
  const _roles = _user?.roles || [];
  const _perms = _user?.permissions || [];
  const isAdmin = _roles.includes('Admin');
  const canDelete = isAdmin || _perms.includes('jobs.delete');
  const topScrollRef = React.useRef(null);
  const bottomScrollRef = React.useRef(null);
  const [expandedJobId, setExpandedJobId] = useState(null);
  const [focusedJobId, setFocusedJobId] = useState(null);
  const focusMode = expandedJobId != null && focusedJobId === expandedJobId;
  const productionRootRef = React.useRef(null);
  const toggleWorkFocus = () => setFocusedJobId(current => current === expandedJobId ? null : expandedJobId);
  const visibleJobs = visibleProductionJobs(jobs, expandedJobId);
  const [scrollTarget, setScrollTarget] = useState(null);
  const jobRowRefs = React.useRef(new Map());
  const scrollSpacerRef = React.useRef(null);
  const workDetailsDirty = React.useRef(false);
  const workLookupCache=React.useRef(new Map());
  const productionSearchTimer=React.useRef(null);
  const productionSearchVersion=React.useRef(0);
  const [qcUploadJob,setQcUploadJob]=useState(null);
  const requestQcUpload=job=>setQcUploadJob(job);
  const confirmQcUpload=async confirmed=>{
    const job=qcUploadJob;if(!job)return;setQcUploadJob(null);
    setSavingRows(prev=>({...prev,[job.id]:true}));
    try{const updated=await apiCall(`/jobs/${job.id}/production/qc-final-status`,'PUT',{status:confirmed?'UPLOADED':'PENDING',confirmed});updateFinalStatusJob(updated);}
    catch(e){alert(e.message);}
    finally{setSavingRows(prev=>({...prev,[job.id]:false}));}
  };
  const summaryRequests=React.useRef(new Map());
  const refreshWorkJob = async (id, code) => {
    // Coalesce overlapping summary refreshes, but queue a fresh read after a subsequent save.
    const existing=summaryRequests.current.get(id);
    if(existing){existing.again=true;return existing.promise;}
    const request={again:false,promise:null};
    summaryRequests.current.set(id,request);
    request.promise=(async()=>{do{request.again=false;
    try {
      const data = await apiCall(`/jobs/production/search?${new URLSearchParams({jobIdCode:code, page:0, size:100})}`);
      const updated = (data.content || []).find(j => j.id === id);
      if (updated) setJobs(prev => prev.map(j => j.id === id ? {...j, ...updated} : j));
    } catch (err) { console.warn('Allocation saved; could not refresh production summary:', err.message); }
    }while(request.again);})().finally(()=>summaryRequests.current.delete(id));
    return request.promise;
  };

  const updateFinalStatusJob=updated=>{
    setJobs(prev=>prev.map(j=>j.id===updated.id?{...j,...updated}:j));
    setEdits(prev=>{if(!prev[updated.id])return prev;const next={...prev},row={...next[updated.id]};delete row.qcStatus;if(updated.qcStatus==='UPLOADED')delete row.processStatus;else delete row.endDate;if(Object.keys(row).length)next[updated.id]=row;else delete next[updated.id];return next;});
  };
  const canCloseWorkDetails = useCallback(() => {
    if (workDetailsDirty.current === 'saving') return false;
    return !workDetailsDirty.current || window.confirm('Discard unsaved Work Details changes?');
  }, []);
  const toggleWorkDetails = (id) => {
    if (!canCloseWorkDetails()) return;
    const opening = expandedJobId !== id;
    setFocusedJobId(null);
    setExpandedJobId(opening ? id : null);
    setScrollTarget({ id, smooth: opening });
  };

  useLayoutEffect(() => {
    if (!scrollTarget || loading) return;
    if (expandedJobId != null) {
      if (scrollSpacerRef.current) scrollSpacerRef.current.style.height = '0px';
      if (bottomScrollRef.current) bottomScrollRef.current.scrollTop = 0;
    } else {
      alignProductionRow(bottomScrollRef.current, jobRowRefs.current.get(scrollTarget.id),
        scrollSpacerRef.current, false);
    }
  }, [scrollTarget, loading, expandedJobId]);


  // ── Load dropdown reference data ─────────────────────────────────────
  const loadDropdowns = useCallback(async () => {
    try {
      const [proj, cl, wf] = await Promise.all([
        apiCall('/projects'),
        apiCall('/clients'),
        apiCall('/projects/workflows'),
      ]);
      setProjects(proj.map(p => ({
        id: p.id,
        name: p.name,
        clientId: p.clientId,
        clientName: p.clientName,
        workflowId: p.workflowId,
        workflowName: p.workflowName,
      })) || []);
      setClients(cl || []);
      setWorkflows(wf || []);
    } catch (err) {
      console.warn('Could not load dropdowns:', err.message);
    }
  }, []);

  // ── Load production jobs ──────────────────────────────────────────
  const loadProductionJobs = useCallback(async (pageNum = 0, size = pageSize) => {
    window.clearTimeout(productionSearchTimer.current);
    if (!canCloseWorkDetails()) return;
    const requestVersion=++productionSearchVersion.current;
    try {
      setLoading(true);
      setError('');
      setFocusedJobId(null);
      setExpandedJobId(null);
      setScrollTarget(null);

      const params = new URLSearchParams({
        page: pageNum,
        size: size,
        ...(filters.clientId && { clientId: filters.clientId }),
        ...(filters.projectId && { projectId: filters.projectId }),
        ...(filters.workflowId && { workflowId: filters.workflowId }),
        ...(filters.jobId && { jobIdCode: filters.jobId }),
        ...(filters.complexity.length > 0 && { complexity: filters.complexity.join(',') }),
        ...(filters.processStatus.length > 0 && { processStatus: filters.processStatus.join(',') }),
        ...(filters.qcStatus.length > 0 && { qcStatus: filters.qcStatus.join(',') }),
        ...(filters.startDate && { startDate: filters.startDate }),
        ...(filters.endDate && { endDate: filters.endDate }),
      });

      const data = await apiCall(`/jobs/production/search?${params}`);
      if(requestVersion!==productionSearchVersion.current)return;
      setJobs(data.content || []);
      if(initialFocusPending.current&&focusTarget){
        const target=(data.content||[]).find(j=>String(j.id)===focusTarget.jobId);
        initialFocusPending.current=false;
        if(target){setExpandedJobId(target.id);setScrollTarget({id:target.id,smooth:false});}
        else setError('The completed Valid task’s production job was not found or is not accessible.');
      }
      setTotalPages(data.totalPages || 0);
      setTotalItems(data.totalElements || 0);
      setPage(pageNum);
      // Clear edits and success markers when reload happens
      setEdits({});
      setSuccessRows({});
    } catch (err) {
      if(requestVersion===productionSearchVersion.current)setError('Failed to load production details: ' + err.message);
    } finally {
      if(requestVersion===productionSearchVersion.current)setLoading(false);
    }
  }, [filters, pageSize, canCloseWorkDetails, focusTarget]);

  // Debounced auto-search when filters change
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => {
    productionSearchTimer.current=window.setTimeout(()=>loadProductionJobs(0),300);
    return()=>window.clearTimeout(productionSearchTimer.current);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filters, pageSize]);

  useEffect(() => {
    loadDropdowns();
  }, [loadDropdowns]);

  useEffect(() => {
    const topEl = topScrollRef.current;
    const bottomEl = bottomScrollRef.current;
    if (!topEl || !bottomEl) return;
    const syncWidth = () => {
      bottomEl.style.setProperty('--prod-viewport-width', `${bottomEl.clientWidth}px`);
      const fc = bottomEl.firstElementChild;
      if (fc) {
        const id = topEl.firstElementChild;
        if (id) id.style.width = `${fc.offsetWidth}px`;
      }
    };
    syncWidth();
    const ro = new ResizeObserver(syncWidth);
    ro.observe(bottomEl);
    let syncT = false, syncB = false;
    const onTop = () => { if (!syncB) { syncT = true; bottomEl.scrollLeft = topEl.scrollLeft; syncT = false; } };
    const onBottom = () => { if (!syncT) { syncB = true; topEl.scrollLeft = bottomEl.scrollLeft; syncB = false; } };
    topEl.addEventListener('scroll', onTop);
    bottomEl.addEventListener('scroll', onBottom);
    return () => {
      ro.disconnect();
      topEl.removeEventListener('scroll', onTop);
      bottomEl.removeEventListener('scroll', onBottom);
    };
  }, [jobs, expandedJobId]);

  // Focus only the central content area, never the application shell or the browser.
  useLayoutEffect(() => {
    if (!focusMode) return;
    const root = productionRootRef.current;
    const outer = bottomScrollRef.current;
    if (!root || !outer) return;
    const content = root.closest('.content-area');
    const fit = () => {
      const bottomPadding = content ? parseFloat(getComputedStyle(content).paddingBottom) || 0 : 0;
      // Use document position so shrinking the page while scrolled does not over-expand it.
      const top = root.getBoundingClientRect().top + window.scrollY;
      const height = Math.max(220, Math.floor(window.innerHeight - top - bottomPadding));
      root.style.setProperty('--prod-focus-height', `${height}px`);
    };
    fit();
    outer.scrollLeft = 0;
    outer.scrollTop = 0;
    window.addEventListener('resize', fit);
    const observer = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(fit);
    // Observe the header, not the height we set ourselves.
    const header = root.closest('.main-wrapper')?.querySelector('.main-header');
    if (header) observer?.observe(header);
    return () => {
      observer?.disconnect();
      window.removeEventListener('resize', fit);
      root.style.removeProperty('--prod-focus-height');
    };
  }, [focusMode]);

  // ── Search & Reset Handlers ───────────────────────────────────────
  const handleSearch = (e) => {
    e.preventDefault();
    loadProductionJobs(0);
  };

  const handleReset = () => {
    setFilters({
      clientId: '',
      projectId: '',
      workflowId: '',
      jobId: '',
      complexity: [],
      processStatus: [],
      qcStatus: [],
      startDate: '',
      endDate: '',
    });
  };

  // ── Edit Handlers ──────────────────────────────────────────────────
  const handleCellChange = (jobId, field, value) => {
    setEdits(prev => {
      const rowEdits = prev[jobId] || {};
      const job = jobs.find(j => j.id === jobId);

      const newEdits = {
        ...rowEdits,
        [field]: value
      };

      if (field === 'qcStatus' && value !== 'UPLOADED') {
        newEdits.endDate = '';
      }
      if (field === 'qcStatus' && value === 'UPLOADED') {
        newEdits.processStatus = 'FINISH';
      }

      // If the edited values match the original values, remove the edit key
      const currentProcessStatus = newEdits.hasOwnProperty('processStatus') ? newEdits.processStatus : (job.processStatus || 'PENDING');
      const currentQcStatus = newEdits.hasOwnProperty('qcStatus') ? newEdits.qcStatus : (job.qcStatus || 'PENDING');
      const currentEndDate = newEdits.hasOwnProperty('endDate') ? newEdits.endDate : (job.endDate || '');
      const currentEmployees = newEdits.hasOwnProperty('employees') ? newEdits.employees : (job.employees ? job.employees.join(', ') : '');
      const currentRefType = newEdits.hasOwnProperty('refType') ? newEdits.refType : (job.referenceType || '');
      const currentQcEmployees = newEdits.hasOwnProperty('qcEmployees') ? newEdits.qcEmployees : (job.qcEmployees ? job.qcEmployees.join(' | ') : '');

      const matchesOriginal =
        currentProcessStatus === (job.processStatus || 'PENDING') &&
        currentQcStatus === (job.qcStatus || 'PENDING') &&
        currentEndDate === (job.endDate || '') &&
        (newEdits.hasOwnProperty('startMonth') ? (newEdits.startMonth || null) === (job.startMonth || null) : true) &&
        currentEmployees === (job.employees ? job.employees.join(', ') : '') &&
        currentQcEmployees === (job.qcEmployees ? job.qcEmployees.join(' | ') : '') &&
        currentRefType === (job.referenceType || '');

      if (matchesOriginal) {
        const updated = { ...prev };
        delete updated[jobId];
        return updated;
      }

      return {
        ...prev,
        [jobId]: newEdits
      };
    });

    // Clear success checkmark on further change
    if (successRows[jobId]) {
      setSuccessRows(prev => ({ ...prev, [jobId]: false }));
    }
  };

  // ── Save Handler ───────────────────────────────────────────────────
  const handleSaveRow = async (jobId) => {
    const rowEdits = edits[jobId];
    if (!rowEdits) return;

    const job = jobs.find(j => j.id === jobId);
    const payload = {
      processStatus: rowEdits.hasOwnProperty('processStatus') ? rowEdits.processStatus : job.processStatus,
      qcStatus: rowEdits.hasOwnProperty('qcStatus') ? rowEdits.qcStatus : undefined,
      endDate: rowEdits.hasOwnProperty('endDate') ? rowEdits.endDate : job.endDate,
      refType: rowEdits.hasOwnProperty('refType') ? rowEdits.refType : (job.referenceType || ''),
      startMonth: rowEdits.hasOwnProperty('startMonth') ? rowEdits.startMonth : job.startMonth,
      employees: rowEdits.hasOwnProperty('employees')
        ? rowEdits.employees.split(/[,|]/).map(s => s.trim()).filter(Boolean)
        : undefined,
      qcEmployees: rowEdits.hasOwnProperty('qcEmployees')
        ? rowEdits.qcEmployees.split(/[,|]/).map(s => s.trim()).filter(Boolean)
        : undefined,
    };

    setSavingRows(prev => ({ ...prev, [jobId]: true }));
    try {
      const updatedJob = await apiCall(`/jobs/${jobId}/production`, 'PUT', payload);

      // Update local jobs list with saved response
      setJobs(prev => prev.map(j => j.id === jobId ? { ...j, ...updatedJob } : j));

      // Remove edits for this row
      setEdits(prev => {
        const copy = { ...prev };
        delete copy[jobId];
        return copy;
      });

      // Show success checkmark
      setSuccessRows(prev => ({ ...prev, [jobId]: true }));
      // Fade out success checkmark after 3 seconds
      setTimeout(() => {
        setSuccessRows(prev => ({ ...prev, [jobId]: false }));
      }, 3000);

    } catch (err) {
      alert(`Failed to save production details: ${err.message}`);
    } finally {
      setSavingRows(prev => ({ ...prev, [jobId]: false }));
    }
  };

  const getProcessStatusClass = (status) => {
    if (!status) return 'prod-status-pill prod-sp-pending';
    return `prod-status-pill prod-sp-${status.toLowerCase()}`;
  };

  const getQcStatusClass = (status) => {
    if (!status) return 'qc-status-pill qc-sp-pending';
    return `qc-status-pill qc-sp-${status.toLowerCase()}`;
  };


  // ── Bulk selection handlers ─────────────────────────────────────────
  const toggleRow = id => setSelectedIds(prev => {
    const next = new Set(prev);
    if (next.has(id)) next.delete(id); else next.add(id);
    return next;
  });

  const toggleAll = () => {
    if (selectedIds.size === jobs.length && jobs.length > 0) {
      setSelectedIds(new Set());
    } else {
      setSelectedIds(new Set(jobs.map(j => j.id)));
    }
  };

  const clearSelection = () => setSelectedIds(new Set());

  const handleBulkEditDone = async () => {
    clearSelection();
    await loadProductionJobs(page);
  };

  const handleBulkDelete = async (ids) => {
    await apiCall('/jobs/bulk-delete', 'DELETE', { ids });
    clearSelection();
    await loadProductionJobs(page);
  };

  const handleScreenshot = async () => {
    try {
      const { default: html2canvas } = await import('html2canvas');
      const wrapper = document.querySelector('.table-wrapper');

      if (wrapper) {
        const origOverflowX = wrapper.style.overflowX;
        const origWidth = wrapper.style.width;

        const origPosition = wrapper.style.position;
        const origTop = wrapper.style.top;
        const origLeft = wrapper.style.left;
        const origZIndex = wrapper.style.zIndex;

        // Force it out of the document flow so parents can't squeeze it
        wrapper.style.position = 'absolute';
        wrapper.style.top = '0';
        wrapper.style.left = '0';
        wrapper.style.zIndex = '9999';

        const fullWidth = wrapper.scrollWidth;
        wrapper.style.overflowX = 'visible';
        wrapper.style.width = `${fullWidth}px`;

        const canvas = await html2canvas(wrapper, {
          scale: 2,
          useCORS: true,
          windowWidth: fullWidth,
          scrollX: 0
        });

        wrapper.style.overflowX = origOverflowX;
        wrapper.style.width = origWidth;
        wrapper.style.position = origPosition;
        wrapper.style.top = origTop;
        wrapper.style.left = origLeft;
        wrapper.style.zIndex = origZIndex;

        const imgData = canvas.toDataURL('image/png');
        const link = document.createElement('a');
        link.href = imgData;
        link.download = `Production_Screenshot_${new Date().toISOString().slice(0, 10)}.png`;
        link.click();
      }
    } catch (err) {
      console.error('Screenshot failed', err);
    }
  };

  return (
    <div ref={productionRootRef} className={`production-container${focusMode ? ' prod-work-focus-mode' : ''}`}>
      <div className="bj-page-header" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <div className="bj-page-title" style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
          <span className="bj-page-icon">
            <img src={productionIcon} alt="Production" className="bj-page-title-img-icon" />
          </span>
          <h2>Production Details</h2>
          <button
            type="button"
            aria-expanded={isFilterOpen}
            aria-label={isFilterOpen ? 'Close Filter' : 'Open Filter'}
            onClick={() => setIsFilterOpen(open => !open)}
            style={{
              cursor: 'pointer',
              fontSize: '1.2rem',
              color: '#64748b',
              marginLeft: '8px',
              display: 'inline-flex',
              alignItems: 'center',
              justifyContent: 'center',
              width: '28px',
              height: '28px',
              borderRadius: '50%',
              transition: 'background-color 0.2s',
              userSelect: 'none',
              border: 0,
              padding: 0,
              background: 'transparent'
            }}
            onMouseOver={e => e.currentTarget.style.backgroundColor = '#f1f5f9'}
            onMouseOut={e => e.currentTarget.style.backgroundColor = 'transparent'}
            title={isFilterOpen ? 'Close Filter' : 'Open Filter'}
          >
            {isFilterOpen ? '▲' : '▼'}
          </button>
        </div>

        <div className="bj-header-btns" style={{ display: 'flex', gap: '10px' }}>
          <button className="bj-screenshot-btn" onClick={handleScreenshot}>
            📸 Screenshot
          </button>
        </div>
      </div>

      {/* Filter panel */}
      {isFilterOpen && (
        <div className="production-filter-card">
          <form onSubmit={handleSearch}>
            <div className="filter-grid">
              {/* Client Select */}
              <div className="filter-group">
                <label htmlFor="clientId">💼 Client</label>
                <select
                  id="clientId"
                  value={filters.clientId}
                  onChange={e => setFilters(prev => ({
                    ...prev,
                    clientId: e.target.value,
                    projectId: '',
                    workflowId: '',
                  }))}
                >
                  <option value="">All Client</option>
                  {clients.map(c => (
                    <option key={c.id} value={c.id}>{c.companyName}</option>
                  ))}
                </select>
              </div>

              {/* Project Select */}
              <div className="filter-group">
                <label htmlFor="projectId">📦 Project</label>
                <select
                  id="projectId"
                  value={filters.projectId}
                  onChange={e => {
                    const proj = projects.find(p => p.id === e.target.value);
                    setFilters(prev => ({
                      ...prev,
                      projectId: e.target.value,
                      clientId: proj && proj.clientId ? proj.clientId : prev.clientId,
                      workflowId: proj && proj.workflowId ? proj.workflowId : prev.workflowId,
                    }));
                  }}
                >
                  <option value="">All Projects</option>
                  {(filters.clientId
                    ? projects.filter(p => p.clientId === filters.clientId)
                    : projects
                  ).map(p => (
                    <option key={p.id} value={p.id}>{p.name}</option>
                  ))}
                </select>
              </div>

              {/* Workflow Select */}
              <div className="filter-group">
                <label htmlFor="workflowId">⚙️ Task Name</label>
                <select
                  id="workflowId"
                  value={filters.workflowId}
                  onChange={e => setFilters(prev => ({ ...prev, workflowId: e.target.value }))}
                >
                  <option value="">All Task Names</option>
                  {workflows.map(w => (
                    <option key={w.id} value={w.id}>{w.name}</option>
                  ))}
                </select>
              </div>

              {/* Job ID Input */}
              <div className="filter-group">
                <label htmlFor="jobId">🆔 Job ID</label>
                <input
                  type="text"
                  id="jobId"
                  placeholder="e.g. BM0748"
                  value={filters.jobId}
                  onChange={e => setFilters(prev => ({ ...prev, jobId: e.target.value }))}
                />
              </div>

              {/* Complexity Select */}
              <MultiSelectDropdown
                label="⚡ Complexity"
                options={['Simple', 'Medium', 'Complex', 'Heavy Complex']}
                value={filters.complexity}
                onChange={val => setFilters(prev => ({ ...prev, complexity: val }))}
                placeholder="All Complexities"
              />

              {/* Process Status Select */}
              <MultiSelectDropdown
                label="⚙️ Process Status"
                options={STATUS_OPTIONS}
                value={filters.processStatus}
                onChange={val => setFilters(prev => ({ ...prev, processStatus: val }))}
                placeholder="All Process Status"
              />

              {/* QC Status Select */}
              <MultiSelectDropdown
                label="🧪 QC/Final Status"
                options={QC_STATUS_OPTIONS}
                value={filters.qcStatus}
                onChange={val => setFilters(prev => ({ ...prev, qcStatus: val }))}
                placeholder="All QC/Final Status"
              />

              {/* Start Date */}
              <div className="filter-group">
                <label htmlFor="startDate">Start Date (From)</label>
                <input
                  type="date"
                  id="startDate"
                  value={filters.startDate}
                  onChange={e => setFilters(prev => ({ ...prev, startDate: e.target.value }))}
                />
              </div>

              {/* End Date */}
              <div className="filter-group">
                <label htmlFor="endDate">End Date (To)</label>
                <input
                  type="date"
                  id="endDate"
                  value={filters.endDate}
                  onChange={e => setFilters(prev => ({ ...prev, endDate: e.target.value }))}
                />
              </div>

              <div className="filter-actions-group">
                <div className="filter-results-left">
                  {hasActiveFilters && (
                    <span className="filter-total-pages" style={{ fontWeight: '700', color: '#475569', fontSize: '0.85rem', background: '#f8fafc', padding: '6px 12px', borderRadius: '6px', border: '1px solid #cbd5e1' }}>
                      Total Filtered Pages: {jobs.reduce((sum, j) => sum + (parseInt(j.pageCount) || 0), 0)}
                    </span>
                  )}
                </div>
                <div className="filter-buttons-right">
                  <button type="button" onClick={handleReset} className="btn-reset">
                    🔄 Reset
                  </button>
                  <button type="submit" className="btn-search">
                    🔍 Search
                  </button>
                </div>
              </div>
            </div>
          </form>
        </div>
      )}
      {/* Pagination header */}
      <div className="table-pagination-footer prod-pagination" style={{ borderBottom: '1px solid #e2e8f0', borderTop: 'none', padding: '10px 14px' }}>
        <div className="prod-pagination-size" style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
          <label style={{ fontSize: '0.8rem', color: '#64748b', fontWeight: 600 }}>Items per page:</label>
          <select
            value={pageSize}
            onChange={e => {
              const newSize = Number(e.target.value);
              setPageSize(newSize);
            }}
            style={{
              padding: '4px 8px',
              border: '1px solid #cbd5e1',
              borderRadius: '6px',
              outline: 'none',
              fontSize: '0.8rem',
              backgroundColor: '#ffffff',
              color: '#334155'
            }}
          >
            {[10, 25, 50, 100].map(n => (
              <option key={n} value={n}>{n}</option>
            ))}
          </select>
        </div>
        <nav className="pagination-controls prod-pagination-controls" aria-label="Production pages">
          <button
            type="button"
            disabled={page === 0 || loading}
            onClick={() => loadProductionJobs(page - 1)}
            className="btn-page"
          >
            ◀ Previous
          </button>
          {productionPaginationItems(page, totalPages).map(item =>
            typeof item === 'number' ? (
              <button
                key={item}
                type="button"
                className={`btn-page prod-page-number${page + 1 === item ? ' is-current' : ''}`}
                aria-label={`Page ${item}`}
                aria-current={page + 1 === item ? 'page' : undefined}
                disabled={loading || page + 1 === item}
                onClick={() => loadProductionJobs(item - 1)}
              >
                {item}
              </button>
            ) : (
              <span key={item} className="prod-page-gap" aria-hidden="true">…</span>
            )
          )}
          <button
            type="button"
            disabled={page >= totalPages - 1 || loading}
            onClick={() => loadProductionJobs(page + 1)}
            className="btn-page"
          >
            Next ▶
          </button>
        </nav>
        <span className="pagination-info">
          Showing page <strong>{page + 1}</strong> of <strong>{totalPages || 1}</strong> ({totalItems} items)
        </span>
      </div>

      {/* Grid view */}
      <div className="production-table-card">
        {loading ? (
          <div className="loading-state">
            <div className="spinner"></div>
            <p>Loading production records...</p>
          </div>
        ) : error ? (
          <div className="error-state">
            <p className="error-text">⚠️ {error}</p>
            <button onClick={() => loadProductionJobs(page)} className="btn-retry">
              Try Again
            </button>
          </div>
        ) : jobs.length === 0 ? (
          <div className="empty-state">
            <span style={{ fontSize: '3rem' }}>📂</span>
            <h3>No Production Records Found</h3>
            <p>Modify search filters or assign tasks to jobs to start tracking.</p>
          </div>
        ) : (
          <>
            {/* Bulk toolbar */}
            {expandedJobId == null && selectedIds.size > 0 && (
              <div className="prod-table-topbar">
                <div className="prod-bulk-toolbar">
                  <span className="prod-bulk-count">✅ {selectedIds.size} selected</span>
                  <button className="prod-bulk-edit-btn" onClick={() => setShowBulkEdit(true)}>
                    ✏️ Bulk Edit
                  </button>
                  {canDelete && (
                    <button
                      className="prod-bulk-delete-btn"
                      onClick={() => setBulkDeleteModalState('delete')}
                      style={{
                        background: '#ef4444',
                        color: 'white',
                        border: 'none',
                        padding: '6px 16px',
                        borderRadius: '6px',
                        fontSize: '0.82rem',
                        fontWeight: '700',
                        cursor: 'pointer',
                        transition: 'background 0.2s',
                        whiteSpace: 'nowrap',
                      }}
                      onMouseEnter={e => e.target.style.background = '#dc2626'}
                      onMouseLeave={e => e.target.style.background = '#ef4444'}
                    >
                      🗑️ Bulk Delete
                    </button>
                  )}
                  <button className="prod-bulk-deselect-btn" onClick={clearSelection}>
                    ✕ Deselect All
                  </button>
                </div>
              </div>
            )}

            <div className="double-scroll-top" ref={topScrollRef}>
              <div className="double-scroll-top-inner" />
            </div>
            <div className="table-wrapper prod-work-scroll" ref={bottomScrollRef} style={{ flex: 1, overflowY: 'auto' }}>
              <table className="production-table">
                <thead>
                  <tr>
                    <th className="prod-th-check">
                      <input
                        type="checkbox"
                        className="prod-row-checkbox"
                        checked={jobs.length > 0 && selectedIds.size === jobs.length}
                        disabled={expandedJobId != null}
                        onChange={toggleAll}
                        title="Select all on this page"
                      />
                    </th>
                    <th>Client</th>
                    <th>Project</th>
                    <th>Task Name</th>
                    <th>Receive Date</th>
                    <th>Job ID</th>
                    <th>ISBN</th>
                    <th style={{ minWidth: '120px' }}>Batch</th>
                    <th style={{ minWidth: '150px' }}>Title Name</th>
                    <th>Page</th>
                    <th>PDF Type</th>
                    <th>Complexity</th>
                    <th className="prod-ref-type-heading">Ref Type</th>
                    <th style={{ minWidth: '180px' }}>Employees Assigned</th>
                    <th style={{ minWidth: '130px' }}>Commenced Date</th>
                    <th style={{ minWidth: '130px' }}>Process Status</th>
                    <th style={{ minWidth: '180px' }}>QC / Valid Employee</th>
                    <th style={{ minWidth: '150px' }}>QC/Final Status</th>
                    <th>End Date</th>
                    <th>No. Day</th>
                    <th className="actions-col">Action</th>
                  </tr>
                </thead>
                <tbody>
                  {visibleJobs.map((job) => {
                    const rowEdits = edits[job.id] || {};
                    const isSaving = savingRows[job.id] || false;
                    const isSuccess = successRows[job.id] || false;
                    const isModified = edits.hasOwnProperty(job.id);

                    const currentProcessStatus = rowEdits.hasOwnProperty('processStatus')
                      ? rowEdits.processStatus
                      : (job.processStatus || 'PENDING');
                    const currentQcStatus = rowEdits.hasOwnProperty('qcStatus')
                      ? rowEdits.qcStatus
                      : (job.qcStatus || 'PENDING');
                    const currentEndDate = rowEdits.hasOwnProperty('endDate')
                      ? rowEdits.endDate
                      : (job.endDate || '');
                    const currentStartMonth = rowEdits.hasOwnProperty('startMonth')
                      ? (rowEdits.startMonth || (job.startMonth || job.productionStartDate || ''))
                      : (job.startMonth || job.productionStartDate || '');
                    const isAutoStartMonth = rowEdits.hasOwnProperty('startMonth')
                      ? (!rowEdits.startMonth && !!job.productionStartDate)
                      : (!job.startMonth && !!job.productionStartDate);
                    const currentEmployees = rowEdits.hasOwnProperty('employees')
                      ? rowEdits.employees
                      : (job.employees ? job.employees.join(' | ') : '');

                    const currentQcEmployees = rowEdits.hasOwnProperty('qcEmployees')
                      ? rowEdits.qcEmployees
                      : (job.qcEmployees ? job.qcEmployees.join(' | ') : '');

                    return (
                      <React.Fragment key={job.id}>
                      <tr ref={node => { if (node) jobRowRefs.current.set(job.id, node); else jobRowRefs.current.delete(job.id); }} className={`prod-main-record ${isModified ? 'modified-row' : ''} ${selectedIds.has(job.id) ? 'prod-row-selected' : ''}`}>
                        <td className="prod-td-check">
                          <input
                            type="checkbox"
                            className="prod-row-checkbox"
                            checked={selectedIds.has(job.id)}
                            disabled={expandedJobId != null}
                            onChange={() => toggleRow(job.id)}
                          />
                        </td>
                        <td className="client-name-col" title={job.clientName}>
                          {job.clientName ? (
                            <span className="client-badge proj-badge" style={{ background: '#f0fdf4', color: '#16a34a', border: '1px solid #bbf7d0' }}>
                              {job.clientName}
                            </span>
                          ) : (
                            '—'
                          )}
                        </td>
                        <td className="proj-name-col" title={job.projectName}>
                          {job.projectName ? (
                            <span className={getProjectBadgeClass(job.projectName)}>
                              {job.projectName}
                            </span>
                          ) : (
                            '—'
                          )}
                        </td>
                        <td className="workflow-name-col" title={job.workflowName}>
                          {job.workflowName ? (
                            <span className="badge badge--workflow" style={{ background: '#e0f2fe', color: '#0369a1', border: '1px solid #bae6fd' }}>
                              {job.workflowName}
                            </span>
                          ) : (
                            '—'
                          )}
                        </td>
                        <td className="date-col">
                          {fmtDate(job.receiveDate)}
                        </td>
                        <td className="job-code-col">
                          <button type="button" className="prod-work-toggle"
                            aria-expanded={expandedJobId === job.id}
                            aria-controls={expandedJobId === job.id ? `production-work-${job.id}` : undefined}
                            aria-label={`${expandedJobId === job.id ? 'Collapse' : 'Expand'} work details for ${job.jobIdCode}`}
                            title={`${expandedJobId === job.id ? 'Hide' : 'Show'} work details`}
                            onClick={() => toggleWorkDetails(job.id)}>
                            <svg aria-hidden="true" className="prod-work-toggle-arrow" viewBox="0 0 8 8" width="8" height="8"><path d={expandedJobId === job.id ? 'M0 1L8 1L4 8Z' : 'M1 0L8 4L1 8Z'} fill="currentColor"/></svg>
                          </button>
                          <strong>{job.jobIdCode}</strong>
                        </td>
                        <td className="isbn-col">
                          {job.xmlIsbn || '—'}
                        </td>
                        <td className="batch-col">
                          {job.batch || '—'}
                        </td>
                        <td className="title-col" title={job.titleName}>
                          <div className="title-text-trunc">
                            {job.titleName}
                          </div>
                        </td>
                        <td className="page-count-col">
                          {job.pageCount !== undefined && job.pageCount !== null ? job.pageCount : '—'}
                        </td>
                        <td className="pdf-type-col">
                          {job.pdfInputType || '—'}
                        </td>
                        <td className="complexity-col">
                          <ComplexityBadge value={job.complexity} />
                        </td>
                        <td className="reftype-col">
                          <select
                            className="inline-select prod-ref-type-select"
                            style={referenceTypeStyle(refCatalog.colors, rowEdits.hasOwnProperty('refType') ? rowEdits.refType : job.referenceType)}
                            value={rowEdits.hasOwnProperty('refType') ? rowEdits.refType : (job.referenceType || '')}
                            onChange={e => handleCellChange(job.id, 'refType', e.target.value)}
                            title={refCatalog.error ? 'Could not load Ref Types. Reopen the page to retry.' : undefined}
                            disabled={isSaving || refCatalog.loading || !!refCatalog.error}
                          >
                            <option value="">-</option>
                            {referenceTypeOptions(refCatalog.types, rowEdits.hasOwnProperty('refType') ? rowEdits.refType : (job.referenceType || '')).map(opt => (
                              <option key={opt} value={opt}>{opt}</option>
                            ))}
                          </select>
                        </td>
                        <td className="employees-col">
                          <div className={`employee-input-wrapper${isSaving ? ' is-disabled' : ''}`}>
                            <input
                              type="text"
                              className="inline-employee-input"
                              value={currentEmployees}
                              onChange={e => handleCellChange(job.id, 'employees', e.target.value)}
                              disabled={isSaving}
                              placeholder="Enter employee names..."
                            />
                          </div>
                        </td>
                        <td>
                          <input
                            type="date"
                            className={`inline-date-input ${isAutoStartMonth ? 'auto-date' : 'manual-date'}`}
                            value={currentStartMonth}
                            onChange={e => handleCellChange(job.id, 'startMonth', e.target.value)}
                            disabled={isSaving}
                            title={isAutoStartMonth ? "Automatically set from employee's first task. Click to override manually." : "Manually entered start month."}
                          />
                        </td>
                        <td>
                          <select
                            className={`inline-select ${getProcessStatusClass(currentProcessStatus)}`}
                            value={currentProcessStatus}
                            onChange={e => handleCellChange(job.id, 'processStatus', e.target.value)}
                            disabled={isSaving}
                          >
                            {STATUS_OPTIONS.map(opt => (
                              <option key={opt} value={opt}>{opt}</option>
                            ))}
                          </select>
                        </td>
                        <td className="employees-col">
                          <div className={`employee-input-wrapper${isSaving ? ' is-disabled' : ''}`}>
                            <input
                              type="text"
                              className="inline-employee-input"
                              value={currentQcEmployees}
                              onChange={e => handleCellChange(job.id, 'qcEmployees', e.target.value)}
                              disabled={isSaving}
                              placeholder="QC employee names..."
                            />
                          </div>
                        </td>
                        <td>
                          <select
                            className={`inline-select ${getQcStatusClass(currentQcStatus)}`}
                            value={currentQcStatus}
                            onChange={e => e.target.value==='UPLOADED'&&job.qcStatus!=='UPLOADED'?requestQcUpload(job):handleCellChange(job.id, 'qcStatus', e.target.value)}
                            disabled={isSaving}
                          >
                            {QC_STATUS_OPTIONS.map(opt => (
                              <option key={opt} value={opt}>{opt}</option>
                            ))}
                          </select>
                        </td>
                        <td>
                          <input
                            type="date"
                            className="inline-date-input"
                            value={currentEndDate}
                            onChange={e => handleCellChange(job.id, 'endDate', e.target.value)}
                            disabled={isSaving || currentQcStatus !== 'UPLOADED'}
                          />
                        </td>
                        <td style={{ fontWeight: 'bold', color: '#475569' }}>
                          {calculateNoOfDays(currentStartMonth, currentEndDate)}
                        </td>
                        <td className="actions-col">
                          <ProductionRowSave isSaving={isSaving} isSuccess={isSuccess} isModified={isModified} onSave={()=>handleSaveRow(job.id)}/>
                        </td>
                      </tr>
                      {expandedJobId === job.id && (
                        <tr className="prod-work-detail-row">
                          <td colSpan={21}><ProductionWorkDetails job={job} onSaved={refreshWorkJob} onFinalStatusSaved={updateFinalStatusJob} dirtyRef={workDetailsDirty} requestQcUpload={requestQcUpload} focusTarget={String(job.id)===focusTarget?.jobId?focusTarget:null} focusMode={focusMode} onToggleFocus={toggleWorkFocus} lookupCache={workLookupCache} /></td>
                        </tr>
                      )}
                      </React.Fragment>
                    );
                  })}
                </tbody>
                <tfoot aria-hidden="true" className="prod-work-scroll-footer">
                  <tr><td colSpan={21}><div ref={scrollSpacerRef} /></td></tr>
                </tfoot>
              </table>
            </div>

          </>
        )}
      </div>

      {/* Bulk Edit Modal */}
      {showBulkEdit && (
        <BulkEditProductionModal
          selectedIds={Array.from(selectedIds)}
          selectedCount={selectedIds.size}
          jobs={jobs}
          onClose={() => setShowBulkEdit(false)}
          onDone={handleBulkEditDone}
        />
      )}

      {bulkDeleteModalState === 'delete' && (
        <BulkDeleteProductionModal
          selectedCount={selectedIds.size}
          onClose={() => setBulkDeleteModalState(null)}
          onDelete={() => setBulkDeleteModalState('reconfirm')}
        />
      )}

      {bulkDeleteModalState === 'reconfirm' && (
        <BulkReconfirmDeleteProductionModal
          selectedIds={Array.from(selectedIds)}
          selectedCount={selectedIds.size}
          onClose={() => setBulkDeleteModalState(null)}
          onDelete={handleBulkDelete}
        />
      )}
      {qcUploadJob&&<QcUploadConfirm onAnswer={confirmQcUpload} onClose={()=>setQcUploadJob(null)}/>}
    </div>
  );
};

export default Production;
