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
            "width:1,height:1,canvasWidth:(document.documentElement.clientWidth>=1000?",
            "Math.round(document.documentElement.clientWidth):1200),",
            "fitScale:1,page:null,spacer:null,writing:false,savedFontSize:null,savedZoomLevel:1,printing:false,",
            "savedScrollRatio:0,pressureEnabled:false,pressureEMA:0.5,stylusOnly:true,",
            "widthObserver:null,resizeFrame:0,renderFrame:0,widthLocked:false,",
            "originX:0,originY:0,current:null,preview:null,showInk:true,",
            "printInk:true,canSave:false,toolboxEnabled:toolboxEnabled,gestureTool:null,pointerErasing:false,",
            "activePointerId:null,activeTool:null,tailErasing:false,eraseCheckpoint:false,",
            "anchorBlocks:[],measureFrame:0,",
            "currentFontSize:16,projectionOrigins:new WeakMap(),",
            "colors:['#E53935','#F5F5F7','#FACC15','#38BDF8','#34D399','#FF9966','#111111'],",
            "opacities:[0.2,0.35,0.5],opacityIndex:1};",
            "const style=document.createElement('style');",
            "style.textContent=`",
            "#markor-annot-toolbar{position:fixed;top:10px;left:10px;z-index:10001;",
            "display:flex;align-items:center;gap:6px;width:max-content;max-width:calc(100vw - 76px);",
            "padding:0;background:transparent;border:0;border-radius:22px;color:#f4f4f6;",
            "font:12px system-ui,sans-serif;box-shadow:none;pointer-events:none;",
            "transition:background .16s ease,padding .16s ease;}",
            "#markor-annot-toolbar,#markor-annot-toolbar *{box-sizing:border-box;}",
            "#markor-annot-toolbar.collapsed{display:block;width:40px;height:40px;pointer-events:none;}",
            "#markor-annot-toolbar:not(.collapsed){padding:5px;background:rgba(13,13,16,.96);",
            "border:1.5px solid #E53935;box-shadow:0 4px 14px #0008;pointer-events:auto;}",
            "#markor-annot-toolbar.collapsed .annot-tools{display:none;}",
            "#markor-annot-toolbar .annot-toggle,#markor-annot-toolbar button{",
            "flex:0 0 auto;min-height:32px;padding:4px 9px;border:1px solid #3a2026;",
            "border-radius:16px;background:#1b1b22;color:#f4f4f6;font:12px system-ui,sans-serif;",
            "white-space:nowrap;pointer-events:auto;}",
            "#markor-annot-toolbar input{width:88px;accent-color:#E53935;pointer-events:auto;}",
            "#markor-annot-toolbar .annot-toggle{position:relative;width:40px;height:40px;min-width:40px;",
            "min-height:40px;padding:0;background:#0D0D10;border:1.5px solid #E53935;",
            "border-radius:50%;font-size:18px;line-height:1;pointer-events:auto;}",
            "#markor-annot-toolbar:not(.collapsed) .annot-toggle{width:32px;height:32px;",
            "min-width:32px;min-height:32px;background:#2e161b;border-width:1px;font-size:16px;}",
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
            "#markor-annot-spacer{position:relative;width:100%;overflow-x:hidden;}",
            "#markor-annot-page{position:relative;box-sizing:border-box;margin:0 auto;}",
            "#markor-annot-page>:first-child:not(.control-menu):not(#style-switcher):not(#markor-annot-layer),",
            "#markor-annot-page>h1:first-of-type{margin-top:0!important;padding-top:0!important;}",
            "#markor-annot-layer{position:absolute;top:0;left:0;width:100%;",
            "z-index:900;overflow:visible;pointer-events:none;}",
            "#markor-annot-layer .annot-highlighter{mix-blend-mode:screen;}",
            "#markor-annot-layer .annot-hover{fill:none;stroke:#E53935;stroke-width:1.5;}",
            "@media print{html.markor-writing-layout{font-size:var(--markor-print-font-size,100%)!important;}",
            "html body #markor-annot-spacer,html body #markor-annot-page{transform:none!important;",
            "-webkit-transform:none!important;width:auto!important;max-width:100%!important;height:auto!important;",
            "min-height:0!important;overflow:visible!important;position:static!important;margin:0!important;padding:0!important;}",
            "html body.markor-annot-print-empty #markor-annot-spacer,",
            "html body.markor-annot-print-empty #markor-annot-page,",
            "html body.markor-annot-print-ink #markor-annot-spacer{display:contents!important;}",
            "html body.markor-annot-print-empty #markor-annot-layer{display:none!important;}",
            "html body.markor-annot-print-ink #markor-annot-page{position:relative!important;width:100%!important;",
            "height:auto!important;transform:none!important;-webkit-transform:none!important;overflow:visible!important;}",
            "html body.markor-annot-print-ink #markor-annot-layer{display:block!important;width:100%!important;",
            "height:auto!important;filter:none!important;}",
            "html body #markor-annot-toolbar,html body #markor-annot-layer .annot-hover,",
            "html body #markor-annot-layer canvas,html body canvas[data-markor-annotation-ui],",
            "html body canvas.markor-annot-canvas,html body #markor-annot-canvas,",
            "html body [data-markor-annotation-ui],html body .control-menu,html body #style-switcher,",
            "html body .markor-ai-floating-button,html body [data-markor-floating-ai],",
            "html body .markor-tikz-loading{display:none!important;}",
            "body.print-invert-on svg#markor-annot-layer{filter:none!important;}}",
            "`;",
            "document.head.appendChild(style);",
            "document.body.style.position=document.body.style.position||'relative';",
            "const fixedBodyChild=node=>node.nodeType===1&&(",
            "node.matches('.control-menu,#style-switcher,#markor-annot-toolbar,[data-markor-annotation-ui]')||",
            "getComputedStyle(node).position==='fixed');",
            "const spacer=document.createElement('div');spacer.id='markor-annot-spacer';",
            "const page=document.createElement('div');page.id='markor-annot-page';",
            "spacer.appendChild(page);",
            "Array.from(document.body.childNodes).forEach(node=>{",
            "if(node.nodeType===1&&(node.matches('script,style')||fixedBodyChild(node)))return;",
            "page.appendChild(node);});",
            "document.body.appendChild(spacer);state.page=page;state.spacer=spacer;",
            "const layer=document.createElementNS(NS,'svg');",
            "layer.setAttribute('id','markor-annot-layer');",
            "layer.setAttribute('aria-label','Vector annotations');",
            "page.appendChild(layer);",
            "const committedLayer=svgElement('g'),previewLayer=svgElement('g');",
            "layer.appendChild(committedLayer);layer.appendChild(previewLayer);",
            "let toolbar=null,tools=null,status=null,toggle=null;",
            "if(state.toolboxEnabled){",
            "toolbar=document.createElement('div');",
            "toolbar.id='markor-annot-toolbar';",
            "toolbar.className='collapsed';",
            "toolbar.innerHTML=`<button class='annot-toggle' data-action='collapse' aria-label='Expand annotation toolbox'>✏</button>",
            "<div class='annot-tools'>",
            "<button data-tool='scroll'>✋ Scroll</button><button data-tool='pen'>✏ Pen</button>",
            "<button data-tool='brush'>🖌 Brush / Calligraphy</button>",
            "<button data-tool='highlighter'>🖍 Highlighter</button>",
            "<button data-tool='line'>╱ Line</button><button data-tool='arrow'>→ Arrow</button>",
            "<button data-tool='rect'>□ Rect</button><button data-tool='ellipse'>○ Ellipse</button>",
            "<button data-tool='text'>T Text</button><button data-tool='eraser'>⌫ Stroke Eraser</button>",
            "<span class='annot-divider'></span>",
            "<button class='annot-swatch' data-action='color' data-color='#E53935' style='--swatch:#E53935' aria-label='Crimson'></button>",
            "<button class='annot-swatch' data-action='color' data-color='#F5F5F7' style='--swatch:#F5F5F7' aria-label='White'></button>",
            "<button class='annot-swatch' data-action='color' data-color='#FACC15' style='--swatch:#FACC15' aria-label='Yellow'></button>",
            "<button class='annot-swatch' data-action='color' data-color='#38BDF8' style='--swatch:#38BDF8' aria-label='Cyan'></button>",
            "<button class='annot-swatch' data-action='color' data-color='#34D399' style='--swatch:#34D399' aria-label='Mint'></button>",
            "<button class='annot-swatch' data-action='color' data-color='#FF9966' style='--swatch:#FF9966' aria-label='Orange'></button>",
            "<button class='annot-swatch' data-action='color' data-color='#111111' style='--swatch:#111111' aria-label='Black'></button>",
            "<span class='annot-divider'></span>",
            "<button data-action='size' data-size='0.0015'>Thin</button>",
            "<button data-action='size' data-size='0.003'>Medium</button>",
            "<button data-action='size' data-size='0.006'>Thick</button>",
            "<input data-action='width' type='range' min='0.0015' max='0.012' step='0.0005' value='0.003' aria-label='Stroke width'>",
            "<button data-action='opacity'>Opacity</button>",
            "<button data-action='stylus'>Stylus Only: ON</button>",
            "<button data-action='pressure'>Pressure: OFF</button>",
            "<button data-action='writing'>Writing: OFF</button>",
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
            "const hoverCursor=svgElement('circle');hoverCursor.setAttribute('class','annot-hover');",
            "hoverCursor.style.display='none';",
            "function checkpoint(){try{window.MarkorAnnotBridge.checkpointAnnotations(JSON.stringify(state.items));}",
            "catch(error){setStatus('Undo history unavailable');throw error;}}",
            "function logicalPoint(clientX,clientY){const rect=state.page.getBoundingClientRect();",
            "const scale=state.fitScale||1;return [(clientX-rect.left)/scale,(clientY-rect.top)/scale];}",
            "function updatePageScale(){if(isPrinting())return;",
            "const fixedLayout=state.writing||state.widthLocked||keepInkLayout();",
            "if(!fixedLayout){state.fitScale=1;state.page.style.width='';",
            "state.page.style.transform='none';state.page.style.transformOrigin='top left';",
            "state.page.style.margin='';state.spacer.style.width='';state.spacer.style.marginLeft='';",
            "state.spacer.style.height='auto';",
            "state.width=Math.max(state.page.scrollWidth,document.documentElement.clientWidth,1);",
            "state.height=Math.max(state.page.scrollHeight,1);",
            "layer.style.width=state.width+'px';layer.style.height=state.height+'px';",
            "layer.setAttribute('width',String(state.width));layer.setAttribute('height',String(state.height));return;}",
            "const viewportWidth=Math.max(1,document.documentElement.clientWidth);",
            "state.fitScale=Math.min(1,viewportWidth/state.canvasWidth);",
            "const bodyStyle=getComputedStyle(document.body);",
            "const marginLeft=parseFloat(bodyStyle.marginLeft)||0,marginRight=parseFloat(bodyStyle.marginRight)||0;",
            "state.spacer.style.width=`calc(100% + ${marginLeft+marginRight}px)`;",
            "state.spacer.style.marginLeft=`-${marginLeft}px`;",
            "state.page.style.width=state.canvasWidth+'px';",
            "state.page.style.transform=state.fitScale<1?`scale(${state.fitScale})`:'none';",
            "state.page.style.transformOrigin='top left';",
            "state.page.style.margin=state.fitScale===1?'0 auto':'0';",
            "state.width=state.canvasWidth;state.height=Math.max(state.page.scrollHeight,1);",
            "state.spacer.style.height=Math.ceil(state.height*state.fitScale)+'px';",
            "layer.style.width=state.canvasWidth+'px';layer.style.height=state.height+'px';",
            "layer.setAttribute('width',String(state.canvasWidth));layer.setAttribute('height',String(state.height));",
            "}",
            "function captureScrollRatio(){const root=document.documentElement;",
            "return (window.scrollY+window.innerHeight/2)/Math.max(root.scrollHeight,1);}",
            "function lockFontButtons(locked){",
            "document.querySelectorAll('.font-btn.increase,.font-btn.decrease').forEach(button=>{",
            "button.disabled=locked;button.setAttribute('aria-disabled',String(locked));});",
            "}",
            "function activateWritingLayout(){",
            "if(!state.writing&&!state.savedFontSize){state.savedFontSize=document.documentElement.style.fontSize||'100%';",
            "state.savedZoomLevel=Number(window.zoomLevel)||1;state.savedScrollRatio=captureScrollRatio();}",
            "state.writing=true;state.widthLocked=true;state.canvasWidth=Math.max(1,Math.round(state.canvasWidth)||1200);",
            "document.documentElement.style.setProperty('--markor-print-font-size',state.savedFontSize);",
            "document.documentElement.classList.add('markor-writing-layout');",
            "document.documentElement.style.fontSize='180%';window.zoomLevel=1.8;",
            "window.__markorWritingLayoutActive=true;lockFontButtons(true);updatePageScale();scheduleReprojection();",
            "setTimeout(()=>window.scrollTo({top:Math.max(0,document.documentElement.scrollHeight*state.savedScrollRatio-window.innerHeight/2),behavior:'instant'}),0);",
            "}",
            "function keepInkLayout(){return state.showInk&&state.items.length>0;}",
            "function deactivateWritingLayout(force){",
            "if(!force&&keepInkLayout()){state.writing=false;state.widthLocked=true;return;}",
            "if(!state.widthLocked&&state.savedFontSize===null)return;",
            "const ratio=state.savedScrollRatio;state.writing=false;state.widthLocked=false;",
            "window.__markorWritingLayoutActive=false;lockFontButtons(false);",
            "if(state.savedFontSize!==null){document.documentElement.style.fontSize=state.savedFontSize;",
            "document.documentElement.classList.remove('markor-writing-layout');",
            "document.documentElement.style.removeProperty('--markor-print-font-size');",
            "window.zoomLevel=state.savedZoomLevel||1;}",
            "state.savedFontSize=null;updatePageScale();scheduleReprojection();",
            "setTimeout(()=>window.scrollTo({top:Math.max(0,document.documentElement.scrollHeight*ratio-window.innerHeight/2),behavior:'instant'}),0);",
            "}",
            "const BLOCK_SELECTOR='h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,table,td,th';",
            "function contentBlocks(){return Array.from(document.querySelectorAll(BLOCK_SELECTOR))",
            ".filter(block=>!block.closest('#markor-annot-layer,#markor-annot-toolbar,[data-markor-annotation-ui]'))",
            ".filter(block=>{const rect=block.getBoundingClientRect();return rect.width>0&&rect.height>0;});}",
            "function textPrefix(block){return (block.textContent||'').replace(/\\s+/g,' ').trim().slice(0,32);}",
            "function resolveAnchor(item){",
            "if(!item||item.anchorIndex===undefined)return null;",
            "const blocks=state.anchorBlocks.length?state.anchorBlocks:contentBlocks();",
            "const indexed=blocks[item.anchorIndex];",
            "if(indexed&&indexed.tagName.toLowerCase()===item.anchorTag&&",
            "(!item.anchorTextPrefix||textPrefix(indexed)===item.anchorTextPrefix))return indexed;",
            "if(item.anchorTextPrefix){return blocks.find(block=>",
            "block.tagName.toLowerCase()===item.anchorTag&&textPrefix(block)===item.anchorTextPrefix)||",
            "blocks.find(block=>textPrefix(block)===item.anchorTextPrefix)||null;}",
            "return null;}",
            "function legacyFontScaleFor(item){",
            "const base=Number(item&&item.baseFontSize);if(!base)return 1;",
            "const current=parseFloat(getComputedStyle(document.documentElement).fontSize)||16;",
            "return Math.max(0.5,Math.min(3,current/base));}",
            "function resolveEmOrigin(item){",
            "if(state.projectionOrigins.has(item))return state.projectionOrigins.get(item);",
            "const block=resolveAnchor(item);let origin=null;",
            "if(block){const rect=block.getBoundingClientRect();",
            "origin={x:logicalPoint(rect.left,rect.top)[0],y:logicalPoint(rect.left,rect.top)[1]};",
            "if(item.textNodeIndex>=0){",
            "const walker=document.createTreeWalker(block,NodeFilter.SHOW_TEXT);",
            "let textNode=null;for(let index=0;index<=item.textNodeIndex;index++)textNode=walker.nextNode();",
            "if(textNode&&textNode.length){const offset=Math.max(0,Math.min(textNode.length-1,item.charOffset));",
            "const range=document.createRange();range.setStart(textNode,offset);",
            "range.setEnd(textNode,Math.min(textNode.length,offset+1));",
            "const charRect=range.getBoundingClientRect();",
            "if(charRect.width||charRect.height)origin={x:logicalPoint(charRect.left,charRect.top)[0],",
            "y:logicalPoint(charRect.left,charRect.top)[1]};}}}",
            "else if(item.anchorIndex===-1)origin={x:0,y:0};",
            "state.projectionOrigins.set(item,origin);return origin;}",
            "function projectedNormalized(point,item){",
            "if(Array.isArray(point))return point;",
            "if(item&&item.coordMode==='em_anchored'&&point.dxEm!==undefined&&point.dyEm!==undefined){",
            "const origin=resolveEmOrigin(item);if(origin)return [(origin.x+point.dxEm*state.currentFontSize)/state.width,",
            "(origin.y+point.dyEm*state.currentFontSize)/state.height];",
            "return [point.nx,point.ny];}",
            "if(item&&point.rx!==undefined&&point.ry!==undefined){",
            "const block=resolveAnchor(item);if(block){const rect=block.getBoundingClientRect();",
            "const origin=logicalPoint(rect.left,rect.top),scale=state.fitScale||1;",
            "return [(origin[0]+point.rx*Math.max(rect.width/scale,1))/state.width,",
            "(origin[1]+point.ry*Math.max(rect.height/scale,1))/state.height];}}",
            "return [point.nx,point.ny];}",
            "function coordinates(point,item){",
            "const normalized=projectedNormalized(point,item);",
            "return [normalized[0]*state.width-state.originX,normalized[1]*state.height-state.originY];}",
            "function strokeWidthFor(item){return item.coordMode==='em_anchored'&&item.strokeWidthEm?",
            "item.strokeWidthEm*state.currentFontSize:item.strokeWidth*state.width*legacyFontScaleFor(item);}",
            "function textSizeFor(item){return item.coordMode==='em_anchored'&&item.fontSizeEm?",
            "item.fontSizeEm*state.currentFontSize:item.fontSize*state.width*legacyFontScaleFor(item);}",
            "function pressureFactor(point,item){if(!item.pressureWidth)return 1;",
            "return point&&point.pressure>0?Math.max(0.55,Math.min(1.45,0.45+point.pressure)):1;}",
            "function smoothPath(points,item){",
            "const p=points.map(point=>coordinates(point,item));if(p.length===1)return `M ${p[0][0]} ${p[0][1]}`;",
            "let d=`M ${p[0][0]} ${p[0][1]}`;",
            "for(let i=1;i<p.length-1;i++){const mx=(p[i][0]+p[i+1][0])/2;",
            "const my=(p[i][1]+p[i+1][1])/2;d+=` Q ${p[i][0]} ${p[i][1]} ${mx} ${my}`;}",
            "d+=` Q ${p[p.length-2][0]} ${p[p.length-2][1]} ${p[p.length-1][0]} ${p[p.length-1][1]}`;",
            "return d;}",
            "function drawItem(item,parent){",
            "const p=item.points.map(point=>coordinates(point,item));",
            "const width=Math.max(1,strokeWidthFor(item));",
            "const opacity=Math.max(0,Math.min(1,item.opacity));const color=item.color;",
            "if((item.type==='pen'||item.type==='brush'||item.type==='highlighter')&&p.length===1){",
            "const dot=svgElement('circle');setAttrs(dot,{cx:p[0][0],cy:p[0][1],",
            "r:width*pressureFactor(item.points[0],item)/2,fill:color,opacity:opacity});",
            "if(item.type==='highlighter')dot.setAttribute('class','annot-highlighter');parent.appendChild(dot);return;}",
            "let node;",
            "if(item.type==='pen'||item.type==='brush'||item.type==='highlighter'){",
            "if(item.pressureWidth&&item.points.length>1&&item.points.some(point=>!Array.isArray(point)&&point.pressure>0)){",
            "for(let index=1;index<p.length;index++){",
            "const midX=(p[index-1][0]+p[index][0])/2,midY=(p[index-1][1]+p[index][1])/2;",
            "const segment=svgElement('path');setAttrs(segment,{d:`M ${p[index-1][0]} ${p[index-1][1]} Q ${p[index-1][0]} ${p[index-1][1]} ${midX} ${midY} L ${p[index][0]} ${p[index][1]}`,",
            "fill:'none',stroke:color,'stroke-width':Math.max(1,width*(pressureFactor(item.points[index-1],item)+pressureFactor(item.points[index],item))/2),",
            "'stroke-linecap':'round','stroke-linejoin':'round',opacity:opacity});",
            "if(item.type==='highlighter')segment.setAttribute('class','annot-highlighter');parent.appendChild(segment);}",
            "return;}",
            "node=svgElement('path');setAttrs(node,{d:smoothPath(item.points,item),fill:'none',stroke:color,",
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
            "'font-size':Math.max(10,textSizeFor(item)),opacity:opacity});",
            "node.setAttribute('font-family','system-ui,sans-serif');",
            "String(item.text).split('\\n').forEach((line,index)=>{const span=svgElement('tspan');",
            "span.setAttribute('x',String(p[0][0]));if(index)span.setAttribute('dy',",
            "String(textSizeFor(item)*1.2));",
            "span.textContent=line;node.appendChild(span);});",
            "}else{return;}",
            "parent.appendChild(node);",
            "}",
            "function requiresTwoPoints(type){return type==='line'||type==='arrow'||type==='rect'||type==='ellipse';}",
            "function render(){",
            "while(committedLayer.firstChild)committedLayer.removeChild(committedLayer.firstChild);",
            "state.items.forEach(item=>drawItem(item,committedLayer));",
            "renderPreview();layer.appendChild(hoverCursor);",
            "layer.style.display=state.showInk?'':'none';",
            "updatePrintLayout();",
            "}",
            "function renderPreview(){while(previewLayer.firstChild)previewLayer.removeChild(previewLayer.firstChild);",
            "if(state.preview)drawItem(state.preview,previewLayer);}",
            "function scheduleRender(){if(state.renderFrame)return;",
            "state.renderFrame=requestAnimationFrame(()=>{state.renderFrame=0;renderPreview();});}",
            "function reprojectAllAnnotations(){if(isPrinting())return;",
            "updatePageScale();",
            "const root=document.documentElement;",
            "state.anchorBlocks=contentBlocks();",
            "state.currentFontSize=parseFloat(getComputedStyle(root).fontSize)||16;",
            "state.projectionOrigins=new WeakMap();",
            "layer.style.width=`${state.width}px`;layer.style.height=`${state.height}px`;",
            "state.originX=0;state.originY=0;",
            "layer.setAttribute('viewBox',`0 0 ${state.width} ${state.height}`);render();",
            "}",
            "function updatePrintLayout(){const visible=state.showInk&&state.printInk&&state.items.length>0;",
            "document.body.classList.toggle('markor-annot-print-ink',visible);",
            "document.body.classList.toggle('markor-annot-print-empty',!visible);}",
            "function isPrinting(){return state.printing||(window.matchMedia&&window.matchMedia('print').matches);}",
            "function scheduleReprojection(){if(isPrinting()||state.measureFrame)return;",
            "state.measureFrame=requestAnimationFrame(()=>{state.measureFrame=0;",
            "if(!isPrinting())reprojectAllAnnotations();});}",
            "function scheduleSettledReprojection(){if(!isPrinting())requestAnimationFrame(scheduleReprojection);}",
            "window.addEventListener('beforeprint',()=>{state.printing=true;updatePrintLayout();});",
            "window.addEventListener('afterprint',()=>{state.printing=false;",
            "document.body.classList.remove('markor-annot-print-ink','markor-annot-print-empty');",
            "scheduleReprojection();});",
            "const printMedia=window.matchMedia?window.matchMedia('print'):null;",
            "if(printMedia){const handlePrintMediaChange=event=>{state.printing=event.matches;",
            "if(event.matches)updatePrintLayout();else{",
            "document.body.classList.remove('markor-annot-print-ink','markor-annot-print-empty');",
            "scheduleReprojection();}};",
            "if(printMedia.addEventListener)printMedia.addEventListener('change',handlePrintMediaChange);",
            "else if(printMedia.addListener)printMedia.addListener(handlePrintMediaChange);}",
            "function updateControls(){",
            "if(toolbar){",
            "toolbar.querySelectorAll('[data-tool]').forEach(button=>button.classList.toggle('active',button.dataset.tool===state.tool));",
            "toolbar.querySelectorAll('[data-color]').forEach(button=>button.classList.toggle('active',button.dataset.color===state.color));",
            "toolbar.querySelectorAll('[data-size]').forEach(button=>button.classList.toggle('active',Number(button.dataset.size)===state.size));",
            "tools.querySelector('[data-action=visibility]').textContent=`👁 Ink: ${state.showInk?'ON':'OFF'}`;",
            "tools.querySelector('[data-action=print]').textContent=`🖨 Print Ink: ${state.printInk?'ON':'OFF'}`;",
            "tools.querySelector('[data-action=opacity]').textContent=`Opacity ${Math.round(state.opacities[state.opacityIndex]*100)}%`;",
            "tools.querySelector('[data-action=stylus]').textContent=`Stylus Only: ${state.stylusOnly?'ON':'OFF'}`;",
            "tools.querySelector('[data-action=pressure]').textContent=`Pressure: ${state.pressureEnabled?'ON':'OFF'}`;",
            "tools.querySelector('[data-action=writing]').textContent=`Writing: ${state.writing?'ON':'OFF'}`;",
            "tools.querySelector('[data-action=writing]').classList.toggle('active',state.writing);",
            "tools.querySelector('[data-action=width]').value=String(state.size);",
            "}",
            "layer.style.pointerEvents='none';",
            "}",
            "function persist(){",
            "if(!state.canSave){setStatus('Annotations could not be loaded');return;}",
            "const json=JSON.stringify({version:1,coordMode:'em_anchored',",
            "canvasWidth:state.canvasWidth,baseWidth:state.width,baseHeight:state.height,items:state.items});",
            "try{window.MarkorAnnotBridge.saveAnnotations(json);setStatus('');}",
            "catch(error){setStatus('Save failed');console.error('Markor annotations save failed',error);}",
            "}",
            "window.__markorAnnotFlush=()=>{persist();window.MarkorAnnotBridge.flushAnnotations();};",
            "function freshItem(type,points,anchor){return {id:`${Date.now()}-${Math.random().toString(36).slice(2)}`,",
            "type:type,coordMode:'em_anchored',color:state.color,",
            "strokeWidth:(type==='highlighter'?0.018:state.size),",
            "strokeWidthEm:(type==='highlighter'?0.018:state.size)*state.width/anchor.fontSize,",
            "pressureWidth:!!(state.pressureEnabled&&(type==='pen'||type==='brush')),",
            "opacity:type==='highlighter'?state.opacities[state.opacityIndex]:1,points:points,",
            "anchorIndex:anchor.index,anchorTag:anchor.tag,anchorTextPrefix:anchor.prefix,",
            "textNodeIndex:anchor.textNodeIndex,charOffset:anchor.charOffset,",
            "baseFontSize:anchor.fontSize};}",
            "function normalizedPoint(event){",
            "const point=logicalPoint(event.clientX,event.clientY);",
            "return [Math.max(0,Math.min(1,point[0]/state.width)),",
            "Math.max(0,Math.min(1,point[1]/state.height))];",
            "}",
            "function findAnchor(clientX,clientY){",
            "const logical=logicalPoint(clientX,clientY),docX=logical[0],docY=logical[1];",
            "const fontSize=parseFloat(getComputedStyle(document.documentElement).fontSize)||16;",
            "let chosen=null,best=Infinity;",
            "state.anchorBlocks.forEach((block,index)=>{const rect=block.getBoundingClientRect();",
            "const origin=logicalPoint(rect.left,rect.top),scale=state.fitScale||1;",
            "const left=origin[0],top=origin[1],width=rect.width/scale,height=rect.height/scale;",
            "const inside=docX>=left&&docX<=left+width&&docY>=top&&docY<=top+height;",
            "const vertical=docY<top?top-docY:docY>top+height?docY-top-height:0;",
            "const score=inside?-1:vertical;if(score<best){best=score;chosen={block:block,index:index,",
            "left:left,top:top,width:Math.max(width,1),height:Math.max(height,1)};}});",
            "if(!chosen)return {index:-1,tag:'',prefix:'',textNodeIndex:-1,charOffset:0,",
            "originX:0,originY:0,fontSize:fontSize};",
            "let textNodeIndex=-1,charOffset=0,originX=chosen.left,originY=chosen.top;",
            "let caret=null;try{if(document.caretRangeFromPoint)caret=document.caretRangeFromPoint(clientX,clientY);",
            "else if(document.caretPositionFromPoint){const position=document.caretPositionFromPoint(clientX,clientY);",
            "if(position){caret=document.createRange();caret.setStart(position.offsetNode,position.offset);",
            "caret.setEnd(position.offsetNode,position.offset);}}}catch(ignore){}",
            "if(caret&&caret.startContainer&&caret.startContainer.nodeType===Node.TEXT_NODE&&",
            "chosen.block.contains(caret.startContainer)&&caret.startContainer.length){",
            "const walker=document.createTreeWalker(chosen.block,NodeFilter.SHOW_TEXT);let node,index=0;",
            "while((node=walker.nextNode())){if(node===caret.startContainer){textNodeIndex=index;break;}index++;}",
            "if(textNodeIndex>=0){charOffset=Math.max(0,Math.min(caret.startOffset,caret.startContainer.length-1));",
            "const charRange=document.createRange();charRange.setStart(caret.startContainer,charOffset);",
            "charRange.setEnd(caret.startContainer,charOffset+1);const charRect=charRange.getBoundingClientRect();",
            "if(charRect.width||charRect.height){const origin=logicalPoint(charRect.left,charRect.top);",
            "originX=origin[0];originY=origin[1];}else textNodeIndex=-1;}}",
            "return {index:chosen.index,tag:chosen.block.tagName.toLowerCase(),",
            "prefix:textPrefix(chosen.block),textNodeIndex:textNodeIndex,charOffset:charOffset,",
            "originX:originX,originY:originY,fontSize:fontSize};}",
            "function anchoredPoint(event,anchor){",
            "const logical=logicalPoint(event.clientX,event.clientY),x=logical[0],y=logical[1];",
            "const rawPressure=event.pressure===undefined||event.pressure===0||event.pressure===0.5?",
            "0.5:Math.max(0,Math.min(1,event.pressure));",
            "state.pressureEMA=state.pressureEMA*0.7+rawPressure*0.3;",
            "const point={nx:Math.max(0,Math.min(1,x/state.width)),",
            "ny:Math.max(0,Math.min(1,y/state.height)),",
            "dxEm:(x-anchor.originX)/anchor.fontSize,dyEm:(y-anchor.originY)/anchor.fontSize,",
            "pressure:state.pressureEMA};",
            "return point;}",
            "function distance(a,b){if(a.dxEm!==undefined&&b.dxEm!==undefined){",
            "return Math.hypot(a.dxEm-b.dxEm,a.dyEm-b.dyEm)*state.currentFontSize;}",
            "const ax=Array.isArray(a)?a[0]:a.nx,ay=Array.isArray(a)?a[1]:a.ny;",
            "const bx=Array.isArray(b)?b[0]:b.nx,by=Array.isArray(b)?b[1]:b.ny;",
            "const dx=ax-bx,dy=(ay-by)*state.height/state.width;return Math.hypot(dx,dy)*state.width;}",
            "function segmentDistance(p,a,b){",
            "const px=p[0]*state.width,py=p[1]*state.height;const ax=a[0]*state.width,ay=a[1]*state.height;",
            "const bx=b[0]*state.width,by=b[1]*state.height;const dx=bx-ax,dy=by-ay;",
            "const length=dx*dx+dy*dy;const t=length?Math.max(0,Math.min(1,((px-ax)*dx+(py-ay)*dy)/length)):0;",
            "return Math.hypot(px-(ax+t*dx),py-(ay+t*dy));",
            "}",
            "function hitItem(item,p){",
            "const pts=item.points.map(point=>projectedNormalized(point,item));",
            "const tolerance=Math.max(10,strokeWidthFor(item)*2);",
            "if(item.type==='text'){const x=p[0]*state.width,y=p[1]*state.height;",
            "const x0=pts[0][0]*state.width,y0=pts[0][1]*state.height;",
            "const fontSize=textSizeFor(item);",
            "return x>=x0-tolerance&&x<=x0+String(item.text).length*fontSize*0.75+tolerance&&",
            "y>=y0-fontSize-tolerance&&y<=y0+tolerance;}",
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
            "function addText(point,hitPoint,anchor){",
            "for(let index=state.items.length-1;index>=0;index--){",
            "const existing=state.items[index];if(existing.type==='text'&&hitItem(existing,hitPoint)){",
            "const edited=window.prompt('Edit annotation text',existing.text);",
            "if(edited===null||!edited.trim()||edited===existing.text)return;",
            "checkpoint();existing.text=edited;render();persist();return;}}",
            "const value=window.prompt('Annotation text');if(value===null||!value.trim())return;",
            "checkpoint();const item=freshItem('text',[point],anchor);item.text=value;",
            "item.fontSize=1.5*anchor.fontSize/state.width;item.fontSizeEm=1.5;",
            "state.items.push(item);render();persist();",
            "}",
            "function begin(event,tool){",
            "if(!state.canSave){setStatus('Annotations could not be loaded');return;}",
            "state.pressureEMA=0.5;",
            "const anchor=findAnchor(event.clientX,event.clientY);",
            "const point=anchoredPoint(event,anchor);const hitPoint=normalizedPoint(event);",
            "state.gestureTool=tool;",
            "if(tool==='eraser'){state.eraseCheckpoint=false;state.pointerErasing=true;eraseAt(hitPoint);return;}",
            "if(tool==='text'){addText(point,hitPoint,anchor);return;}",
            "state.current={type:tool,points:[point],pointerId:event.pointerId,anchor:anchor};",
            "state.preview=freshItem(tool,state.current.points,anchor);render();",
            "}",
            "function move(event){",
            "if(state.pointerErasing){eraseAt(normalizedPoint(event));return;}",
            "if(!state.current)return;",
            "if(state.current.pointerId!==event.pointerId)return;",
            "const points=state.current.points;const last=points[points.length-1];",
            "if(state.current.type==='pen'||state.current.type==='brush'||state.current.type==='highlighter'){",
            "const point=anchoredPoint(event,state.current.anchor);if(distance(last,point)>1.5)points.push(point);",
            "}else{const point=anchoredPoint(event,state.current.anchor);if(points.length===1)points.push(point);else points[1]=point;}",
            "state.preview=freshItem(state.current.type,points,state.current.anchor);scheduleRender();",
            "}",
            "function finish(){",
            "if(state.renderFrame){cancelAnimationFrame(state.renderFrame);state.renderFrame=0;}",
            "if(state.current&&state.current.points.length&&",
            "(!requiresTwoPoints(state.current.type)||state.current.points.length===2)){checkpoint();",
            "state.items.push(freshItem(state.current.type,state.current.points,state.current.anchor));persist();}",
            "state.current=null;state.preview=null;state.gestureTool=null;",
            "state.pointerErasing=false;state.tailErasing=false;state.eraseCheckpoint=false;render();",
            "}",
            "function cancelGesture(){state.current=null;state.preview=null;state.gestureTool=null;",
            "state.pointerErasing=false;render();}",
            "function undo(){const previous=window.MarkorAnnotBridge.undoAnnotations(JSON.stringify(state.items));",
            "if(previous===null)return;state.items=JSON.parse(previous);render();persist();}",
            "function redo(){const next=window.MarkorAnnotBridge.redoAnnotations(JSON.stringify(state.items));",
            "if(next===null)return;state.items=JSON.parse(next);render();persist();}",
            "if(toolbar)toolbar.addEventListener('click',event=>{",
            "const button=event.target.closest('button');if(!button)return;",
            "if(button.dataset.action==='collapse'){toolbar.classList.toggle('collapsed');",
            "toggle.textContent=toolbar.classList.contains('collapsed')?'✏':'×';return;}",
            "if(button.dataset.tool){state.tool=button.dataset.tool;",
            "if(state.tool==='scroll'&&!state.items.length)deactivateWritingLayout(true);",
            "else if(state.tool!=='scroll')activateWritingLayout();updateControls();return;}",
            "if(button.dataset.action==='color'){state.color=button.dataset.color;updateControls();return;}",
            "if(button.dataset.action==='size'){state.size=Number(button.dataset.size);updateControls();return;}",
            "if(button.dataset.action==='opacity'){state.opacityIndex=(state.opacityIndex+1)%state.opacities.length;",
            "button.textContent=`Opacity ${Math.round(state.opacities[state.opacityIndex]*100)}%`;return;}",
            "if(button.dataset.action==='undo'){undo();return;}if(button.dataset.action==='redo'){redo();return;}",
            "if(button.dataset.action==='stylus'){state.stylusOnly=!state.stylusOnly;updateControls();return;}",
            "if(button.dataset.action==='pressure'){state.pressureEnabled=!state.pressureEnabled;updateControls();return;}",
            "if(button.dataset.action==='writing'){",
            "if(state.writing)deactivateWritingLayout(false);else activateWritingLayout();",
            "updateControls();return;}",
            "if(button.dataset.action==='visibility'){state.showInk=!state.showInk;",
            "if(state.showInk&&state.items.length)activateWritingLayout();",
            "else if(!state.showInk)deactivateWritingLayout(true);",
            "updateControls();render();return;}",
            "if(button.dataset.action==='print'){state.printInk=!state.printInk;",
            "document.body.classList.toggle('hide-annotations-print',!state.printInk);",
            "updatePrintLayout();",
            "try{localStorage.setItem('markor-annotations-print',state.printInk?'on':'off');}catch(error){setStatus('Print setting unavailable');}",
            "updateControls();return;}",
            "if(button.dataset.action==='clear'&&window.confirm('Clear all annotations for this note?')){",
            "if(state.items.length){checkpoint();state.items=[];render();persist();",
            "if(!state.writing)deactivateWritingLayout(true);}}",
            "});",
            "if(toolbar)toolbar.addEventListener('input',event=>{",
            "if(event.target.matches('[data-action=width]')){state.size=Number(event.target.value);updateControls();}});",
            "function startPointer(event){",
            "if(!state.toolboxEnabled||!state.canSave)return;",
            "const fingerDrawing=event.pointerType==='touch'&&!state.stylusOnly;",
            "if(event.pointerType!=='pen'&&!fingerDrawing)return;",
            "if(event.target&&event.target.closest&&event.target.closest('#markor-annot-toolbar,[data-markor-annotation-ui]'))return;",
            "if(fingerDrawing&&state.activePointerId!==null)return;",
            "const tailErase=event.pointerType==='pen'&&(event.button===5||event.buttons===32||event.buttons===2);",
            "const effectiveTool=tailErase?'eraser':state.tool;",
            "if(effectiveTool==='scroll')return;",
            "if(event.button!==0&&!tailErase)return;",
            "event.preventDefault();event.stopPropagation();state.gestureTool=effectiveTool;",
            "if(!state.writing&&!state.items.length)activateWritingLayout();",
            "state.activePointerId=event.pointerId;state.activeTool=state.tool;",
            "state.tailErasing=tailErase;",
            "try{if(event.target&&event.target.setPointerCapture)event.target.setPointerCapture(event.pointerId);}catch(ignore){}",
            "begin(event,effectiveTool);",
            "}",
            "function movePointer(event){",
            "if(event.pointerType==='pen'&&event.buttons===0&&state.activePointerId===null){",
            "const hover=layer.querySelector('.annot-hover');if(hover){",
            "const point=logicalPoint(event.clientX,event.clientY);",
            "setAttrs(hover,{cx:point[0],cy:point[1],r:state.tool==='eraser'?",
            "Math.max(8,state.size*state.width*2):Math.max(3,state.size*state.width/2)});",
            "hover.setAttribute('stroke',state.color);",
            "hover.style.display=state.tool==='scroll'?'none':'';}return;}",
            "const fingerDrawing=event.pointerType==='touch'&&!state.stylusOnly;",
            "if(!state.toolboxEnabled||(!fingerDrawing&&event.pointerType!=='pen')||",
            "state.activePointerId!==event.pointerId)return;",
            "const tailErase=event.pointerType==='pen'&&(event.button===5||event.buttons===32||event.buttons===2);",
            "if(tailErase&&!state.pointerErasing){cancelGesture();",
            "state.pointerErasing=true;state.tailErasing=true;state.gestureTool='eraser';}",
            "if(state.tailErasing&&!tailErase){",
            "state.tailErasing=false;state.pointerErasing=state.activeTool==='eraser';",
            "state.gestureTool=state.activeTool;",
            "if(state.activeTool!=='scroll'&&state.activeTool!=='eraser'&&state.activeTool!=='text')begin(event,state.activeTool);}",
            "if(state.gestureTool==='eraser'||state.current){event.preventDefault();",
            "const events=event.getCoalescedEvents?event.getCoalescedEvents():[event];",
            "events.forEach(move);}",
            "}",
            "function endPointer(event){",
            "if(!state.toolboxEnabled||(event.pointerType!=='pen'&&event.pointerType!=='touch'))return;",
            "if(state.activePointerId!==event.pointerId)return;",
            "if(state.current&&state.current.pointerId===event.pointerId)finish();",
            "if(state.gestureTool==='eraser'){state.pointerErasing=false;state.gestureTool=null;state.eraseCheckpoint=false;}",
            "else if(state.gestureTool==='text')state.gestureTool=null;",
            "state.activePointerId=null;state.activeTool=null;state.tailErasing=false;state.pointerErasing=false;",
            "}",
            "document.addEventListener('pointerdown',startPointer,true);",
            "document.addEventListener('pointermove',movePointer,true);",
            "document.addEventListener('pointerout',event=>{if(event.pointerType==='pen'&&!event.relatedTarget)",
            "hoverCursor.style.display='none';},true);",
            "document.addEventListener('pointerup',endPointer,true);",
            "document.addEventListener('pointercancel',event=>{",
            "if(event.pointerType!=='pen'&&event.pointerType!=='touch')return;",
            "if(state.activePointerId===event.pointerId){state.activePointerId=null;",
            "state.activeTool=null;state.tailErasing=false;cancelGesture();}},true);",
            "let stored,canvasWidthMissing=false;",
            "try{stored=JSON.parse(window.MarkorAnnotBridge.loadAnnotations());",
            "if(stored.error)throw new Error(stored.error);",
            "if(stored.version!==1||!Array.isArray(stored.items))throw new Error('Unsupported annotation data');",
            "state.items=stored.items;state.canSave=state.toolboxEnabled;",
            "if(Number.isInteger(Number(stored.canvasWidth))&&Number(stored.canvasWidth)>0)",
            "state.canvasWidth=Number(stored.canvasWidth);",
            "else canvasWidthMissing=state.items.length>0;",
            "if(state.items.length)activateWritingLayout();",
            "}catch(error){state.canSave=false;setStatus('Annotation storage unavailable');",
            "console.error('Markor annotations load failed',error);}",
            "try{state.printInk=localStorage.getItem('markor-annotations-print')!=='off';}catch(ignore){}",
            "document.body.classList.toggle('hide-annotations-print',!state.printInk);",
            "updateControls();reprojectAllAnnotations();",
            "if(canvasWidthMissing&&state.canSave)persist();",
            "window.addEventListener('resize',scheduleReprojection);",
            "window.addEventListener('orientationchange',scheduleReprojection);",
            "window.addEventListener('load',scheduleReprojection);",
            "if(window.ResizeObserver){state.widthObserver=new ResizeObserver(scheduleReprojection);",
            "state.widthObserver.observe(document.body);state.widthObserver.observe(document.documentElement);",
            "state.widthObserver.observe(state.page);}",
            "if(window.MutationObserver){const mutationObserver=new MutationObserver(scheduleSettledReprojection);",
            "const options={attributes:true,attributeFilter:['style','class']};",
            "mutationObserver.observe(document.documentElement,options);mutationObserver.observe(document.body,options);}",
            "if(window.MutationObserver){const bodyChildObserver=new MutationObserver(records=>{",
            "let moved=false;records.forEach(record=>Array.from(record.addedNodes).forEach(node=>{",
            "if(node!==spacer&&node!==toolbar&&node.parentNode===document.body&&",
            "!(node.nodeType===1&&node.matches('script,style'))&&!fixedBodyChild(node)){",
            "page.appendChild(node);moved=true;}}));if(moved)scheduleSettledReprojection();});",
            "bodyChildObserver.observe(document.body,{childList:true});}",
            "if(document.fonts&&document.fonts.ready)document.fonts.ready.then(scheduleReprojection);",
            "window.setTimeout(scheduleReprojection,100);",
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

    static String getInjectorScript() {
        return INJECTOR_SCRIPT;
    }

    private final File noteFile;
    private final Runnable onAnnotationsSaved;
    private final Object saveLock = new Object();
    private final AiAnnotationHistory history = new AiAnnotationHistory();
    private volatile WebView webView;
    private ScheduledFuture<?> pendingSave;
    private String pendingJson;
    private static volatile boolean toolboxEnabled;

    public AiAnnotationWebBridge(final File noteFile) {
        this(noteFile, null);
    }

    public AiAnnotationWebBridge(final File noteFile, final Runnable onAnnotationsSaved) {
        if (noteFile == null) {
            throw new IllegalArgumentException("A note file is required for annotations.");
        }
        this.noteFile = noteFile;
        this.onAnnotationsSaved = onAnnotationsSaved;
    }

    static void setToolboxEnabled(final boolean enabled) {
        toolboxEnabled = enabled;
    }

    static void initializeSettings(final boolean enableToolbox) {
        toolboxEnabled = enableToolbox;
    }

    @JavascriptInterface
    public boolean isToolboxEnabled() {
        return toolboxEnabled;
    }

    public void attachWebView(final WebView view) {
        webView = view;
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
            pendingJson = json;
            if (pendingSave != null) {
                pendingSave.cancel(false);
            }
            pendingSave = SAVE_EXECUTOR.schedule(this::persistPending, 400, TimeUnit.MILLISECONDS);
        }
    }

    @JavascriptInterface
    public boolean checkpointAnnotations(final String itemsJson) {
        return history.checkpoint(validateHistoryJson(itemsJson));
    }

    @JavascriptInterface
    public String undoAnnotations(final String currentItemsJson) {
        return history.undo(validateHistoryJson(currentItemsJson));
    }

    @JavascriptInterface
    public String redoAnnotations(final String currentItemsJson) {
        return history.redo(validateHistoryJson(currentItemsJson));
    }

    @JavascriptInterface
    public void flushAnnotations() {
        flushPendingSave();
    }

    public void flushPendingSave() {
        synchronized (saveLock) {
            if (pendingSave != null) {
                pendingSave.cancel(false);
                pendingSave = null;
            }
            persistPending();
        }
    }

    private void persistPending() {
        synchronized (saveLock) {
            if (pendingJson != null) {
                final String json = pendingJson;
                pendingJson = null;
                pendingSave = null;
                try {
                    AiAnnotationStore.saveJson(noteFile, json);
                } catch (IOException | IllegalArgumentException exception) {
                    Log.e(LOG_TAG, "Could not save note annotations.", exception);
                    return;
                }
                if (onAnnotationsSaved != null) {
                    onAnnotationsSaved.run();
                }
            }
        }
    }

    private static String validateHistoryJson(final String json) {
        if (json == null || json.length() > MAX_PENDING_JSON_CHARS) {
            throw new IllegalArgumentException("Annotation history is missing or too large.");
        }
        try {
            AiAnnotationStore.validateJson("{\"version\":1,\"baseWidth\":1,"
                    + "\"baseHeight\":1,\"items\":" + json + "}");
            return json;
        } catch (IOException exception) {
            throw new IllegalArgumentException("Annotation history is invalid.", exception);
        }
    }

    public void detachWebView() {
        webView = null;
    }

    public void flushInto(final WebView view) {
        if (view == null) {
            flushPendingSave();
            return;
        }
        final String script = "if(window.__markorAnnotFlush){window.__markorAnnotFlush();}"
                + "else if(window.MarkorAnnotBridge){window.MarkorAnnotBridge.flushAnnotations();}";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            view.evaluateJavascript(script, null);
        } else {
            view.loadUrl("javascript:" + script);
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
