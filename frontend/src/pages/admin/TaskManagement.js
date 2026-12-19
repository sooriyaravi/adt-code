import React, {
  useState, useEffect, useCallback, useRef
} from "react";
import { useLocation } from "react-router-dom";
import "./TaskManagement.css";
import { apiCall, getCurrentUser } from "../../utils/api";
import { linkedTaskSharedChanges, prepareLinkedProcessEdit } from "../../utils/productionLinkedTask";
import { runBulkOperation, uncertainBulkError } from "../../utils/productionBulkOperation";
import { countPrintedPages } from "../../utils/productionPageLabels";
import { bulkEditFieldBlocked, bulkEditPayload } from "../../utils/productionBulkTaskEdit";

// ── Constants ─────────────────────────────────────────────────────
const ALL_STATUSES = [
  "FINISH", "WIP", "YTS", "RTU", "UPLOADED", "PENDING", "HOLD", "QUERY"
];

// ── Helpers ───────────────────────────────────────────────────────
const fmtDue = (d) => {
  if (!d) return "-";
  try {
    const parts = d.split("-");
    if (parts.length < 3) return d;
    const [y, m, day] = parts;
    const months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
    const monthIdx = parseInt(m, 10) - 1;
    const monthName = months[monthIdx] || m;
    return `${day}-${monthName}-${y}`;
  } catch {
    return d;
  }
};

const fmtTime = (dt) => {
  if (!dt) return "";
  try {
    const d = new Date(dt);
    const hh = String(d.getHours()).padStart(2, '0');
    const mm = String(d.getMinutes()).padStart(2, '0');
    return `${hh}:${mm}`;
  } catch {
    return "";
  }
};

const badgeClass = (s) => {
  const lower = s?.toLowerCase() || "";
  if (["finish", "completed", "uploaded"].includes(lower)) return "completed";
  if (["wip", "inprogress", "rtu"].includes(lower)) return "inprogress";
  if (["yts", "pending"].includes(lower)) return "pending";
  if (["hold", "query", "cancelled"].includes(lower)) return "cancelled";
  if (lower === "archived") return "archived";
  return "pending";
};

// Map backend response → frontend shape
export const mapTask = (t) => ({
  id: t.id,
  bulkTaskGroupId: t.bulkTaskGroupId || null,
  title: t.taskTitle || "",
  projectId: t.projectId || null,
  project: t.projectName || "",
  clientId: t.clientId || null,
  client: t.clientName || "",
  workflowId: t.workflowId || null,
  workflow: t.workflowName || "",
  processId: t.processId || null,
  processes: t.processName ? [t.processName] : [],
  processIds: t.processId ? [t.processId] : [],
  jobs: (t.jobs || []).map(j => ({
    id: j.jobId,
    label: [j.jobIdCode, j.titleName, j.xmlIsbn]
      .filter(Boolean).join(" / "),
    isbn: j.xmlIsbn,
    pages: j.pageCount,
    assignedPages: j.assignedPages,
  })),
  employees: (t.employees || []).map(e => ({
    id: e.userId,
    name: e.fullName,
    assignedPages: e.assignedPages,
    status: e.status,
    pagesCompleted: e.pagesCompleted, handoverRange: e.handoverRange,
  })),
  status: t.status || "PENDING",
  liveStatus: t.liveStatus || t.status || "PENDING",
  date: t.assignedDate || "",
  dueDate: t.dueDate || "",
  pages: t.assignedPagesStr || t.assignedPages?.toString() || "",
  assignedPages: t.assignedPages,
  remainingPages: t.remainingPages ?? null,
  progressColor: ["pending", "hold", "finish"].includes(t.progressColor) ? t.progressColor : "pending",
  chapter: t.chapterArticleBatch || "",
  estimateHours: t.estimateHours?.toString() || "0.0",
  description: t.description || "",
  complexity: t.complexity || "",
  totalPages: t.totalPages || "",
  serverPath: t.serverPath || "",
  assignedBy: t.assignedByName || "",
  assignedById: t.assignedById || null,
  createdAt: t.createdAt || "",
});

// ── CheckboxList ──────────────────────────────────────────────────
function CheckboxList({ title, icon, items, selected, onChange,
  allowDeselect, labelKey = null, valueKey = null, required = false, showSearch = false, disabled = false, single = false }) {
  const getValue = (item) => valueKey ? item[valueKey] : item;
  const getLabel = (item) => labelKey ? item[labelKey] : item;

  const [search, setSearch] = useState("");

  const filteredItems = search.trim()
    ? items.filter(item => {
        const lbl = getLabel(item);
        return typeof lbl === "string" && lbl.toLowerCase().includes(search.toLowerCase());
      })
    : items;

  const allSel = filteredItems.length > 0 &&
    filteredItems.every(i => selected.includes(getValue(i)));

  const toggle = (item) => {
    if (disabled) return;
    const val = getValue(item);
    if (single) { onChange(selected.includes(val) ? [] : [val]); return; }
    onChange(selected.includes(val)
      ? selected.filter(s => s !== val)
      : [...selected, val]);
  };

  return (
    <div className="tm-checkbox-section">
      <div className="tm-checkbox-section-header">
        <div className="tm-checkbox-section-meta">
          <span style={{ fontSize: "0.82rem" }}>{icon}</span>
          <span className="tm-checkbox-section-title">
            {title} {required && <span className="req" style={{ color: "#e53e3e" }}>*</span>}
          </span>
          {selected.length > 0 && (
            <span className="tm-selected-count">
              ({selected.length} selected)
            </span>
          )}
        </div>
        <div style={{ display: "flex", gap: 10 }}>
          {allowDeselect && selected.length > 0 && (
            <button className="tm-deselect-btn" disabled={disabled} onClick={() => onChange([])}>
              Deselect All
            </button>
          )}
          {!allSel && !single && (
            <button className="tm-select-all-btn" disabled={disabled}
              onClick={() => onChange([...new Set([...selected, ...filteredItems.map(getValue)])])}>
              Select All
            </button>
          )}
        </div>
      </div>
      {(showSearch || items.length > 5) && (
        <div style={{ padding: "6px 8px 4px 8px" }}>
          <input
            type="text"
            value={search}
            onChange={e => setSearch(e.target.value)}
            placeholder="🔍 Search jobs..."
            style={{
              width: "100%",
              padding: "6px 10px",
              border: "1px solid #e2e8f0",
              borderRadius: "6px",
              fontSize: "0.82rem",
              outline: "none",
              boxSizing: "border-box",
              background: "#f8fafc",
              color: "#1a202c",
            }}
          />
        </div>
      )}
      <div className="tm-checkbox-list">
        {filteredItems.map(item => {
          const val = getValue(item);
          const lbl = getLabel(item);
          return (
            <label key={val}
              className={`tm-checkbox-item ${selected.includes(val) ? "checked" : ""}`}>
              <input
                type="checkbox"
                checked={selected.includes(val)}
                disabled={disabled}
                onChange={() => toggle(item)}
              />
              <span style={{ lineHeight: 1.3 }}>
                {typeof lbl === "string"
                  ? lbl.replace("\n", " ")
                  : lbl}
              </span>
            </label>
          );
        })}
        {filteredItems.length === 0 && items.length > 0 && (
          <div style={{
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            flex: 1,
            minHeight: "60px",
            color: "#a0aec0",
            padding: "12px",
            fontSize: "0.82rem",
            textAlign: "center"
          }}>
            🔍 No jobs match "{search}"
          </div>
        )}
        {items.length === 0 && (
          <div style={{
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            flex: 1,
            minHeight: "180px",
            color: "#a0aec0",
            padding: "16px",
            fontSize: "0.82rem",
            textAlign: "center"
          }}>
            📌 No jobs available. Select a Client or Project first.
          </div>
        )}
      </div>
    </div>
  );
}


// ── Overlay ───────────────────────────────────────────────────────
const Overlay = ({ onClose, children }) => (
  <div className="modal-overlay">
    <div>{children}</div>
  </div>
);

