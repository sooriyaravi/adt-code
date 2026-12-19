import { moveWorkRecord } from './Production';
import { blankWorkRecord, prepareWorkBoundaries } from './Production';
import { reconcileWorkSuffixes } from "./Production";
import { bulkTaskRowIssue, workTaskAllocation, workTaskOptions, runBulkWorkTasks } from './Production';
import { workTimestampDisplay, workDurationDisplay, bulkLinkedTaskRowIssue } from './Production';
import { productionPaginationItems } from './Production';
import { rowSaveState, workStatusOptions, workDisplayStatus, defaultWorkStatus, toolbarSplitChoice } from './Production';
import { cleanArticleDefault, articleParts, articleBase, articleInputBase, articleName, nextArticleSplit, articleDuplicate, changeArticleBase, splitShortcut } from "./Production";
import { normalizePdfName, pdfNameOnlyChange } from './Production';
import { workQcEmployees, workSelection, workTaskAction, workTaskIconState, workTaskUpdateBlocked } from './Production';
import { previousSection, workSplitType, insertWorkSplit, formatWorkRange, visibleProductionJobs, optionalWorkIssue, allocationDraft, untouchedWholeBook, workRangePayload, workBoundary, workTotalPages } from './Production';

const fm = { chapterArticleBatch: 'F/M', startPage: '1', endPage: '10' };
const ch1 = { chapterArticleBatch: 'Chapter 1', startPage: '11', endPage: '50' };
const ch2 = { chapterArticleBatch: 'Chapter 2', startPage: '51', endPage: '200' };

test('identifies the preceding section without rearranging rows', () => {
  expect(previousSection([fm, ch1, ch2], 1)).toBe(fm);
  expect(previousSection([fm, ch1, ch2], 2)).toBe(ch1);
  expect(previousSection([fm, ch1, ch2], 0)).toBeNull();
});

test('does not automatically adjust parallel assignments to the same section', () => {
  expect(previousSection([fm, ch1, { ...ch1 }], 2)).toBeNull();
  expect(previousSection([fm, ch1, { ...fm }], 1)).toBeNull();
});

test('does not guess the boundary of an unidentified legacy section', () => {
  expect(previousSection([{ ...fm, chapterArticleBatch: '' }, ch1], 1)).toBeNull();
});


test('row shortcuts identify the split type including Index', () => {
  expect(['F/M','Chapter 2','Part 3','Ref','Index','1 - 20'].map(workSplitType))
    .toEqual(['F/M','Chapter','Part','Ref','Index','Chapter']);
});
const existing = [{ ...fm, key: 'fm' }, { ...ch1, key: 'ch1' }, { ...ch2, key: 'ch2' }];
const addSplit = (type, afterKey = null, rows = existing) => insertWorkSplit(rows, type, 'new-1', 200, afterKey, '2026-12-02');

test('inserts immediately below the source without changing existing rows', () => {
  const result = addSplit('F/M', 'fm');
  expect(result.map(r => r.key)).toEqual(['fm','new-1','ch1','ch2']);
  expect(result[0]).toBe(existing[0]);
  expect(result[2]).toBe(existing[1]);
  expect(result[1]).toMatchObject({chapterArticleBatch:'F/M', startPage:'', endPage:'', employeeId:'', processId:'', assignedDate:'2026-12-02', status:'Pending'});
  expect(result[1].assignmentId).toBeUndefined();
});
test('chapter and part shortcuts use the next number without renaming existing sections', () => {
  expect(addSplit('Chapter','ch1')[2].chapterArticleBatch).toBe('Chapter 3');
  const parts = [{key:'p1',chapterArticleBatch:'Part 1'}];
  expect(addSplit('Part','p1',parts)[1].chapterArticleBatch).toBe('Part 2');
});
test('toolbar and row shortcut use the same draft creation logic for Index and Ref', () => {
  expect(addSplit('Index')[3]).toMatchObject({chapterArticleBatch:'Index',endPage:''});
  expect(addSplit('Index','ch2')[3]).toEqual(addSplit('Index')[3]);
  expect(addSplit('Ref','ch2')[3].chapterArticleBatch).toBe('Ref');
});
test('keeps the new end page empty regardless of following section', () => {
  expect(addSplit('Part','fm',[existing[0],{...existing[1],startPage:''}])[1].endPage).toBe('');
  expect(addSplit('F/M','fm',[existing[0],{...existing[0],key:'fm2',startPage:'11'}])[1].endPage).toBe('');
});
test('does not insert if the anchor row no longer exists', () => {
  expect(addSplit('Chapter','missing')).toBe(existing);
});


test('every new split begins with empty pages and ISBN, including the first row', () => {
  for (const type of ['F/M','Chapter','Part','Ref','Index']) {
    expect(addSplit(type,null,[])[0]).toMatchObject({startPage:'',endPage:'',isbn:''});
    expect(addSplit(type)[3]).toMatchObject({startPage:'',endPage:'',isbn:''});
    expect(addSplit(type,'fm')[1]).toMatchObject({startPage:'',endPage:'',isbn:''});
  }
});
test('formats page ranges without supplying a default endpoint', () => {
  expect(formatWorkRange('1','30')).toBe('1-30');
  expect(formatWorkRange('31','')).toBe('31-…');
  expect(formatWorkRange('','')).toBe('Enter range');
});
test('focused job view hides other records and restores their original order', () => {
  const jobs=[{id:'1'},{id:'2'},{id:'3'}];
  expect(visibleProductionJobs(jobs,'2')).toEqual([jobs[1]]);
  expect(visibleProductionJobs(jobs,null)).toBe(jobs);
  expect(jobs.map(j=>j.id)).toEqual(['1','2','3']);
});


test('allows a completely blank allocation', () => {
  expect(optionalWorkIssue({startPage:'',endPage:'',assignedDate:'',dueDate:'',employeeId:'',processId:'',status:''},200)).toBe('');
});
test('allows either page endpoint to remain empty', () => {
  expect(optionalWorkIssue({startPage:'31',endPage:''},200)).toBe('');
  expect(optionalWorkIssue({startPage:'',endPage:'50'},200)).toBe('');
});
test('rejects invalid entered pages without rejecting missing pages', () => {
  for(const r of [{startPage:'0'},{endPage:'201'},{startPage:'50',endPage:'30'},{startPage:'2..5'}]) {
    expect(optionalWorkIssue(r,200)).toBe('Enter a valid page range within the book total.');
  }
});
test('validates date order only when both dates are entered', () => {
  expect(optionalWorkIssue({assignedDate:'',dueDate:'2026-12-01'},200)).toBe('');
  expect(optionalWorkIssue({assignedDate:'2026-12-02',dueDate:'2026-12-01'},200)).toBe('Due date cannot precede assign date.');
});


test('legacy whole-book tasks do not prefill either editor input', () => {
  const row=allocationDraft({assignmentId:'old',assignedPagesStr:'All Pages'});
  expect(row).toMatchObject({startPage:'',endPage:''});
  expect(untouchedWholeBook(row)).toBe(true);
  expect(workRangePayload(row,200)).toEqual({startPage:null,endPage:null});
  expect(workRangePayload({...row,rangeEdited:true,startPage:'31'},200)).toEqual({startPage:31,endPage:null});
  expect(workRangePayload({...row,rangeEdited:true},200)).toEqual({startPage:null,endPage:null});
});
test('explicit saved ranges and incomplete drafts retain their exact endpoints', () => {
  expect(allocationDraft({assignedPagesStr:'31 - 200'})).toMatchObject({startPage:'31',endPage:'200'});
  expect(allocationDraft({draft:true,draftStartPage:31,draftEndPage:null,assignedPagesStr:'All Pages'})).toMatchObject({startPage:'31',endPage:''});
  expect(workRangePayload({draft:true,startPage:'31',endPage:''},200)).toEqual({startPage:31,endPage:null});
});
test('next start fills only the preceding end, not the new end', () => {
  const rows=[{key:'fm',chapterArticleBatch:'F/M',startPage:'1',endPage:''},{key:'ch1',chapterArticleBatch:'Chapter 1',startPage:'31',endPage:''}];
  expect(workBoundary(rows,1,200)).toEqual({key:'fm',endPage:'30'});
  expect(rows[1].endPage).toBe('');
  expect(workBoundary([{...rows[0],endPage:'30'},rows[1]],1,200)).toBeNull();
});
test('repeated F/M, Ref and Index splits with distinct starts are valid consecutive sections', () => {
  for(const label of ['F/M','Ref','Index']) {
    const rows=[{key:'a',chapterArticleBatch:label,startPage:'1',endPage:''},{key:'b',chapterArticleBatch:label,startPage:'11',endPage:''}];
    expect(workBoundary(rows,1,200)).toEqual({key:'a',endPage:'10'});
  }
});
test('parallel, locked and invalid boundaries are not overwritten', () => {
  const rows=[{key:'a',chapterArticleBatch:'Chapter 1',startPage:'1',endPage:''},{key:'b',chapterArticleBatch:'Chapter 2',startPage:'11',endPage:''}];
  expect(workBoundary(rows,1,200,()=>true)).toEqual({blocked:true});
  expect(workBoundary([rows[0],{...rows[1],startPage:'201'}],1,200)).toBeNull();
  expect(workBoundary([rows[0],{...rows[1],startPage:''}],1,200)).toBeNull();
  expect(workBoundary([rows[0],{...rows[1],startPage:'1'}],1,200)).toBeNull();
  expect(workBoundary([rows[0],{...rows[0],key:'qc'},rows[1]],2,200)).toBeNull();
});


test('total pages is inclusive and automatically reflects new boundaries', () => {
  expect(workTotalPages({startPage:'1',endPage:'30'},200)).toBe(30);
  expect(workTotalPages({startPage:'31',endPage:'50'},200)).toBe(20);
  expect(workTotalPages({startPage:'101',endPage:'101'},200)).toBe(1);
  expect(workTotalPages({startPage:'31',endPage:''},200)).toBeNull();
  expect(workTotalPages({startPage:'',endPage:''},200)).toBeNull();
  expect(workTotalPages({startPage:'31',endPage:'10'},200)).toBeNull();
  expect(workTotalPages({multiJob:true,startPage:'1',endPage:'30'},200)).toBeNull();
  expect(workTotalPages(allocationDraft({assignedPagesStr:'All Pages'}),200)).toBeNull();
});
test('task creator is retained on existing rows and blank on new splits', () => {
  expect(allocationDraft({taskCreatorId:'creator-1'}).taskCreatorId).toBe('creator-1');
  expect(allocationDraft({}).taskCreatorId).toBe('');
  expect(addSplit('Index')[3].taskCreatorId).toBe('');
});

