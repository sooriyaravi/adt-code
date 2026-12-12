import {bulkEditFieldBlocked,bulkEditPayload} from './productionBulkTaskEdit';

const records=[{recordId:'file-1',taskIds:['task-1']},{recordId:'file-3',taskIds:['task-3','task-4']}];
const scope={records,protectedRows:false};
const form={employeeIds:['employee-1'],processIds:['process-1','process-2'],date:'2026-12-12',dueDate:'2026-12-18',assignedBy:'creator-1',description:'New instructions',status:'PENDING',title:'Do not copy',totalPages:'42',pagesStart:'1',pagesEnd:'42'};

test('due date only uses the exact selected file and task IDs and excludes unchecked values',()=>{
  expect(bulkEditPayload(scope,['dueDate'],form)).toEqual({payload:{records,fields:['dueDate'],dueDate:'2026-12-18'},error:''});
});
test('maps existing TaskModal fields to the bulk API keys',()=>{
  expect(bulkEditPayload(scope,['employeeIds','processIds','date','assignedBy','description','status'],form).payload).toEqual({records,fields:['employeeIds','processIds','assignedDate','taskCreatorId','description','status'],employeeIds:['employee-1'],processIds:['process-1','process-2'],assignedDate:'2026-12-12',taskCreatorId:'creator-1',description:'New instructions',status:'PENDING'});
});
test('unchecked changes cannot leak into a subsequent request',()=>{
  expect(bulkEditPayload(scope,['description'],{...form,description:''}).payload).toEqual({records,fields:['description'],description:''});
});
test('requires a selection and supported valid field values',()=>{
  for(const [enabled,values] of [[[],form],[['totalPages'],form],[['dueDate'],{...form,dueDate:''}],[['processIds'],{...form,processIds:['a','a']}],[['employeeIds'],{...form,employeeIds:[]}],[['status'],{...form,status:'HOLD'}],[['date','dueDate'],{...form,dueDate:'2026-12-01'}]]) expect(bulkEditPayload(scope,enabled,values).payload).toBeNull();
});
test('protected history blocks allocation edits but allows metadata',()=>{
  const protectedScope={...scope,protectedRows:true};
  for(const key of ['employeeIds','processIds','status']){expect(bulkEditFieldBlocked(key,protectedScope)).toBe(true);expect(bulkEditPayload(protectedScope,[key],form).payload).toBeNull();}
  expect(bulkEditPayload(protectedScope,['dueDate'],form).payload).not.toBeNull();
});
test('multiple linked processes allow adding and removing processes',()=>{
  expect(bulkEditPayload(scope,['processIds'],form).payload).toEqual({records,fields:['processIds'],processIds:['process-1','process-2']});
  expect(bulkEditPayload(scope,['processIds'],{...form,processIds:['process-2']}).payload).toEqual({records,fields:['processIds'],processIds:['process-2']});
  expect(bulkEditPayload(scope,['processIds'],{...form,processIds:[]}).payload).toBeNull();
});
test('employee/process combination limit is enforced',()=>{
  const employees=Array.from({length:101},(_,i)=>`employee-${i}`);
  expect(bulkEditPayload(scope,['employeeIds','processIds'],{...form,employeeIds:employees}).payload).toBeNull();
});

test('common task metadata is sent only when changed',()=>{
  expect(bulkEditPayload(scope,['title','estimateHours','serverPath'],{...form,estimateHours:'2.5',serverPath:'test'}).payload).toEqual({records,fields:['title','estimateHours','serverPath'],title:'Do not copy',estimateHours:2.5,serverPath:'test'});
});
