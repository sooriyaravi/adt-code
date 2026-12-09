import { workwiseTaskLabel } from './workwiseTaskLabel';

const task = {
  taskId: 'task-1', taskTitle: 'Original task title',
  chapterArticleBatch: 'BDM_mdr_992055', processName: 'INDEX - Process',
  projectName: 'abcabc', jobs: [{ xmlIsbn: '0012345678901', jobIdCode: 'BG001' }],
};

test('displays published file scope without changing the task title or ID', () => {
  const input = Object.freeze({ ...task });
  expect(workwiseTaskLabel(input)).toBe('INDEX - Process | BDM_mdr_992055 | 0012345678901 | abcabc');
  expect(input.taskTitle).toBe('Original task title');
  expect(input.taskId).toBe('task-1');
});
test('distinguishes tasks with different files', () => {
  expect(workwiseTaskLabel({ ...task, chapterArticleBatch: 'BDM_mdr_992056' }))
    .not.toBe(workwiseTaskLabel(task));
});
test('falls back to job code when ISBN is missing', () => {
  expect(workwiseTaskLabel({ ...task, jobs: [{ xmlIsbn: ' ', jobIdCode: 'BG001' }] }))
    .toBe('INDEX - Process | BDM_mdr_992055 | BG001 | abcabc');
});
test('retains the task title when a file scope is missing', () => {
  expect(workwiseTaskLabel({ ...task, chapterArticleBatch: null })).toBe(task.taskTitle);
});
test('keeps unique identifiers for multiple jobs', () => {
  expect(workwiseTaskLabel({ ...task, jobs: [task.jobs[0], task.jobs[0], { jobIdCode: 'BG002' }] }))
    .toBe('INDEX - Process | BDM_mdr_992055 | 0012345678901, BG002 | abcabc');
});
test('handles incomplete metadata without losing the file name', () => {
  expect(workwiseTaskLabel({ ...task, processName: null })).toBe('Original task title | BDM_mdr_992055');
  expect(workwiseTaskLabel({ ...task, jobs: [] })).toBe('INDEX - Process | BDM_mdr_992055 | abcabc');
});