test('multi selection preserves distinct IDs and legacy single selections',()=>{
  expect(workSelection(['a','b','a'],'old')).toEqual(['a','b']);
  expect(workSelection(null,'legacy')).toEqual(['legacy']);
  expect(workSelection([],'old')).toEqual([]);
});
test('grouped allocation restores all selected values without multiplying page count',()=>{
  const row=allocationDraft({assignmentId:'group',draft:true,grouped:true,draftStartPage:1,draftEndPage:30,employeeIds:['a','b'],processIds:['p','q']});
  expect(row.employeeIds).toEqual(['a','b']);expect(row.processIds).toEqual(['p','q']);expect(workTotalPages(row,200)).toBe(30);
});


test('task creation action distinguishes saved drafts, sent tasks and staged edits', () => {
  expect(workTaskAction({draft:true, taskCreated:false})).toBe('Create Task');
  expect(workTaskAction({draft:true, taskCreated:true})).toBe('Task Created');
  expect(workTaskAction({draft:true, taskCreated:true, pendingTaskChanges:true})).toBe('Update Tasks');
});
test('staged edits can display empty and partial ranges without inventing a full-book range', () => {
  const row=allocationDraft({assignmentId:'a', taskCreated:true, pendingTaskChanges:true, draft:false, draftStartPage:12, draftEndPage:null, assignedPagesStr:'All Pages'});
  expect(row.startPage).toBe('12'); expect(row.endPage).toBe('');
  expect(workRangePayload(row,200)).toEqual({startPage:12,endPage:null});
});


test('both split controls inherit the persisted latest PDF default, independent of row order', () => {
  const rows=[{...existing[0],pdfName:'Book'},{...existing[1],pdfName:'Other'}];
  expect(insertWorkSplit(rows,'Chapter','new-1',200,null,'2026-12-02','Latest.PDF')[2].pdfName).toBe('Latest');
  expect(insertWorkSplit(rows,'Index','new-1',200,'fm','2026-12-02','Latest')[1].pdfName).toBe('Latest');
  expect(rows[0].pdfName).toBe('Book');
  expect(insertWorkSplit([],'F/M','new-1',200,null,'2026-12-02','Latest')[0].pdfName).toBe('Latest');
  expect(insertWorkSplit(rows,'Chapter','new-1',200,null,'2026-12-02','')[2].pdfName).toBe('');
});
test('a manually entered previous end page is not overwritten', () => {
  const rows=[{key:'a',chapterArticleBatch:'F/M',pdfName:'Book',startPage:'1',endPage:'5'},{key:'b',chapterArticleBatch:'Chapter 1',pdfName:'Book',startPage:'11',endPage:''}];
  expect(workBoundary(rows,1,200)).toBeNull();
});
test('automatic completion never crosses PDF names or confuses repeated page starts in other PDFs', () => {
  const a={key:'a',chapterArticleBatch:'F/M',pdfName:'Vol1',startPage:'1',endPage:''};
  const b={key:'b',chapterArticleBatch:'F/M',pdfName:'Vol2',startPage:'1',endPage:''};
  const c={key:'c',chapterArticleBatch:'Chapter 1',pdfName:'Vol2',startPage:'11',endPage:''};
  expect(workBoundary([a,{...c,pdfName:'Vol2'}],1,200)).toBeNull();
  expect(workBoundary([a,b,c],2,200)).toEqual({key:'b',endPage:'10'});
  expect(workBoundary([b,{...c,pdfName:'Vol2.PDF'}],1,200)).toEqual({key:'b',endPage:'10'});
});
test('PDF extension is removed case-insensitively without touching internal dots', () => {
  expect(normalizePdfName('  Book.v2.PDF  ')).toBe('Book.v2');
  expect(normalizePdfName('Book.pdf.pdf')).toBe('Book');
  expect(normalizePdfName('')).toBe('');
  expect(allocationDraft({assignmentId:'a',pdfName:'Book.pdf'}).pdfName).toBe('Book');
});
test('PDF-only changes do not request an update to tasks', () => {
  const base={key:'a',pdfName:'Book',status:'Pending'};
  expect(pdfNameOnlyChange({...base,pdfName:'New'},base)).toBe(true);
  expect(pdfNameOnlyChange({...base,pdfName:''},base)).toBe(true);
  expect(pdfNameOnlyChange({...base,pdfName:'New',status:'Completed'},base)).toBe(false);
});


test('work history protects publication of allocation changes, not the saved row', () => {
  const row = {taskCreated:true, taskUpdateProtected:true, pendingTaskChanges:true};
  expect(workTaskAction(row)).toBe('Update Tasks');
  expect(workTaskUpdateBlocked(row)).toBe(true);
  expect(workTaskUpdateBlocked({...row,pendingTaskStatusOnly:true})).toBe(false);
});
test('unstarted tasks can receive explicit updates; conflicts and multi-book tasks cannot', () => {
  expect(workTaskUpdateBlocked({taskCreated:true,pendingTaskChanges:true})).toBe(false);
  expect(workTaskUpdateBlocked({pendingTaskChanges:true,pendingTaskConflict:true})).toBe(true);
  expect(workTaskUpdateBlocked({groupConflict:true})).toBe(true);
  expect(workTaskUpdateBlocked({multiJob:true})).toBe(true);
});
test('local range edits can display page totals even on shared tasks', () => {
  expect(workTotalPages({multiJob:true,startPage:'1',endPage:'20'},100)).toBeNull();
  expect(workTotalPages({multiJob:true,pendingTaskChanges:true,startPage:'1',endPage:'20'},100)).toBe(20);
});

// New prefix/suffix workflow; legacy records retain their original names.
const newArticle = (rows,prefix,kind,key,base='Book',afterKey=null) => insertWorkSplit(rows,{prefix,kind},key,200,afterKey,'2026-12-03',base).find(r=>r.key===key);
test('FM and BKM support plain names; BDM defaults to chapter',()=>{
  expect(newArticle([],'FM','','a').pdfName).toBe('FM_Book');
  expect(newArticle([],'BDM','','a').pdfName).toBe('BDM_Book-CH');
  expect(newArticle([],'BKM','','a').pdfName).toBe('BKM_Book');
  expect(articleParts('FM-copy')).toEqual({prefix:'FM',suffix:'copy'});
});
test('chapter numbers increment independently for each prefix and base filename',()=>{
  const a=newArticle([],'BDM','ch','a');const b=newArticle([a],'BDM','ch','b');
  expect(a.pdfName).toBe('BDM_Book-CH');expect(b.pdfName).toBe('BDM_Book-CH-2');
  expect(newArticle([a,b],'BKM','ch','c').pdfName).toBe('BKM_Book-CH');
  expect(newArticle([a,b],'BDM','ch','d','Other').pdfName).toBe('BDM_Other-CH');
  expect(newArticle([b],'BDM','ch','e').pdfName).toBe('BDM_Book-CH-3');
});
test('individual Ref/Index candidates start unnumbered and additional candidates get numbers',()=>{
  for(const prefix of ['BDM','BKM']) for(const kind of ['ref','index']){
    const a=newArticle([],prefix,kind,'a'),b=newArticle([a],prefix,kind,'b'),c=newArticle([a,b],prefix,kind,'c');
    expect([a.pdfName,b.pdfName,c.pdfName]).toEqual([`${prefix}_Book-${kind.toUpperCase()}`,`${prefix}_Book-${kind.toUpperCase()}-2`,`${prefix}_Book-${kind.toUpperCase()}-3`]);
  }
});
test('base filename is inherited without duplicating prefix/suffix and strips extension',()=>{
  const a=newArticle([],'BDM','ch','a','Book.v2.PDF');
  expect(articleBase(a)).toBe('Book.v2');
  expect(newArticle([a],'BKM','ref','b',articleBase(a)).pdfName).toBe('BKM_Book.v2-REF');
  expect(articleBase({chapterArticleBatch:'Chapter 1',pdfName:'Legacy'})).toBe('Legacy');
  expect(articleName('BDM-ch1','')).toBe('');
});
test('new modal base edit recalculates suffix for that base; saved record keeps its suffix',()=>{
  const a=newArticle([],'BDM','ch','a','Old');const b=newArticle([],'BDM','ch','b','New');
  expect(changeArticleBase(a,'New',[b],true).pdfName).toBe('BDM_New-CH-2');
  expect(changeArticleBase(a,'New',[b],false).pdfName).toBe('BDM_New-CH');
  expect(articleDuplicate(changeArticleBase(a,'New',[b],false),[b])).toBe(true);
  expect(articleDuplicate(a,[a])).toBe(false);
});
test('continuity compares base filename rather than generated File/Article name',()=>{
  const a={...newArticle([],'FM','','a'),startPage:'1',endPage:''};
  const b={...newArticle([a],'BDM','ch','b'),startPage:'11',endPage:''};
  const c={...newArticle([a,b],'BKM','ref','c'),startPage:'31',endPage:''};
  expect(workBoundary([a,b,c],1,200)).toEqual({key:'a',endPage:'10'});
  expect(workBoundary([a,b,c],2,200)).toEqual({key:'b',endPage:'30'});
  expect(workBoundary([a,{...b,pdfName:'BDM_Other-ch1'}],1,200)).toBeNull();
  expect(workBoundary([{...a,endPage:'9'},b],1,200)).toBeNull();
});
test('row shortcut uses the same new name numbering as toolbar and preserves position',()=>{
  const a=newArticle([],'BDM','ch','a');const b=newArticle([a],'BDM','ch','b');
  const result=insertWorkSplit([a,b],{prefix:'BDM',kind:'ch'},'c',200,'a','2026-12-03','Book');
  expect(result.map(r=>r.key)).toEqual(['a','c','b']);
  expect(result[1].pdfName).toBe('BDM_Book-CH-3');
});

// The popup shows the entire File/Article, but the base still drives generated names.
test('full File/Article input extracts base without duplicating prefix or suffix',()=>{
  expect(articleInputBase('BDM-ch2','BDM_Book-ch2')).toBe('Book');
  expect(articleInputBase('BKM-ref2','BKM_Book-ref2')).toBe('Book');
  expect(articleInputBase('FM','FM_Book')).toBe('Book');
  expect(articleInputBase('BKM-index2','BKM_Book-index2')).toBe('Book');
});
test('full-name edits preserve split numbering and accept a plain base name',()=>{
  const row={chapterArticleBatch:'BDM-ch2',pdfName:'BDM_Old-ch2'};
  expect(changeArticleBase(row,articleInputBase(row.chapterArticleBatch,'BDM_New-ch2'),[]).pdfName).toBe('BDM_New-CH-2');
  expect(articleInputBase('BDM-ch2','New.pdf')).toBe('New');
  expect(articleInputBase('Chapter 1','Legacy.pdf')).toBe('Legacy');
  expect(articleInputBase('BDM-ch2','')).toBe('');
});


