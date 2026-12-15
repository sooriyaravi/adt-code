import { linkedTaskChoices, canEditProductionLinkedTask, linkedTaskSharedChanges, linkedTaskEditPayload, prepareLinkedProcessEdit } from './productionLinkedTask';

const original={employees:[{id:'u1',assignedPages:3},{id:'u2',assignedPages:3}],pages:'1 - 3',totalPages:3,chapter:'BDM_book',date:'2026-12-08',dueDate:'2026-12-10',assignedById:'admin'};
const form={employeeAssignments:[{userId:'u1',assignedPages:3},{userId:'u2',assignedPages:3}],assignedPagesStr:'1 - 3',assignedPages:3,totalPages:3,chapterArticleBatch:'BDM_book',assignedDate:'2026-12-08',dueDate:'2026-12-10',assignedBy:'admin',projectId:'project',processIds:['p1'],jobAssignments:[{jobId:'j1',assignedPages:3}],status:'PENDING',taskTitle:'Title'};
test('linked task choices use real IDs and edit grants are unchanged',()=>{
  expect(linkedTaskChoices({grouped:true,linkedTasks:[{id:'t1'},{id:'t1'},{id:'t2'}]}).map(t=>t.id)).toEqual(['t1','t2']);
  expect(linkedTaskChoices({taskId:'legacy'}).map(t=>t.id)).toEqual(['legacy']);
  expect(canEditProductionLinkedTask({roles:['Admin']})).toBe(true);
  expect(canEditProductionLinkedTask({permissions:['tasks.update']})).toBe(true);
  expect(canEditProductionLinkedTask({permissions:['production_work_details.manage']})).toBe(false);
});
test('individual task metadata and status do not request shared edits',()=>{
  expect(linkedTaskSharedChanges(form,original)).toBe(false);
  expect(linkedTaskSharedChanges({...form,taskTitle:'Changed',status:'WIP',processIds:['p2']},original)).toBe(false);
  expect(linkedTaskSharedChanges({...form,employeeAssignments:[...form.employeeAssignments].reverse()},original)).toBe(false);
});
test('shared schedule, employees, range and chapter changes require confirmation',()=>{
  for(const change of [{dueDate:'2026-12-11'},{assignedDate:'2026-12-09'},{assignedBy:'u1'},{assignedPagesStr:'1 - 4'},{totalPages:4},{chapterArticleBatch:'new'},{employeeAssignments:[{userId:'u1',assignedPages:3}]},{employeeAssignments:[{userId:'u1',assignedPages:4},{userId:'u2',assignedPages:3}]}]) expect(linkedTaskSharedChanges({...form,...change},original)).toBe(true);
});
test('the full ordinary Task Management payload is sent without filtering fields',()=>{
  expect(linkedTaskEditPayload(form,true)).toEqual({task:form,confirmSharedChanges:true});
  expect(linkedTaskEditPayload(form)).toEqual({task:form,confirmSharedChanges:false});
});

const rowTask={...original,id:'t1',projectId:'project',processIds:['p1'],jobs:[{id:'j1',assignedPages:3}],assignedPages:3,status:'PENDING',title:'Title',description:'BDM_book\nOld',estimateHours:'0.0',complexity:'',serverPath:''};
const rowForm={...form,description:rowTask.description,estimateHours:0,complexity:null,serverPath:null};
const scope={jobId:'j1',recordId:'r1',taskIds:['t1','t2'],processIds:['p1','p2'],descriptionIdentity:'BDM_book'};
test('unchanged full process set uses ordinary selected-task update',()=>{
  const result=prepareLinkedProcessEdit({...rowForm,processIds:['p2','p1']},rowTask,scope);
  expect(result.request).toBeNull();
  expect(result.taskPayload.processIds).toEqual(['p1']);
});
test('individual edit can add or remove processes without touching other records or unchecked fields',()=>{
  for(const processIds of [['p1','p2','p3'],['p2']]){
    const result=prepareLinkedProcessEdit({...rowForm,processIds},rowTask,scope);
    expect(result.request).toEqual({records:[{recordId:'r1',taskIds:['t1','t2']}],fields:['processIds'],processIds});
  }
});
test('process set update includes only modified fields and strips the file identity from instructions',()=>{
  const result=prepareLinkedProcessEdit({...rowForm,processIds:['p1','p3'],dueDate:'2026-12-20',description:'BDM_book\nNew',employeeAssignments:[{userId:'u3',assignedPages:3}]},rowTask,scope);
  expect(result.request.fields.sort()).toEqual(['description','dueDate','employeeIds','processIds']);
  expect(result.request.description).toBe('New');
  expect(result.request.employeeIds).toEqual(['u3']);
});
test('reject simultaneous file scope changes or employee page changes',()=>{
  expect(()=>prepareLinkedProcessEdit({...rowForm,processIds:['p3'],assignedPages:4},rowTask,scope)).toThrow();
  expect(()=>prepareLinkedProcessEdit({...rowForm,processIds:['p3'],employeeAssignments:[{userId:'u1',assignedPages:2}]},rowTask,scope)).toThrow();
});
test('unlinked tasks keep normal update payload',()=>{
  expect(prepareLinkedProcessEdit(rowForm,rowTask,null)).toEqual({taskPayload:rowForm,request:null});
});
