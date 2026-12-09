// Published task scope (Chapter / Article / Book) is the File/Article for
// Production-created tasks. Use the executable task, not an unpublished draft.
const clean = value => String(value ?? '').trim();

export function workwiseTaskLabel(task) {
  const title = clean(task.taskTitle);
  const file = clean(task.chapterArticleBatch);
  const process = clean(task.processName);
  const project = clean(task.projectName);
  // Old or ordinary tasks without a scope retain their existing title.
  if (!file) return title;
  const identifiers = [...new Set((task.jobs || [])
    .map(job => clean(job.xmlIsbn) || clean(job.jobIdCode) || clean(job.titleName))
    .filter(Boolean))].join(', ');
  if (!process || !project) {
    return [title, file].filter(Boolean).join(' | ');
  }
  return [process, file, identifiers, project].filter(Boolean).join(' | ');
}
