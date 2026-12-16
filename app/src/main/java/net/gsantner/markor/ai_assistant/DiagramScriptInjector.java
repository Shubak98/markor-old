package net.gsantner.markor.ai_assistant;

public final class DiagramScriptInjector {
    private static final String SCRIPT = joinLines(new String[]{
            "(function(){",
            "if(window.__markorDiagramPipeline)return;window.__markorDiagramPipeline=true;",
            "var protectedSelector='#markor-annot-layer,.katex,mjx-container,.mermaid,.markor-auto-svg,.markor-tikz-render,.markor-diagram-fallback,.control-menu,#style-switcher';",
            "var serial=0,timer=0;",
            "var style=document.createElement('style');style.textContent=",
            "\".markor-auto-svg{display:block;width:100%;max-width:100%;margin:12px auto;overflow-x:auto;}\"+",
            "\".markor-auto-svg>svg{display:block;width:auto;height:auto;max-width:100%;}\"+",
            "\".markor-tikz-render{display:block;max-width:100%;margin:12px auto;overflow-x:auto;\"+",
            "\"break-inside:avoid;page-break-inside:avoid;background:#fff;color:#111;padding:10px;border-radius:8px;}\"+",
            "\".markor-tikz-render svg{display:block;width:auto;max-width:100%;height:auto;margin:0 auto;}\"+",
            "\".markor-tikz-render .markor-diagram-error{font:12px sans-serif;padding:6px;border:1px solid #b44;border-radius:5px;}\"+",
            "\".markor-tikz-render .markor-diagram-error summary{cursor:pointer;}\"+",
            "\".markor-tikz-render pre{white-space:pre-wrap;overflow-wrap:anywhere;}\"+",
            "\"@media print{.markor-auto-svg,.markor-tikz-render{background:transparent!important;color:inherit!important;\"+",
            "\"break-inside:avoid!important;page-break-inside:avoid!important;padding:0!important;}\"+",
            "\".markor-tikz-render svg{max-width:100%!important;height:auto!important;}}\";",
            "document.head.appendChild(style);",
            "function protectedNode(node){return !node||node.nodeType!==1||node.matches(protectedSelector)||!!node.closest(protectedSelector);}",
            "function decode(value){var t=document.createElement('textarea');t.innerHTML=value||'';return (t.value||'').replace(/[“”]/g,'\"').replace(/[‘’]/g,\"'\");}",
            "function normalizeSvg(markup){",
            "markup=decode(markup).replace(/<br\\s*\\/?\\s*>/gi,'\\n')",
            ".replace(/<a\\b[^>]*>([\\s\\S]*?)<\\/a\\s*>/gi,'$1')",
            ".replace(/\\[(https?:\\/\\/[^\\]\\s]+)\\]\\((https?:\\/\\/[^)]+)\\)/gi,'$2');",
            "var parsed=new DOMParser().parseFromString(markup,'image/svg+xml'),svg=parsed.documentElement;",
            "if(!svg||svg.localName.toLowerCase()!=='svg'||parsed.querySelector('parsererror')){",
            "parsed=new DOMParser().parseFromString(markup,'text/html');svg=parsed.querySelector('svg');}",
            "if(!svg)return null;",
            "svg.setAttribute('xmlns','http://www.w3.org/2000/svg');",
            "if(!svg.hasAttribute('viewBox')){var w=parseFloat(svg.getAttribute('width')),h=parseFloat(svg.getAttribute('height'));",
            "if(w>0&&h>0)svg.setAttribute('viewBox','0 0 '+w+' '+h);}",
            "var all=[svg].concat(Array.from(svg.querySelectorAll('*')));",
            "all.forEach(function(el){if(el.localName.toLowerCase()==='script'){el.remove();return;}",
            "Array.from(el.attributes||[]).forEach(function(a){if(/^on/i.test(a.name))el.removeAttribute(a.name);",
            "else if(a.value){el.setAttribute(a.name,a.value.replace(/[“”]/g,'\"').replace(/[‘’]/g,\"'\").replace(/[–—]/g,'-'));}});});",
            "return document.importNode(svg,true);}",
            "function wrapSvg(svg){var box=document.createElement('div');box.className='markor-auto-svg';",
            "box.dataset.markorSvgDone='true';box.appendChild(svg);return box;}",
            "function repairSvgElements(){Array.from(document.querySelectorAll('svg')).forEach(function(svg){",
            "if(protectedNode(svg)||svg.id==='markor-annot-layer'||(svg.parentElement&&svg.parentElement.closest('svg')))return;",
            "var clean=normalizeSvg(svg.outerHTML);if(clean&&svg.parentNode)svg.parentNode.replaceChild(wrapSvg(clean),svg);});}",
            "function flatten(root,texSource){var text='',segments=[];function addNode(node){",
            "if(node.nodeType===3){var value=node.nodeValue||'',start=text.length;text+=value;if(value)segments.push({node:node,start:start,end:text.length});return;}",
            "if(node.nodeType!==1)return;",
            "if(node.matches('.katex')){if(texSource){var annotation=node.querySelector('annotation[encoding=\"application/x-tex\"]');",
            "if(annotation)text+=annotation.textContent||'';}return;}",
            "if(protectedNode(node)||/^(SCRIPT|STYLE)$/.test(node.tagName))return;",
            "if(node.tagName==='BR'){text+='\\n';return;}",
            "var block=texSource&&/^(P|DIV|BLOCKQUOTE|PRE|LI|SECTION|ARTICLE)$/.test(node.tagName);",
            "if(block&&text&&!/\\n$/.test(text))text+='\\n';Array.from(node.childNodes).forEach(addNode);",
            "if(block&&text&&!/\\n$/.test(text))text+='\\n';}",
            "Array.from(root.childNodes).forEach(addNode);return {text:text,segments:segments};}",
            "function nodeAt(segments,offset,end){for(var i=0;i<segments.length;i++){var s=segments[i];",
            "if(offset>=s.start&&(offset<s.end||(end&&offset===s.end)))return {node:s.node,offset:offset-s.start};}return null;}",
            "function replaceRange(root,flat,start,end,replacement){var a=nodeAt(flat.segments,start,false),b=nodeAt(flat.segments,end,true);",
            "if(!a||!b||!a.node.parentNode||!b.node.parentNode)return false;",
            "var range=document.createRange();range.setStart(a.node,a.offset);range.setEnd(b.node,b.offset);",
            "range.deleteContents();range.insertNode(replacement);return true;}",
            "function extractSvg(source){var start=source.search(/<svg\\b/i);if(start<0)return null;",
            "var tags=/<\\/?svg\\b[^>]*>/ig,depth=0,end=-1,m;tags.lastIndex=start;",
            "while((m=tags.exec(source))){if(/^<\\//.test(m[0]))depth--;else depth++;",
            "if(depth===0){end=tags.lastIndex;break;}}",
            "return end>start?{start:start,end:end,source:source.slice(start,end)}:null;}",
            "function scanSvgText(){var roots=Array.from(document.querySelectorAll('body,body *'));",
            "roots.forEach(function(root){if(protectedNode(root))return;",
            "for(var tries=0;tries<8;tries++){var flat=flatten(root,false),found=extractSvg(flat.text);if(!found)break;",
            "var svg=normalizeSvg(found.source);if(!svg)break;",
            "if(!replaceRange(root,flat,found.start,found.end,wrapSvg(svg)))break;}});}",
            "function tikzMatch(value){var match=/\\\\begin\\s*\\{tikzpicture\\}[\\s\\S]*?\\\\end\\s*\\{tikzpicture\\}/i.exec(value);",
            "if(!match)return null;var source=decode(match[0]).replace(/<br\\s*\\/?\\s*>/gi,'\\n')",
            ".replace(/<\\/?script\\b[^>]*>/gi,'').replace(/[–—]>/g,'-->').replace(/[–—]/g,'-');",
            "return {start:match.index,end:match.index+match[0].length,source:source};}",
            "window.__markorOnTikzResult=function(id,svgMarkup,error){var box=document.querySelector('[data-markor-tikz-id=\"'+id+'\"]');",
            "if(!box)return;if(error){var details=document.createElement('details');details.className='markor-diagram-error';",
            "var summary=document.createElement('summary');summary.textContent='TikZ rendering failed: '+error;",
            "var retry=document.createElement('button');retry.type='button';retry.textContent='Retry';",
            "retry.onclick=function(){requestTikz(box,box.dataset.markorTikzSource||'');};",
            "var pre=document.createElement('pre');pre.textContent=box.dataset.markorTikzSource||'';",
            "details.append(summary,retry,pre);box.replaceChildren(details);return;}",
            "var svg=normalizeSvg(svgMarkup);if(!svg){window.__markorOnTikzResult(id,null,'Renderer returned invalid SVG');return;}",
            "svg.style.width='auto';svg.style.maxWidth='100%';svg.style.height='auto';svg.style.margin='0 auto';svg.style.display='block';",
            "box.replaceChildren(svg);window.dispatchEvent(new Event('resize'));};",
            "function requestTikz(box,source){var id='md-'+Date.now()+'-'+(++serial);box.dataset.markorTikzId=id;",
            "box.dataset.markorTikzSource=source;box.dataset.markorTikzDone='true';",
            "box.textContent='Rendering TikZ diagram...';try{window.MarkorDiagramBridge.renderTikzAsync(id,source);}",
            "catch(e){window.__markorOnTikzResult(id,null,String(e&&e.message||e));}}",
            "function tikzPlaceholder(source){var box=document.createElement('div');box.className='markor-tikz-render';",
            "box.dataset.markorTikzDone='true';requestTikz(box,source);return box;}",
            "function renderScriptTikz(){Array.from(document.querySelectorAll('script[type=\"text/tikz\"]')).forEach(function(el){",
            "if(protectedNode(el))return;var source=el.textContent||'',box=tikzPlaceholder(source);el.parentNode.replaceChild(box,el);});}",
            "function renderFencedTikz(){Array.from(document.querySelectorAll('pre code.language-tikz,pre code.language-latex,pre.language-tikz,pre.language-latex')).forEach(function(el){",
            "if(protectedNode(el)||el.dataset.markorTikzDone==='true')return;var source=el.textContent||'';",
            "if(!/\\\\begin\\s*\\{tikzpicture\\}/i.test(source))return;",
            "var box=tikzPlaceholder(source);el.dataset.markorTikzDone='true';el.replaceChildren(box);});}",
            "function scanTikzText(){var roots=Array.from(document.querySelectorAll('body,body *'));",
            "roots.forEach(function(root){if(protectedNode(root))return;",
            "for(var tries=0;tries<6;tries++){var flat=flatten(root,true),found=tikzMatch(flat.text);if(!found)break;",
            "var box=tikzPlaceholder(found.source);if(!replaceRange(root,flat,found.start,found.end,box))break;}});}",
            "function run(){if(!document.body)return;repairSvgElements();scanSvgText();renderScriptTikz();renderFencedTikz();scanTikzText();}",
            "function schedule(){clearTimeout(timer);timer=setTimeout(run,100);}",
            "if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',run,{once:true});else run();",
            "if(window.MutationObserver){var observer=new MutationObserver(function(records){",
            "if(records.some(function(r){return r.type==='characterData'||Array.from(r.addedNodes).some(function(n){",
            "return n.nodeType===1&&!protectedNode(n);});}))schedule();});",
            "observer.observe(document.body,{childList:true,characterData:true,subtree:true});}",
            "})();"
    });

    private DiagramScriptInjector() {
    }

    private static String joinLines(final String[] lines) {
        final StringBuilder script = new StringBuilder();
        for (final String line : lines) {
            if (script.length() > 0) {
                script.append('\n');
            }
            script.append(line);
        }
        return script.toString();
    }

    public static String getScript() {
        return SCRIPT;
    }
}
