import { pendingReminderSlot, pendingAssignmentTasks, pendingPages } from './pendingTaskReminder';
const start = '2026-12-09T09:00:00+05:30';
const record = {id:'shift1',checkInTime:start};
test('reminder follows check-in hours and stops at checkout', () => {
  expect(pendingReminderSlot(record, Date.parse(start)+3599999)).toBeNull();
  expect(pendingReminderSlot(record, Date.parse(start)+3600000)).toEqual({shift:'shift1',hour:1});
  expect(pendingReminderSlot(record, Date.parse(start)+7200000)).toEqual({shift:'shift1',hour:2});
  expect(pendingReminderSlot({...record, checkOutTime:start}, Date.parse(start)+7200000)).toBeNull();
});
test('only pending assignments, not global task status or completed work', () => {
  expect(pendingAssignmentTasks([{assignmentStatus:'Pending',taskId:1},{assignmentStatus:'In Progress',taskId:2},{assignmentStatus:'Completed',taskId:3},{assignmentStatus:'Pending',isCompleted:true,taskId:4}]).map(t=>t.taskId)).toEqual([1]);
});
test('remaining pages cannot be negative, unknown pages stay unknown', () => {
  expect(pendingPages({assignedPages:20,pagesCompleted:5})).toBe(15);
  expect(pendingPages({assignedPages:2,pagesCompleted:5})).toBe(0);
  expect(pendingPages({assignedPages:null})).toBeNull();
});
