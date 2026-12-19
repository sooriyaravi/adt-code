// Download only the saved report returned by the existing authenticated API.
export const downloadReport = ({filename,contentType,base64}) => {
  if(!filename||!contentType||!base64) throw new Error('The server did not return a report file.');
  const binary=window.atob(base64);
  const bytes=Uint8Array.from(binary,c=>c.charCodeAt(0));
  const url=URL.createObjectURL(new Blob([bytes],{type:contentType}));
  const link=document.createElement('a');
  link.href=url;link.download=filename;
  document.body.appendChild(link);
  try {link.click();} finally {link.remove();setTimeout(()=>URL.revokeObjectURL(url),1000);}
};

