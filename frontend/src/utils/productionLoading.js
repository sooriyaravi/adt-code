// Short-lived, per-page lookup cache. Never cache access decisions or task records.
export function readWorkLookup(cache,identity,path,load,now=Date.now) {
  const key=JSON.stringify([identity,path]);
  const old=cache.get(key);
  if(old&&(old.pending||old.expires>now()))return old.promise;
  const entry={pending:true,expires:0,promise:null};
  entry.promise=Promise.resolve().then(load).then(data=>{
    entry.pending=false;entry.expires=now()+30000;
    return data;
  },error=>{if(cache.get(key)===entry)cache.delete(key);throw error;});
  cache.set(key,entry);
  return entry.promise;
}
const LIVE_FIELDS=['workwiseStartedAt','workwiseEndedAt','processSeconds','liveStatus','remainingPages','progressColor','validationRequired'];
export function mergeWorkProgress(row,live) {
  if(!live)return row;
  const next=Object.fromEntries(LIVE_FIELDS.map(key=>[key,live[key]??null]));
  return LIVE_FIELDS.every(key=>Object.is(row[key]??null,next[key]))?row:{...row,...next};
}
export function mergeProgressRows(rows,merge) {
  const next=rows.map(merge);
  return next.every((r,i)=>r===rows[i])?rows:next;
}
export function mergeProgressOriginal(original,merge) {
  const entries=Object.entries(original);const next=entries.map(([key,row])=>[key,merge(row)]);
  return next.every((entry,i)=>entry[1]===entries[i][1])?original:Object.fromEntries(next);
}
export function sameChecklistView(a,b) {return a===b||JSON.stringify(a)===JSON.stringify(b);}
