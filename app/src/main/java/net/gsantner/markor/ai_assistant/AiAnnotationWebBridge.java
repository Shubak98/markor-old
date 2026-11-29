package net.gsantner.markor.ai_assistant;

import android.os.Build;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public final class AiAnnotationWebBridge {
    private static final String LOG_TAG = "AiAnnotationBridge";
    private static final int MAX_PENDING_JSON_CHARS = 16 * 1024 * 1024;
    private static final ScheduledExecutorService SAVE_EXECUTOR =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                final Thread thread = new Thread(runnable, "markor-annotation-save");
                thread.setDaemon(true);
                return thread;
            });
    private static final String INJECTOR_SCRIPT = joinLines(new String[]{
            "(function(){",
            "if(window.__markorAnnotLoaded)return;",
            "window.__markorAnnotLoaded=true;",
            "let toolboxEnabled=false;",
            "try{toolboxEnabled=window.MarkorAnnotBridge.isToolboxEnabled();}",
            "catch(error){console.error('Markor annotation setting unavailable',error);}",
            "const NS='http://www.w3.org/2000/svg';",
            "const state={items:[],tool:'scroll',color:'#E53935',size:0.003,opacity:1,",
            "width:1,height:1,viewHeight:1000,current:null,preview:null,showInk:true,",
            "printInk:true,canSave:false,toolboxEnabled:toolboxEnabled,multiTouch:false,eraseCheckpoint:false,",
            "undo:[],redo:[],colors:['#E53935','#FFD700','#77DD77','#4FACFE','#FFFFFF','#000000'],",
            "opacities:[0.2,0.35,0.5],opacityIndex:1};",
            "const style=document.createElement('style');",
            "style.textContent=`",
            "#markor-annot-toolbar{position:fixed;top:8px;left:8px;right:64px;z-index:10001;",
            "display:flex;align-items:center;gap:6px;max-width:calc(100vw - 80px);",
            "padding:5px;background:rgba(13,13,16,.96);border:1px solid #E53935;",
            "border-radius:20px;color:#f4f4f6;font:12px system-ui,sans-serif;",
            "box-shadow:0 4px 14px #0008;}",
            "#markor-annot-toolbar.collapsed .annot-tools{display:none;}",
            "#markor-annot-toolbar .annot-toggle,#markor-annot-toolbar button{",
            "flex:0 0 auto;min-height:32px;padding:4px 9px;border:1px solid #3a2026;",
            "border-radius:16px;background:#1b1b22;color:#f4f4f6;font:12px system-ui,sans-serif;",
            "white-space:nowrap;}",
            "#markor-annot-toolbar .annot-toggle{min-width:34px;background:#2e161b;",
            "border-color:#E53935;font-size:16px;}",
            "#markor-annot-toolbar button.active{background:#E53935;border-color:#E53935;color:#fff;}",
            "#markor-annot-toolbar button.annot-swatch.active{outline:2px solid #fff;",
            "background:var(--swatch);}",
            "#markor-annot-toolbar .annot-tools{display:flex;align-items:center;gap:5px;",
            "min-width:0;overflow-x:auto;overscroll-behavior:contain;scrollbar-width:none;}",
            "#markor-annot-toolbar .annot-tools::-webkit-scrollbar{display:none;}",
            "#markor-annot-toolbar .annot-divider{height:22px;border-left:1px solid #3a2026;}",
            "#markor-annot-toolbar button.annot-swatch{width:24px;min-width:24px;height:24px;",
            "min-height:24px;padding:0;border-radius:50%;background:var(--swatch);}",
            "#markor-annot-toolbar .annot-status{max-width:120px;overflow:hidden;text-overflow:ellipsis;",
            "color:#ff8a8a;font-size:10px;white-space:nowrap;}",
            "#markor-annot-layer{position:absolute;top:0;left:0;width:100%;height:100%;",
            "z-index:900;overflow:visible;pointer-events:none;}",
            "#markor-annot-layer .annot-highlighter{mix-blend-mode:screen;}",
            "body.hide-annotations-print #markor-annot-layer{display:none!important;}",
            "@media print{#markor-annot-toolbar{display:none!important;}",
            "#markor-annot-layer{display:block!important;}",
            "body.hide-annotations-print #markor-annot-layer{display:none!important;}}",
            "`;",
            "document.head.appendChild(style);",
            "document.body.style.position=document.body.style.position||'relative';",
            "const layer=document.createElementNS(NS,'svg');",
            "layer.setAttribute('id','markor-annot-layer');",
            "layer.setAttribute('aria-label','Vector annotations');",
            "document.body.appendChild(layer);",
            "let toolbar=null,tools=null,status=null,toggle=null;",
            "if(state.toolboxEnabled){",
            "toolbar=document.createElement('div');",
            "toolbar.id='markor-annot-toolbar';",
            "toolbar.className='collapsed';",
            "toolbar.innerHTML=`<button class='annot-toggle' data-action='collapse' aria-label='Expand annotation toolbox'>✏</button>",
            "<div class='annot-tools'>",
            "<button data-tool='scroll'>✋ Scroll</button><button data-tool='pen'>✏ Pen</button>",
            "<button data-tool='highlighter'>🖍 Highlighter</button>",
            "<button data-tool='line'>╱ Line</button><button data-tool='arrow'>→ Arrow</button>",
            "<button data-tool='rect'>□ Rect</button><button data-tool='ellipse'>○ Ellipse</button>",
            "<button data-tool='text'>T Text</button><button data-tool='eraser'>⌫ Eraser</button>",
            "<span class='annot-divider'></span>",
            "<button class='annot-swatch' data-action='color' data-color='#E53935' style='--swatch:#E53935' aria-label='Crimson'></button>",
            "<button class='annot-swatch' data-action='color' data-color='#FFD700' style='--swatch:#FFD700' aria-label='Gold'></button>",
            "<button class='annot-swatch' data-action='color' data-color='#77DD77' style='--swatch:#77DD77' aria-label='Mint'></button>",
            "<button class='annot-swatch' data-action='color' data-color='#4FACFE' style='--swatch:#4FACFE' aria-label='Cyan'></button>",
            "<button class='annot-swatch' data-action='color' data-color='#FFFFFF' style='--swatch:#FFFFFF' aria-label='White'></button>",
            "<button class='annot-swatch' data-action='color' data-color='#000000' style='--swatch:#000000' aria-label='Black'></button>",
            "<span class='annot-divider'></span>",
            "<button data-action='size' data-size='0.0015'>Thin</button>",
            "<button data-action='size' data-size='0.003'>Medium</button>",
            "<button data-action='size' data-size='0.006'>Thick</button>",
            "<button data-action='opacity'>Opacity</button>",
            "<button data-action='undo'>↶</button><button data-action='redo'>↷</button>",
            "<button data-action='visibility'>👁 Ink: ON</button>",
            "<button data-action='print'>🖨 Print Ink: ON</button>",
            "<button data-action='clear'>🗑 Clear All</button>",
            "<span class='annot-status' aria-live='polite'></span></div>`;",
            "document.body.appendChild(toolbar);",
            "tools=toolbar.querySelector('.annot-tools');",
            "status=toolbar.querySelector('.annot-status');",
            "toggle=toolbar.querySelector('.annot-toggle');",
            "}",
            "function setStatus(message){if(status)status.textContent=message||'';}",
            "function svgElement(name){return document.createElementNS(NS,name);}",
            "function setAttrs(node,attrs){Object.keys(attrs).forEach(key=>node.setAttribute(key,String(attrs[key])));}",
            "function snapshot(){return JSON.parse(JSON.stringify(state.items));}",
            "function checkpoint(){state.undo.push(snapshot());if(state.undo.length>100)state.undo.shift();state.redo=[];}",
            "function coordinates(point){return [point[0]*1000,point[1]*state.viewHeight];}",
            "function smoothPath(points){",
            "const p=points.map(coordinates);if(p.length===1)return `M ${p[0][0]} ${p[0][1]}`;",
            "let d=`M ${p[0][0]} ${p[0][1]}`;",
            "for(let i=1;i<p.length-1;i++){const mx=(p[i][0]+p[i+1][0])/2;",
            "const my=(p[i][1]+p[i+1][1])/2;d+=` Q ${p[i][0]} ${p[i][1]} ${mx} ${my}`;}",
            "d+=` Q ${p[p.length-2][0]} ${p[p.length-2][1]} ${p[p.length-1][0]} ${p[p.length-1][1]}`;",
            "return d;}",
            "function drawItem(item,parent){",
            "const p=item.points.map(coordinates);const width=Math.max(1,item.strokeWidth*1000);",
            "const opacity=Math.max(0,Math.min(1,item.opacity));const color=item.color;",
            "if((item.type==='pen'||item.type==='highlighter')&&p.length===1){",
            "const dot=svgElement('circle');setAttrs(dot,{cx:p[0][0],cy:p[0][1],r:width/2,fill:color,opacity:opacity});",
            "if(item.type==='highlighter')dot.setAttribute('class','annot-highlighter');parent.appendChild(dot);return;}",
            "let node;",
            "if(item.type==='pen'||item.type==='highlighter'){",
            "node=svgElement('path');setAttrs(node,{d:smoothPath(item.points),fill:'none',stroke:color,",
            " 'stroke-width':width,'stroke-linecap':'round','stroke-linejoin':'round',opacity:opacity});",
            "if(item.type==='highlighter')node.setAttribute('class','annot-highlighter');",
            "}else if(item.type==='line'||item.type==='arrow'){",
            "node=svgElement('line');setAttrs(node,{x1:p[0][0],y1:p[0][1],x2:p[1][0],y2:p[1][1],",
            "stroke:color,'stroke-width':width,'stroke-linecap':'round',opacity:opacity});",
            "if(item.type==='arrow'){",
            "const angle=Math.atan2(p[1][1]-p[0][1],p[1][0]-p[0][0]);",
            "const size=Math.max(width*4,14);const bx=p[1][0]-Math.cos(angle)*size;",
            "const by=p[1][1]-Math.sin(angle)*size;const wing=size*0.55;",
            "const x1=bx+Math.sin(angle)*wing,y1=by-Math.cos(angle)*wing;",
            "const x2=bx-Math.sin(angle)*wing,y2=by+Math.cos(angle)*wing;",
            "const head=svgElement('path');setAttrs(head,{d:`M ${p[1][0]} ${p[1][1]} L ${x1} ${y1} L ${x2} ${y2} Z`,fill:color,opacity:opacity});parent.appendChild(node);parent.appendChild(head);return;}",
            "}else if(item.type==='rect'){",
            "node=svgElement('rect');setAttrs(node,{x:Math.min(p[0][0],p[1][0]),y:Math.min(p[0][1],p[1][1]),",
            "width:Math.abs(p[1][0]-p[0][0]),height:Math.abs(p[1][1]-p[0][1]),fill:'none',",
            "stroke:color,'stroke-width':width,opacity:opacity});",
            "}else if(item.type==='ellipse'){",
            "node=svgElement('ellipse');setAttrs(node,{cx:(p[0][0]+p[1][0])/2,cy:(p[0][1]+p[1][1])/2,",
            "rx:Math.abs(p[1][0]-p[0][0])/2,ry:Math.abs(p[1][1]-p[0][1])/2,fill:'none',",
            "stroke:color,'stroke-width':width,opacity:opacity});",
            "}else if(item.type==='text'){",
            "node=svgElement('text');setAttrs(node,{x:p[0][0],y:p[0][1],fill:color,",
            "'font-size':Math.max(10,item.fontSize*1000),opacity:opacity});",
            "node.setAttribute('font-family','system-ui,sans-serif');",
            "String(item.text).split('\\n').forEach((line,index)=>{const span=svgElement('tspan');",
            "span.setAttribute('x',String(p[0][0]));if(index)span.setAttribute('dy',String(item.fontSize*1200));",
            "span.textContent=line;node.appendChild(span);});",
            "}else{return;}",
            "parent.appendChild(node);",
            "}",
            "function requiresTwoPoints(type){return type==='line'||type==='arrow'||type==='rect'||type==='ellipse';}",
            "function render(){",
            "while(layer.firstChild)layer.removeChild(layer.firstChild);",
            "state.items.forEach(item=>drawItem(item,layer));if(state.preview)drawItem(state.preview,layer);",
            "layer.style.display=state.showInk?'':'none';",
            "}",
            "function measure(){",
            "const root=document.documentElement;const body=document.body;",
            "state.width=Math.max(root.scrollWidth,body.scrollWidth,window.innerWidth,1);",
            "state.height=Math.max(root.scrollHeight,body.scrollHeight,window.innerHeight,1);",
            "state.viewHeight=1000*state.height/state.width;",
            "layer.setAttribute('viewBox',`0 0 1000 ${state.viewHeight}`);",
            "layer.style.width=`${state.width}px`;layer.style.height=`${state.height}px`;render();",
            "}",
            "function updateControls(){",
            "if(toolbar){",
            "toolbar.querySelectorAll('[data-tool]').forEach(button=>button.classList.toggle('active',button.dataset.tool===state.tool));",
            "toolbar.querySelectorAll('[data-color]').forEach(button=>button.classList.toggle('active',button.dataset.color===state.color));",
            "toolbar.querySelectorAll('[data-size]').forEach(button=>button.classList.toggle('active',Number(button.dataset.size)===state.size));",
            "tools.querySelector('[data-action=visibility]').textContent=`👁 Ink: ${state.showInk?'ON':'OFF'}`;",
            "tools.querySelector('[data-action=print]').textContent=`🖨 Print Ink: ${state.printInk?'ON':'OFF'}`;",
            "tools.querySelector('[data-action=opacity]').textContent=`Opacity ${Math.round(state.opacities[state.opacityIndex]*100)}%`;",
            "}",
            "layer.style.pointerEvents=!state.toolboxEnabled||state.tool==='scroll'?'none':'auto';",
            "layer.style.touchAction=!state.toolboxEnabled||state.tool==='scroll'?'auto':'pan-x pan-y pinch-zoom';",
            "}",
            "function persist(){",
            "if(!state.canSave){setStatus('Annotations could not be loaded');return;}",
            "const json=JSON.stringify({version:1,baseWidth:state.width,baseHeight:state.height,items:state.items});",
            "try{window.MarkorAnnotBridge.saveAnnotations(json);setStatus('');}",
            "catch(error){setStatus('Save failed');console.error('Markor annotations save failed',error);}",
            "}",
            "function freshItem(type,points){return {id:`${Date.now()}-${Math.random().toString(36).slice(2)}`,",
            "type:type,color:state.color,strokeWidth:type==='highlighter'?0.018:state.size,",
            "opacity:type==='highlighter'?state.opacities[state.opacityIndex]:1,points:points};}",
            "function normalizedPoint(event){",
            "const rect=layer.getBoundingClientRect();",
            "const x=(event.clientX-rect.left)*(state.width/Math.max(rect.width,1));",
            "const y=(event.clientY-rect.top)*(state.height/Math.max(rect.height,1));",
            "return [Math.max(0,Math.min(1,x/state.width)),Math.max(0,Math.min(1,y/state.height))];",
            "}",
            "function distance(a,b){const dx=a[0]-b[0],dy=(a[1]-b[1])*state.height/state.width;return Math.hypot(dx,dy)*state.width;}",
            "function segmentDistance(p,a,b){",
            "const px=p[0]*state.width,py=p[1]*state.height;const ax=a[0]*state.width,ay=a[1]*state.height;",
            "const bx=b[0]*state.width,by=b[1]*state.height;const dx=bx-ax,dy=by-ay;",
            "const length=dx*dx+dy*dy;const t=length?Math.max(0,Math.min(1,((px-ax)*dx+(py-ay)*dy)/length)):0;",
            "return Math.hypot(px-(ax+t*dx),py-(ay+t*dy));",
            "}",
            "function hitItem(item,p){",
            "const pts=item.points;const tolerance=Math.max(10,item.strokeWidth*state.width*2);",
            "if(item.type==='text'){const x=p[0]*state.width,y=p[1]*state.height;",
            "const x0=pts[0][0]*state.width,y0=pts[0][1]*state.height;",
            "return x>=x0-tolerance&&x<=x0+String(item.text).length*item.fontSize*state.width*0.75+tolerance&&",
            "y>=y0-item.fontSize*state.width-tolerance&&y<=y0+tolerance;}",
            "if(item.type==='rect'||item.type==='ellipse'){",
            "const x=p[0],y=p[1],x0=Math.min(pts[0][0],pts[1][0]),x1=Math.max(pts[0][0],pts[1][0]);",
            "const y0=Math.min(pts[0][1],pts[1][1]),y1=Math.max(pts[0][1],pts[1][1]);",
            "const inside=x>=x0&&x<=x1&&y>=y0&&y<=y1;",
            "if(item.type==='ellipse'){",
            "const rx=(x1-x0)*state.width/2,ry=(y1-y0)*state.height/2;",
            "if(!rx||!ry)return segmentDistance(p,pts[0],pts[1])<tolerance;",
            "const nx=(x*state.width-(x0+x1)*state.width/2)/rx;",
            "const ny=(y*state.height-(y0+y1)*state.height/2)/ry;",
            "return Math.abs(Math.sqrt(nx*nx+ny*ny)-1)*Math.min(rx,ry)<tolerance;}",
            "if(inside)return true;const corners=[[x0,y0],[x1,y0],[x1,y1],[x0,y1],[x0,y0]];",
            "for(let i=1;i<corners.length;i++)if(segmentDistance(p,corners[i-1],corners[i])<tolerance)return true;",
            "return false;}",
            "for(let i=0;i<pts.length;i++){if(distance(p,pts[i])<tolerance)return true;",
            "if(i&&segmentDistance(p,pts[i-1],pts[i])<tolerance)return true;}",
            "return false;",
            "}",
            "function eraseAt(point){",
            "for(let index=state.items.length-1;index>=0;index--){if(hitItem(state.items[index],point)){",
            "if(!state.eraseCheckpoint){checkpoint();state.eraseCheckpoint=true;}",
            "state.items.splice(index,1);render();persist();return;}}",
            "}",
            "function addText(point){",
            "for(let index=state.items.length-1;index>=0;index--){",
            "const existing=state.items[index];if(existing.type==='text'&&hitItem(existing,point)){",
            "const edited=window.prompt('Edit annotation text',existing.text);",
            "if(edited===null||!edited.trim()||edited===existing.text)return;",
            "checkpoint();existing.text=edited;render();persist();return;}}",
            "const value=window.prompt('Annotation text');if(value===null||!value.trim())return;",
            "checkpoint();const item=freshItem('text',[point]);item.text=value;item.fontSize=0.024;",
            "state.items.push(item);render();persist();",
            "}",
            "function begin(point,event){",
            "if(!state.canSave){setStatus('Annotations could not be loaded');return;}",
            "if(state.tool==='eraser'){state.eraseCheckpoint=false;eraseAt(point);return;}",
            "if(state.tool==='text'){addText(point);return;}",
            "state.current={type:state.tool,points:[point],pointerId:event&&event.pointerId};",
            "state.preview=freshItem(state.tool,state.current.points);render();",
            "}",
            "function move(point,event){",
            "if(state.tool==='eraser'){eraseAt(point);return;}",
            "if(!state.current)return;",
            "if(event&&state.current.pointerId!==undefined&&event.pointerId!==state.current.pointerId)return;",
            "const points=state.current.points;const last=points[points.length-1];",
            "if(state.current.type==='pen'||state.current.type==='highlighter'){",
            "if(distance(last,point)>1)points.push(point);",
            "}else if(points.length===1)points.push(point);else points[1]=point;",
            "state.preview=freshItem(state.current.type,points);render();",
            "}",
            "function finish(){",
            "if(state.current&&state.current.points.length&&",
            "(!requiresTwoPoints(state.current.type)||state.current.points.length===2)){checkpoint();",
            "state.items.push(freshItem(state.current.type,state.current.points));persist();}",
            "state.current=null;state.preview=null;state.eraseCheckpoint=false;render();",
            "}",
            "function cancelGesture(){state.current=null;state.preview=null;render();}",
            "function undo(){if(!state.undo.length)return;state.redo.push(snapshot());state.items=state.undo.pop();render();persist();}",
            "function redo(){if(!state.redo.length)return;state.undo.push(snapshot());state.items=state.redo.pop();render();persist();}",
            "if(toolbar)toolbar.addEventListener('click',event=>{",
            "const button=event.target.closest('button');if(!button)return;",
            "if(button.dataset.action==='collapse'){toolbar.classList.toggle('collapsed');",
            "toggle.textContent=toolbar.classList.contains('collapsed')?'✏':'×';return;}",
            "if(button.dataset.tool){state.tool=button.dataset.tool;updateControls();return;}",
            "if(button.dataset.action==='color'){state.color=button.dataset.color;updateControls();return;}",
            "if(button.dataset.action==='size'){state.size=Number(button.dataset.size);updateControls();return;}",
            "if(button.dataset.action==='opacity'){state.opacityIndex=(state.opacityIndex+1)%state.opacities.length;",
            "button.textContent=`Opacity ${Math.round(state.opacities[state.opacityIndex]*100)}%`;return;}",
            "if(button.dataset.action==='undo'){undo();return;}if(button.dataset.action==='redo'){redo();return;}",
            "if(button.dataset.action==='visibility'){state.showInk=!state.showInk;updateControls();render();return;}",
            "if(button.dataset.action==='print'){state.printInk=!state.printInk;",
            "document.body.classList.toggle('hide-annotations-print',!state.printInk);",
            "try{localStorage.setItem('markor-annotations-print',state.printInk?'on':'off');}catch(error){setStatus('Print setting unavailable');}",
            "updateControls();return;}",
            "if(button.dataset.action==='clear'&&window.confirm('Clear all annotations for this note?')){",
            "if(state.items.length){checkpoint();state.items=[];render();persist();}}",
            "});",
            "function startPointer(event){",
            "if(!state.toolboxEnabled||event.pointerType==='touch'||state.tool==='scroll'||event.button!==0)return;",
            "event.preventDefault();const point=normalizedPoint(event);",
            "if(state.tool==='eraser'||state.tool==='text'){begin(point,event);return;}",
            "begin(point,event);try{layer.setPointerCapture(event.pointerId);}catch(ignore){}",
            "}",
            "function movePointer(event){",
            "if(!state.toolboxEnabled||event.pointerType==='touch'||state.tool==='scroll')return;",
            "if(state.current||state.tool==='eraser'){event.preventDefault();move(normalizedPoint(event),event);}",
            "}",
            "function endPointer(event){",
            "if(!state.toolboxEnabled||event.pointerType==='touch')return;",
            "if(state.current&&state.current.pointerId===event.pointerId)finish();",
            "if(state.tool==='eraser')state.eraseCheckpoint=false;",
            "}",
            "layer.addEventListener('pointerdown',startPointer);layer.addEventListener('pointermove',movePointer);",
            "layer.addEventListener('pointerup',endPointer);layer.addEventListener('pointercancel',cancelGesture);",
            "layer.addEventListener('touchstart',event=>{",
            "if(!state.toolboxEnabled||state.tool==='scroll')return;if(event.touches.length>=2){state.multiTouch=true;cancelGesture();return;}",
            "if(state.multiTouch)return;const touch=event.changedTouches[0];",
            "begin(normalizedPoint(touch),null);",
            "},{passive:false});",
            "layer.addEventListener('touchmove',event=>{",
            "if(!state.toolboxEnabled)return;",
            "if(event.touches.length>=2){state.multiTouch=true;cancelGesture();return;}",
            "if(state.multiTouch||state.tool==='scroll')return;event.preventDefault();",
            "move(normalizedPoint(event.changedTouches[0]),null);",
            "},{passive:false});",
            "layer.addEventListener('touchend',event=>{",
            "if(!state.toolboxEnabled)return;",
            "if(state.multiTouch){if(event.touches.length===0)state.multiTouch=false;return;}",
            "if(event.touches.length===0){finish();state.eraseCheckpoint=false;}",
            "},{passive:false});",
            "layer.addEventListener('touchcancel',()=>{state.multiTouch=false;cancelGesture();});",
            "let stored;",
            "try{stored=JSON.parse(window.MarkorAnnotBridge.loadAnnotations());",
            "if(stored.error)throw new Error(stored.error);",
            "if(stored.version!==1||!Array.isArray(stored.items))throw new Error('Unsupported annotation data');",
            "state.items=stored.items;state.canSave=state.toolboxEnabled;",
            "}catch(error){state.canSave=false;setStatus('Annotation storage unavailable');",
            "console.error('Markor annotations load failed',error);}",
            "try{state.printInk=localStorage.getItem('markor-annotations-print')!=='off';}catch(ignore){}",
            "document.body.classList.toggle('hide-annotations-print',!state.printInk);",
            "updateControls();measure();window.addEventListener('resize',measure);",
            "window.addEventListener('orientationchange',measure);window.addEventListener('beforeprint',measure);",
            "if(window.ResizeObserver){const observer=new ResizeObserver(measure);observer.observe(document.body);observer.observe(document.documentElement);}",
            "if(document.fonts&&document.fonts.ready)document.fonts.ready.then(measure);",
            "window.setTimeout(measure,100);",
            "})();"
    });

    private static String joinLines(final String[] lines) {
        final StringBuilder script = new StringBuilder();
        for (String line : lines) {
            if (script.length() > 0) {
                script.append('\n');
            }
            script.append(line);
        }
        return script.toString();
    }

    private final File noteFile;
    private final Object saveLock = new Object();
    private ScheduledFuture<?> pendingSave;
    private static volatile boolean toolboxEnabled;

    public AiAnnotationWebBridge(final File noteFile) {
        if (noteFile == null) {
            throw new IllegalArgumentException("A note file is required for annotations.");
        }
        this.noteFile = noteFile;
    }

    static void setToolboxEnabled(final boolean enabled) {
        toolboxEnabled = enabled;
    }

    @JavascriptInterface
    public boolean isToolboxEnabled() {
        return toolboxEnabled;
    }

    @JavascriptInterface
    public String loadAnnotations() {
        try {
            return AiAnnotationStore.loadJson(noteFile);
        } catch (IOException exception) {
            Log.e(LOG_TAG, "Could not load note annotations.", exception);
            throw new IllegalStateException("Could not load note annotations.", exception);
        }
    }

    @JavascriptInterface
    public void saveAnnotations(final String json) {
        if (json == null || json.length() > MAX_PENDING_JSON_CHARS) {
            throw new IllegalArgumentException("Annotation JSON is missing or too large.");
        }
        synchronized (saveLock) {
            if (pendingSave != null) {
                pendingSave.cancel(false);
            }
            pendingSave = SAVE_EXECUTOR.schedule(() -> {
                try {
                    AiAnnotationStore.saveJson(noteFile, json);
                } catch (IOException | IllegalArgumentException exception) {
                    Log.e(LOG_TAG, "Could not save note annotations.", exception);
                }
            }, 400, TimeUnit.MILLISECONDS);
        }
    }

    public void injectInto(final WebView webView) {
        if (webView == null) {
            throw new IllegalArgumentException("A WebView is required to inject annotations.");
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            webView.evaluateJavascript(INJECTOR_SCRIPT, null);
        } else {
            webView.loadUrl("javascript:" + INJECTOR_SCRIPT);
        }
    }
}