// ── SearchableDropdown ────────────────────────────────────────────
function SearchableDropdown({ title, icon, items, selected, onChange,
  valueKey = null, labelKey = null, placeholder = "Select...", isMulti = false, required = false, disabled = false }) {
  const [isOpen, setIsOpen] = useState(false);
  const [searchVal, setSearchVal] = useState("");
  const dropdownRef = useRef(null);

  useEffect(() => {
    const handleClickOutside = (event) => {
      if (dropdownRef.current && !dropdownRef.current.contains(event.target)) {
        setIsOpen(false);
      }
    };
    document.addEventListener("mousedown", handleClickOutside);
    return () => document.removeEventListener("mousedown", handleClickOutside);
  }, []);

  const getValue = (item) => valueKey ? item[valueKey] : item;
  const getLabel = (item) => labelKey ? item[labelKey] : item;

  const filteredItems = items.filter(item => {
    const label = getLabel(item);
    return typeof label === "string" && label.toLowerCase().includes(searchVal.toLowerCase());
  });

  const handleSelect = (item) => {
    const val = getValue(item);
    if (isMulti) {
      const nextSelected = selected.includes(val)
        ? selected.filter(s => s !== val)
        : [...selected, val];
      onChange(nextSelected);
    } else {
      onChange(val);
      setIsOpen(false);
    }
  };

  const getDisplayText = () => {
    if (isMulti) {
      if (!selected || selected.length === 0) return placeholder;
      const selectedLabels = selected
        .map(sVal => {
          const item = items.find(i => getValue(i) === sVal);
          return item ? getLabel(item) : null;
        })
        .filter(Boolean);
      if (selectedLabels.length === 0) return placeholder;
      if (selectedLabels.length <= 2) return selectedLabels.join(", ");
      return `${selectedLabels.length} selected`;
    } else {
      if (selected === "" || selected === null || selected === undefined) return placeholder;
      const item = items.find(i => getValue(i) === selected);
      return item ? getLabel(item) : placeholder;
    }
  };

  return (
    <div className="tm-searchable-dropdown" ref={dropdownRef}>
      <div className="tm-field-label">
        <span>{icon}</span> {title} {required && <span className="req">*</span>}
      </div>
      <div className={`tm-dropdown-trigger ${isOpen ? "open" : ""}`} aria-disabled={disabled} style={disabled ? {cursor:"not-allowed"} : undefined} onClick={() => { if (!disabled) setIsOpen(!isOpen); }}>
        <span className="tm-dropdown-trigger-text">{getDisplayText()}</span>
        <span className="tm-dropdown-arrow">▼</span>
      </div>

      {isOpen && !disabled && (
        <div className="tm-dropdown-content" onClick={e => e.stopPropagation()}>
          <input
            type="text"
            className="tm-dropdown-search-input"
            placeholder="Search..."
            value={searchVal}
            onChange={e => setSearchVal(e.target.value)}
            autoFocus
          />
          <div className="tm-dropdown-options-list">
            {isMulti && items.length > 0 && (
              <div className="tm-dropdown-bulk-actions">
                <button
                  type="button"
                  className="tm-select-all-btn"
                  onClick={() => onChange(items.map(getValue))}
                >
                  Select All
                </button>
                {selected.length > 0 && (
                  <button
                    type="button"
                    className="tm-deselect-btn"
                    onClick={() => onChange([])}
                  >
                    Deselect All
                  </button>
                )}
              </div>
            )}
            {filteredItems.map(item => {
              const val = getValue(item);
              const lbl = getLabel(item);
              const isChecked = isMulti ? selected.includes(val) : selected === val;

              return (
                <div
                  key={val}
                  className={`tm-dropdown-option-item ${isChecked ? "checked" : ""}`}
                  onClick={() => handleSelect(item)}
                >
                  {isMulti && (
                    <input
                      type="checkbox"
                      checked={isChecked}
                      readOnly
                      style={{ marginRight: "8px", pointerEvents: "none" }}
                    />
                  )}
                  <span>{lbl}</span>
                </div>
              );
            })}
            {filteredItems.length === 0 && (
              <div className="tm-dropdown-no-results">No results found</div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}

// ── TaskModal ─────────────────────────────────────────────────────
export function TaskModal({ mode, task, onClose, onSave, productionJob=null, productionTaskCreated=false, productionBulk=null, productionBulkEdit=null, processSet=null, onHandover=null, onSaveRow=null, handoverOnly=false,
  projects = [], clients = [], workflows = [], processes = [], employees = [] }) {

  const isBulkEdit=!!productionBulkEdit;
  const bulkScope=productionBulkEdit||productionBulk;
  const [bulkFields,setBulkFields]=useState([]);
  const [bulkError,setBulkError]=useState("");
  const [handoverOpen,setHandoverOpen]=useState(handoverOnly);
  const handoverTitleRef=useRef(null);
  const handoverTriggerRef=useRef(null);
  const wasHandoverOpen=useRef(false);
  useEffect(()=>{
    if(handoverOpen)handoverTitleRef.current?.focus();
    else if(wasHandoverOpen.current)handoverTriggerRef.current?.focus();
    wasHandoverOpen.current=handoverOpen;
  },[handoverOpen]);
  const [sharing,setSharing]=useState(false);
  const [shareMode,setShareMode]=useState("split");
  const [sharePages,setSharePages]=useState("");
  const [handoverUsers,setHandoverUsers]=useState([]);
  const [handoverFrom,setHandoverFrom]=useState("");
  const [handoverReason,setHandoverReason]=useState("");
  const [handoverConfirmed,setHandoverConfirmed]=useState(false);
  const [handoverBusy,setHandoverBusy]=useState(false);
  const [handoverError,setHandoverError]=useState("");
  const priorHandover=(task?.employees||[]).some(e=>e.status==="Transferred");
  const activeMembers=(task?.employees||[]).filter(e=>e.status!=="Transferred");
  const from=activeMembers.find(e=>e.id===handoverFrom)||activeMembers[0]||null;
  const recheck=!sharing&&from?.status==="Completed"&&(task?.processes||[]).some(p=>/valid/i.test(p));
  const range=String(from?.handoverRange||task?.pages||"").match(/^\s*(\d+)\s*[-–]\s*(\d+)\s*$/);
  const originalStart=range?Number(range[1]):/^all pages$/i.test(task?.pages||"")?1:NaN;
  const originalEnd=range?Number(range[2]):/^all pages$/i.test(task?.pages||"")?Number(task?.totalPages):NaN;
  const done=Number(from?.pagesCompleted??0), assigned=Number(from?.assignedPages), remaining=assigned-done;
  const fullShare=sharing&&shareMode==="full";
  const fullShareAllowed=(task?.processes||[]).some(p=>/valid|\bqc\b|quality control/i.test(p))&&activeMembers.every(e=>!e.handoverRange)&&!priorHandover&&["Pending","In Progress"].includes(from?.status)&&assigned===Number(task?.assignedPages);
  const shareCount=Number(sharePages);
  const maxRecipients=fullShare||recheck?200:sharing?shareCount:remaining;
  const shareValid=!sharing||(fullShare?fullShareAllowed:Number.isSafeInteger(shareCount)&&shareCount>0&&shareCount<remaining);
  const canHandover=!!(onHandover&&from&&(fullShare?fullShareAllowed:recheck||( ["Pending","In Progress"].includes(from.status)&&Number.isSafeInteger(originalStart)&&Number.isSafeInteger(originalEnd)&&originalEnd-originalStart+1===assigned&&Number.isSafeInteger(done)&&done>=0&&remaining>0)));
  const submitHandover=async()=>{
    if(!canHandover||!handoverUsers.length||(!shareValid||handoverUsers.length>maxRecipients)||!handoverReason.trim()||!handoverConfirmed||handoverBusy)return;
    setHandoverBusy(true);setHandoverError("");
    try{await onHandover({fromUserId:from.id,toUserIds:handoverUsers,expectedCompletedPages:done,remainingStart:recheck?null:originalStart+done,remainingEnd:recheck?null:originalEnd,reason:handoverReason.trim(),recheck,shareMode:sharing?shareMode:null,sharePages:sharing&&!fullShare?shareCount:null});}
    catch(e){setHandoverError(e.message||"Could not reassign task.");}
    finally{setHandoverBusy(false);}
  };
  const openHandover=(share=false)=>{
    if(saving||handoverBusy)return;
    setHandoverError("");setSharing(share);setShareMode("split");setSharePages("");setHandoverConfirmed(false);
    setHandoverOpen(true);
  };
  const backToEdit=()=>{
    setHandoverOpen(false);setSharing(false);
    setHandoverUsers([]);setHandoverFrom("");
    setHandoverReason("");
    setHandoverConfirmed(false);
    setHandoverError("");
  };
  const lockedFields=handoverOnly||productionTaskCreated;
  const TaskFields = lockedFields ? "fieldset" : React.Fragment;
  const taskFieldsProps = lockedFields ? {disabled:true,style:{display:"contents"}} : {};
  const emptyForm = {
    title: "", projectId: null, processIds: [],
    jobIds: [], employeeIds: [],
    status: "PENDING", date: "", dueDate: "",
    estimateHours: "0.0", description: "",
    pagesType: "", pagesStart: "", pagesEnd: "",
    chapterType: "", chapterStart: "", chapterEnd: "",
    assignedBy: null, totalPages: "", complexity: "",
    serverPath: "",
    clientId: "",
    workflowId: "",
  };

  const [form, setForm] = useState(() => {
    const currentUser = getCurrentUser();
    const matchedEmp = employees.find(e => String(e.id) === String(currentUser?.userId));
    const defaultAssignedBy = matchedEmp ? matchedEmp.id : (currentUser?.userId || null);

    if (isBulkEdit) return {...emptyForm,projectId:productionJob?.projectId||null,clientId:productionJob?.clientId||"",workflowId:productionJob?.workflowId||"",jobIds:productionJob?[productionJob.id]:[],status:"",estimateHours:"",...productionBulkEdit.common};
    if (!task) {
      return {
        ...emptyForm,
        assignedBy: defaultAssignedBy,
        date: new Date().toISOString().split("T")[0]
      };
    }
    const proj = projects.find(p => p.id === task.projectId);
    return {
      title: task.title,
      projectId: task.projectId,
      processIds: processSet?.processIds || task.processIds || [],
      jobIds: task.jobs ? task.jobs.map(j => j.id) : [],
      employeeIds: task.employees ? task.employees.map(e => e.id) : [],
      status: task.status,
      date: task.date,
      dueDate: task.dueDate,
      estimateHours: task.estimateHours,
      description: task.description,
      pagesType: task.pages === "All Pages"
        ? "All Pages"
        : task.pages?.includes(" - ")
          ? "Start Page - End Page"
          : task.pages ? "Start Page - End Page" : "",
      pagesStart: task.pages?.includes(" - ")
        ? task.pages.split(" - ")[0] : task.pages || "",
      pagesEnd: task.pages?.includes(" - ")
        ? task.pages.split(" - ")[1] : "",
      chapterType: ["Full Book", "All Article", "All Batch", "All Chapter"]
        .includes(task.chapter)
        ? task.chapter
        : task.chapter?.includes(" - ")
          ? "Start Page - End Page"
          : task.chapter ? "Start Page - End Page" : "",
      chapterStart: task.chapter?.includes(" - ")
        ? task.chapter.split(" - ")[0] : task.chapter || "",
      chapterEnd: task.chapter?.includes(" - ")
        ? task.chapter.split(" - ").slice(1).join(" - ") : "",
      assignedBy: task.assignedById || defaultAssignedBy,
      totalPages: task.totalPages?.toString() || "",
      complexity: task.complexity || "",
      serverPath: task.serverPath || "",
      clientId: productionJob?.clientId || task.clientId || proj?.clientId || "",
      workflowId: productionJob?.workflowId || task.workflowId || proj?.workflowId || "",
    };
  });

  // Auto-select current logged-in user in 'Assigned By' once employee list is loaded
  useEffect(() => {
    if (!isBulkEdit && !form.assignedBy && employees.length > 0) {
      const currentUser = getCurrentUser();
      if (currentUser?.userId) {
        const matchedEmp = employees.find(e => String(e.id) === String(currentUser.userId));
        if (matchedEmp) {
          setForm(p => p.assignedBy ? p : { ...p, assignedBy: matchedEmp.id });
        }
      }
    }
  }, [employees, form.assignedBy, isBulkEdit]);

  const [errors, setErrors] = useState({});
  const [saving, setSaving] = useState(false);
  const [showComplexity, setShowComplexity] = useState(!!form.complexity);

  const [initialJobIds] = useState(() => task && task.jobs ? task.jobs.map(j => j.id) : []);

  // Jobs available for selected project
  const [projectJobs, setProjectJobs] = useState([]);

  // Filters for book/job inside modal
  const [jobStatusFilter, setJobStatusFilter] = useState(productionJob?"":"PENDING");
  const [jobReceiveDateFilter, setJobReceiveDateFilter] = useState("");

  useEffect(() => {
    if (isBulkEdit) return;
    if (!form.projectId && !form.clientId && initialJobIds.length === 0) {
      setProjectJobs([]);
      return;
    }

    let url = "/jobs/search?size=500";
    if (form.projectId) {
      url = `/jobs/by-project/${form.projectId}`;
    } else if (form.clientId) {
      url = `/jobs/search?clientId=${form.clientId}&size=500`;
    }

    apiCall(url)
      .then(data => {
        const rawJobs = Array.isArray(data) ? data : (data?.content || []);
        // Filter jobs based on status: exclude Completed / FINISH, unless already selected
        const filtered = rawJobs.filter(j => {
          const isSelected = initialJobIds.includes(j.id);
          const isAvailable = j.status !== "FINISH" && j.status !== "Completed" && j.status !== "Completed / Finish";
          return isSelected || isAvailable;
        });
        setProjectJobs(filtered.map(j => ({
          id: j.id,
          label: `${[j.jobIdCode, j.titleName, j.xmlIsbn].filter(Boolean).join(" / ")} (Status: ${j.status || "PENDING"})`,
          pages: j.pageCount,
          workflowId: j.workflowId,
          clientId: j.clientId,
          projectId: j.projectId,
          complexity: j.complexity,
          status: j.status,
          receiveDate: j.receiveDate,
        })));
      })
      .catch(() => setProjectJobs([]));
  }, [form.projectId, form.clientId, initialJobIds, isBulkEdit]);

  const bulkDisabled = key => isBulkEdit && (saving || bulkEditFieldBlocked(key,productionBulkEdit));
  const bulkField = (key,label,children) => !isBulkEdit ? children : (
    <fieldset className="tm-bulk-edit-inputs" disabled={bulkDisabled(key)}>{children}{bulkEditFieldBlocked(key,productionBulkEdit)?<small>Protected for this selection.</small>:<label style={{display:"flex",gap:6,alignItems:"center",fontSize:11,marginTop:4}}><input type="checkbox" checked={bulkFields.includes(key)} onChange={e=>{const checked=e.target.checked;setBulkFields(old=>checked?[...new Set([...old,key])]:old.filter(k=>k!==key));setBulkError("");}}/>Apply {label}{productionBulkEdit.mixedFields?.includes(key)?" (multiple values)":""}</label>}</fieldset>
  );
  const bulkReadOnly = (label,children) => isBulkEdit ? <div><div className="tm-field-label">{label}</div><input className="tm-form-input" readOnly value="Keep existing (per task)"/></div> : children;
  const setF = (k, v) => {
    if(isBulkEdit && bulkDisabled(k))return;
    if(isBulkEdit){
      setBulkError("");
      if(["employeeIds","processIds","date","dueDate","assignedBy","description","status","title","estimateHours","complexity","serverPath"].includes(k))setBulkFields(old=>[...new Set([...old,k])]);
    }
    if(productionJob && (["clientId","projectId","workflowId","jobIds","totalPages","chapterType","chapterStart","chapterEnd"].includes(k)||["pagesType","pagesStart","pagesEnd"].includes(k)))return;
    setForm(p => {
      const next = { ...p, [k]: v };
      if (k === "clientId") {
        next.projectId = "";
        next.workflowId = "";
        next.jobIds = [];
        next.totalPages = "";
        next.pagesType = "";
        next.pagesStart = "";
        next.pagesEnd = "";
      }
      if (k === "projectId") {
        const proj = projects.find(p => p.id === v);
        if (proj) {
          next.clientId = proj.clientId || "";
          next.workflowId = proj.workflowId || "";
        }
        next.jobIds = [];
        next.totalPages = "";
        next.pagesType = "";
        next.pagesStart = "";
        next.pagesEnd = "";
      }
      if (k === "jobIds" && v.length > 0) {
        // Auto-fill Client, Project, Task Name (Workflow), Pages, Complexity from chosen job
        const firstJob = projectJobs.find(j => j.id === v[0]);
        if (firstJob) {
          if (firstJob.projectId) {
            next.projectId = firstJob.projectId;
            const proj = projects.find(p => p.id === firstJob.projectId);
            if (proj) {
              next.clientId = proj.clientId || firstJob.clientId || next.clientId;
              next.workflowId = firstJob.workflowId || proj.workflowId || next.workflowId;
            } else if (firstJob.clientId) {
              next.clientId = firstJob.clientId;
            }
          } else if (firstJob.clientId) {
            next.clientId = firstJob.clientId;
          }

          if (firstJob.workflowId) {
            next.workflowId = firstJob.workflowId;
          }

          if (firstJob.pages) {
            next.totalPages = firstJob.pages.toString();
            next.pagesType = "All Pages";
            next.pagesStart = "";
            next.pagesEnd = "";
          }

          if (firstJob.complexity) {
            next.complexity = firstJob.complexity;
            setShowComplexity(true);
          }
        }
      }
      if (k === "jobIds" && v.length === 0) {
        next.totalPages = "";
        next.pagesType = "";
        next.pagesStart = "";
        next.pagesEnd = "";
      }
      return next;
    });
    setErrors(prev => ({ ...prev, [k]: "" }));
  };

  const validate = () => {
    const e = {};
    if(productionJob && (!form.date || (form.dueDate && form.dueDate<form.date))) e.pages="Enter a valid assigned date and due date.";
    if(productionJob && form.estimateHours!=="" && (!Number.isFinite(Number(form.estimateHours))||(Number(form.estimateHours)<0||Number(form.estimateHours)>9999.99)))e.pages="Estimate hours must be between 0 and 9999.99.";
    if (!form.projectId) e.projectId = "Project is required.";
    if (!form.processIds.length) e.processIds = "Select at least one process.";
    else if(mode==="edit"&&!isBulkEdit&&!processSet&&form.processIds.length!==1)e.processIds="Select one process for this task.";
    if (!form.employeeIds.length) e.employeeIds = "Select at least one employee.";
    if(form.pagesType === "Start Page - End Page" && form.pagesStart && form.pagesEnd && countPrintedPages(form.pagesStart,form.pagesEnd)===null) e.pages="Enter a valid page range using a consistent numbering format.";
    return e;
  };

  const changedBulkFields=isBulkEdit?bulkFields:[];
  const bulkRequest = isBulkEdit ? bulkEditPayload(productionBulkEdit,changedBulkFields,form) : null;
  const handleSave = async (rowOnly=false) => {
    if (handoverOnly || productionTaskCreated || saving) return;
    if(isBulkEdit){
      if(!bulkRequest.payload){setBulkError(bulkRequest.error);return;}
      if(!window.confirm(`Apply these changes to all ${productionBulkEdit.count} selected files?`))return;
      setSaving(true);setBulkError("");
      try{await onSave(bulkRequest.payload);onClose();}
      catch(err){setBulkError(err.message||"Could not update selected tasks.");}
      finally{setSaving(false);}
      return;
    }
    if(!rowOnly&&mode==="edit"&&onHandover&&(task?.processes||[]).some(p=>/valid/i.test(p))){
      const existing=(task.employees||[]).map(e=>e.id);
      const added=form.employeeIds.filter(id=>!existing.includes(id));
      const completed=(task.employees||[]).find(e=>e.status==="Completed");
      if(added.length&&completed){
        if(existing.some(id=>!form.employeeIds.includes(id))){alert("Keep previous validation employees to preserve their history.");return;}
        setSharing(false);setHandoverFrom(completed.id);setHandoverUsers(added);setHandoverConfirmed(false);setHandoverError("");setHandoverOpen(true);return;
      }
    }
    const e = validate();
    if (Object.keys(e).length) { setErrors(e); return; }

    let finalPages = form.pagesType;
    if (form.pagesType === "Start Page - End Page") {
      finalPages = [form.pagesStart, form.pagesEnd]
        .filter(Boolean).join(" - ");
    }

    // Calculate the numeric assignedPages to store for tracking
    let numericAssignedPages = null;
    if (form.pagesType === "All Pages" && form.totalPages) {
      numericAssignedPages = parseInt(form.totalPages) || null;
    } else if (form.pagesType === "Start Page - End Page") {
      numericAssignedPages = countPrintedPages(form.pagesStart,form.pagesEnd);
    }

    let finalChapter = form.chapterType;
    if (form.chapterType === "Start Page - End Page") {
      finalChapter = [form.chapterStart, form.chapterEnd]
        .filter(Boolean).join(" - ");
    }

    if (productionJob) finalChapter = task?.chapter || "";

    const parsedHours = parseFloat(form.estimateHours);
    const finalHours = isNaN(parsedHours) ? null : parsedHours;

    const parsedPages = parseInt(form.totalPages);
    const finalPagesVal = isNaN(parsedPages) ? null : parsedPages;
    const unchangedRange = mode==="edit"&&task&&String(finalPages||"").replace(/\s/g,"")===String(task.pages||"").replace(/\s/g,"")&&String(finalPagesVal??"")===String(task.totalPages??"");
    if(unchangedRange){ finalPages=task.pages; numericAssignedPages=task.assignedPages??numericAssignedPages; }

    setSaving(true);
    try {
      await (rowOnly?onSaveRow:onSave)({
        projectId: form.projectId,
        processIds: form.processIds,
        taskTitle: form.title || null,
        description: form.description || null,
        status: form.status,
        dueDate: form.dueDate || null,
        assignedDate: form.date || null,
        assignedPagesStr: finalPages || null,
        assignedPages: numericAssignedPages,
        complexity: showComplexity ? form.complexity : null,
        chapterArticleBatch: finalChapter || null,
        estimateHours: finalHours,
        serverPath: form.serverPath ? form.serverPath.replace(/^"(.*)"$/, '$1').replace(/^'(.*)'$/, '$1').trim() : null,
        assignedBy: form.assignedBy || null,
        totalPages: finalPagesVal,
        jobAssignments: form.jobIds.map(id => ({
          jobId: id, assignedPages: unchangedRange&&task.jobs?.some(j=>j.id===id)?task.jobs.find(j=>j.id===id).assignedPages:numericAssignedPages
        })),
        employeeAssignments: form.employeeIds.map(id => ({
          userId: id, assignedPages: unchangedRange&&task?.employees?.some(e=>e.id===id) ? task.employees.find(e=>e.id===id).assignedPages : numericAssignedPages
        })),
      }, task?.id);
      onClose();
    } catch (err) {
      alert("Error saving task: " + err.message);
    } finally {
      setSaving(false);
    }
  };

  const filteredJobs = productionJob ? [{id:productionJob.id,label:[productionJob.jobIdCode,productionJob.titleName,productionJob.xmlIsbn].filter(Boolean).join(" / ")}] : projectJobs.filter(j => {
    if (form.workflowId && j.workflowId !== form.workflowId) return false;

    if (jobStatusFilter) {
      if ((j.status || "").toLowerCase() !== jobStatusFilter.toLowerCase()) return false;
    }

    if (jobReceiveDateFilter) {
      if (j.receiveDate !== jobReceiveDateFilter) return false;
    }

    return true;
  });

  return (
    <Overlay onClose={onClose}>
      <div className={`tm-modal${handoverOpen?" tm-modal--handover":""}`} role={isBulkEdit||handoverOpen?"dialog":undefined} aria-modal={isBulkEdit||handoverOpen?true:undefined} aria-label={handoverOpen?(sharing?"Share Task":"Reassign Task"):isBulkEdit?"Bulk Edit Task":undefined}>

        {/* Header */}
        <div className="tm-modal-header">
          <div className="tm-modal-header-left">
            {handoverOpen?<span className="tm-handover-header-icon" aria-hidden="true">↔</span>:<span style={{ fontSize: "1.1rem" }}>✅</span>}
            <h2 className="tm-modal-title" ref={handoverTitleRef} tabIndex={handoverOpen?-1:undefined}>
              {handoverOpen?(sharing?"Share Task":"Reassign Task"):isBulkEdit ? `Edit Tasks (${productionBulkEdit.count})` : mode === "add" ? "Add New Task" : "Edit Task"}
            </h2>
          </div>
          <button className="tm-modal-close" disabled={saving||handoverBusy} onClick={onClose}>✕</button>
        </div>

        {isBulkEdit&&<div className="tm-bulk-edit-summary" role="status"><strong>{productionBulkEdit.count} records · {productionBulkEdit.records.reduce((n,r)=>n+r.taskIds.length,0)} existing tasks</strong><div className="tm-bulk-edit-files" title={productionBulkEdit.files.join(", ")}>{productionBulkEdit.files.join(", ")}</div><div>Edit common task details once. Changes apply to all selected files; each retains its own page range and unchanged values. Existing selected processes retain their task IDs; adding or removing processes changes only unstarted process tasks. Only checked fields are updated. Multiple values are labelled; unchecked fields remain unchanged.</div>{productionBulkEdit.protectedRows&&<div>Recorded work: employee, process and status updates are disabled. Use Reassign Task for recorded work.</div>}</div>}
        {productionBulk&&<div className="tm-one-col" role="status" style={{padding:"10px 20px",color:"#1e40af",background:"#eff6ff"}}>Create separate tasks for {productionBulk.count} selected records. Common task details apply to every record; each retains its own File/Article and page range.</div>}
        {productionTaskCreated && <div role="status" style={{padding:"10px 20px",color:"#166534",background:"#dcfce7",fontSize:"0.85rem"}}>Task already created. This is a preview of Work Details, not the linked task editor. Use Task Management to edit existing tasks.</div>}
        <div className="tm-modal-body" hidden={handoverOpen} style={handoverOpen?{display:"none"}:undefined}>
          <TaskFields {...taskFieldsProps}>

          {/* Row 1: Client, Project, Task Name */}
          <div className="tm-three-col">
            {/* Client Select */}
            <div>
              <div className="tm-field-label">💼 Client</div>
              <select
                className="tm-form-select"
                value={form.clientId || ""}
                disabled={!!productionJob}
                onChange={e => setF("clientId", e.target.value || "")}
              >
                <option value="">Select Client</option>
                {clients.map(c => (
                  <option key={c.id} value={c.id}>{c.companyName}</option>
                ))}
              </select>
            </div>

            {/* Project Select */}
            <div>
              <div className="tm-field-label">
                📁 Project <span className="req">*</span>
              </div>
              <select
                className={`tm-form-select ${errors.projectId ? "tm-form-input--error" : ""}`}
                value={form.projectId || ""}
                onChange={e => setF("projectId", e.target.value || null)}
                disabled={!!productionJob||!form.clientId}
              >
                <option value="">Select Publisher / Project</option>
                {(form.clientId
                  ? projects.filter(p => p.clientId === form.clientId)
                  : projects
                ).map(p => (
                  <option key={p.id} value={p.id}>{p.name}</option>
                ))}
              </select>
              {errors.projectId && (
                <span className="tm-form-error">{errors.projectId}</span>
              )}
            </div>

            {/* Workflow Select */}
            <div>
              <div className="tm-field-label">⚙️ Task Name</div>
              <select
                className="tm-form-select"
                value={form.workflowId || ""}
                disabled={!!productionJob}
                onChange={e => setF("workflowId", e.target.value || "")}
              >
                <option value="">Select Task Name</option>
                {workflows.map(w => (
                  <option key={w.id} value={w.id}>{w.name}</option>
                ))}
              </select>
            </div>
          </div>

          {/* Row 2: Status filter for filter bookjob, Date filter receive date */}
          {!isBulkEdit&&<div className="tm-two-col">
            <div>
              <div className="tm-field-label">🔍 Filter Book/Job Status</div>
              <select
                className="tm-form-select"
                value={jobStatusFilter}
                disabled={!!productionJob}
                onChange={e => setJobStatusFilter(e.target.value)}
              >
                <option value="">All Statuses</option>
                {ALL_STATUSES.map(s => (
                  <option key={s} value={s}>{s}</option>
                ))}
              </select>
            </div>
            <div>
              <div className="tm-field-label">📅 Filter Book by Receive Date</div>
              <input
                type="date"
                className="tm-form-input"
                value={jobReceiveDateFilter}
                disabled={!!productionJob}
                onChange={e => setJobReceiveDateFilter(e.target.value)}
              />
            </div>
          </div>}

          {/* Row 3: Book/Job, Process (Stage) */}
          <div className="tm-bookjob-row">
            <div style={{ display: "flex", flexDirection: "column", height: "100%" }}>
              <div className="tm-field-label">📖 Book/Job</div>
              {productionJob?<div className="tm-form-input">{filteredJobs[0].label}</div>:<CheckboxList
                title="Available Jobs"
                icon="📖"
                items={filteredJobs}
                selected={form.jobIds}
                onChange={v => setF("jobIds", v)}
                allowDeselect
                valueKey="id"
                labelKey="label"
              />}
            </div>
            {bulkField("processIds","Process",<div style={{ display: "flex", flexDirection: "column", height: "100%" }}>
              <div className="tm-field-label">⚙️ Process (Stage) <span className="req">*</span></div>
              {<CheckboxList
                title="Available Processes"
                icon="⚙️"
                items={processes}
                selected={form.processIds}
                onChange={v => setF("processIds", v)}
                allowDeselect
                valueKey="id"
                labelKey="name"
                required={true}
                disabled={bulkDisabled("processIds")}
                single={mode==="edit"&&!isBulkEdit&&!processSet}
              />}
              {errors.processIds && (
                <span className="tm-form-error">{errors.processIds}</span>
              )}
            </div>)}
          </div>

          {/* Row 4: Pages, Assigned Pages, Chapter/Article/Book, Complexity */}
          <div className="tm-four-col" style={{ alignItems: "start" }}>
            <div>
              <div className="tm-field-label">📄 Pages</div>
              <input type="number" className="tm-form-input"
                placeholder="Job pages"
                disabled={!!productionJob} value={bulkScope?bulkScope.totalPages:form.totalPages}
                onChange={e => setF("totalPages", e.target.value)} />
              {!bulkScope && form.pagesType === "All Pages" && form.totalPages && (
                <div style={{
                  marginTop: '6px',
                  fontSize: '0.78rem',
                  color: '#2d6a4f',
                  background: '#d8f3dc',
                  borderRadius: '6px',
                  padding: '4px 10px',
                  fontWeight: 600,
                }}>
                  ✅ All {form.totalPages} pages assigned
                </div>
              )}
            </div>

            <div>
              <div className="tm-field-label">📄 Assigned Pages</div>
              {bulkScope?<input className="tm-form-input" readOnly value="Per selected record"/>:<><select className="tm-form-select" disabled={!!productionJob} value={form.pagesType}
                onChange={e => setF("pagesType", e.target.value)}>
                <option value="">-- Select --</option>
                <option value="All Pages">All Pages</option>
                <option value="Start Page - End Page">Start-End Page</option>
              </select>
              {form.pagesType === "Start Page - End Page" && (
                <div className="tm-two-col" style={{ marginTop: "8px" }}>
                  <input className="tm-form-input" placeholder="Start"
                    type="text" maxLength={48}
                    disabled={!!productionJob} value={form.pagesStart}
                    onChange={e => setF("pagesStart", e.target.value)} />
                  <input className="tm-form-input" placeholder="End"
                    type="text" maxLength={48}
                    disabled={!!productionJob} value={form.pagesEnd}
                    onChange={e => setF("pagesEnd", e.target.value)} />
                </div>
              )}
              {form.pagesType === "Start Page - End Page"
                && form.pagesStart && form.pagesEnd
                && countPrintedPages(form.pagesStart,form.pagesEnd)!==null && (
                  <div style={{
                    marginTop: '6px',
                    fontSize: '0.78rem',
                    color: '#1e40af',
                    background: '#dbeafe',
                    borderRadius: '6px',
                    padding: '4px 10px',
                    fontWeight: 600,
                  }}>
                    📄 {countPrintedPages(form.pagesStart,form.pagesEnd)} pages assigned
                  </div>
                )}
              </>}{errors.pages&&<span className="tm-form-error">{errors.pages}</span>}
            </div>

            <div>
              <div className="tm-field-label">📑 Chapter / Article / Book</div>
              {productionJob ? <input className="tm-form-input" readOnly value={bulkScope?`${bulkScope.count} selected records`:task?.chapter||""} /> : <>
              <select className="tm-form-select" value={form.chapterType}
                onChange={e => setF("chapterType", e.target.value)}>
                <option value="">-- Select --</option>
                <option value="Full Book">Full Book</option>
                <option value="All Article">All Article</option>
                <option value="All Batch">All Batch</option>
                <option value="All Chapter">All Chapter</option>
                <option value="Start Page - End Page">
                  Start A/B/C - End A/B/C
                </option>
              </select>
              {form.chapterType === "Start Page - End Page" && (
                <div className="tm-two-col" style={{ marginTop: "8px" }}>
                  <input className="tm-form-input" placeholder="Start"
                    value={form.chapterStart}
                    onChange={e => setF("chapterStart", e.target.value)} />
                  <input className="tm-form-input" placeholder="End"
                    value={form.chapterEnd}
                    onChange={e => setF("chapterEnd", e.target.value)} />
                </div>
              )}
              </>}
            </div>

            {bulkField("complexity","Complexity",<div>
              <div style={{ display: "flex", alignItems: "center", height: "24px" }}>
                <label className="tm-checkbox-item"
                  style={{ borderBottom: "none", padding: 0, background: "none" }}>
                  <input
                    type="checkbox"
                    checked={showComplexity}
                    onChange={e => {
                      setShowComplexity(e.target.checked);
                      if (!e.target.checked) setF("complexity", "");
                      else setF("complexity", "Simple");
                    }}
                  />
                  <span style={{
                    fontWeight: 600, color: "#4a5568",
                    fontSize: "0.82rem",
                    marginLeft: "6px"
                  }}>
                    Add Complexity
                  </span>
                </label>
              </div>
              <div style={{ marginTop: "5px" }}>
                {showComplexity ? (
                  <select className="tm-form-select" value={form.complexity}
                    onChange={e => setF("complexity", e.target.value)}>
                    <option value="Simple">Simple</option>
                    <option value="Medium">Medium</option>
                    <option value="Complex">Complex</option>
                    <option value="Heavy Complex">Heavy Complex</option>
                  </select>
                ) : (
                  <select className="tm-form-select" disabled
                    style={{ opacity: 0.5, cursor: "not-allowed" }}>
                    <option>Complexity Not Added</option>
                  </select>
                )}
              </div>
            </div>)}
          </div>

          {/* Row 5: Assigned Employee(s), Assigned By */}
          <div className="tm-two-col" style={{ alignItems: "start" }}>
            {bulkField("employeeIds","Assigned Employee(s)",<div>
              {<SearchableDropdown
                title="Assigned Employee(s)"
                icon="👥"
                items={employees}
                selected={form.employeeIds}
                onChange={v => setF("employeeIds", v)}
                valueKey="id"
                labelKey="fullName"
                isMulti={true}
                placeholder="Select Employees"
                required={true}
                disabled={bulkDisabled("employeeIds")}
              />}
              {errors.employeeIds && (
                <span className="tm-form-error">{errors.employeeIds}</span>
              )}
            </div>)}
            {bulkField("assignedBy","Assigned By",<div>
              {<SearchableDropdown
                title="Assigned By"
                icon="👤"
                items={employees}
                selected={form.assignedBy}
                onChange={v => setF("assignedBy", v)}
                valueKey="id"
                labelKey="fullName"
                isMulti={false}
                placeholder="Select Employee"
                disabled={bulkDisabled("assignedBy")}
              />}
            </div>)}
          </div>

          {/* Row 6: Title, Status, Estimate Hours */}
          <div className="tm-three-col" style={{ alignItems: "start" }}>
            {bulkField("title","Task Title",<div>
              <div className="tm-field-label">
                🏷️ Task Title
                <span className="tm-field-hint">
                  (Optional  Auto-generated if empty)
                </span>
              </div>
              <input className="tm-form-input"
                placeholder="Enter task title or leave blank for auto-generation"
                value={form.title}
                onChange={e => setF("title", e.target.value)} />
            </div>)}
            {bulkField("status","Status",<div>
              <div className="tm-field-label">🏷️ Status</div>
              {<select className="tm-form-select" value={form.status}
                onChange={e => setF("status", e.target.value)}>
                {isBulkEdit&&<option value="">Select Status</option>}
                {(productionJob?["PENDING","WIP","FINISH"]:ALL_STATUSES).map(s => (
                  <option key={s} value={s}>{s}</option>
                ))}
              </select>}
            </div>)}
            {bulkField("estimateHours","Estimate Hours",<div>
              <div className="tm-field-label">⏱️ Estimate Hours</div>
              <input className="tm-form-input" type="number"
                min="0" step="0.1"
                value={form.estimateHours}
                onChange={e => setF("estimateHours", e.target.value)} />
            </div>)}
          </div>

          {/* Row 7: Assigned Date, Due Date */}
          <div className="tm-two-col" style={{ alignItems: "start" }}>
            {bulkField("date","Assigned Date",<div>
              <div className="tm-field-label">📅 Assigned Date</div>
              <input type="date" className="tm-form-input"
                value={form.date}
                onChange={e => setF("date", e.target.value)} />
            </div>)}
            {bulkField("dueDate","Due Date",<div>
              <div className="tm-field-label">📅 Due Date</div>
              <input type="date" className="tm-form-input"
                value={form.dueDate}
                onChange={e => setF("dueDate", e.target.value)} />
            </div>)}
          </div>


          {/* Row 8 (Last Line): Description, Path */}
          {productionJob&&<div className="tm-one-col"><div><div className="tm-field-label">File / Article (from Work Details)</div><input className="tm-form-input" readOnly value={bulkScope?"Individual File / Article for each record":task?.description||""}/></div></div>}
          <div className="tm-one-col" style={{ alignItems: "start" }}>
            {bulkField("description","Description",<div>
              <div className="tm-field-label">📝 Description</div>
              <textarea className="tm-form-textarea"
                placeholder={bulkScope?"Common instructions (optional; file identity added automatically)":"Enter task description (optional)"}
                value={form.description}
                onChange={e => setF("description", e.target.value)}

              />
            </div>)}
          </div>

          <div className="tm-one-col" style={{ alignItems: "start" }}>
            {bulkField("serverPath","Path",<div>
              <div className="tm-field-label">🔗 Path</div>
              <input className="tm-form-input"
                placeholder="Enter file/folder path"
                value={form.serverPath}
                onChange={e => setF("serverPath", e.target.value)} />
            </div>)}
          </div>

          </TaskFields>
          {isBulkEdit&&bulkError&&<p className="tm-form-error" role="alert">{bulkError}</p>}
          {isBulkEdit&&changedBulkFields.length>0&&!bulkRequest.payload&&!bulkError&&<p className="tm-form-error" role="status">{bulkRequest.error}</p>}
        </div>

        {handoverOpen&&sharing&&<div className="tm-modal-body" style={{paddingBottom:0}}><label>Sharing mode<select className="tm-form-select" value={shareMode} disabled={handoverBusy} onChange={e=>{setShareMode(e.target.value);setHandoverConfirmed(false);}}><option value="split">Share remaining pages</option><option value="full" disabled={!fullShareAllowed}>Share entire file (QC / Valid)</option></select></label></div>}
        {handoverOpen&&!canHandover&&<div className="tm-modal-body tm-handover-body"><div className="tm-handover-notice" role="status">{sharing?"Choose an active allocation with unfinished pages, or full-file sharing for an unsplit QC/Valid task.":"This task cannot currently be transferred. Select an eligible linked allocation, stop active timers, or use a completed Valid assignment for rechecking."}</div></div>}
        {priorHandover&&!handoverOpen&&<p style={{padding:"0 16px",margin:0}}>This task has recorded handover history. Existing allocations and recorded work are protected; other task details can be edited.</p>}
        {handoverOpen&&activeMembers.length>1&&<div className="tm-modal-body" style={{paddingBottom:0}}><label>Current employee<select className="tm-form-select" value={from?.id||""} disabled={handoverBusy} onChange={e=>{setHandoverFrom(e.target.value);setHandoverUsers([]);setHandoverConfirmed(false);}}>{activeMembers.map(e=><option key={e.id} value={e.id}>{e.name} ({e.status})</option>)}</select></label></div>}
        {handoverOpen&&canHandover&&<div className="tm-modal-body tm-handover-body">
          <div className="tm-handover-intro">
            <div className="tm-handover-eyebrow">{sharing?"SHARE TASK":"WORK HANDOVER"}</div>
            <h3>{task.chapter||task.title||"Current task"}</h3>
            <p>{(task.processes||[]).join(" · ")||"Transfer remaining work"}</p>
          </div>
          {!recheck&&!fullShare&&<section className="tm-handover-card" aria-label="Page progress">
            <div className="tm-handover-section-heading"><h3>Page progress</h3><span>{originalStart} – {originalEnd}</span></div>
            <div className="tm-handover-stats">
              <div><span>Assigned pages</span><strong>{assigned}</strong></div>
              <div className="tm-handover-completed"><span>Completed pages</span><strong>{done}</strong></div>
              <div className="tm-handover-remaining"><span>Remaining pages</span><strong>{remaining}</strong></div>
            </div>
            <div className="tm-handover-progress" role="progressbar" aria-label="Pages completed" aria-valuemin={0} aria-valuemax={assigned} aria-valuenow={done}><span style={{width:`${done/assigned*100}%`}}/></div>
            {sharing?<><label>Pages to share from the end <input className="tm-form-input" type="number" min="1" max={Math.max(0,remaining-1)} value={sharePages} disabled={handoverBusy} onChange={e=>{setSharePages(e.target.value);setHandoverConfirmed(false);}}/></label>{shareValid&&<div className="tm-handover-range"><span>Current employee retains {originalStart} – {originalEnd-shareCount}</span><strong>Share {originalEnd-shareCount+1} – {originalEnd}</strong></div>}</>:<div className="tm-handover-range"><span>Page range to transfer</span><strong>{originalStart+done} – {originalEnd}</strong></div>}
          </section>}
          <section className="tm-handover-card" aria-label="Employee transfer">
            <div className="tm-handover-section-heading"><h3>Employee transfer</h3><span className="tm-handover-status">{recheck?"Recheck":from.status}</span></div>
            <div className="tm-handover-transfer">
              <div className="tm-handover-person"><span className="tm-handover-person-label">Current employee</span><strong>{from.name||"Assigned employee"}</strong><small>Completed work stays with this employee</small></div>
              <span className="tm-handover-arrow" aria-hidden="true">→</span>
              <div className="tm-handover-person tm-handover-destination">
                <label className="tm-handover-person-label" htmlFor="tm-handover-user">New employee <span className="tm-handover-required">*</span></label>
                <div id="tm-handover-user" style={{maxHeight:180,overflowY:"auto"}}>{employees.filter(e=>!(task.employees||[]).some(a=>a.id===e.id)&&e.isActive!==false).map(e=><label key={e.id} style={{display:"block"}}><input type="checkbox" checked={handoverUsers.includes(e.id)} disabled={handoverBusy} onChange={ev=>{setHandoverUsers(old=>ev.target.checked?[...old,e.id]:old.filter(id=>id!==e.id));setHandoverConfirmed(false);}}/> {e.fullName||e.name||e.userCode}</label>)}</div>
                <small>{recheck||fullShare?"Each reviewer receives the full file.":sharing?`Split ${sharePages||0} shared pages in selection order.`:`Split ${remaining} remaining pages in selection order.`}</small>
              </div>
            </div>
          </section>
          <div className="tm-handover-reason">
            <label htmlFor="tm-handover-reason">{sharing?"Reason for sharing":"Reason for reassignment"} <span className="tm-handover-required">*</span></label>
            <textarea id="tm-handover-reason" className="tm-form-textarea" value={handoverReason} maxLength={2000} placeholder="Enter the reason for transferring this task..." onChange={e=>setHandoverReason(e.target.value)} disabled={handoverBusy}/>
            <small>{handoverReason.length}/2000</small>
          </div>
          <div className="tm-handover-notice"><span aria-hidden="true">✓</span><div><strong>Work history is preserved</strong><p>Completed pages and recorded time remain with the current employee. {sharing?"The current employee continues with the retained allocation and timer.":recheck?"New reviewers receive fresh assignments.":"Only the remaining work is transferred."}</p></div></div>
          <label className="tm-handover-confirm"><input type="checkbox" checked={handoverConfirmed} onChange={e=>setHandoverConfirmed(e.target.checked)} disabled={handoverBusy}/><span>{fullShare?"I confirm each employee should independently check the whole file.":sharing?"I confirmed with the current employee that the shared tail pages are untouched, including any work not yet saved, and told them their new page range.":recheck?"I confirm the selected employees should recheck the full file.":"I confirm the previous employee completed all pages before the displayed remaining range, and no other pages have been completed."}</span></label>
          {!handoverOnly&&<p className="tm-handover-note">Unsaved changes in Edit Task are not included in this reassignment.</p>}
          {handoverError&&<div className="tm-handover-error" role="alert">{handoverError}</div>}
        </div>}
        <div className="tm-modal-footer">
          <button className="btn-cancel" disabled={handoverBusy||saving} onClick={handoverOnly?onClose:handoverOpen?backToEdit:onClose}>{productionTaskCreated ? "Close" : handoverOpen&&!handoverOnly?"← Back to Edit":"Cancel"}</button>
          {mode==="edit"&&!isBulkEdit&&!handoverOpen&&!handoverOnly&&<button type="button" className="btn-cancel tm-handover-trigger" ref={handoverTriggerRef} disabled={saving} onClick={()=>openHandover(false)}>Reassign Task</button>}
          {mode==="edit"&&onHandover&&!isBulkEdit&&!handoverOpen&&!handoverOnly&&<button type="button" className="btn-cancel" disabled={saving} onClick={()=>openHandover(true)}>Share Task</button>}
          {handoverOpen&&canHandover&&<button type="button" className="btn-create-task tm-handover-submit" disabled={handoverBusy||!handoverUsers.length||(!shareValid||handoverUsers.length>maxRecipients)||!handoverReason.trim()||!handoverConfirmed} onClick={submitHandover}>{handoverBusy?"Saving...":sharing?"Confirm Share":"Confirm Reassignment"}</button>}
          {onSaveRow&&!handoverOpen&&!handoverOnly&&<button type="button" className="btn-cancel" disabled={saving} onClick={()=>handleSave(true)}>Save Row</button>}
          {!handoverOnly && !productionTaskCreated && !handoverOpen && <button className="btn-create-task" onClick={()=>handleSave(false)}
            disabled={saving||(isBulkEdit&&!bulkRequest.payload)}>
            ✦ {saving
              ? (mode === "add" ? "Creating..." : "Updating...")
              : (isBulkEdit ? `Update ${productionBulkEdit.count} Records` : mode === "add" ? "Create Task" : "Update Task")}
          </button>}
        </div>
      </div>
    </Overlay>
  );
}

// ═════════════════════════════════════════════════════════════════
// MAIN COMPONENT
// ═════════════════════════════════════════════════════════════════
export default function TaskManagement() {

  const handleOpenPathLocally = async (path) => {
    try {
      await apiCall(`/tasks/server-path/open?path=${encodeURIComponent(path)}`, 'POST');
    } catch (err) {
      alert(`Could not open locally: ${err.message}`);
    }
  };

  const [tasks, setTasks] = useState([]);
  const [projects, setProjects] = useState([]);
  const [clients, setClients] = useState([]);
  const [workflows, setWorkflows] = useState([]);
  const [processes, setProcesses] = useState([]);
  const [employees, setEmployees] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [modal, setModal] = useState(null);
  const [showExportDropdown, setShowExportDropdown] = useState(false);

  const currentUser = getCurrentUser();
  const hasPermission = (perm) => currentUser?.roles?.includes('Admin') || currentUser?.permissions?.includes(perm);

  // Filters
  const [search, setSearch] = useState("");
  const [filterProject, setFilterProject] = useState("");
  const [filterClient, setFilterClient] = useState("");
  const [filterWorkflow, setFilterWorkflow] = useState("");
  const [filterProcess, setFilterProcess] = useState("");
  const [filterEmployee, setFilterEmployee] = useState("");
  const [filterStatus, setFilterStatus] = useState("");
  const [filterFromDate, setFilterFromDate] = useState("");

  // Pagination
  const [itemsPerPage, setItemsPerPage] = useState(100);
  const [currentPage, setCurrentPage] = useState(1);
  const [totalItems, setTotalItems] = useState(0);
  const [totalPages, setTotalPages] = useState(0);

  const location = useLocation();

  // ── Load reference data ─────────────────────────────────────
  const loadDropdowns = useCallback(async () => {
    try {
      const [proj, proc, emp, cl, wf] = await Promise.all([
        apiCall("/projects"),
        apiCall("/processes"),
        apiCall("/users"),
        apiCall("/clients"),
        apiCall("/projects/workflows"),
      ]);
      setProjects(proj.map(p => ({
        id: p.id,
        name: p.name,
        clientId: p.clientId,
        workflowId: p.workflowId,
      })));
      setProcesses(proc.map(p => ({ id: p.id, name: p.name })));
      setEmployees(emp.map(e => ({
        id: e.id, fullName: e.fullName
      })));
      setClients(cl || []);
      setWorkflows(wf || []);
    } catch (err) {
      console.warn("Could not load dropdowns:", err.message);
    }
  }, []);

  // ── Load tasks ──────────────────────────────────────────────
  const loadTasks = useCallback(async (pg = 0, params = {}) => {
    try {
      setLoading(true);
      setError("");
      const query = new URLSearchParams({
        page: pg,
        size: itemsPerPage,
        ...(params.projectId && { projectId: params.projectId }),
        ...(params.clientId && { clientId: params.clientId }),
        ...(params.workflowId && { workflowId: params.workflowId }),
        ...(params.processId && { processId: params.processId }),
        ...(params.employeeId && { userId: params.employeeId }),
        ...(params.status && { status: params.status }),
        ...(params.search && { search: params.search }),
        ...(params.fromDate && { fromDate: params.fromDate }),
      });
      const data = await apiCall(`/tasks/search?${query}`);
      setTasks(data.content.map(mapTask));
      setTotalItems(data.totalElements);
      setTotalPages(data.totalPages);
      setCurrentPage(pg + 1);
    } catch (err) {
      setError("Failed to load tasks: " + err.message);
    } finally {
      setLoading(false);
    }
  }, [itemsPerPage]);

  // Debounced auto-search when filters change
  useEffect(() => {
    const handler = setTimeout(() => {
      loadTasks(0, {
        projectId: filterProject,
        clientId: filterClient,
        workflowId: filterWorkflow,
        processId: filterProcess,
        employeeId: filterEmployee,
        status: filterStatus,
        search,
        fromDate: filterFromDate,
      });
    }, 300);
    return () => clearTimeout(handler);
  }, [
    filterProject,
    filterClient,
    filterWorkflow,
    filterProcess,
    filterEmployee,
    filterStatus,
    search,
    filterFromDate,
    loadTasks
  ]);

  useEffect(() => {
    loadDropdowns();
  }, [loadDropdowns]);

  useEffect(() => {
    if (location.state?.openAddTask) {
      setModal({ type: "add" });
      window.history.replaceState({}, document.title);
    }
  }, [location]);

  // ── Current page display ────────────────────────────────────
  const paginated = tasks; // server already paginated

  // ── Scroll sync ─────────────────────────────────────────────
  const topScrollRef = React.useRef(null);
  const bottomScrollRef = React.useRef(null);

  useEffect(() => {
    const topEl = topScrollRef.current;
    const bottomEl = bottomScrollRef.current;
    if (!topEl || !bottomEl) return;
    const ro = new ResizeObserver(() => {
      const fc = bottomEl.firstElementChild;
      if (fc) {
        const id = topEl.firstElementChild;
        if (id) id.style.width = `${fc.offsetWidth}px`;
      }
    });
    ro.observe(bottomEl);
    let sT = false, sB = false;
    const onT = () => { if (!sB) { sT = true; bottomEl.scrollLeft = topEl.scrollLeft; sT = false; } };
    const onB = () => { if (!sT) { sB = true; topEl.scrollLeft = bottomEl.scrollLeft; sB = false; } };
    topEl.addEventListener("scroll", onT);
    bottomEl.addEventListener("scroll", onB);
    return () => { ro.disconnect(); topEl.removeEventListener("scroll", onT); bottomEl.removeEventListener("scroll", onB); };
  }, [tasks]);

  // ── Search / Clear ──────────────────────────────────────────
  const applySearch = () => {
    loadTasks(0, {
      projectId: filterProject,
      clientId: filterClient,
      workflowId: filterWorkflow,
      processId: filterProcess,
      employeeId: filterEmployee,
      status: filterStatus,
      search,
      fromDate: filterFromDate,
    });
  };

  const clearFilters = () => {
    setSearch("");
    setFilterProject("");
    setFilterClient("");
    setFilterWorkflow("");
    setFilterProcess("");
    setFilterEmployee("");
    setFilterStatus("");
    setFilterFromDate("");
    loadTasks(0);
  };

  // ── CRUD ────────────────────────────────────────────────────
  const openExistingTask = async task => {
    try {
      const [fresh,context] = await Promise.all([apiCall(`/tasks/${task.id}`),apiCall(`/tasks/${task.id}/edit-context`)]);
      setModal({type:"edit",task:mapTask(fresh),context});
    } catch(err) { alert("Could not open task: "+err.message); }
  };
  const handleHandover = async request => {
    const context=modal?.context;
    if(!context?.handoverAvailable)throw new Error("This task is not eligible for reassignment or sharing.");
    await apiCall(`/jobs/${context.jobId}/production/work-details/${context.recordId}/tasks/${modal.task.id}/handover`,"POST",request);
    await loadTasks(currentPage-1);
    setModal(null);
  };
  const handleSave = async (payload, existingId) => {
    if (existingId) {
      const scope=modal?.context?.processSet;
      const prepared=prepareLinkedProcessEdit(payload,modal.task,scope);
      if(prepared.request){
        if(!window.confirm("Update the process set for this file? Existing selected processes retain their task IDs. Other changed fields apply to the file’s selected processes."))throw new Error("Update cancelled. No changes saved.");
        try{await runBulkOperation(apiCall,`/jobs/${scope.jobId}/production/work-details`,'bulk-task-edit','PUT',prepared.request);}
        catch(err){if(uncertainBulkError(err)){setModal(null);await loadTasks(currentPage-1);}throw err;}
        await loadTasks(currentPage-1);
        return;
      }
      payload=prepared.taskPayload;
      const shared=modal?.context?.shared&&linkedTaskSharedChanges(payload,modal.task);
      if(shared&&!window.confirm("These allocation fields are shared by linked processes in this Work Details record. Update those tasks too?"))throw new Error("Update cancelled. No changes saved.");
      await apiCall(`/tasks/${existingId}?confirmSharedChanges=${!!shared}`, "PUT", payload);
    } else {
      await apiCall("/tasks", "POST", payload);
    }
    await loadTasks(currentPage - 1);
  };

  const handleDelete = async () => {
    try {
      await apiCall(`/tasks/${modal.task.id}`, "DELETE");
      await loadTasks(currentPage - 1);
      setModal(null);
    } catch (err) {
      alert("Error deleting task: " + err.message);
    }
  };

  const handleRemoveDuplicates = async () => {
    try {
      const result = await apiCall(
        "/tasks/remove-duplicates", "POST");
      alert(`Removed ${result.removedCount} duplicate tasks.`);
      await loadTasks(0);
    } catch (err) {
      alert("Error: " + err.message);
    }
  };

  // ── Exports ─────────────────────────────────────────────────
  const handleExportCSV = () => {
    const header = ["Assigned Date", "Client", "Project", "Task Name", "Process", "Job", "Pages", "A.Page", "Employee",
      "Chapter", "Due Date", "Remaining Pages", "Status", "Task Creator", "Path"];
    const rows = tasks.map(t => [
      fmtDue(t.date) || "-",
      `"${t.client || "-"}"`,
      `"${t.project}"`,
      `"${t.workflow || "-"}"`,
      `"${t.processes.join("; ")}"`,
      `"${t.jobs.map(j => j.label).join("; ")}"`,
      t.totalPages || "-",
      t.pages || "-",
      `"${t.employees.map(e => e.name).join("; ")}"`,
      `"${t.chapter || "-"}"`,
      fmtDue(t.dueDate) || "-",
      t.remainingPages ?? "-",
      t.status,
      `"${t.assignedBy || "-"}"`,
      `"${t.serverPath || "-"}"`
    ]);
    const csv = [header, ...rows].map(r => r.join(",")).join("\n");
    const blob = new Blob([csv], { type: "text/csv" });
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = "tasks.csv";
    a.click();
  };

  const handleExportPDF = () => {
    const pw = window.open("", "_blank");
    pw.document.write(`
      <html><head><title>Task Report</title>
      <style>
        body{font-family:sans-serif;padding:30px}
        h2{color:#7c3aed}
        table{width:100%;border-collapse:collapse;font-size:10px}
        th,td{border:1px solid #e2e8f0;padding:6px;text-align:left}
        th{background:#7c3aed;color:#fff}
        tr:nth-child(even){background:#f8fafc}
      </style></head><body>
      <h2>Task Management Report</h2>
      <p>${new Date().toLocaleDateString()}</p>
      <table><thead><tr>
        <th>Date</th><th>Client</th><th>Project</th><th>Task Name</th><th>Process</th><th>Job</th>
        <th>Pages</th><th>A.Page</th><th>Employee</th><th>Chapter</th>
        <th>Due Date</th><th>Remaining Pages</th><th>Status</th><th>Creator</th><th>Path</th>
      </tr></thead><tbody>
      ${tasks.map(t => `<tr>
        <td>${fmtDue(t.date) || "-"}</td>
        <td>${t.client || "-"}</td>
        <td>${t.project || "-"}</td>
        <td>${t.workflow || "-"}</td>
        <td>${t.processes.join(", ") || "-"}</td>
        <td>${t.jobs.map(j => j.label).join("; ") || "-"}</td>
        <td>${t.totalPages || "-"}</td>
        <td>${t.pages || "-"}</td>
        <td>${t.employees.map(e => e.name).join(" | ") || "-"}</td>
        <td>${t.chapter || "-"}</td>
        <td>${fmtDue(t.dueDate) || "-"}</td>
        <td>${t.remainingPages ?? "-"}</td>
        <td>${t.status}</td>
        <td>${t.assignedBy || "-"}</td>
        <td>${t.serverPath || "-"}</td>
      </tr>`).join("")}
      </tbody></table>
      <script>window.onload=()=>{window.print();window.close()}</script>
      </body></html>
    `);
    pw.document.close();
  };

  // ── Render ──────────────────────────────────────────────────
  return (
    <div className="tm-wrapper">

      {/* ── Header ── */}
      <div className="tm-page-header">
        <div className="tm-page-title">
          <span style={{ fontSize: 22 }}>✅</span>
          <h1>Task Management</h1>
        </div>
        <div className="tm-header-actions">
          {hasPermission('tasks.delete') && (
            <button className="btn-remove-dup"
              onClick={handleRemoveDuplicates}>
              🔁 Remove Duplicates
            </button>
          )}
          <div className="tm-export-dropdown-container">
            <button className="btn-export-csv"
              onClick={() => setShowExportDropdown(v => !v)}>
              📥 Export Report
            </button>
            {showExportDropdown && (
              <div className="tm-export-dropdown-menu">
                <button className="tm-export-item"
                  onClick={() => { handleExportPDF(); setShowExportDropdown(false); }}>
                  📄 Export PDF
                </button>
                <button className="tm-export-item"
                  onClick={() => { handleExportCSV(); setShowExportDropdown(false); }}>
                  📋 Export CSV
                </button>
              </div>
            )}
          </div>
          {hasPermission('tasks.create') && (
            <button className="btn-add-task"
              onClick={() => setModal({ type: "add" })}>
              + Add Task
            </button>
          )}
        </div>
      </div>

      {/* ── Filters ── */}
      <div className="tm-filter-box">
        <div className="tm-filter-top">
          <span className="tm-filter-title">⚙️ Filters</span>
          <button className="btn-clear-all" onClick={clearFilters}>
            Clear All
          </button>
        </div>
        <div className="tm-filter-row">
          <div className="tm-filter-group">
            <span className="tm-filter-label">🔍 Search</span>
            <input className="tm-filter-input"
              placeholder="Search in title..."
              value={search}
              onChange={e => setSearch(e.target.value)}
              onKeyDown={e => e.key === "Enter" && applySearch()} />
          </div>

          <div className="tm-filter-group">
            <span className="tm-filter-label">💼 Client</span>
            <select className="tm-filter-select" value={filterClient}
              onChange={e => {
                setFilterClient(e.target.value);
                setFilterProject("");
              }}>
              <option value="">All Clients</option>
              {clients.map(c => (
                <option key={c.id} value={c.id}>{c.companyName}</option>
              ))}
            </select>
          </div>

          <div className="tm-filter-group">
            <span className="tm-filter-label">📁 Project</span>
            <select className="tm-filter-select" value={filterProject}
              onChange={e => setFilterProject(e.target.value)}>
              <option value="">All Projects</option>
              {(filterClient
                ? projects.filter(p => p.clientId === filterClient)
                : projects
              ).map(p => (
                <option key={p.id} value={p.id}>{p.name}</option>
              ))}
            </select>
          </div>

          <div className="tm-filter-group">
            <span className="tm-filter-label">⚙️ Task Name</span>
            <select className="tm-filter-select" value={filterWorkflow}
              onChange={e => setFilterWorkflow(e.target.value)}>
              <option value="">All Task Names</option>
              {workflows.map(w => (
                <option key={w.id} value={w.id}>{w.name}</option>
              ))}
            </select>
          </div>

          <div className="tm-filter-group">
            <span className="tm-filter-label">⚙️ Process</span>
            <select className="tm-filter-select" value={filterProcess}
              onChange={e => setFilterProcess(e.target.value)}>
              <option value="">All Processes</option>
              {processes.map(p => (
                <option key={p.id} value={p.id}>{p.name}</option>
              ))}
            </select>
          </div>

          <div className="tm-filter-group">
            <span className="tm-filter-label">👥 Employee</span>
            <select className="tm-filter-select" value={filterEmployee}
              onChange={e => setFilterEmployee(e.target.value)}>
              <option value="">All Employees</option>
              {employees.map(e => (
                <option key={e.id} value={e.id}>{e.fullName}</option>
              ))}
            </select>
          </div>

          <div className="tm-filter-group">
            <span className="tm-filter-label">🏷️ Status</span>
            <select className="tm-filter-select" value={filterStatus}
              onChange={e => setFilterStatus(e.target.value)}>
              <option value="">All Status</option>
              {ALL_STATUSES.map(s => (
                <option key={s} value={s}>{s}</option>
              ))}
            </select>
          </div>

          <div className="tm-filter-group">
            <span className="tm-filter-label">📅 From Date</span>
            <input type="date" className="tm-filter-input"
              value={filterFromDate}
              onChange={e => setFilterFromDate(e.target.value)} />
          </div>

          <div className="tm-filter-group"
            style={{ justifyContent: "flex-end" }}>
            <span className="tm-filter-label">&nbsp;</span>
            <button className="btn-search" onClick={applySearch}>
              🔍 Search
            </button>
          </div>
        </div>
      </div>

      {/* ── Loading / Error ── */}
      {loading ? (
        <div style={{ padding: "40px", textAlign: "center", color: "#888" }}>
          Loading tasks...
        </div>
      ) : error ? (
        <div style={{ padding: "40px", textAlign: "center", color: "red" }}>
          {error}
        </div>
      ) : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
          {/* Pagination header */}
          <div className="tm-pagination">
            <div className="tm-pagination-left">
              <label>Items per page:</label>
              <select value={itemsPerPage}
                onChange={e => {
                  setItemsPerPage(Number(e.target.value));
                  loadTasks(0);
                }}>
                {[10, 25, 50, 100].map(n => (
                  <option key={n} value={n}>{n}</option>
                ))}
              </select>
            </div>
            <div className="tm-pagination-right">
              {totalPages > 1 && <>
                <button className="page-btn"
                  disabled={currentPage === 1}
                  onClick={() => loadTasks(currentPage - 2)}>‹</button>
                <span className="page-info">
                  Page {currentPage} of {totalPages}
                </span>
                <button className="page-btn"
                  disabled={currentPage === totalPages}
                  onClick={() => loadTasks(currentPage)}>›</button>
              </>}
              <span className="page-count">
                Showing {Math.min((currentPage - 1) * itemsPerPage + 1, totalItems)}{" "}
                to {Math.min(currentPage * itemsPerPage, totalItems)}{" "}
                of {totalItems} items
              </span>
            </div>
          </div>

          <div className="double-scroll-top" ref={topScrollRef}>
            <div className="double-scroll-top-inner" />
          </div>

          <div className="tm-table-wrapper" ref={bottomScrollRef}>
            <table className="tm-table">
              <thead>
                <tr>
                  <th className="col-date">Ass Date</th>
                  <th className="col-client">Client</th>
                  <th className="col-project">Project</th>
                  <th className="col-workflow">Task Name</th>
                  <th className="col-process">Process</th>
                  <th className="col-job">Title / ISBN</th>
                  <th className="col-totalpages">Pages</th>
                  <th className="col-pages">Ass.Page</th>
                  <th className="col-employee">Employee Name</th>
                  <th className="col-chapter">Chap / Art / Bat</th>
                  <th className="col-duedate">Due Date</th>
                  <th className="col-remaining-pages">Remaining Pages</th>
                  <th className="col-status">Status</th>
                  <th className="col-creator">Task Creator</th>
                  <th className="col-path">Server Path</th>
                  <th className="col-actions">Actions</th>
                </tr>
              </thead>
              <tbody>
                {paginated.length === 0 ? (
                  <tr>
                    <td colSpan={16} style={{
                      textAlign: "center", padding: "48px", color: "#a0aec0"
                    }}>
                      No tasks found.
                    </td>
                  </tr>
                ) : paginated.map(task => (
                  <tr key={task.id}>
                    <td className="col-date">
                      <span>{fmtDue(task.date) || "-"}</span>
                      {task.createdAt && (
                        <span style={{ color: '#6b7280', fontSize: '15px', marginLeft: '8px' }}>
                          ⏱️{fmtTime(task.createdAt)}
                        </span>
                      )}
                    </td>
                    <td className="col-client">
                      <span className="cell-client">{task.client || "-"}</span>
                    </td>
                    <td className="col-project">
                      <span className="cell-project">{task.project}</span>
                    </td>
                    <td className="col-workflow">
                      <span className="cell-workflow">{task.workflow || "-"}</span>
                    </td>
                    <td className="col-process">
                      <span className="cell-process">
                        {task.processes.join(", ") || "-"}
                      </span>
                    </td>
                    <td className="col-job">
                      <span className="cell-job">
                        {task.jobs.length
                          ? task.jobs.map(j => j.label).join("; ")
                          : "-"}
                      </span>
                    </td>
                    <td className="col-totalpages">
                      {task.totalPages || "-"}
                    </td>
                    <td className="col-pages">
                      {task.pages || "-"}
                    </td>
                    <td className="col-employee col-left">
                      {task.employees.map(e => e.name).join(" | ") || "-"}
                    </td>
                    <td className="col-chapter">
                      <span className="cell-chapter">
                        {task.chapter || "-"}
                      </span>
                    </td>
                    <td className="col-duedate">
                      {fmtDue(task.dueDate) || "-"}
                    </td>
                    <td className={`col-remaining-pages${task.remainingPages == null ? "" : ` tm-remaining-${task.progressColor}`}`}>
                      {task.remainingPages ?? "—"}
                    </td>
                    <td className="col-status">
                      <span className={`status-badge ${badgeClass(task.liveStatus||task.status)}`}>
                        {(task.liveStatus||task.status)?.toUpperCase()}
                      </span>
                    </td>
                    <td className="col-creator">
                      {task.assignedBy || "-"}
                    </td>
                    <td className="col-path"
                      style={{
                        fontFamily: "monospace",
                        fontSize: "11px", wordBreak: "break-all"
                      }}>
                      {task.serverPath ? (
                        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px' }}>
                          <button
                            onClick={() => handleOpenPathLocally(task.serverPath)}
                            style={{
                              background: "none",
                              border: "none",
                              color: "#6366f1",
                              textDecoration: "underline",
                              cursor: "pointer",
                              padding: 0,
                              fontFamily: "inherit",
                              fontSize: "inherit",
                              textAlign: "left",
                              wordBreak: "break-all",
                              flex: 1
                            }}
                            title="Click to open locally in Windows Explorer"
                          >
                            📁 {task.serverPath}
                          </button>
                          <button
                            onClick={(e) => {
                              e.stopPropagation();
                              navigator.clipboard.writeText(task.serverPath)
                                .then(() => alert('Path copied to clipboard!'))
                                .catch(err => alert('Failed to copy: ' + err.message));
                            }}
                            style={{
                              background: "none",
                              border: "none",
                              color: "#64748b",
                              cursor: "pointer",
                              fontSize: "12px",
                              padding: "2px 4px"
                            }}
                            title="Copy path to clipboard"
                          >
                            📋
                          </button>
                        </div>
                      ) : (
                        "-"
                      )}
                    </td>
                    <td className="col-actions">
                      <div className="tm-actions">
                        {hasPermission('tasks.update') && (
                          <button className="tm-action-btn" title="Edit"
                            onClick={() => openExistingTask(task)}>
                            ✏️
                          </button>
                        )}
                        {hasPermission('tasks.delete') && (
                          <button className="tm-action-btn" title="Delete"
                            onClick={() => setModal({ type: "delete", task })}>
                            🗑️
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* ── Add / Edit Modal ── */}
      {(modal?.type === "add" || modal?.type === "edit") && (
        <TaskModal
          mode={modal.type}
          task={modal.task || null}
          onClose={() => setModal(null)}
          onSave={handleSave}
          processSet={modal.context?.processSet||null}
          onHandover={modal.context?.handoverAvailable?handleHandover:null}
          projects={projects}
          clients={clients}
          workflows={workflows}
          processes={processes}
          employees={employees}
        />
      )}



      {/* ── Delete Confirm ── */}
      {modal?.type === "delete" && (
        <Overlay onClose={() => setModal(null)}>
          <div className="tm-modal tm-modal--confirm">
            <div className="tm-modal-header">
              <div className="tm-modal-header-left">
                <h2 className="tm-modal-title">Delete Task</h2>
              </div>
              <button className="tm-modal-close"
                onClick={() => setModal(null)}>✕</button>
            </div>
            <div className="tm-confirm-body">
              <div className="tm-confirm-icon">🗑️</div>
              <p className="tm-confirm-text">
                Are you sure you want to delete<br />
                <strong>{modal.task.title}</strong>?<br />
                This action cannot be undone.
              </p>
            </div>
            <div className="tm-modal-footer" style={{ justifyContent: "center" }}>
              <button className="btn-cancel"
                onClick={() => setModal(null)}>Cancel</button>
              <button className="btn-danger-modal"
                onClick={handleDelete}>Delete</button>
            </div>
          </div>
        </Overlay>
      )}
    </div>
  );
}














































































































