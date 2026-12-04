// Serve the same version of the PDF API and its worker locally. No CDN or PDF upload.
const fs=require('node:fs');
const path=require('node:path');
const root=path.resolve(__dirname,'..');
const source=path.join(root,'node_modules','pdfjs-dist','legacy','build');
const dest=path.join(root,'public','pdfjs');
const files=['pdf.min.mjs','pdf.worker.min.mjs'];
for(const name of files)if(!fs.existsSync(path.join(source,name)))throw new Error('PDF.js is missing. Run npm install before starting or building the frontend.');
fs.mkdirSync(dest,{recursive:true});
for(const name of files)fs.copyFileSync(path.join(source,name),path.join(dest,name));
const license=path.join(root,'node_modules','pdfjs-dist','LICENSE');
if(fs.existsSync(license))fs.copyFileSync(license,path.join(dest,'LICENSE'));
console.log('Local PDF.js runtime prepared.');