test('row Save uses the original clean, dirty, saving and saved states',()=>{
  expect(rowSaveState({})).toBe('disabled');
  expect(rowSaveState({isModified:true})).toBe('ready');
  expect(rowSaveState({isModified:true,isSaving:true,busy:true})).toBe('saving');
  expect(rowSaveState({isSuccess:true})).toBe('saved');
  expect(rowSaveState({isSuccess:true,isModified:true})).toBe('ready');
  expect(rowSaveState({isModified:true,busy:true})).toBe('disabled');
});
test('inline status options have Pending first and no blank choice',()=>{
  expect(workStatusOptions('Pending')).toEqual([['Pending','PENDING',false],['In Progress','WIP',false],['Completed','FINISH',false]]);
  for(const status of ['',null,undefined,'   ']) {
    expect(workStatusOptions(status)).toEqual(workStatusOptions('Pending'));
    expect(defaultWorkStatus(status)).toBe('Pending');
    expect(allocationDraft({status}).status).toBe('Pending');
  }
});
test('mixed and legacy statuses display only the three labels without mutating stored statuses',()=>{
  expect(workStatusOptions('Mixed')).toEqual(workStatusOptions('Pending'));
  expect(workDisplayStatus('Mixed')).toBe('In Progress');
  expect(workDisplayStatus('Archived')).toBe('In Progress');
  expect(workDisplayStatus('Completed')).toBe('Completed');
  expect(workDisplayStatus('Pending')).toBe('Pending');
  for(const status of ['Pending','In Progress','Completed','Mixed','Archived']) {
    expect(allocationDraft({status}).status).toBe(status);
  }
});

// Both toolbar and row plus use the same allocator; plain repeats have numeric suffixes.
test('Plain FM mini plus increments without adding a suffix to the first name',()=>{
  const a=newArticle([],'FM','','a');
  expect(splitShortcut(a.chapterArticleBatch)).toEqual({prefix:'FM',kind:''});
  const b=newArticle([a],'FM','','b','Book','a');
  const c=newArticle([a,b],'FM','','c','Book','b');
  expect([a.pdfName,b.pdfName,c.pdfName]).toEqual(['FM_Book','FM_Book-2','FM_Book-3']);
  expect([a.chapterArticleBatch,b.chapterArticleBatch,c.chapterArticleBatch]).toEqual(['FM','FM-2','FM-3']);
  expect(splitShortcut(c.chapterArticleBatch)).toEqual({prefix:'FM',kind:''});
  expect(articleBase(c)).toBe('Book');
});
test('BDM direct button uses chapter by default and never creates a plain BDM',()=>{
  expect(toolbarSplitChoice('BDM')).toEqual({prefix:'BDM',kind:'ch'});
  const a=newArticle([],'BDM','','a'), b=newArticle([a],'BDM','','b');
  expect([a.pdfName,b.pdfName]).toEqual(['BDM_Book-CH','BDM_Book-CH-2']);
  expect(toolbarSplitChoice('BDM','invalid')).toEqual({prefix:'BDM',kind:'ch'});
});
test('BDM uses the selected suffix for later direct clicks and increments it',()=>{
  for(const kind of ['ch','ref','index']) {
    const type=toolbarSplitChoice('BDM',kind);
    const a=newArticle([],type.prefix,type.kind,'a'), b=newArticle([a],type.prefix,type.kind,'b');
    expect(a.pdfName).toBe(`BDM_Book-${kind.toUpperCase()}`);
    expect(b.pdfName).toBe(`BDM_Book-${kind.toUpperCase()}-2`);
    expect(splitShortcut(a.chapterArticleBatch,'index')).toEqual(type);
  }
});
test('legacy standalone BDM plus uses selected suffix without renaming the old row',()=>{
  const a={key:'a',chapterArticleBatch:'BDM',pdfName:'BDM_Book'};
  expect(splitShortcut('BDM','ref')).toEqual({prefix:'BDM',kind:'ref'});
  expect(splitShortcut('BDM-2','index')).toEqual({prefix:'BDM',kind:'index'});
  const result=insertWorkSplit([a],splitShortcut(a.chapterArticleBatch,'ref'),'b',200,'a','','Book');
  expect(result[0]).toBe(a);
  expect(result[1].pdfName).toBe('BDM_Book-REF');
});
test('FM and BKM direct button behaviour remains unchanged',()=>{
  expect(toolbarSplitChoice('FM','ref')).toEqual({prefix:'FM',kind:''});
  expect(toolbarSplitChoice('BKM','ref')).toEqual({prefix:'BKM',kind:''});
  const a=newArticle([],'BKM','','a'),b=newArticle([a],'BKM','','b');
  expect(b.pdfName).toBe('BKM_Book-2');
});
test('numbering survives reloaded rows and double digit suffixes',()=>{
  for(const [prefix,kind,last] of [['FM','','9'],['BDM','ch','ch9'],['BKM','ref','ref9'],['BKM','index','index9']]) {
    const row=allocationDraft({assignmentId:'a',chapterArticleBatch:`${prefix}-${last}`,pdfName:`${prefix}_Book-${last}`});
    expect(newArticle([row],prefix,kind,'b','book').pdfName).toBe(`${prefix}_book-${kind.toUpperCase()}${kind?'-':''}10`);
  }
});
test('numbered FM keeps base filename for page boundaries and independent numbering',()=>{
  const a={...newArticle([],'FM','','a'),startPage:'1',endPage:''};
  const b={...newArticle([a],'FM','','b'),startPage:'6',endPage:''};
  expect(workBoundary([a,b],1,200)).toEqual({key:'a',endPage:'5'});
  expect(newArticle([a,b],'FM','','c','Other').pdfName).toBe('FM_Other');
  expect(articleInputBase('FM-2','FM_Other-2')).toBe('Other');
  expect(articleInputBase('FM-2','FM_Book-7-2')).toBe('Book-7');
  expect(articleInputBase('FM','FM_Book-7')).toBe('Book-7');
  expect(changeArticleBase(b,'Other',[a],true).pdfName).toBe('FM_Other');
});
test('next name skips collisions with legacy labels and other generated names',()=>{
  const legacy={key:'old',chapterArticleBatch:'F/M',pdfName:'FM_Book'};
  const a=newArticle([legacy],'FM','','a');
  expect(a.pdfName).toBe('FM_Book-2');
  expect(articleDuplicate(a,[legacy])).toBe(false);
  expect(newArticle([{key:'old',chapterArticleBatch:'Chapter 1',pdfName:'BDM_Book-ch1'}],'BDM','ch','a').pdfName).toBe('BDM_Book-CH-2');
});
test('unsaved unnamed splits can increment and acquire the next available name',()=>{
  const a=newArticle([],'FM','','a',''),b=newArticle([a],'FM','','b','');
  expect(b.chapterArticleBatch).toBe('FM-2');
  expect(b.pdfName).toBe('');
  const saved=newArticle([],'FM','','c');
  expect(changeArticleBase(b,'Book',[a,b,saved],true).pdfName).toBe('FM_Book-2');
});

// Regression: an older default contained an entire File/Article instead of a base.
test('recovers full and repeatedly nested saved defaults before creating a split',()=>{
  for(const value of ['57676','BDM_57676-ch2','BKM_BDM_57676-ch2-ref','FM_BKM_BDM_57676-ch2-ref','bkm_BDM_57676-ch2-INDEX-2.PDF']) {
    expect(cleanArticleDefault(value)).toBe('57676');
    expect(newArticle([],'BKM','ref','a',value).pdfName).toBe('BKM_57676-REF');
  }
});
test('switching split families uses a single prefix and independently increments each suffix',()=>{
  const a=newArticle([],'BDM','ch','a','57676');
  const b=newArticle([a],'BDM','ch','b',a.pdfName);
  const c=newArticle([a,b],'BKM','ref','c',b.pdfName);
  const d=newArticle([a,b,c],'BKM','ref','d',c.pdfName);
  const e=newArticle([a,b,c,d],'FM','','e',d.pdfName);
  const f=newArticle([a,b,c,d,e],'BDM','ch','f',e.pdfName);
  expect([a,b,c,d,e,f].map(r=>r.pdfName)).toEqual(['BDM_57676-CH','BDM_57676-CH-2','BKM_57676-REF','BKM_57676-REF-2','FM_57676','BDM_57676-CH-3']);
});
test('full-name input corrects a pasted different split or an accumulated prefix',()=>{
  expect(articleInputBase('BKM-ref','BDM_57676-ch2')).toBe('57676');
  expect(articleInputBase('BKM-ref','BKM_BDM_57676-ch2-ref')).toBe('57676');
  expect(articleInputBase('BDM-ch3','BDM_57676-ref2')).toBe('57676');
  const row={key:'a',chapterArticleBatch:'BKM-ref',pdfName:'BKM_BDM_57676-ch2-ref'};
  expect(changeArticleBase(row,articleInputBase(row.chapterArticleBatch,row.pdfName),[],false).pdfName).toBe('BKM_57676-REF');
});
test('nested names do not reset numbering or break the same PDF page boundary',()=>{
  const a={key:'a',chapterArticleBatch:'BDM-ch2',pdfName:'BDM_BKM_57676-ref-ch2',startPage:'1',endPage:''};
  const b={...newArticle([a],'BDM','ch','b','BDM_57676-ch2'),startPage:'21',endPage:''};
  expect(articleBase(a)).toBe('57676');
  expect(b.pdfName).toBe('BDM_57676-CH-3');
  expect(workBoundary([a,b],1,200)).toEqual({key:'a',endPage:'20'});
});
test('unprefixed filenames and exact suffix-like base text are preserved',()=>{
  for(const base of ['Book-7','Book-ch1','Book-index','Book.pdf.notes']) {
    expect(cleanArticleDefault(base)).toBe(base);
    const a=newArticle([],'BDM','ch','a',base);
    expect(articleBase(a)).toBe(base);
    expect(articleInputBase(a.chapterArticleBatch,a.pdfName)).toBe(base);
  }
  expect(cleanArticleDefault('FM_')).toBe('');
  expect(articleBase({chapterArticleBatch:'FM',pdfName:'FM_Book-7'})).toBe('Book-7');
});

