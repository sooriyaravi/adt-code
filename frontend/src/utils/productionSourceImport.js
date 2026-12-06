// Source-file imports contain metadata only. Keep parsing separate from PDF reading.
export const sourceImportEntry = (filename, pages='') => {
  const name=String(filename??'').trim().replace(/(?:\.pdf)+$/i,'').trim();
  const count=String(pages??'').trim();
  if(!name||name.length>255||/[\\/\r\n\t]/.test(name))throw new Error('Enter a valid source filename, not a path.');
  if(count&&(!/^\d+$/.test(count)||Number(count)<1||Number(count)>2147483647))throw new Error(`Invalid page count for ${name}.`);
  return {filename:name,pageCount:count?Number(count):null};
};
const unquote=value=>{const s=String(value).trim();return /^"[^"]*"$/.test(s)?s.slice(1,-1):s;};
const parseLine=line=>{
  const text=String(line).trim();
  // A trailing tab explicitly indicates a filename with no page count.
  if(line.includes('\t')) {
    const [filename='',pages='',...extra]=line.split('\t');
    if(extra.some(x=>x.trim())||extra.length)throw new Error('Use two columns: filename and optional page count.');
    return sourceImportEntry(unquote(filename),pages);
  }
  const quoted=text.match(/^"([^"]+)"(?:\s*,\s*|\s+)?(.*)$/);
  if(quoted)return sourceImportEntry(quoted[1],quoted[2]);
  // Commas and whitespace delimit counts; embedded digits are part of filenames.
  const csv=text.match(/^(.*),\s*([+-]?\d+(?:\.\d+)?)\s*$/);
  const spaced=text.match(/^(.*?) +([+-]?\d+(?:\.\d+)?)\s*$/);
  const match=csv||spaced;
  return match?sourceImportEntry(match[1],match[2]):sourceImportEntry(text);
};
export const validateSourceEntries=entries=>{
  if(!entries.length||entries.length>1000)throw new Error('Enter 1 to 1000 source filenames.');
  const seen=new Set();
  return entries.map(row=>{
    const entry=sourceImportEntry(row.filename,row.pageCount),key=entry.filename.toLowerCase();
    if(seen.has(key))throw new Error(`Duplicate source filename: ${entry.filename}`);
    seen.add(key);return {...entry,...(typeof row.detected==='boolean'?{detected:row.detected}: {})};
  });
};
export const parseSourceImport=text=>{
  const rows=String(text||'').split(/\r?\n/).filter(line=>line.trim()).map(parseLine);
  return rows.length?validateSourceEntries(rows):[];
};
export const parseSingleSource=(filename,pages)=>{
  if(String(pages??'').trim())return sourceImportEntry(unquote(filename),pages);
  const rows=parseSourceImport(filename);
  if(rows.length!==1)throw new Error('Enter one source filename.');
  return rows[0];
};
let runtimePromise;
async function loadPdfRuntime(){
  if(!runtimePromise){
    // Local, same-origin static files copied from the pinned npm package by prestart/prebuild.
    // Native ESM import avoids CRA 5 attempting to transpile the modern PDF.js distribution.
    const base=(process.env.PUBLIC_URL||'').replace(/\/$/,'')+'/pdfjs';
    const url=new URL(`${base}/pdf.min.mjs`,document.baseURI).href;
    runtimePromise=import(/* webpackIgnore: true */ url).then(pdf=>{
      pdf.GlobalWorkerOptions.workerSrc=new URL(`${base}/pdf.worker.min.mjs`,document.baseURI).href;
      return pdf;
    }).catch(error=>{runtimePromise=undefined;throw error;});
  }
  return runtimePromise;
}
export async function readPdfPageCount(file,loadRuntime=loadPdfRuntime){
  if(!/\.pdf$/i.test(String(file?.name||'')))throw new Error('Select a PDF file.');
  if(!file.size)throw new Error('Empty PDF file.');
  let pdf;
  try{pdf=await loadRuntime();}catch{throw new Error('PDF reader unavailable. Restart the frontend after npm install.');}
  let task;
  try{
    task=pdf.getDocument({data:new Uint8Array(await file.arrayBuffer()),isEvalSupported:false,disableFontFace:true,useWasm:false});
    const doc=await task.promise;
    const count=doc.numPages;
    if(!Number.isInteger(count)||count<1||count>2147483647)throw new Error('Invalid PDF page count.');
    return count;
  }catch(error){
    if(error?.name==='PasswordException')throw new Error('Password-protected PDF.');
    throw new Error('Unreadable or invalid PDF.');
  }finally{if(task)try{await task.destroy();}catch{/* Release worker resources even after a failed parse. */}}
}
// Sequential reads bound memory use and leave failed files explicit in the preview.
export async function readSelectedPdfs(files,onResult=()=>{},reader=readPdfPageCount){
  const rows=[];
  for(const file of files){
    let entry;
    try{entry={...sourceImportEntry(file.name,await reader(file)),detected:true,error:''};}
    catch(error){entry={filename:String(file?.name||''),pageCount:null,error:error.message||'Unreadable PDF.'};}
    rows.push(entry);onResult(entry,rows.length);
  }
  return rows;
}
