export function newBulkOperationId() {
  const bytes=new Uint8Array(16);
  window.crypto.getRandomValues(bytes);
  bytes[6]=(bytes[6]&15)|64;
  bytes[8]=(bytes[8]&63)|128;
  const hex=Array.from(bytes,b=>b.toString(16).padStart(2,'0')).join('');
  return `${hex.slice(0,8)}-${hex.slice(8,12)}-${hex.slice(12,16)}-${hex.slice(16,20)}-${hex.slice(20)}`;
}
export const uncertainBulkError = error => error instanceof TypeError || /did not respond|may still finish|invalid response|invalid JSON|empty response|network|failed to fetch|gateway|HTTP 50[234]/i.test(error?.message||'');

// A committed receipt is written in the same transaction as the mutations.
// An unknown receipt is not proof of failure; the caller must refresh before retrying.
export async function runBulkOperation(api,base,path,method,body,operationId=newBulkOperationId()) {
  try {
    const rows=await api(`${base}/${path}?operationId=${operationId}`,method,body);
    if(!Array.isArray(rows))throw new Error('Invalid response from bulk operation.');
    return rows;
  } catch(error) {
    if(!uncertainBulkError(error))throw error;
    try {
      const status=await api(`${base}/bulk-operations/${operationId}`);
      if(status?.status==='COMPLETED') {
        const rows=await api(base);
        if(Array.isArray(rows))return rows;
      }
    } catch(_) { /* original error is more useful */ }
    throw new Error(`${error.message||'Bulk operation could not be verified.'} Operation ID: ${operationId}. Refresh Work Details before retrying.`);
  }
}