import { sourceRow, sourceSplitLabel, sourceArticleName, classifyWorkRow, sameWorkSource, workPageLimit, parseSourceImport, prepareWorkBoundaries, sourceCoverage, taskAllocationIssue } from './Production';
const sourceA={id:'source-a',filename:'Book',pageCount:600};
const sourceB={id:'source-b',filename:'Chapter01',pageCount:80};
test('registered single PDF creates an instant unassigned split with the correct source identity',()=>{
  const a=sourceRow(sourceA,'a',[],{prefix:'FM',kind:''});
  expect(a).toMatchObject({sourceFileId:'source-a',sourceFileName:'Book',pdfName:'FM_Book',startPage:'',endPage:'',employeeIds:[],processIds:[],assignedDate:'',importedFile:false});
  const b=sourceRow(sourceA,'b',[a],{prefix:'BDM',kind:'ch'});
  const c=sourceRow(sourceA,'c',[a,b],{prefix:'BDM',kind:'ch'});
  expect([b.pdfName,c.pdfName]).toEqual(['BDM_Book-CH','BDM_Book-CH-2']);
});
test('actual source names retain their original prefix-like text',()=>{
  expect(sourceArticleName('BKM-ref','BDM_57676-ch2.pdf')).toBe('BKM_BDM_57676-ch2-REF');
  const r=sourceRow({id:'p',filename:'BDM_57676-ch2'},'a',[],{prefix:'BKM',kind:'ref'});
  expect(articleBase(r)).toBe('BDM_57676-ch2');
});
test('multiple file import preserves source names and independent page counts',()=>{
  const a=sourceRow(sourceA,'a',[]),b=sourceRow(sourceB,'b',[a]);
  expect([a.pdfName,a.startPage,a.endPage,a.chapterArticleBatch]).toEqual(['Book','1','600','']);
  expect([b.pdfName,b.startPage,b.endPage]).toEqual(['Chapter01','1','80']);
  expect(sameWorkSource(a,b)).toBe(false);
  expect(workBoundary([a,b],1,600)).toBeNull();
});
test('imported file classifications increment and generate File/Article names',()=>{
  const a=classifyWorkRow(sourceRow(sourceA,'a',[]),'BDM-ch',[]);
  const b=classifyWorkRow(sourceRow(sourceB,'b',[a]),'BDM-ch',[a]);
  expect([a.chapterArticleBatch,b.chapterArticleBatch,a.pdfName,b.pdfName]).toEqual(['BDM-ch','BDM-ch2','BDM_Book-CH','BDM_Chapter01-CH-2']);
  expect(classifyWorkRow(b,'BKM-ref',[a,b]).pdfName).toBe('BKM_Chapter01-REF');
});
test('manual reclassification keeps the source but generates the new allocation name',()=>{
  const a=sourceRow(sourceA,'a',[],{prefix:'BDM',kind:'ch'});
  const b=classifyWorkRow(a,'BKM-ref',[a]);
  expect([b.pdfName,b.sourceFileId,b.chapterArticleBatch]).toEqual(['BKM_Book-REF','source-a','BKM-ref']);
});
test('save all calculates boundaries for several unsaved rows without overwriting explicit ends',()=>{
  const a={...sourceRow(sourceA,'a',[],{prefix:'FM',kind:''}),startPage:'1'};
  const b={...sourceRow(sourceA,'b',[a],{prefix:'BDM',kind:'ch'}),startPage:'21'};
  const c={...sourceRow(sourceA,'c',[a,b],{prefix:'BKM',kind:'ref'}),startPage:'551',endPage:'600'};
  const result=prepareWorkBoundaries([a,b,c],['a','b','c'],{},600);
  expect(result.rows.map(r=>r.endPage)).toEqual(['20','550','600']);
  expect(result.keys).toEqual(['a','b','c']);
  expect(prepareWorkBoundaries([{...a,endPage:'19'},b,c],['a','b','c'],{},600).rows[0].endPage).toBe('19');
});
test('individual save includes an unsaved preceding split when filling the boundary',()=>{
  const a={...sourceRow(sourceA,'a',[],{prefix:'FM',kind:''}),startPage:'1'};
  const b={...sourceRow(sourceA,'b',[a],{prefix:'BDM',kind:'ch'}),startPage:'21'};
  expect(prepareWorkBoundaries([a,b],['b'],{},600).keys).toEqual(['b','a']);
  expect(prepareWorkBoundaries([a,b],['b'],{},600,r=>r.key==='a').blocked).toBe(true);
});
test('distinct source IDs prevent boundary changes even if generated names look similar',()=>{
  const a={...sourceRow(sourceA,'a',[],{prefix:'FM',kind:''}),startPage:'1'};
  const b={...sourceRow({...sourceB,filename:'Book'},'b',[],{prefix:'BDM',kind:'ch'}),startPage:'21'};
  expect(prepareWorkBoundaries([a,b],['a','b'],{},600).rows[0].endPage).toBe('');
  expect(workPageLimit(b,600)).toBe(80);
  expect(optionalWorkIssue({...b,startPage:'101',endPage:'180'},600)).toBe('');
  expect(optionalWorkIssue({...b,startPage:'101',endPage:'181'},600)).toBe('Enter a valid page range within the source file or book total.');
});
test('source import parses spreadsheet columns without retaining PDF extensions',()=>{
  expect(parseSourceImport('Prelims.pdf\t20\r\nChapter01.PDF\t80\nIndex')).toEqual([{filename:'Prelims',pageCount:20},{filename:'Chapter01',pageCount:80},{filename:'Index',pageCount:null}]);
  let rejected=false;try{parseSourceImport('Chapter\t0');}catch(e){rejected=true;}expect(rejected).toBe(true);
});
test('coverage reports distinct pages, overlap and uncovered pages',()=>{
  const a={...sourceRow(sourceA,'a',[],{prefix:'FM',kind:''}),startPage:'1',endPage:'20'};
  const b={...sourceRow(sourceA,'b',[a],{prefix:'BDM',kind:'ch'}),startPage:'15',endPage:'100'};
  expect(sourceCoverage(sourceA,[a,b])).toEqual({covered:100,overlap:true,incomplete:0,uncovered:500,outOfRange:false});
});
test('task allocation validates only at the explicit Create Task action',()=>{
  const r=sourceRow(sourceB,'a',[],null,false);
  expect(optionalWorkIssue(r,600)).toBe('');
  expect(taskAllocationIssue(r,600)).toBe('Select File Split.');
  const a=classifyWorkRow(r,'BDM-ch',[]);
  expect(taskAllocationIssue(a,600)).toBe('Enter Start and End Page.');
  a.startPage='1';a.endPage='80';
  expect(taskAllocationIssue(a,600)).toBe('Select Employee Assigned.');
  expect(taskAllocationIssue({...a,employeeIds:['e'],processIds:['p'],assignedDate:'2026-12-04'},600)).toBe('');
});
test('a later split completes the preceding range of the same source even after switching sources',()=>{
  const a={...sourceRow(sourceA,'a',[],{prefix:'FM',kind:''}),startPage:'1'};
  const b=sourceRow(sourceB,'b',[a]);
  const c={...sourceRow(sourceA,'c',[a,b],{prefix:'BDM',kind:'ch'}),startPage:'21'};
  const p=prepareWorkBoundaries([a,b,c],['a','b','c'],{},600);
  expect(p.rows.map(r=>r.endPage)).toEqual(['20','80','']);
});

import { suffixChoice, suffixFamily, splitCategory, currentSuffix, recordSuffix } from './Production';
const catalogOption=(category,code,numbering='repeat',active=true)=>({id:`${category}-${code}`,category,code,name:code,numbering,active});
test('all requested suffixes generate correct names in both source and legacy workflows',()=>{
  for(const [prefix,code,numbering,first,second] of [
    ['FM','fm','repeat','','-2'],['FM','copy','repeat','-copy','-copy-2'],['FM','toc','repeat','-toc','-toc-2'],['FM','ack','repeat','-ack','-ack-2'],['FM','forw','repeat','-forw','-forw-2'],['FM','dedi','repeat','-dedi','-dedi-2'],
    ['BDM','part','always','-part','-part-2'],['BDM','chap','always','-chap','-chap-2'],['BKM','ref','repeat','-ref','-ref-2'],['BKM','app','repeat','-app','-app-2'],['BKM','index','repeat','-index','-index-2'],['BKM','con','repeat','-con','-con-2']]){
      const option=catalogOption(prefix,code,numbering), type=suffixChoice(option);
      const a=sourceRow(sourceA,'a',[],type),b=sourceRow(sourceA,'b',[a],type);
      expect([a.pdfName,b.pdfName]).toEqual([`${prefix}_Book${first.toUpperCase()}`,`${prefix}_Book${second.toUpperCase()}`]);
      expect(splitCategory(b.chapterArticleBatch)).toBe(prefix);
      const x=insertWorkSplit([],type,'x',600,null,'','Book')[0];
      const y=insertWorkSplit([x],type,'y',600,null,'','Book')[1];
      expect([x.pdfName,y.pdfName]).toEqual([a.pdfName,b.pdfName]);
  }
});
test('legacy always-numbered option also uses the new repeat rule',()=>{
  const option=catalogOption('FM','pref','always');
  const a=sourceRow(sourceA,'a',[],suffixChoice(option));
  const b=sourceRow(sourceA,'b',[a],recordSuffix([option],a.chapterArticleBatch));
  expect([a.pdfName,b.pdfName]).toEqual(['FM_Book-PREF','FM_Book-PREF-2']);
  expect(articleBase({chapterArticleBatch:'FM-pref2',pdfName:b.pdfName})).toBe('Book');
  expect(splitCategory(b.chapterArticleBatch)).toBe('FM');
});
test('catalogue selects active defaults and deactivated choices cannot be repeated',()=>{
  const removed=catalogOption('BDM','chap','always',false),part=catalogOption('BDM','part','always');
  expect(currentSuffix([removed,part],'BDM','chap')).toEqual(part);
  expect(recordSuffix([removed,part],'BDM-chap2').active).toBe(false);
  expect(currentSuffix([removed],'BDM','chap')).toBeUndefined();
});
test('imported source remains original while File/Article uses a custom suffix',()=>{
  const option=catalogOption('BKM','gloss','always');
  const row=classifyWorkRow(sourceRow(sourceA,'a',[]),suffixFamily(option),[],option.numbering);
  expect([row.chapterArticleBatch,row.pdfName,splitCategory(row.chapterArticleBatch)]).toEqual(['BKM-gloss','BKM_Book-GLOSS','BKM']);
});
test('legacy labels display just FM BDM BKM without changing their saved values',()=>{
  expect(['F/M','Chapter 1','Part 2','Ref','Index','FM-2','BDM-ch12','BKM-ref2',''].map(splitCategory)).toEqual(['FM','BDM','BDM','BKM','BKM','FM','BDM','BKM','']);
});
test('custom suffix numbering remains isolated by category and source',()=>{
  const o=catalogOption('FM','pref','always'), a=sourceRow(sourceA,'a',[],suffixChoice(o));
  expect(sourceRow(sourceB,'b',[a],suffixChoice(o)).pdfName).toBe('FM_Chapter01-PREF');
  expect(sourceRow(sourceA,'c',[a],suffixChoice(catalogOption('BKM','pref','always'))).pdfName).toBe('BKM_Book-PREF');
});

