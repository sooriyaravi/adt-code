// Hourly intervals are anchored to the actual recorded check-in, not navigation.
export function pendingReminderSlot(attendance, now = Date.now()) {
  if (!attendance?.checkInTime || attendance.checkOutTime) return null;
  const start = Date.parse(attendance.checkInTime);
  if (!Number.isFinite(start)) return null;
  const hour = Math.floor((now - start) / 3600000);
  return hour >= 1 ? { shift: attendance.id || attendance.checkInTime, hour } : null;
}
export function pendingAssignmentTasks(tasks) {
  return (Array.isArray(tasks) ? tasks : []).filter(task => !task.isCompleted && !task.activeTimer && ['pending','in progress','hold','on-hold'].includes(String(task.assignmentStatus || '').trim().toLowerCase()));
}
export function pendingPages(task) {
  if (task.assignedPages == null) return null;
  const assigned = Number(task.assignedPages), done = Number(task.pagesCompleted || 0);
  return Number.isFinite(assigned) && Number.isFinite(done) ? Math.max(0, assigned - done) : null;
}

// Group by the complete job scope and project. Multi-job assignments appear once,
// so their assigned/remaining pages are never multiplied by the job count.
const cleanReminderText = value => String(value ?? '').trim();
export function groupPendingTasks(tasks) {
  const groups = new Map();
  for (const task of tasks) {
    const jobs = (Array.isArray(task.jobs) ? task.jobs : []).map(job => ({
      id: cleanReminderText(job.jobId), code: cleanReminderText(job.jobIdCode),
      isbn: cleanReminderText(job.xmlIsbn), title: cleanReminderText(job.titleName),
    })).sort((a,b) => JSON.stringify(a).localeCompare(JSON.stringify(b)));
    const uniqueJobs = [...new Map(jobs.map(job => [JSON.stringify(job),job])).values()];
    const project = cleanReminderText(task.projectName);
    const key = JSON.stringify([cleanReminderText(task.projectId),project,uniqueJobs]);
    if (!groups.has(key)) groups.set(key,{key,project,jobs:uniqueJobs,tasks:[]});
    groups.get(key).tasks.push(task);
  }
  return [...groups.values()];
}
