// Printed page labels are retained verbatim; ordinal values are only used for counts.
const romanPairs=[[1000,'M'],[900,'CM'],[500,'D'],[400,'CD'],[100,'C'],[90,'XC'],[50,'L'],[40,'XL'],[10,'X'],[9,'IX'],[5,'V'],[4,'IV'],[1,'I']];
const romanLabel=n=>{let out='';for(const [v,c] of romanPairs){while(n>=v){out+=c;n-=v;}}return out;};
export const pageLabelOptions=value=>{
  const raw=String(value??'').trim();if(!raw||raw.length>48)return [];
  const options=[];
  const add=(sequence,n,format)=>{if(Number.isInteger(n)&&n>=1&&n<=2147483647)options.push({sequence,n,format});};
  let m;
  if((m=raw.match(/^(.*?)(\d+)$/))&&(!m[1]||/^(?:[A-Za-z]+[-_.]?|[A-Za-z0-9]+(?:[-_.][A-Za-z0-9]+)*[-_.])$/.test(m[1]))){
    const prefix=m[1],digits=m[2],n=Number(digits),width=digits.startsWith('0')?digits.length:0;
    add('number:'+prefix,n,x=>prefix+String(x).padStart(width,'0'));return options;
  }
  if(/^(?:[IVXLCDM]+|[ivxlcdm]+)$/.test(raw)){
    const upper=raw.toUpperCase(),values={I:1,V:5,X:10,L:50,C:100,D:500,M:1000};let n=0;
    for(let i=0;i<upper.length;i++)n+=(values[upper[i]]<(values[upper[i+1]]||0)?-1:1)*values[upper[i]];
    if(n<=3999&&n>0&&romanLabel(n)===upper)add('roman:'+(raw===upper?'U':'L'),n,x=>raw===upper?romanLabel(x):romanLabel(x).toLowerCase());
  }
  if((m=raw.match(/^(\d*?)([A-Za-z])$/))){
    const prefix=m[1],letter=m[2],upper=letter===letter.toUpperCase(),base=upper?65:97;
    add('letter:'+prefix+':'+(upper?'U':'L'),letter.charCodeAt(0)-base+1,x=>prefix+String.fromCharCode(base+x-1));
  }
  return options;
};
export const workPagePair=(start,end)=>{
  const a=pageLabelOptions(start),b=pageLabelOptions(end);
  if(!start&&!end)return {a:null,b:null};
  if(!start)return b.length?{a:null,b:b[0]}:null;
  if(!end)return a.length?{a:a[0],b:null}:null;
  for(const x of a)for(const y of b)if(x.sequence===y.sequence)return {a:x,b:y};
  return null;
};

export const countPrintedPages=(start,end)=>{const p=workPagePair(start,end);return p?.a&&p?.b&&p.b.n>=p.a.n?p.b.n-p.a.n+1:null;};
