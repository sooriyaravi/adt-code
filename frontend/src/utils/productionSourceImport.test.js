import {parseSourceImport,parseSingleSource,validateSourceEntries,readPdfPageCount,readSelectedPdfs} from './productionSourceImport';

test('reads single-space counts, comma counts, Excel tabs, and filename-only numeric IDs',()=>{
 expect(parseSourceImport('1234567890 25\nChapter One.pdf 40\nchapter02,35\nIndex\t20\n1234567891')).toEqual([
  {filename:'1234567890',pageCount:25},{filename:'Chapter One',pageCount:40},{filename:'chapter02',pageCount:35},{filename:'Index',pageCount:20},{filename:'1234567891',pageCount:null}]);
});
test('preserves ambiguous filenames when quoted or explicitly followed by an empty Excel column',()=>{
 expect(parseSourceImport('"Chapter 02"\nChapter 03\t')).toEqual([{filename:'Chapter 02',pageCount:null},{filename:'Chapter 03',pageCount:null}]);
 expect(parseSingleSource('Chapter 02',25)).toEqual({filename:'Chapter 02',pageCount:25});
 expect(parseSingleSource('Chapter02 25','')).toEqual({filename:'Chapter02',pageCount:25});
});
test('rejects invalid counts and duplicate filenames',()=>{
 for(const s of ['file 0','file -1','file 1.5','file\tword','a.pdf 1\nA 2'])expect(()=>parseSourceImport(s)).toThrow();
 expect(()=>validateSourceEntries([])).toThrow();
});
test('reads local bytes, returns the document count and releases the loading task',async()=>{
 let received,destroyed=0;
 const file={name:'sample.pdf',size:3,arrayBuffer:async()=>Uint8Array.from([1,2,3]).buffer};
 const count=await readPdfPageCount(file,async()=>({getDocument:opts=>{received=opts;return {promise:Promise.resolve({numPages:42}),destroy:async()=>{destroyed++;}};}}));
 expect(count).toBe(42);expect(Array.from(received.data)).toEqual([1,2,3]);expect(destroyed).toBe(1);
});
test('failed and password-protected PDFs remain explicit and release resources',async()=>{
 let destroyed=0;const file={name:'locked.pdf',size:3,arrayBuffer:async()=>new ArrayBuffer(3)};
 await expect(readPdfPageCount(file,async()=>({getDocument:()=>({promise:Promise.reject(Object.assign(new Error(),{name:'PasswordException'})),destroy:async()=>{destroyed++;}})}))).rejects.toThrow('Password-protected PDF');
 expect(destroyed).toBe(1);
 const progress=[];const rows=await readSelectedPdfs([{name:'good.pdf'},{name:'bad.pdf'}],(r,n)=>progress.push(n),async f=>{if(f.name==='bad.pdf')throw new Error('Unreadable');return 9;});
 expect(rows).toEqual([{filename:'good',pageCount:9,detected:true,error:''},{filename:'bad.pdf',pageCount:null,error:'Unreadable'}]);expect(progress).toEqual([1,2]);
});

test('detection provenance survives source validation',()=>{expect(validateSourceEntries([{filename:'auto',pageCount:10,detected:true},{filename:'manual',pageCount:20,detected:false}])).toEqual([{filename:'auto',pageCount:10,detected:true},{filename:'manual',pageCount:20,detected:false}]);});
