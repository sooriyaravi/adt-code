// Keep existing plain text notes unchanged. Rich notes are explicitly versioned;
// never interpret unmarked text or arbitrary saved HTML as executable markup.
const PREFIX = 'ADT-RICH-NOTE:1\n';
const TAGS = new Set(['B','STRONG','I','EM','U','S','STRIKE','DEL','BR','DIV','P','UL','OL','LI','SPAN','FONT']);
const COLORS = /^(?:#[0-9a-f]{3}(?:[0-9a-f]{3})?|rgb\(\s*\d{1,3}\s*,\s*\d{1,3}\s*,\s*\d{1,3}\s*\)|black|red|blue|green|yellow|transparent)$/i;
export function cleanNoteMarkup(html) {
  const template=document.createElement('template');
  template.innerHTML=html;
  const output=document.createElement('div');
  function copy(node,parent) {
    if(node.nodeType===3){parent.appendChild(document.createTextNode(node.textContent));return;}
    if(node.nodeType!==1)return;
    const tag=node.tagName.toUpperCase();
    if(['SCRIPT','STYLE','IFRAME','OBJECT','EMBED','SVG','MATH','TEMPLATE','NOSCRIPT'].includes(tag))return;
    const allowed=TAGS.has(tag);
    const target=allowed?document.createElement(tag==='FONT'?'span':tag.toLowerCase()):parent;
    if(allowed){
      const color=node.style?.color||node.getAttribute('color');
      const background=node.style?.backgroundColor;
      if(color&&COLORS.test(color))target.style.color=color;
      if(background&&COLORS.test(background))target.style.backgroundColor=background;
      if(/^(bold|[6-9]00)$/.test(node.style?.fontWeight||''))target.style.fontWeight='bold';
      if(node.style?.fontStyle==='italic')target.style.fontStyle='italic';
      const decoration=(node.style?.textDecorationLine||node.style?.textDecoration||'').split(/\s+/).filter(x=>x==='underline'||x==='line-through');
      if(decoration.length)target.style.textDecorationLine=decoration.join(' ');
      parent.appendChild(target);
    }
    node.childNodes.forEach(child=>copy(child,target));
  }
  template.content.childNodes.forEach(node=>copy(node,output));
  return output.innerHTML;
}
export function loadNoteEditor(editor,value) {
  if(value.startsWith(PREFIX))editor.innerHTML=cleanNoteMarkup(value.slice(PREFIX.length));
  else editor.textContent=value;
}
export function serializeNoteEditor(editor) {
  const text=editor.innerText||'';
  if(!text.trim())return '';
  const markup=cleanNoteMarkup(editor.innerHTML);
  // Preserve plain text storage for notes with only line breaks / paragraphs.
  return /<(?:b|strong|i|em|u|s|strike|del|ul|ol|li)\b|\sstyle=/.test(markup)?PREFIX+markup:text;
}
