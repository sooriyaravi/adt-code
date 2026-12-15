// Use actual linked IDs, never a draft/group ID or filename as a task identifier.
export const linkedTaskChoices = row => row.grouped
  ? [...new Map((row.linkedTasks||[]).filter(t=>t?.id).map(t=>[t.id,t])).values()]
  : row.taskId ? [{id:row.taskId,label:row.processName||'Linked task'}] : [];
export const canEditProductionLinkedTask = user => !!(user?.roles?.includes('Admin')||user?.permissions?.includes('tasks.update'));
// A normal Task Management request, with explicit consent for shared row fields.
const ids = values => [...new Set(values)].sort().join(',');
const text = value => String(value??'').trim();
export const linkedTaskSharedChanges = (form,task) =>
  ids((form.employeeAssignments||[]).map(e=>e.userId))!==ids((task.employees||[]).map(e=>e.id)) ||
  (form.employeeAssignments||[]).some(e=>{const old=(task.employees||[]).find(x=>x.id===e.userId);return old&&text(e.assignedPages)!==text(old.assignedPages);}) ||
  text(form.assignedPagesStr).replace(/\s/g,'')!==text(task.pages).replace(/\s/g,'') ||
  text(form.totalPages)!==text(task.totalPages) ||
  text(form.chapterArticleBatch)!==text(task.chapter) ||
  text(form.assignedDate)!==text(task.date) || text(form.dueDate)!==text(task.dueDate) ||
  text(form.assignedBy)!==text(task.assignedById);
export const linkedTaskEditPayload = (form,confirmSharedChanges=false) => ({task:form,confirmSharedChanges:!!confirmSharedChanges});

// Individual record process-set changes use the same transactional reconciler as
// Bulk Edit, with exactly one record and an explicit changed-field mask.
export function prepareLinkedProcessEdit(form, task, scope) {
  if (!scope) return {taskPayload: form, request: null};
  if (ids(form.processIds||[])===ids(scope.processIds||[])) {
    return {taskPayload:{...form,processIds:task.processIds},request:null};
  }
  if (!scope.taskIds?.includes(task.id) || !scope.recordId || !scope.jobId || !form.processIds?.length) throw new Error('Reload Edit Task and select at least one process.');
  const eq=(a,b)=>text(a)===text(b);
  const jobs=task.jobs||[], members=task.employees||[];
  const sameJobScope=ids((form.jobAssignments||[]).map(j=>j.jobId))===ids(jobs.map(j=>j.id)) && (form.jobAssignments||[]).every(j=>eq(j.assignedPages,jobs.find(x=>x.id===j.jobId)?.assignedPages));
  if (!sameJobScope || !eq(form.projectId,task.projectId) || !eq(form.assignedPages,task.assignedPages) || !eq(form.totalPages,task.totalPages) || text(form.assignedPagesStr).replace(/\s/g,'')!==text(task.pages).replace(/\s/g,'') || !eq(form.chapterArticleBatch,task.chapter)) throw new Error('Keep the existing file, job and page range when changing the process set. Save scope changes separately.');
  const requestedEmployees=form.employeeAssignments||[];
  if(requestedEmployees.some(e=>!eq(e.assignedPages,members.find(x=>x.id===e.userId)?.assignedPages??task.assignedPages))) throw new Error('Save employee page-allocation changes separately.');
  const request={records:[{recordId:scope.recordId,taskIds:scope.taskIds}],fields:['processIds'],processIds:form.processIds};
  const add=(key,value)=>{request.fields.push(key);request[key]=value;};
  if(ids(requestedEmployees.map(e=>e.userId))!==ids(members.map(e=>e.id))) add('employeeIds',requestedEmployees.map(e=>e.userId));
  for(const [key,value,old] of [['assignedDate',form.assignedDate,task.date],['dueDate',form.dueDate,task.dueDate],['taskCreatorId',form.assignedBy,task.assignedById],['status',form.status,task.status],['title',form.taskTitle,task.title],['complexity',form.complexity,task.complexity],['serverPath',form.serverPath,task.serverPath]]) {
    if(!eq(value,old)) add(key,value);
  }
  if(Number(form.estimateHours??0)!==Number(task.estimateHours??0)) add('estimateHours',form.estimateHours);
  if(!eq(form.description,task.description)) {
    const description=String(form.description??''), identity=scope.descriptionIdentity||task.chapter;
    add('description',identity&&(description===identity||description.startsWith(identity+'\n'))?description.slice(identity.length).replace(/^\n/,''):description);
  }
  if(request.fields.some(k=>['assignedDate','dueDate','taskCreatorId','title','estimateHours'].includes(k)&&(request[k]===null||request[k]===''))) throw new Error('Save cleared date, creator, title or estimate fields separately from process changes.');
  return {taskPayload:null,request};
}