import { splitCheckboxState, visibleSplitSuffixes, typedDeleteAllowed, savedWorkDeleteRows } from './Production';
test('checkbox category change clears old suffix and uses the new parent only',()=>{
  const first=sourceRow(sourceA,'a',[],{prefix:'BDM',kind:'chap',numbering:'always'});
  expect(splitCheckboxState(first.chapterArticleBatch)).toEqual({category:'BDM',kind:'chap'});
  const fmRow=classifyWorkRow(first,'FM',[first]);
  expect(splitCheckboxState(fmRow.chapterArticleBatch)).toEqual({category:'FM',kind:''});
  expect(fmRow.pdfName).toBe('FM_Book');
  const copy=classifyWorkRow(fmRow,'FM-copy',[fmRow]);
  expect(splitCheckboxState(copy.chapterArticleBatch)).toEqual({category:'FM',kind:'copy'});
  const ref=classifyWorkRow(copy,'BKM-ref',[copy]);
  expect(splitCheckboxState(ref.chapterArticleBatch)).toEqual({category:'BKM',kind:'ref'});
  expect(ref.pdfName).toBe('BKM_Book-REF');
});
test('FM parent is not a duplicate catalogue option and remains available even if old FM option was inactive',()=>{
  const hidden=catalogOption('FM','fm','repeat',false),copy=catalogOption('FM','copy'),toc=catalogOption('FM','toc','repeat',false);
  expect(visibleSplitSuffixes([{...hidden,active:true},copy,toc],'FM')).toEqual([copy]);
  expect(recordSuffix([hidden],'FM-2')).toEqual({prefix:'FM',kind:'',numbering:'repeat',active:true});
});
test('new single-file registration creates one unclassified row with empty pages, not a whole-file imported allocation',()=>{
  const a=sourceRow(sourceA,'a',[],null,false),b=sourceRow(sourceB,'b',[],null,true);
  expect(a).toMatchObject({chapterArticleBatch:'',pdfName:'Book',importedFile:false,startPage:'',endPage:''});
  expect(b).toMatchObject({chapterArticleBatch:'',pdfName:'Chapter01',importedFile:true,startPage:'1',endPage:'80'});
  const classified=classifyWorkRow(a,'FM',[a]);
  expect(classified.pdfName).toBe('FM_Book');
  expect(classifyWorkRow(b,'BDM-chap',[b]).pdfName).toBe('BDM_Chapter01-CHAP');
});
test('bare BDM can be allocated without a suffix when the other fields are valid',()=>{
  const row=classifyWorkRow(sourceRow(sourceA,'a',[],null,false),'BDM',[]);
  expect(splitCheckboxState(row.chapterArticleBatch)).toEqual({category:'BDM',kind:''});
  expect(optionalWorkIssue(row,600)).toBe('');
  expect(taskAllocationIssue(row,600)).toBe('Enter Start and End Page.');
  expect(taskAllocationIssue({...row,startPage:'1',endPage:'80',employeeIds:['e'],processIds:['p'],assignedDate:'2026-12-04'},600)).toBe('');
  expect(taskAllocationIssue({...row,chapterArticleBatch:'BDM-2',startPage:'1',endPage:'80',employeeIds:['e'],processIds:['p'],assignedDate:'2026-12-04'},600)).toBe('');
});
test('typed confirmation for Work Details accepts DELETE but not YES; original job confirmation remains compatible',()=>{
  expect(typedDeleteAllowed('delete',true)).toBe(true);
  expect(typedDeleteAllowed(' DELETE ',true)).toBe(true);
  expect(typedDeleteAllowed('YES',true)).toBe(false);
  expect(typedDeleteAllowed('DELET',true)).toBe(false);
  expect(typedDeleteAllowed('YES',false)).toBe(true);
});
test('bulk removal sends saved identifiers only including grouped or worked tasks',()=>{
  const a={key:'a',assignmentId:'a',taskCreated:true,grouped:true,draft:true};
  const b={key:'b',assignmentId:'b',draft:true};
  expect(savedWorkDeleteRows({a,b,local:{key:'new-1'}})).toEqual([a,b]);
  expect(savedWorkDeleteRows({})).toEqual([]);
});

import { mergeAfterSourceDelete } from './Production';
test('source removal clears its saved and unsaved rows while preserving other local edits',()=>{
  const a={key:'a',sourceFileId:'s1'}, b={key:'b',sourceFileId:'s2',startPage:'1'}, c={key:'c',sourceFileId:'s1'}, d={key:'d',sourceFileId:'s2'}, legacy={key:'legacy'};
  const edited={...b,startPage:'7'};
  expect(mergeAfterSourceDelete([a,edited,c,d,legacy],{a,b,legacy},[b,legacy],['s1'])).toEqual([edited,d,legacy]);
});
test('source deletion merges fresh unrelated saved records and preserves legacy drafts',()=>{
  const a={key:'a',sourceFileId:'s1'}, b={key:'b',sourceFileId:'s2'}, newest={key:'n',sourceFileId:'s3'}, legacy={key:'legacy'};
  expect(mergeAfterSourceDelete([a,b,legacy],{a,b},[newest],['s1'])).toEqual([legacy,newest]);
});
test('delete all registered sources does not erase unrelated legacy work',()=>{
  const a={key:'a',sourceFileId:'s1'}, b={key:'b',sourceFileId:'s2'}, legacy={key:'legacy',isbn:'123'};
  expect(mergeAfterSourceDelete([a,b,legacy],{a,b,legacy},[legacy],['s1','s2'])).toEqual([legacy]);
});

// QC/VALID uses the current record selections, not the whole-book employee list.
test('QC / VALID includes every selected employee for a qualifying process', () => {
  const row={employeeIds:['a','b','a'],processIds:['tag','qc']};
  expect(workQcEmployees(row,id=>({tag:'Tagging',qc:'EPUB - QC Process'})[id],id=>({a:'Alice',b:'Bob'})[id])).toBe('Alice | Bob');
});
test('QC / VALID excludes tagging and does not match processing as a whole word', () => {
  const row={employeeId:'a',processId:'p'};
  expect(workQcEmployees(row,()=> 'XML - Tagging',()=> 'Alice')).toBe('');
  expect(workQcEmployees(row,()=> 'Preprocessing',()=> 'Alice')).toBe('');
  expect(workQcEmployees(row,()=> 'OCR - Process',()=> 'Alice')).toBe('Alice');
});
test('QC / VALID does not inherit stale selections or duplicate employee names', () => {
  expect(workQcEmployees({employeeIds:[],employeeId:'a',processId:'p'},()=> 'VALID',()=> 'Alice')).toBe('');
  expect(workQcEmployees({employeeIds:['a','b','c'],processIds:['p']},()=> 'VALID',id=>({a:'Alice',b:'ALICE',c:'—'})[id])).toBe('Alice');
});


test('printed page ranges preserve labels and produce numeric counts',()=>{
  for(const [startPage,endPage,total] of [['i','x',10],['III','VIII',6],['A-1','A-10',10],['S1','S20',20],['001','010',10],['A','E',5],['1a','1e',5],['2.1','2.10',10],['S101','S110',10]]) {
    const row={startPage,endPage};expect(optionalWorkIssue(row,200)).toBe('');expect(workTotalPages(row,200)).toBe(total);
    const payload=workRangePayload(row,200);expect(typeof payload.startPage).toBe('number');expect(payload.endPage-payload.startPage+1).toBe(total);
    expect(allocationDraft({draft:true,draftStartPage:payload.startPage,draftEndPage:payload.endPage,draftStartPageLabel:payload.startPageLabel,draftEndPageLabel:payload.endPageLabel})).toMatchObject({startPage,endPage});
    expect(allocationDraft({assignedPagesStr:`${startPage} - ${endPage}`})).toMatchObject({startPage,endPage});
  }
});
test('same-sequence boundaries reconcile only through the existing save preparation',()=>{
  for(const [first,next,expected] of [['i','xi','x'],['A-1','A-11','A-10'],['001','011','010'],['2.1','2.11','2.10'],['1a','1f','1e']]) {
    const a={key:'a',chapterArticleBatch:'FM',pdfName:'FM_Book',startPage:first,endPage:''};
    const b={key:'b',chapterArticleBatch:'BDM-chap1',pdfName:'BDM_Book-chap1',startPage:next,endPage:''};
    expect(a.endPage).toBe('');expect(prepareWorkBoundaries([a,b],['a','b'],{},200).rows[0].endPage).toBe(expected);expect(a.endPage).toBe('');
    expect(prepareWorkBoundaries([{...a,endPage:first},b],['a','b'],{},200).rows[0].endPage).toBe(first);
  }
});
test('numbering sequence changes never invent a boundary or a count',()=>{
  const a={key:'a',chapterArticleBatch:'FM',pdfName:'FM_Book',startPage:'i',endPage:''};
  const b={key:'b',chapterArticleBatch:'BDM-chap1',pdfName:'BDM_Book-chap1',startPage:'1',endPage:''};
  expect(prepareWorkBoundaries([a,b],['a','b'],{},200).rows[0].endPage).toBe('');
  expect(workTotalPages({startPage:'iv',endPage:'12'},200)).toBeNull();
  expect(optionalWorkIssue({startPage:'A-9',endPage:'B-20'},200)).toBe('Enter a valid page range within the book total.');
});


import { managedSplitSuffixes } from './Production';
test('deleted suffixes are hidden from management and selection but retain old numbering',()=>{
  const deleted={...catalogOption('FM','pref','always',false),deleted:true};
  const inactive=catalogOption('FM','toc','repeat',false), copy=catalogOption('FM','copy');
  expect(managedSplitSuffixes([deleted,inactive,copy],'FM')).toEqual([inactive,copy]);
  expect(visibleSplitSuffixes([deleted,inactive,copy],'FM')).toEqual([copy]);
  expect(recordSuffix([deleted],'FM-pref2')).toEqual({prefix:'FM',kind:'pref',numbering:'always',active:false});
  expect(managedSplitSuffixes([deleted],'FM').some(x=>x.code==='pref')).toBe(false);
});
test('a re-added suffix appears as a normal selectable option',()=>{
  const restored={...catalogOption('FM','pref','always'),deleted:false};
  expect(managedSplitSuffixes([restored],'FM')).toEqual([restored]);
  expect(visibleSplitSuffixes([restored],'FM')).toEqual([restored]);
  expect(recordSuffix([restored],'FM-pref2').active).toBe(true);
});

import {activeSplitPrefixes,initialBulkSplit} from './Production';
test('custom prefixes are selectable and inactive/deleted prefixes are excluded',()=>{
 const list=[{code:'FM',active:true},{code:'APP',active:true},{code:'OLD',active:false},{code:'GONE',active:true,deleted:true}];
 expect(activeSplitPrefixes(list).map(x=>x.code)).toEqual(['FM','APP']);
 expect(articleParts('APP-notes2')).toEqual({prefix:'APP',suffix:'notes2'});
});
test('bulk BDM classification generates names for each newly imported file',()=>{
 const rows=[];for(const id of ['one','two','three']){const row=sourceRow({id,filename:id,pageCount:10},id,rows,null,true);rows.push(initialBulkSplit(row,rows,'BDM','',[]));}
 expect(rows.map(x=>splitCheckboxState(x.chapterArticleBatch).category)).toEqual(['BDM','BDM','BDM']);
 expect(rows.map(x=>x.pdfName)).toEqual(['BDM_one','BDM_two','BDM_three']);
 expect(rows.map(x=>x.sourceFileName)).toEqual(['one','two','three']);
 expect(rows.map(x=>x.endPage)).toEqual(['10','10','10']);
 expect(rows.map(x=>workTotalPages(x,600))).toEqual([10,10,10]);
 const changed=classifyWorkRow(rows[1],'FM-toc',rows,'repeat');expect(splitCheckboxState(changed.chapterArticleBatch)).toEqual({category:'FM',kind:'toc'});expect(changed.pdfName).toBe('FM_two-TOC');
});
test('bulk custom prefix suffix numbering follows the selected catalog rule',()=>{
 const catalog=[{category:'APP',code:'note',active:true,numbering:'always'}],rows=[];
 for(const id of ['one','two'])rows.push(initialBulkSplit(sourceRow({id,filename:id},id,rows,null,true),rows,'APP','note',catalog));
 const reconciled=reconcileWorkSuffixes([],rows);
 expect(reconciled.map(x=>x.chapterArticleBatch)).toEqual(['APP-note1','APP-note2']);
 expect(reconciled.map(x=>x.pdfName)).toEqual(['APP_one-NOTE-1','APP_two-NOTE-2']);
});

