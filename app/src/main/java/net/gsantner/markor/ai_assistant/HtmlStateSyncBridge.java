package net.gsantner.markor.ai_assistant;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import java.io.File;
import java.io.IOException;

public final class HtmlStateSyncBridge {
    private static final String LOG_TAG = "HtmlStateSync";
    private static final String STATE_SHIM = "(function(){"
            + "if(window.__markorHtmlStateInstalled)return;"
            + "var bridge=window.MarkorHtmlStateBridge,store;"
            + "if(!bridge)return;"
            + "try{store=window.localStorage;}catch(e){return;}"
            + "if(!store)return;"
            + "var proto=Storage.prototype;"
            + "var originalSet=proto.setItem,originalRemove=proto.removeItem,"
            + "originalClear=proto.clear;"
            + "function ignored(k){k=String(k).toLowerCase();return k.indexOf('markor-')===0"
            + "||k==='markor-print-style'||k==='print-invert'||k==='invert-images'"
            + "||k==='show-watermark'||k==='show-header';}"
            + "var state={};try{state=JSON.parse(bridge.loadStateJson()||'{}')||{};}catch(e){}"
            + "var entries=state.entries||{};"
            + "Object.keys(entries).forEach(function(k){if(ignored(k))return;"
            + "var entry=entries[k]||{};try{if(entry.deleted){originalRemove.call(store,k);}"
            + "else{originalSet.call(store,k,String(entry.value==null?'':entry.value));}}catch(e){}});"
            + "var pending=Object.create(null),timer=0;"
            + "function flush(){if(timer){clearTimeout(timer);timer=0;}"
            + "var keys=Object.keys(pending);if(!keys.length)return;"
            + "var delta={version:2,updatedAt:Date.now(),deviceId:state.deviceId||'',entries:pending};"
            + "pending=Object.create(null);try{bridge.saveDeltaJson(JSON.stringify(delta));}catch(e){}}"
            + "function changed(k,value,deleted){if(ignored(k))return;"
            + "pending[k]={value:value,updatedAt:Date.now(),deleted:!!deleted};"
            + "if(timer)clearTimeout(timer);timer=setTimeout(flush,300);}"
            + "proto.setItem=function(k,v){var result=originalSet.apply(this,arguments);"
            + "if(this===store)changed(String(k),String(v),false);return result;};"
            + "proto.removeItem=function(k){var result=originalRemove.apply(this,arguments);"
            + "if(this===store)changed(String(k),'',true);return result;};"
            + "proto.clear=function(){if(this!==store)return originalClear.apply(this,arguments);"
            + "var preserved=[],removed=[];for(var i=0;i<store.length;i++){var key=store.key(i);"
            + "if(key===null)continue;if(ignored(key))preserved.push([key,store.getItem(key)]);"
            + "else removed.push(key);}"
            + "var result=originalClear.apply(this,arguments);"
            + "for(var j=0;j<preserved.length;j++){originalSet.call(store,preserved[j][0],preserved[j][1]);}"
            + "for(var n=0;n<removed.length;n++)changed(removed[n],'',true);"
            + "return result;};"
            + "for(var m=0;m<store.length;m++){var initialKey=store.key(m);"
            + "if(initialKey!==null&&!ignored(initialKey)"
            + "&&!Object.prototype.hasOwnProperty.call(entries,initialKey))"
            + "changed(initialKey,store.getItem(initialKey),false);}"
            + "window.__markorHtmlStateFlush=flush;"
            + "window.addEventListener('pagehide',flush);"
            + "document.addEventListener('visibilitychange',function(){"
            + "if(document.visibilityState==='hidden')flush();});"
            + "window.__markorHtmlStateInstalled=true;"
            + "})();";

    private final File htmlFile;
    private final HtmlStateStorageHelper storage;
    private final Runnable onStateSaved;

    public HtmlStateSyncBridge(final Context context, final File htmlFile,
            final Runnable onStateSaved) {
        if (context == null || !HtmlStateStorageHelper.isHtmlFile(htmlFile)) {
            throw new IllegalArgumentException("Context and an HTML document are required.");
        }
        this.htmlFile = htmlFile.getAbsoluteFile();
        storage = new HtmlStateStorageHelper(context);
        this.onStateSaved = onStateSaved;
    }

    @JavascriptInterface
    public String loadStateJson() {
        try {
            return storage.loadStateJson(htmlFile);
        } catch (IOException exception) {
            Log.e(LOG_TAG, "Could not load HTML localStorage state.", exception);
            return "{\"version\":2,\"updatedAt\":0,\"deviceId\":\"dev_unknown\",\"entries\":{}}";
        }
    }

    @JavascriptInterface
    public void saveDeltaJson(final String deltaJson) {
        try {
            storage.saveDeltaJson(htmlFile, deltaJson);
            if (onStateSaved != null) {
                onStateSaved.run();
            }
        } catch (IOException exception) {
            Log.e(LOG_TAG, "Could not save HTML localStorage state.", exception);
        }
    }

    public String injectIntoHtml(final String html) {
        return HtmlStateScriptInjector.injectAtHeadStart(html,
                "<script>" + STATE_SHIM + "</script>");
    }

    public void flushInto(final WebView webView) {
        if (webView == null) {
            return;
        }
        final String javascript = "if(window.__markorHtmlStateFlush)"
                + "window.__markorHtmlStateFlush();";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            webView.evaluateJavascript(javascript, null);
        } else {
            webView.loadUrl("javascript:" + javascript);
        }
    }
}
