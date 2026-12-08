import { linkedTaskChoices, canEditProductionLinkedTask, linkedTaskSharedChanges, linkedTaskEditPayload } from './productionLinkedTask';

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
