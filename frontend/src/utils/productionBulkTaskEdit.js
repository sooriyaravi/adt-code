// The shared TaskModal uses its normal form keys. Translate only explicitly
// enabled fields into the existing selective bulk-edit API contract.
const fieldMap = {
  employeeIds: 'employeeIds', processIds: 'processIds', dueDate: 'dueDate',
  date: 'assignedDate', assignedBy: 'taskCreatorId', description: 'description', status: 'status', title: 'title', estimateHours: 'estimateHours', complexity: 'complexity', serverPath: 'serverPath',
};
export const bulkEditFieldBlocked = (key, scope) =>
  !!scope.protectedRows && ['employeeIds', 'processIds', 'status'].includes(key);

export function bulkEditPayload(scope, enabled, form) {
  const fail = error => ({payload: null, error});
  if (!scope.records?.length || scope.records.length > 1000) return fail('Select 1 to 1000 existing records.');
  if (!enabled.length) return fail('Change at least one task field.');
  if (enabled.some(k => !Object.prototype.hasOwnProperty.call(fieldMap,k) || bulkEditFieldBlocked(k,scope))) return fail('A selected field is protected.');
  const fields = [...new Set(enabled)].map(k => fieldMap[k]);
  const values = {};
  for (const key of new Set(enabled)) {
    let value = form[key];
    if (key === 'processIds') {
      if (!Array.isArray(value) || !value.length || value.length > 200 || value.some(v=>!v) || new Set(value).size!==value.length) return fail('Select 1 to 200 distinct processes.');
    } else if (key === 'employeeIds') {
      if (!Array.isArray(value) || !value.length || value.length > 200 || value.some(v=>!v) || new Set(value).size!==value.length) return fail('Select 1 to 200 distinct employees.');
    } else if (key === 'estimateHours') {
      if (value==='' || value==null || !Number.isFinite(Number(value)) || Number(value)<0 || Number(value)>9999.99) return fail('Enter estimate hours between 0 and 9999.99.');
      value=Number(value);
    } else if (key === 'title') {
      if (!String(value||'').trim() || String(value).trim().length>300) return fail('Enter a task title (maximum 300 characters).');
    } else if (key === 'status') {
      if (!['PENDING','WIP','FINISH'].includes(value)) return fail('Select a valid status.');
    } else if (!['description','complexity','serverPath'].includes(key) && !value) return fail('Enter a value for each changed field.');
    values[fieldMap[key]] = value;
  }
  if (fields.includes('processIds') && Array.isArray(form.employeeIds) && form.employeeIds.length * values.processIds.length > 200) return fail('Select at most 200 employee/process combinations per record.');
  if (fields.includes('assignedDate') && fields.includes('dueDate') && values.dueDate < values.assignedDate) return fail('Due date cannot precede assigned date.');
  return {payload: {records: scope.records, fields, ...values}, error: ''};
}
