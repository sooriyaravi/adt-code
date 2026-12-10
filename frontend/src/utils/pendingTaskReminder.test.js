import { pendingReminderSlot, pendingAssignmentTasks, pendingPages, groupPendingTasks } from './pendingTaskReminder';
const start = '2026-12-09T09:00:00+05:30';
const record = {id:'shift1',checkInTime:start};
test('reminder follows check-in hours and stops at checkout', () => {
  expect(pendingReminderSlot(record, Date.parse(start)+3599999)).toBeNull();
  expect(pendingReminderSlot(record, Date.parse(start)+3600000)).toEqual({shift:'shift1',hour:1});
  expect(pendingReminderSlot(record, Date.parse(start)+7200000)).toEqual({shift:'shift1',hour:2});
  expect(pendingReminderSlot({...record, checkOutTime:start}, Date.parse(start)+7200000)).toBeNull();
});
test('unfinished assignments, including previously started work, not completed work', () => {
  expect(pendingAssignmentTasks([{assignmentStatus:'Pending',taskId:1},{assignmentStatus:'In Progress',taskId:2},{assignmentStatus:'Completed',taskId:3},{assignmentStatus:'Pending',isCompleted:true,taskId:4},{assignmentStatus:'In Progress',activeTimer:true,taskId:5}]).map(t=>t.taskId)).toEqual([1,2]);
});
test('remaining pages cannot be negative, unknown pages stay unknown', () => {
  expect(pendingPages({assignedPages:20,pagesCompleted:5})).toBe(15);
  expect(pendingPages({assignedPages:2,pagesCompleted:5})).toBe(0);
  expect(pendingPages({assignedPages:null})).toBeNull();
});

const jobA={jobId:'a',jobIdCode:'BG001',xmlIsbn:'9781234567890'};
const jobB={jobId:'b',jobIdCode:'BG002',titleName:'No ISBN book'};
const pendingTask=(taskId,jobs,projectId='p1')=>({taskId,jobs,projectId,projectName:'Project',assignedPages:10,pagesCompleted:2});
test('groups same job scope and project without losing tasks',()=>{
  const tasks=[pendingTask(1,[jobA]),pendingTask(2,[jobA]),pendingTask(3,[jobB]),pendingTask(4,[jobA],'p2')];
  const groups=groupPendingTasks(tasks);
  expect(groups.map(g=>g.tasks.map(t=>t.taskId))).toEqual([[1,2],[3],[4]]);
  expect(groups[0].jobs[0].isbn).toBe(jobA.xmlIsbn);
  expect(groups[1].jobs[0].title).toBe(jobB.titleName);
});
test('multi-job assignments appear exactly once regardless of job order',()=>{
  const tasks=[pendingTask(1,[jobA,jobB]),pendingTask(2,[jobB,jobA,jobA])];
  const groups=groupPendingTasks(tasks);
  expect(groups).toHaveLength(1);
  expect(groups[0].jobs).toHaveLength(2);
  expect(groups[0].tasks.map(t=>t.taskId)).toEqual([1,2]);
  expect(groups.flatMap(g=>g.tasks).reduce((sum,t)=>sum+pendingPages(t),0)).toBe(16);
});
test('handles tasks without a job or ISBN and preserves input order',()=>{
  const groups=groupPendingTasks([pendingTask(1,undefined),pendingTask(2,[jobB]),pendingTask(3,[])]);
  expect(groups.map(g=>g.tasks.map(t=>t.taskId))).toEqual([[1,3],[2]]);
  expect(groups[0].jobs).toEqual([]);
});