import {planWorkSplitRanges} from './Production';
const rangePrefixes=[{code:'FM',active:true},{code:'BDM',active:true},{code:'BKM',active:true},{code:'APP',active:true},{code:'OLD',active:false}];
const rangeCatalog=[{category:'BDM',code:'chap',active:true,numbering:'always'},{category:'BKM',code:'ref',active:true,numbering:'repeat'},{category:'APP',code:'note',active:true,numbering:'always'}];
const rangeRows=n=>Array.from({length:n},(_,i)=>({...sourceRow({id:`s${i}`,filename:`file${i+1}`,pageCount:10},`r${i}`,[],null,true),employeeId:'emp',processId:'proc'}));
test('range assignment generates names for 1–30 and 31–40 without changing sources or pages',()=>{
 const rows=rangeRows(40),plan=planWorkSplitRanges(rows,[{from:'1',to:'30',prefix:'BDM',suffix:'chap'},{from:'31',to:'40',prefix:'BKM',suffix:''}],rangePrefixes,rangeCatalog);
 expect(plan.error).toBe('');expect(plan.changedKeys.length).toBe(40);expect(plan.rows.slice(0,30).map(r=>r.chapterArticleBatch)).toEqual(Array.from({length:30},(_,i)=>`BDM-chap${i+1}`));expect(plan.rows.slice(30).every(r=>splitCheckboxState(r.chapterArticleBatch).category==='BKM')).toBe(true);
 expect(plan.rows.map(r=>r.pdfName)).toEqual(plan.rows.map(r=>sourceArticleName(r.chapterArticleBatch,r.sourceFileName)));
 expect(plan.rows.map(r=>[r.sourceFileName,r.startPage,r.endPage,r.employeeId,r.processId])).toEqual(rows.map(r=>[r.sourceFileName,r.startPage,r.endPage,r.employeeId,r.processId]));expect(rows.every(r=>!r.chapterArticleBatch)).toBe(true);
});
test('overlap, out-of-range, reverse and fractional ranges are rejected atomically',()=>{
 const rows=rangeRows(40);
 for(const ranges of [[{from:'1',to:'30',prefix:'BDM'},{from:'30',to:'40',prefix:'BKM'}],[{from:'1',to:'41',prefix:'BDM'}],[{from:'2',to:'1',prefix:'BDM'}],[{from:'1.5',to:'3',prefix:'BDM'}]]){const plan=planWorkSplitRanges(rows,ranges,rangePrefixes,rangeCatalog);expect(!!plan.error).toBe(true);expect(plan.rows===rows).toBe(true);expect(plan.changedKeys.length).toBe(0);}
});
test('select all skips linked tasks and explicit ranges reject them',()=>{
 const rows=rangeRows(3);rows[1]={...rows[1],taskCreated:true,chapterArticleBatch:'FM'};
 const all=planWorkSplitRanges(rows,[{prefix:'BDM'}],rangePrefixes,rangeCatalog,true);expect(all.error).toBe('');expect(all.skipped).toBe(1);expect(all.changedKeys).toEqual(['r0','r2']);expect(all.rows[1]===rows[1]).toBe(true);
 const explicit=planWorkSplitRanges(rows,[{from:'1',to:'3',prefix:'BDM'}],rangePrefixes,rangeCatalog);expect(!!explicit.error).toBe(true);expect(explicit.rows===rows).toBe(true);
});
test('custom prefixes use catalog numbering and assignments leave other rows unchanged',()=>{
 const rows=rangeRows(4),plan=planWorkSplitRanges(rows,[{from:'2',to:'3',prefix:'APP',suffix:'note'}],rangePrefixes,rangeCatalog);
 expect(plan.rows.map(r=>r.chapterArticleBatch)).toEqual(['','APP-note1','APP-note2','']);expect(plan.rows[0]===rows[0]).toBe(true);expect(plan.rows[3]===rows[3]).toBe(true);
 const changed=classifyWorkRow(plan.rows[1],'FM',plan.rows,'repeat');expect(splitCheckboxState(changed.chapterArticleBatch).category).toBe('FM');expect(changed.pdfName).toBe('FM_file2');
});
test('inactive prefixes and mismatched suffixes are rejected',()=>{
 const rows=rangeRows(2);
 for(const r of [{prefix:'OLD'},{prefix:'FM',suffix:'chap'},{prefix:'BDM',suffix:'missing'}])expect(!!planWorkSplitRanges(rows,[{from:'1',to:'2',...r}],rangePrefixes,rangeCatalog).error).toBe(true);
});
test('already classified records keep numbering and repeated assignment is a no-op',()=>{
 const rows=rangeRows(3),range=[{from:'1',to:'3',prefix:'BDM',suffix:'chap'}];const first=planWorkSplitRanges(rows,range,rangePrefixes,rangeCatalog);const second=planWorkSplitRanges(first.rows,range,rangePrefixes,rangeCatalog);
 expect(second.changedKeys.length).toBe(0);expect(second.rows).toEqual(first.rows);
});

import {workPageTotals,workProductionPageCount,workRemainingPages} from './Production';
test('bulk imports initialize explicit ranges; saved blank ranges remain blank',()=>{
 const rows=parseSourceImport('12345678901234\t25\nChapter 02    40\nIndex.pdf').map((f,i)=>sourceRow({...f,id:String(i)},String(i),[],null,true));
 expect(rows.map(r=>[r.startPage,r.endPage])).toEqual([['1','25'],['1','40'],['','']]);
 expect(workPageTotals(rows,600)).toEqual([25,40,null]);
 expect(workRangePayload(rows[0],600)).toEqual({startPage:1,endPage:25});
 const saved=allocationDraft({assignmentId:'a',draft:true,sourceFileId:'0',sourcePageCount:25,importedFile:true});
 expect(workTotalPages(saved,600)).toBeNull();
 expect(workTotalPages({...saved,startPage:'i',endPage:'x'},600)).toBe(10);
 expect(workTotalPages({...saved,startPage:'1'},600)).toBeNull();
});
test('source metadata count is not double-counted when an imported file has further splits',()=>{
 const row=sourceRow({id:'s',filename:'Book',pageCount:50},'a',[],null,true);
 const other={...sourceRow({id:'s',filename:'Book',pageCount:50},'b',[row],{prefix:'BDM',kind:'ch'}),startPage:'1',endPage:'10'};
 expect(workPageTotals([row,other],600)).toEqual([50,10]);
 expect(workPageTotals([row],600)).toEqual([50]);
});

test('single source count uses metadata without changing single-file naming behavior',()=>{
 const row=sourceRow({id:'s',filename:'Book',pageCount:45},'a',[],null,false);
 expect(workPageTotals([row],600)).toEqual([null]);
 expect(row.importedFile).toBe(false);
 expect(workTotalPages({...row,startPage:'1'},600)).toBeNull();
 expect(workTotalPages({...row,startPage:'1',endPage:'20'},600)).toBe(20);
 expect(workPageTotals([row,{...row,key:'b'}],600)).toEqual([null,null]);
});

test('parent Production Pages remains independent of source counts and range edits',()=>{
 const a=sourceRow({id:'a',filename:'A',pageCount:50,detected:true},'a',[],null,true);
 const b=sourceRow({id:'b',filename:'B',pageCount:80,detected:true},'b',[],null,true);
 expect(workRemainingPages([a,b],600)).toEqual({total:600,remaining:600,excess:0});
 expect(workRemainingPages([{...a,startPage:'1',endPage:'30'},b],600).total).toBe(600);
 expect(workRemainingPages([],600).total).toBe(600);
 expect(workRemainingPages([a],650).total).toBe(650);
});
test('remaining pages deducts each finished record, not its multiple employees or processes',()=>{
 const a={startPage:'1',endPage:'100',status:'Completed',employeeIds:['e1','e2'],processIds:['p1','p2']};
 const b={startPage:'101',endPage:'250',status:'FINISH'};
 const c={startPage:'251',endPage:'450',status:'In Progress'};
 expect(workRemainingPages([a,b,c],600)).toEqual({total:600,remaining:350,excess:0});
 expect(workRemainingPages([a,b,{...c,status:'Completed'}],600).remaining).toBe(150);
 expect(workRemainingPages([{...a,status:'Pending'},b,c],600).remaining).toBe(450);
 expect(workRemainingPages([a,b,c],200)).toEqual({total:200,remaining:0,excess:50});
 expect(workRemainingPages([a,{status:'Completed',startPage:'1',endPage:''}],600).remaining).toBe(500);
 expect(workRemainingPages([{...a,multiJob:true}],600).remaining).toBe(600);
});

// Server-side pagination is zero-based; the numbered UI is one-based.
test('production pagination shows the first and last four pages', () => {
  expect(productionPaginationItems(0, 100)).toEqual([1, 2, 3, 4, 'gap-4-97', 97, 98, 99, 100]);
  expect(productionPaginationItems(99, 100)).toEqual([1, 2, 3, 4, 'gap-4-97', 97, 98, 99, 100]);
});
test('production pagination shows the active middle page and its neighbors', () => {
  expect(productionPaginationItems(49, 100)).toEqual([1, 2, 3, 4, 'gap-4-49', 49, 50, 51, 'gap-51-97', 97, 98, 99, 100]);
});
test('production pagination handles short lists and single-page gaps', () => {
  expect(productionPaginationItems(0, 0)).toEqual([]);
  expect(productionPaginationItems(0, 1)).toEqual([1]);
  expect(productionPaginationItems(0, 9)).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9]);
  expect(productionPaginationItems(2, 5)).toEqual([1, 2, 3, 4, 5]);
});

 test('old imported row repairs its name on explicit same-family assignment without renumbering',()=>{
 const row={...sourceRow(sourceB,'b',[]),chapterArticleBatch:'BDM-chap5'};
 const fixed=classifyWorkRow(row,'BDM-chap',[row],'always');
 expect(fixed).toMatchObject({pdfName:'BDM_Chapter01-CHAP-5',chapterArticleBatch:'BDM-chap5',sourceFileName:'Chapter01',sourcePageCount:80,importedFile:true});
 expect(classifyWorkRow(fixed,'BDM-chap',[fixed],'always')).toBe(fixed);
 const edited={...fixed,pdfName:'custom'};expect(classifyWorkRow(edited,'BDM-chap',[edited],'always')).toBe(edited);
});
 test('reclassification replaces old decorations and clearing restores original imported filename',()=>{
 const raw=sourceRow(sourceB,'b',[]), a=classifyWorkRow(raw,'BDM-chap',[raw],'always');
 const b=classifyWorkRow(a,'BKM-ref',[a],'repeat');
 expect(b.pdfName).toBe('BKM_Chapter01-REF');
 expect(classifyWorkRow(b,'',[b])).toEqual(raw);
});
 test('imported generated names avoid collisions with other existing File/Article names',()=>{
 const raw=sourceRow(sourceB,'b',[]), other={key:'other',pdfName:'BDM_Chapter01-chap1'};
 expect(classifyWorkRow(raw,'BDM-chap',[other,raw],'always').pdfName).toBe('BDM_Chapter01-CHAP-2');
});


