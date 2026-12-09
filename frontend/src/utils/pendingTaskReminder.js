// Hourly intervals are anchored to the actual recorded check-in, not navigation.
export function pendingReminderSlot(attendance, now = Date.now()) {
  if (!attendance?.checkInTime || attendance.checkOutTime) return null;
  const start = Date.parse(attendance.checkInTime);
  if (!Number.isFinite(start)) return null;
  const hour = Math.floor((now - start) / 3600000);
  return hour >= 1 ? { shift: attendance.id || attendance.checkInTime, hour } : null;
}
export function pendingAssignmentTasks(tasks) {
  return (Array.isArray(tasks) ? tasks : []).filter(task => !task.isCompleted && String(task.assignmentStatus || '').trim().toLowerCase() === 'pending');
}
export function pendingPages(task) {
  if (task.assignedPages == null) return null;
  const assigned = Number(task.assignedPages), done = Number(task.pagesCompleted || 0);
  return Number.isFinite(assigned) && Number.isFinite(done) ? Math.max(0, assigned - done) : null;
}
