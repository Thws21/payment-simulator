import fs from 'node:fs/promises';
import * as pdfjs from './node_modules/pdfjs-dist/legacy/build/pdf.mjs';
const base='D:/Cty/NAPAS SPECIFICATION/Tieng Anh';
const docs=[];
for(const name of (await fs.readdir(base)).filter(n=>/Part (I|II|III)-/.test(n))){
 const doc=await pdfjs.getDocument({data:new Uint8Array(await fs.readFile(base+'/'+name)),useSystemFonts:true}).promise;
 const pages=[];
 for(let i=1;i<=doc.numPages;i++){const p=await doc.getPage(i);pages.push((await p.getTextContent()).items.map(x=>x.str).join(' '));}
 docs.push({name,pages});
}
await fs.writeFile('D:/Cty/tmp/pdf-reader/extracted.json',JSON.stringify(docs));
console.log(docs.map(d=>({name:d.name,pages:d.pages.length})));