test('parent-only bulk import does not append numbers for any prefix',()=>{
 for(const prefix of ['FM','BDM','BKM','WD']){
  const rows=[];
  for(const filename of ['mdr_992055','mdr_992056','mdr_992057-3']){
   const raw=sourceRow({id:filename,filename,pageCount:1},filename,rows,null,true);
   rows.push(initialBulkSplit(raw,rows,prefix,'',[]));
  }
  expect(rows.map(r=>r.chapterArticleBatch)).toEqual([prefix,prefix,prefix]);
  expect(rows.map(r=>r.pdfName)).toEqual(['mdr_992055','mdr_992056','mdr_992057-3'].map(name=>`${prefix}_${name}`));
 }
});
test('reapplying a parent repairs legacy numbers without touching original source names',()=>{
 const raw=sourceRow({id:'s',filename:'mdr_992056-11',pageCount:1},'r',[],null,true);
 const old={...raw,chapterArticleBatch:'BDM-11',pdfName:'BDM_mdr_992056-11-11'};
 const repaired=classifyWorkRow(old,'BDM',[old]);
 expect(repaired).toMatchObject({chapterArticleBatch:'BDM',pdfName:'BDM_mdr_992056-11',sourceFileName:'mdr_992056-11',sourcePageCount:1});
 expect(classifyWorkRow(repaired,'BDM',[repaired])).toBe(repaired);
 const edited={...old,pdfName:'custom'};
 expect(classifyWorkRow(edited,'BDM',[edited])).toMatchObject({chapterArticleBatch:'BDM',pdfName:'custom'});
});
test('clearing an explicit suffix on imported records leaves only the prefix',()=>{
 const rows=rangeRows(3);
 const first=planWorkSplitRanges(rows,[{prefix:'BDM',suffix:'chap'}],rangePrefixes,rangeCatalog,true);
 const second=planWorkSplitRanges(first.rows,[{prefix:'BDM'}],rangePrefixes,rangeCatalog,true);
 expect(second.rows.map(r=>r.chapterArticleBatch)).toEqual(['BDM','BDM','BDM']);
 expect(second.rows.map(r=>r.pdfName)).toEqual(['BDM_file1','BDM_file2','BDM_file3']);
});
test('single-source manual splits retain existing suffix numbering and duplicate guard',()=>{
 const a=sourceRow(sourceA,'a',[],{prefix:'BDM',kind:'ch'});
 const b=sourceRow(sourceA,'b',[a],{prefix:'BDM',kind:'ch'});
 expect([a.pdfName,b.pdfName]).toEqual(['BDM_Book-CH','BDM_Book-CH-2']);
});


test('task SVG status follows persisted creation independently of staged changes',()=>{
  expect(workTaskIconState({draft:true,taskCreated:false})).toEqual({created:false,label:'Create Task'});
  expect(workTaskIconState({taskCreated:true}).created).toBe(true);
  expect(workTaskIconState({taskCreated:true,pendingTaskChanges:true}).created).toBe(true);
  expect(workTaskIconState({taskCreated:true,taskUpdateProtected:true}).created).toBe(true);
  expect(workTaskIconState({}).created).toBe(false);
});

test('uppercase suffix preserves the base and existing lower-case split code',()=>{
 expect(articleName('WD-note2','MyBook-ref')).toBe('WD_MyBook-ref-NOTE-2');
 expect(articleBase({chapterArticleBatch:'WD-note2',pdfName:'WD_MyBook-ref-NOTE2'})).toBe('MyBook-ref');
 expect(articleBase({chapterArticleBatch:'WD-note2',pdfName:'WD_MyBook-ref-NOTE-2'})).toBe('MyBook-ref');
 expect(sourceArticleName('BKM-ref','BDM_57676-ch2.pdf')).toBe('BKM_BDM_57676-ch2-REF');
 const old={...sourceRow(sourceB,'b',[]),chapterArticleBatch:'BDM-chap5',pdfName:'BDM_Chapter01-chap5'};
 expect(classifyWorkRow(old,'BDM-chap',[old],'always')).toMatchObject({chapterArticleBatch:'BDM-chap5',pdfName:'BDM_Chapter01-CHAP-5'});
 const custom={...old,pdfName:'My custom article'};
 expect(classifyWorkRow(custom,'BDM-chap',[custom],'always')).toBe(custom);
});

import {commitWorkStart} from './Production';
test('committed single source start fills and revises only automatic unsaved ends',()=>{
 const a={...sourceRow(sourceA,'a',[],{prefix:'FM',kind:''}),startPage:'1'};
 const b={...sourceRow(sourceA,'b',[a],{prefix:'BDM',kind:'ch'}),startPage:'21'};
 const next=commitWorkStart([a,b],'b',600);
 expect(next[0].endPage).toBe('20');
 expect(prepareWorkBoundaries(next,['b'],{},600).keys).toEqual(['b','a']);
 expect(commitWorkStart([next[0],{...b,startPage:'31'}],'b',600)[0].endPage).toBe('30');
 expect(commitWorkStart([{...a,endPage:'19'},b],'b',600)[0].endPage).toBe('19');
});
test('missing parent count never falls back to detected PDF pages',()=>{
 const r={startPage:'1',endPage:'50',sourceFileId:'a',sourcePageCount:50,status:'Completed'};
 for(const n of [null,undefined,'','  ',NaN,-1,1.5]){
  expect(workProductionPageCount(n)).toBeNull();
  expect(workRemainingPages([r],n)).toEqual({total:null,remaining:null,excess:0});
 }
 expect(workProductionPageCount('600')).toBe(600);
 expect(workProductionPageCount(0)).toBe(0);
});
test('offset numeric pages fit the physical source by span, not absolute labels',()=>{
 const row={...sourceRow({id:'offset',filename:'Offset',pageCount:50,detected:true},'x',[],null,true),startPage:'101',endPage:'150'};
 expect(optionalWorkIssue(row,25)).toBe('');expect(workTotalPages(row)).toBe(50);
 expect(optionalWorkIssue({...row,endPage:'151'},25)).toBe('Enter a valid page range within the source file or book total.');
 expect(sourceCoverage({id:'offset',pageCount:50},[row])).toEqual({covered:50,overlap:false,incomplete:0,uncovered:0,outOfRange:false});
});

test('task publication keeps the existing 200-character database limit without truncating names',()=>{
 const row={...sourceRow({id:'long',filename:'Source',pageCount:30},'long',[],{prefix:'BDM',kind:''},true),startPage:'1',endPage:'30',employeeIds:['e'],processIds:['p'],assignedDate:'2026-12-04'};
 expect(taskAllocationIssue({...row,pdfName:'x'.repeat(200)},600)).toBe('');
 expect(taskAllocationIssue({...row,pdfName:'x'.repeat(201)},600)).toBe('File/Article must be 200 characters or fewer to create a task.');
});


test('Work Details shows assigned date only and completion timestamps in IST with seconds', () => {
  expect(workTimestampDisplay('2026-12-07','2026-12-07T05:01:24Z')).toEqual({date:'07-Dec-2026',time:''});
  expect(workTimestampDisplay(null,'2026-12-06T20:12:35Z',true)).toEqual({date:'07-Dec-2026',time:'01:42:35'});
  expect(workTimestampDisplay('2026-09-07','2026-09-08T05:01:24Z')).toEqual({date:'07-Sep-2026',time:''});
});
test('Work Details never invents a historical timestamp', () => {
  expect(workTimestampDisplay('2026-12-07',null)).toEqual({date:'07-Dec-2026',time:''});
  expect(workTimestampDisplay(null,null,true)).toEqual({date:'',time:''});
  expect(workTimestampDisplay(null,'invalid',true)).toEqual({date:'',time:''});
});

// Bulk Task mode: only persisted, unlinked, valid records are eligible; the
// existing task endpoint remains responsible for locking and idempotency.
const bulkRow = {key:'record-a',assignmentId:'record-a',chapterArticleBatch:'BDM-Chap1',pdfName:'book-chap1',startPage:'1',endPage:'10',draft:true,taskCreated:false};
const bulkForm = {employeeAssignments:[{userId:'employee-a'},{userId:'employee-b'}],processIds:['process-a','process-b'],assignedBy:'creator',assignedDate:'2026-12-07',dueDate:'2026-12-09',status:'WIP',taskTitle:'',description:'Common instructions',estimateHours:2,serverPath:'folder',complexity:'Medium'};

