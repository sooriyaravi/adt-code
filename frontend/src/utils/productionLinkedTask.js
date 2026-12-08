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
