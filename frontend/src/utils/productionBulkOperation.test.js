import {runBulkOperation,uncertainBulkError,newBulkOperationId} from './productionBulkOperation';
const base='/jobs/job/production/work-details', id='12345678-1234-4234-8234-123456789abc';
test('creates a valid operation ID',()=>expect(newBulkOperationId()).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/));
test('recovers a committed mutation without repeating it',async()=>{
  const calls=[];const api=async(path,method)=>{calls.push([path,method]);if(method==='PUT')throw new Error('Invalid JSON from server');if(path.endsWith(id))return {status:'COMPLETED'};return [{assignmentId:'a'}];};
  expect(await runBulkOperation(api,base,'bulk-task-edit','PUT',{},id)).toEqual([{assignmentId:'a'}]);
  expect(calls.filter(([,method])=>method==='PUT')).toHaveLength(1);
});
test('unknown outcome never automatically retries a mutation',async()=>{
  let mutations=0;const api=async(path,method)=>{if(method){mutations++;throw new Error('The server did not respond');}return {status:'UNKNOWN'};};
  await expect(runBulkOperation(api,base,'bulk-create-task','POST',[],id)).rejects.toThrow('Refresh Work Details');expect(mutations).toBe(1);
});
test('validation failures are not treated as uncertain',()=>expect(uncertainBulkError(new Error('Invalid page range'))).toBe(false));