test('bulk eligibility excludes unsaved, linked, protected and invalid scope records',()=>{
  expect(bulkTaskRowIssue(bulkRow,100)).toBe('');
  expect(bulkTaskRowIssue({...bulkRow,assignmentId:null},100)).toMatch(/Save/);
  expect(bulkTaskRowIssue({...bulkRow,taskCreated:true},100)).toMatch(/already created/);
  expect(bulkTaskRowIssue({...bulkRow,groupConflict:true},100)).toMatch(/Review/);
  expect(bulkTaskRowIssue({...bulkRow,endPage:''},100)).toMatch(/End Page/);
  expect(bulkTaskRowIssue({...bulkRow,endPage:'101'},100)).toMatch(/valid page range/);
  expect(bulkTaskRowIssue({...bulkRow,sourceFileId:'source',pdfName:''},100)).toMatch(/File\/Article/);
  expect(bulkTaskRowIssue({...bulkRow,pdfName:'a'.repeat(201)},100)).toMatch(/200/);
});
test('bulk task applies common fields without copying record identity or pages',()=>{
  const second={...bulkRow,key:'record-b',assignmentId:'record-b',chapterArticleBatch:'BDM-Chap2',pdfName:'book-chap2',startPage:'11',endPage:'30',sourceFileId:'source-b',isbn:'isbn-b'};
  const firstAllocation=workTaskAllocation(bulkRow,bulkForm),secondAllocation=workTaskAllocation(second,bulkForm);
  expect(firstAllocation).toMatchObject({employeeIds:['employee-a','employee-b'],processIds:['process-a','process-b'],taskCreatorId:'creator',assignedDate:'2026-12-07',dueDate:'2026-12-09',status:'In Progress'});
  expect(secondAllocation).toMatchObject({...second,employeeIds:firstAllocation.employeeIds,processIds:firstAllocation.processIds,assignedDate:firstAllocation.assignedDate,dueDate:firstAllocation.dueDate,status:firstAllocation.status});
  expect(bulkRow.employeeIds).toBeUndefined();
  expect(workTaskOptions(bulkForm)).toEqual({title:'',description:'Common instructions',estimateHours:2,serverPath:'folder',complexity:'Medium'});
});
test('bulk sends each selected record once in order and reconciles each response',async()=>{
  const selected=[{key:'a'},{key:'b'},{key:'c'}],events=[];
  const result=await runBulkWorkTasks(selected,async row=>{events.push('send:'+row.key);return row.key;},(response,row)=>events.push('accept:'+response+':'+row.key));
  expect(events).toEqual(['send:a','accept:a:a','send:b','accept:b:b','send:c','accept:c:c']);
  expect(result).toEqual({completed:3,error:null,failed:null});
});
test('bulk stops on failure without resending successful or unattempted rows',async()=>{
  const selected=[{key:'a'},{key:'b'},{key:'c'}],sent=[],accepted=[],error=new Error('Timeout');
  const result=await runBulkWorkTasks(selected,async row=>{sent.push(row.key);if(row.key==='b')throw error;return row.key;},response=>accepted.push(response));
  expect(sent).toEqual(['a','b']);expect(accepted).toEqual(['a']);
  expect(result).toEqual({completed:1,error,failed:selected[1]});
});
test('bulk stops when the response does not confirm successful task creation',async()=>{
  const selected=[{key:'a'},{key:'b'}],sent=[];const error=new Error('Unconfirmed');
  const result=await runBulkWorkTasks(selected,async row=>{sent.push(row.key);return [];},()=>{throw error;});
  expect(sent).toEqual(['a']);expect(result).toEqual({completed:0,error,failed:selected[0]});
});


test('actual row insertion promotes the existing first split when a second is added, and keeps page data',()=>{
 const first=insertWorkSplit([],{prefix:'BDM',kind:'ch'},'a',100,null,'','Book');
 expect(first[0].pdfName).toBe('BDM_Book-CH');
 const before=[{...first[0],startPage:'1',endPage:'10',employeeId:'e'}];
 const second=insertWorkSplit(before,{prefix:'BDM',kind:'ch'},'b',100,null,'','Book');
 expect(second.map(r=>r.pdfName)).toEqual(['BDM_Book-CH-1','BDM_Book-CH-2']);
 expect(second[0]).toMatchObject({startPage:'1',endPage:'10',employeeId:'e',chapterArticleBatch:'BDM-ch1'});
 expect(before[0].pdfName).toBe('BDM_Book-CH');
 const third=insertWorkSplit(second,{prefix:'BDM',kind:'ch'},'c',100,null,'','Book');
 expect(third.map(r=>r.pdfName)).toEqual(['BDM_Book-CH-1','BDM_Book-CH-2','BDM_Book-CH-3']);
 expect(reconcileWorkSuffixes(second,[second[1]])[0].pdfName).toBe('BDM_Book-CH');
});
test('bulk imports and range assignment promote first suffix across imported files',()=>{
 const rows=rangeRows(2),first=planWorkSplitRanges(rows,[{from:'1',to:'1',prefix:'BDM',suffix:'chap'}],rangePrefixes,rangeCatalog);
 expect(first.rows[0].pdfName).toBe('BDM_file1-CHAP');
 const second=planWorkSplitRanges(first.rows,[{from:'2',to:'2',prefix:'BDM',suffix:'chap'}],rangePrefixes,rangeCatalog);
 expect(second.rows.map(r=>r.pdfName)).toEqual(['BDM_file1-CHAP-1','BDM_file2-CHAP-2']);
 expect(second.changedKeys).toEqual(['r0','r1']);
 expect(second.rows.map(r=>r.sourceFileName)).toEqual(rows.map(r=>r.sourceFileName));
});
test('linked tasks and untouched historical suffix names do not get automatically rewritten',()=>{
 const a={...sourceRow(sourceA,'a',[],{prefix:'BDM',kind:'ch'}),taskCreated:true};
 const unrelated={...sourceRow(sourceB,'other',[],{prefix:'BKM',kind:'ref'}),chapterArticleBatch:'BKM-ref1',pdfName:'BKM_Chapter01-REF1'};
 const b=sourceRow(sourceA,'b',[a],{prefix:'BDM',kind:'ch'});
 const next=reconcileWorkSuffixes([a,unrelated],[a,unrelated,b]);
 expect(next[0]).toBe(a);expect(next[1]).toBe(unrelated);expect(next[2].pdfName).toBe('BDM_Book-CH-2');
});
test('new and legacy hyphenated filenames extract the same base',()=>{
 expect(articleBase({chapterArticleBatch:'BDM-ch1',pdfName:'BDM_Book-CH-1'})).toBe('Book');
 expect(articleBase({chapterArticleBatch:'BDM-ch1',pdfName:'BDM_Book-CH1'})).toBe('Book');
 expect(cleanArticleDefault('BDM_Book-CH-1')).toBe('Book');
 expect(articleInputBase('BDM-ch1','BDM_Book-CH-1')).toBe('Book');
 expect(cleanArticleDefault('Book-CH-1')).toBe('Book-CH-1');
});


// Work Details saves are independent of task creation requirements.
test('Add Record starts with every editable planning field blank', () => {
  const row = blankWorkRecord('new-1');
  expect(row).toMatchObject({draft:true,chapterArticleBatch:'',pdfName:'',isbn:'',startPage:'',endPage:'',employeeIds:[],processIds:[],taskCreatorId:'',assignedDate:'',dueDate:'',remarks:'',status:'Pending'});
  expect(optionalWorkIssue(row,200)).toBe('');
  expect(workRangePayload(row,200)).toEqual({startPage:null,endPage:null});
  expect(workTotalPages(row)).toBeNull();
});
test('Save All can prepare multiple blank rows without inserting ranges or filenames', () => {
  const rows = [blankWorkRecord('new-1'),blankWorkRecord('new-2')];
  const plan = prepareWorkBoundaries(rows,rows.map(r=>r.key),{},200);
  expect(plan.rows).toEqual(rows);
  expect(plan.keys).toEqual(['new-1','new-2']);
  expect(plan.blocked).toBe(false);
  expect(articleDuplicate(rows[0],rows)).toBe(false);
});
test('a partially filled blank record can be saved while task allocation stays separate', () => {
  const row = {...blankWorkRecord('new-3'),assignmentId:'saved-3',startPage:'12',isbn:'9780000000000'};
  expect(optionalWorkIssue(row,200)).toBe('');
  expect(workRangePayload(row,200)).toEqual({startPage:12,endPage:null});
  expect(bulkTaskRowIssue(row,200)).toBe('Select File Split and enter Start and End Page.');
});


import {workAddSplitChoice} from './Production';
test('plus remains available for imported BDM files without a suffix',()=>{
 const row=initialBulkSplit(sourceRow(sourceA,'a',[],null,true),[],'BDM','',rangeCatalog);
 const choice=workAddSplitChoice(row,rangePrefixes,rangeCatalog);
 expect(choice).toEqual(suffixChoice(rangeCatalog[0]));
 const added=sourceRow(sourceA,'b',[row],choice);
 expect(added).toMatchObject({sourceFileId:row.sourceFileId,importedFile:false,startPage:'',endPage:'',chapterArticleBatch:'BDM-chap'});
 expect(row.endPage).toBe(String(sourceA.pageCount));
});
test('unclassified imported files can add a blank section without an inactive split',()=>{
 const row=sourceRow(sourceA,'a',[],null,true);
 expect(workAddSplitChoice(row,rangePrefixes,rangeCatalog)).toBeNull();
 expect(workAddSplitChoice({...row,chapterArticleBatch:'BDM'},rangePrefixes,[])).toBeNull();
 expect(workAddSplitChoice({...row,chapterArticleBatch:'OLD'},rangePrefixes,rangeCatalog)).toBeNull();
 expect(workAddSplitChoice({...row,chapterArticleBatch:'BDM-chap'},rangePrefixes,[{...rangeCatalog[0],active:false}])).toBeNull();
 expect(workAddSplitChoice({...row,importedFile:false},rangePrefixes,rangeCatalog)).toBeUndefined();
});
test('classified imported and ordinary sections reuse the existing active split shortcut',()=>{
 const row=sourceRow(sourceA,'a',[],{prefix:'BDM',kind:'chap'});
 for(const importedFile of [true,false])expect(workAddSplitChoice({...row,importedFile},rangePrefixes,rangeCatalog)).toMatchObject({prefix:'BDM',kind:'chap'});
 expect(workAddSplitChoice({...row,chapterArticleBatch:'BDM'},rangePrefixes,rangeCatalog)).toBeUndefined();
});

 test('bulk edit accepts linked tasks but excludes protected or shared rows',()=>{
  const row={assignmentId:'row',taskCreated:true,taskId:'task',bulkTaskGroupId:'group-1'};
  expect(bulkLinkedTaskRowIssue(row)).toBe('');
  expect(bulkLinkedTaskRowIssue({...row,taskUpdateProtected:true})).toBe('');
  for(const field of ['pendingTaskChanges','groupConflict','handoverProtected','multiJob','sharedAssignment']) expect(bulkLinkedTaskRowIssue({...row,[field]:true})).not.toBe('');
  expect(bulkLinkedTaskRowIssue({...row,taskCreated:false})).not.toBe('');
  expect(bulkLinkedTaskRowIssue({...row,bulkTaskGroupId:null})).toBe('');
  expect(bulkLinkedTaskRowIssue({...row,bulkTaskGroupId:'another-group'})).toBe('');
});
test('duration hover uses padded hours minutes seconds, without wrapping at 24 hours',()=>{
  expect(workDurationDisplay(9348)).toBe('02:35:48');
  expect(workDurationDisplay(90061)).toBe('25:01:01');
  expect(workDurationDisplay(0)).toBe('00:00:00');
  expect(workDurationDisplay(null)).toBe('');
  expect(workDurationDisplay(-1)).toBe('');
});

// Display ordering must retain exact row objects and never change their task or page data.
test('moves existing and new rows without editing allocation fields', () => {
  const input=Object.freeze([Object.freeze({key:'a',assignmentId:'a',status:'Completed',startPage:'1',endPage:'10'}),Object.freeze({key:'new-1',startPage:'11',endPage:'20'}),Object.freeze({key:'c',assignmentId:'c',status:'Pending'})]);
  const moved=moveWorkRecord(input,'c','a');
  expect(moved.map(r=>r.key)).toEqual(['c','a','new-1']);
  expect(moved[0]).toBe(input[2]);
  expect(moved[1]).toBe(input[0]);
  expect(moveWorkRecord(moved,'c','new-1').map(r=>r.key)).toEqual(['a','new-1','c']);
  expect(moveWorkRecord(input,'missing','a')).toBe(input);
  expect(moveWorkRecord(input,'a','a')).toBe(input);
});
