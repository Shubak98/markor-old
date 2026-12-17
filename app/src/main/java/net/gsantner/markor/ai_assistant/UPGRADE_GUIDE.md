# AI Assistant portability

## Add the main-screen overflow shortcuts

Import `AiAssistantModule` in `MainActivity.java`, add the field to the activity, and
initialize it in `onCreate` after `_cu` is initialized. `MainActivity` implements
`ActivityResultCaller`, so the assistant's voice and file-picker launchers are registered
before the activity is started:

```java
import net.gsantner.markor.ai_assistant.AiAssistantModule;

private AiAssistantModule _aiAssistantModule;

_aiAssistantModule = new AiAssistantModule(this, this,
        file -> DocumentActivity.launch(MainActivity.this, file, false, null));
```

Add the AI Tasks ID (`Menu.FIRST + 42`) inside the marked hook beside the two
existing IDs. Add these marked blocks to `onOptionsItemSelected` and
`onCreateOptionsMenu`:

```java
// >>> AI_ASSISTANT_HOOK_START
if (item.getItemId() == MENU_AI_ASSISTANT) {
    _aiAssistantModule.openMainAssistantDialog();
    return true;
}
if (item.getItemId() == MENU_GITHUB_SYNC) {
    _aiAssistantModule.openGitHubSyncDialog();
    return true;
}
if (item.getItemId() == MENU_AI_TASKS) {
    _aiAssistantModule.openTodoAssistantDialog();
    return true;
}
// <<< AI_ASSISTANT_HOOK_END
```

```java
// >>> AI_ASSISTANT_HOOK_START
final MenuItem aiAssistantItem =
        menu.add(Menu.NONE, MENU_AI_ASSISTANT, Menu.NONE, "✦ AI Assistant");
aiAssistantItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
final MenuItem githubSyncItem =
        menu.add(Menu.NONE, MENU_GITHUB_SYNC, Menu.NONE, "☁ GitHub Sync");
githubSyncItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
final MenuItem aiTasksItem =
        menu.add(Menu.NONE, MENU_AI_TASKS, Menu.NONE, "📋 AI Tasks");
aiTasksItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
// <<< AI_ASSISTANT_HOOK_END
```

The no-file assistant entry still supports Folder Search, New Note, the global
Mnemonics Vault, settings, and GitHub Sync. Edit, Jump, and note-based study modes
explain that a note must be open. An unset sync folder always resolves to Markor's
Notebook root, and the Sync dialog displays the resolved path.

## Copy the module

Copy the entire `app/src/main/java/net/gsantner/markor/ai_assistant/` folder into the same path in the new Markor repository. No resource, XML, Gradle, or settings-file changes are required. The folder now includes large-note context selection, gallery image encoding and vision requests, tutor and quiz dialogs, Anki CSV generation, and Mermaid insertion.

The main assistant dialog also supports an optional Markdown heading scope shared by
its tabs and tools. Scope is cleared by tapping its chip; without a selected heading,
requests continue to use the whole note. AI output previews include a
Refine / Edit action for AI follow-ups or direct manual edits before applying, saving,
or replaying the result.

## Paste the hook

In the new `DocumentEditAndViewFragment.java`, add the field to the fragment class and paste the initialization inside `onCreate`, directly after `super.onCreate(savedInstanceState)`. This registers the voice and image-picker result launchers before the fragment is started:

```java
private net.gsantner.markor.ai_assistant.AiAssistantModule aiAssistantModule;

@Override
public void onCreate(final Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    // >>> AI_ASSISTANT_HOOK_START
    aiAssistantModule = new net.gsantner.markor.ai_assistant.AiAssistantModule(this);
    // <<< AI_ASSISTANT_HOOK_END
    // Keep the new version's existing onCreate implementation here.
}
```

In `onCreateOptionsMenu`, add the following after the editor menu is created. Keep the existing `isText` variable or replace it with an equivalent text-document check:

```java
// >>> AI_ASSISTANT_HOOK_START
final MenuItem aiEditItem = menu.add(Menu.NONE, Menu.NONE, Menu.NONE, "AI Edit");
aiEditItem.setVisible(isText && !_isPreviewVisible);
aiEditItem.setOnMenuItemClickListener(item -> {
    aiAssistantModule.openEditorDialog(_hlEditor);
    return true;
});
// <<< AI_ASSISTANT_HOOK_END
```

In `onViewCreated`, after the initial call that selects edit or preview mode and after `_hlEditor` has been assigned, attach the floating button and provide the save/preview callback:

```java
// >>> AI_ASSISTANT_HOOK_START
if (!_document.isBinaryFileNoTextLoading()) {
    aiAssistantModule.attachFloatingButton(view, _hlEditor, _document.file,
            (target, result) -> {
                if (_isPreviewVisible && _webView != null) {
                    final String javascript = "(function(){var t="
                            + org.json.JSONObject.quote(target)
                            + ";var n=t.replace(/^#{1,6}\\s+/, '').trim();"
                            + "var e=document.querySelectorAll('h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,td,th');"
                            + "for(var i=0;i<e.length;i++){var x=(e[i].innerText||e[i].textContent||'').trim();"
                            + "if(x===t||x===n){e[i].scrollIntoView({behavior:'smooth',block:'center'});return true;}}"
                            + "return false;})()";
                    _webView.evaluateJavascript(javascript,
                            value -> result.onResult("true".equals(value)));
                } else {
                    final int index = _hlEditor.getText().toString().indexOf(target);
                    if (index >= 0) {
                        _hlEditor.requestFocus();
                        _hlEditor.setSelection(index);
                        _hlEditor.bringPointIntoView(index);
                    }
                    result.onResult(index >= 0);
                }
            },
            file -> net.gsantner.markor.activity.DocumentActivity.launch(
                    getActivity(), file, null, null),
            () -> {
                if (saveDocument(false) && _isPreviewVisible) {
                    updateViewModeText();
                }
            });
}
aiAssistantModule.setViewModeVisible(_isPreviewVisible);
// <<< AI_ASSISTANT_HOOK_END
```

In the central `setViewModeVisibility(boolean show, boolean animate)` method, update the floating button immediately after `_isPreviewVisible` is assigned. This keeps it visible in preview mode and hidden in edit mode:

```java
_isPreviewVisible = show;
// >>> AI_ASSISTANT_HOOK_START
aiAssistantModule.setViewModeVisible(show);
// <<< AI_ASSISTANT_HOOK_END
```

The module constructor registers both the voice-recognition launcher and the Gallery/Files image picker before the fragment is started. No extra fragment lines are needed for the image picker. The floating button and menu item open the same multi-mode AI Assistant dialog. The `attachFloatingButton` hook passes the current document `File`, a callback for editor/WebView section jumps, and an `openFile(File)` callback. Applying a diff or appending an answer updates `_hlEditor`, saves the document, and refreshes the WebView preview when view mode is active. The assistant code and its tests remain self-contained in `ai_assistant/`.

## Pin / Unpin browser hooks

Copy `AiPinnedStore.java` and its unit test with the `ai_assistant/` package.
The store syncs notebook-relative paths in `ai_pinned.json` at the notebook
root, with one-time migration from `pinned_paths` and SharedPreferences fallback
for paths outside the notebook. The virtual folder is only a reserved `File`
path; no directory is created, so GitHub Sync never sees a Pinned folder.

This checkout calls the browser classes `GsFileBrowserListAdapter.java` and
`GsFileBrowserFragment.java` (not `FilesystemViewerAdapter` or
`FilesystemViewerFragment`). Keep the marked hooks when porting the feature:

* `GsFileBrowserListAdapter.java`
  * Add the store/root/sentinel fields beside the other adapter members, then
    initialize them in the constructor immediately after `_context = context`.
  * In `updateVirtualFolders()`, after the existing Favourites mapping, map the
    sentinel only when `_dopt.rootFolder` is the Notebook root and the reserved
    path does not exist on disk.
  * In `onBindViewHolder()`, replace the sentinel's display title with
    `📌 Pinned (N)` and apply `AiUiTheme.ACCENT` to its title and icon.
  * In `_loadFolder()`, after the Favourites listing branch, populate the
    sentinel view from `getPinnedFiles()`. After sorting, insert the sentinel
    at index `0` of `newData`, making it the first real Notebook-root entry
    (the existing `..` parent row, when present, stays ahead of it). Exclude it
    from `/storage`'s virtual-root list.
  * In `selectAll()` and `toggleSelection()`, reject the sentinel. In
    `isFileWriteable()`, report it as non-writable. In `getCurrentParent()`,
    return the Notebook root for the sentinel. Include it in static
    `isVirtualFolder()` and exclude it from `isCurrentFolderSortable()`.
    `goBack()` also falls back to the Notebook root when the sentinel was
    restored directly with no adapter back-stack entry.
    `getSelectableItemCount()` excludes the parent and injected Pinned row so
    the existing “Select all” menu state remains accurate.
    `refreshPinnedEntry()` rebinds the root row after pin changes so its count
    updates even though the root's file list itself is unchanged.
* `GsFileBrowserFragment.java`
  * Initialize the store in `onViewCreated()` immediately after
    `_appSettings = ApplicationObject.settings()`.
  * In `onCreateOptionsMenu()`, add the action immediately after inflating
    `R.menu.filesystem__menu`. Update its title and visibility in
    `updateMenuItems()` alongside the other selection actions; handle its ID in
    `onOptionsItemSelected()` beside the Favourite cases. The handler pins or
    unpins the selected real paths, displays the toast, clears selection, and
    reloads the current folder.
* `MainActivity.java`
  * In `getFileBrowserTitle()`, immediately after reading the current folder
    from `_notebook`, recognize the sentinel and display `📌 Pinned` instead
    of its reserved path name. Existing fragment Back handling and the
    adapter's parent row navigate back to the Notebook root.

The inserted browser code is delimited by
`// >>> AI_ASSISTANT_HOOK_START` and `// <<< AI_ASSISTANT_HOOK_END`. Preserve
those markers and avoid creating the sentinel path on disk.

## AI Tasks (`todo.txt`) assistant

Copy `AiTodoAssistantHelper.java` and `AiTodoAssistantDialog.java` together
with their unit test under `app/src/test/java/net/gsantner/markor/ai_assistant/`.
The helper reads Markor's configured `AppSettings.get().getTodoFile()`,
parses todo.txt priority, completion, `due:YYYY-MM-DD`, and `ref:` fields,
and validates linked Markdown paths against the canonical Notebook root.
Date filters and prompts use the device's local date; prompts include the
English weekday and the shared Default English Output Rule.

In `AiAssistantModule.java`, keep the `tasks` session key mapping for the
`AI Tasks` dialog label, the `openTodoAssistantDialog()` entry point, and the
`previewTodoFileChanges()` path. Task edits and overdue-date shifts use the
existing compact Diff Preview, verify that the source file has not changed,
write only after Apply, and refresh a currently open todo editor.
`AiTodoAssistantDialog` uses `AiProviderRouter`, so the configured 429/413
provider failover behavior remains centralized in the router. `AiUiTheme.java`
recognizes `AI Tasks` as a session tool, supplying the standard `⇄ Tools` and
minimize actions.

In `MainActivity.java`, use the existing `AI_ASSISTANT_HOOK` blocks:

* Add `MENU_AI_TASKS = Menu.FIRST + 42` beside the AI Assistant and GitHub Sync
  IDs.
* In `onOptionsItemSelected()`, handle `MENU_AI_TASKS` by calling
  `_aiAssistantModule.openTodoAssistantDialog()`; the menu action also supplies
  a bridge to read and refresh the Todo tab when `todo.txt` is already open.
* In `onCreateOptionsMenu()`, add one `"📋 AI Tasks"` item with ID
  `MENU_AI_TASKS` and `MenuItem.SHOW_AS_ACTION_NEVER`.
* Keep the `"📋 Tasks"` chip in the Main AI Hub wired to the same module entry
  point. No layout, XML, manifest, or Gradle changes are needed.

The built-in To-Do tab is a `DocumentEditAndViewFragment` opened on
`AppSettings.getTodoFile()`. Its crimson `AI` button opens AI Tasks directly,
raised above the main-screen add FAB area; other document buttons keep opening
the general editor assistant. The button stays visible in edit and preview
modes. A minimized AI Tasks session is resumed first; otherwise, the most
recently minimized session is resumed before opening a new AI Tasks dialog.
Keep `DocumentEditAndViewFragment.applyTodoText()` and the `MainActivity` todo
bridge inside their marked hooks: after Apply they replace the open editor text
on the UI thread, save it, and refresh the preview when visible. These paths
cover Edit Tasks, Shift Overdue, and Diff Preview Apply without XML or manifest
changes.

The Tasks dialog has `AI Command & Plan` and `Tasks & Reminders` tabs. Its
`Today's Study Plan` action and `Edit Tasks`/`Task Chat` modes share the
todo parser; only edit and overdue-shift actions open a diff for explicit safe
application. Note references are stored as relative `ref:` tags, and opening a
linked note requires an existing `.md` file that resolves inside the Notebook.
Calendar and Clock reminders use native insert/set-alarm intents and require no
manifest permission additions.

## Head Default template

Keep `app/src/main/assets/ai_assistant/head_default.html` as the verbatim
built-in template. `AiHeadDefaultStore` loads it as UTF-8, stores the enabled
state and optional custom HTML in `markor_ai_assistant_prefs`, and synchronizes
the active HTML through Markor's `pref_key__inject_to_head` setting. On AI
module startup, the store refreshes the built-in template only when Inject Head
is empty or still matches its previously synced value, preserving custom
templates and unrelated user-injected HTML. The built-in template repairs
escaped, code-block, and sibling-split SVG diagrams before text processing.
`AiSettingsStore` includes both settings in `aisettings.txt` backups and
synchronizes after import.

Keep the Head Default editor and settings card in `AiAssistantModule.java`.
`MainActivity` and `DocumentEditAndViewFragment` provide the preview-refresh
callbacks so applying a template immediately rerenders any open Markdown
preview.

## Vector annotations

Copy `AiAnnotationStore.java`, `AiAnnotationHistory.java`, and
`AiAnnotationWebBridge.java` with their unit tests. Annotation data is stored
beside each note as `<notePath>.ink.json`; an empty-items save removes the
sidecar. Its non-hidden filename keeps it included in GitHub Notes Sync.

In `DocumentEditAndViewFragment.java`, add the bridge field inside the existing
`AI_ASSISTANT_HOOK` block:

```java
private net.gsantner.markor.ai_assistant.AiAnnotationWebBridge aiAnnotationWebBridge;
```

In the `MarkorWebViewClient` `onPageFinished` override, immediately after
`super.onPageFinished(webView, url)`, add:

```java
// >>> AI_ASSISTANT_HOOK_START
if (webView == _webView && aiAnnotationWebBridge != null) {
    aiAnnotationWebBridge.injectInto(webView);
}
// <<< AI_ASSISTANT_HOOK_END
```

After `_document` has been validated and `_webView` is initialized, create and
register the bridge before loading the preview:

```java
// >>> AI_ASSISTANT_HOOK_START
aiAnnotationWebBridge =
        new net.gsantner.markor.ai_assistant.AiAnnotationWebBridge(_document.file);
_webView.addJavascriptInterface(aiAnnotationWebBridge, "MarkorAnnotBridge");
// <<< AI_ASSISTANT_HOOK_END
```

Remove the JavaScript interface and clear the field in `onDestroyView()`:

```java
// >>> AI_ASSISTANT_HOOK_START
if (_webView != null) {
    _webView.removeJavascriptInterface("MarkorAnnotBridge");
}
aiAnnotationWebBridge = null;
// <<< AI_ASSISTANT_HOOK_END
```

The bridge debounces atomic sidecar saves on a background executor. The
injected single-row toolbox starts collapsed, draws normalized SVG vectors,
and keeps its print visibility preference in WebView local storage. No XML,
Gradle, or manifest changes are required.

## Inline SVG and TikZ preview rendering

Copy `DiagramRenderBridge.java`, `DiagramCacheHelper.java`,
`DiagramSourceHelper.java`, and `DiagramScriptInjector.java` with their unit
tests. The bridge uses Kroki, falls back to Upmath, and caches validated SVG
files under the app cache directory. It only attaches to Markdown previews.

In `DocumentEditAndViewFragment.java`, add the `DiagramRenderBridge` field and
attach it beside `AiAnnotationWebBridge` after `_webView` is initialized:

```java
diagramRenderBridge = new DiagramRenderBridge(activity);
diagramRenderBridge.attachWebView(_webView);
_webView.addJavascriptInterface(diagramRenderBridge, "MarkorDiagramBridge");
```

In `onPageFinished`, inject after the annotation bridge:

```java
if (webView == _webView && diagramRenderBridge != null) {
    diagramRenderBridge.injectInto(webView);
}
```

Before converting the current Markdown to preview HTML in `updateViewModeText`,
call `diagramRenderBridge.setRawMarkdown(getTextString())` so TikZ rendering
can use the unmodified source instead of Flexmark's HTML output.

Remove `MarkorDiagramBridge` and call `detachWebView()` in `onDestroyView()`.
The bundled Inject Head template leaves its prior SVG/TikZ repair paths disabled
when this bridge is present; its Mermaid, KaTeX, print controls, and annotations
remain independent.

Annotation JSON now uses `<notePath>.ink.json` (for example
`Polity.md.ink.json`). `AiAnnotationStore` reads legacy `<notePath>.annot` and
`<notePath>.annot.json` files and migrates them to `.ink.json`. Both current and
legacy companion files are filtered from the file browser.

In `GsFileBrowserListAdapter.java`, add the store import inside the existing AI
hook import block. In `_loadFolder()`, after all regular and virtual entries
have been added and before `GsCollectionUtils.deduplicate(newData)`, filter
both current and legacy annotation files:

```java
// >>> AI_ASSISTANT_HOOK_START
for (int index = newData.size() - 1; index >= 0; index--) {
    final File entry = newData.get(index);
    if (AiAnnotationStore.isAnnotationFile(entry)
            || AiAnnotationStore.isLegacyAnnotationFileName(entry.getName())) {
        newData.remove(index);
    }
}
// <<< AI_ASSISTANT_HOOK_END
```

In its `FilenameFilter.accept()` implementation, include the same exclusions in
the final result:

```java
// >>> AI_ASSISTANT_HOOK_START
final boolean annotationYes = !AiAnnotationStore.isAnnotationFile(f)
        && !AiAnnotationStore.isLegacyAnnotationFileName(filename);
// <<< AI_ASSISTANT_HOOK_END
return filterYes && dotYes && selFileYes && annotationYes;
```

In `GsFileBrowserFragment.java`, snapshot the selected files before starting
the delete thread. Immediately after `deleteSelectedItems(...)`, remove each
selected file or folder's sibling sidecar:

```java
// >>> AI_ASSISTANT_HOOK_START
for (File deletedFile : filesToDelete) {
    if (deletedFile.exists()) {
        continue;
    }
    try {
        AiAnnotationStore.deleteCompanionAnnotation(deletedFile);
    } catch (IOException exception) {
        android.util.Log.e("MarkorAnnotations",
                "Could not delete a note's annotation sidecar.", exception);
    }
}
// <<< AI_ASSISTANT_HOOK_END
```

Keep the `IOException` handling from the hook: log failures and show a
main-thread toast rather than silently ignoring them. Recursive folder deletion
already removes sidecars contained inside the folder; this hook also handles a
sidecar belonging to the selected folder itself.

The rename dialog and move implementation know the actual destination path,
unlike the browser's rename completion callback. Keep their small companion
hooks at the successful rename/move operation:

Add `net.gsantner.markor.ai_assistant.AiAnnotationStore` imports inside AI
hook blocks in `WrRenameDialog.java` and `WrMarkorSingleton.java`. In
`WrRenameDialog`, after a successful filename change:

```java
// >>> AI_ASSISTANT_HOOK_START
if (renamed && filenameChanged) {
    try {
        AiAnnotationStore.moveOrRenameCompanionAnnotation(file,
                new File(file.getParentFile(), newFileName));
    } catch (IOException exception) {
        android.util.Log.e("MarkorAnnotations",
                "Could not move a renamed note's annotation sidecar.", exception);
        android.widget.Toast.makeText(_dialog.getContext(),
                "The note was renamed, but its annotation sidecar could not be moved.",
                android.widget.Toast.LENGTH_LONG).show();
    }
}
// <<< AI_ASSISTANT_HOOK_END
```

In `WrMarkorSingleton.moveFile()`, before moving the note:

```java
// >>> AI_ASSISTANT_HOOK_START
try {
    AiAnnotationStore.moveOrRenameCompanionAnnotation(file, dest);
} catch (IOException exception) {
    android.util.Log.e("MarkorAnnotations",
            "Could not move a note's annotation sidecar.", exception);
    showAnnotationMoveError(context);
    return false;
}
// <<< AI_ASSISTANT_HOOK_END
```

If the note move fails, move the sidecar back to the original path. Both paths
log and surface I/O failures. No changes to `GitHubNotesSyncHelper` are needed:
`isSyncablePath("Polity.md.ink.json")` is true.

## Event-driven GitHub Notes auto-sync

`GitHubAutoSyncManager` is created and owned by `AiAssistantModule`. Its existing
lifecycle observer calls `onResume()` to perform a cooldown-checked silent pull
and `onStop()` to flush dirty notes. The observer also shuts down its
`ScheduledExecutorService` on stop; no service, wake lock, periodic worker, or
manifest permission is added. Connectivity is checked on the worker with a
short TCP reachability probe to `api.github.com`; when offline, work is left
dirty and retried only on a later resume, edit, or stop event.

The two `DocumentEditAndViewFragment.java` hooks are:

* After a successful changed note save, call
  `aiAssistantModule.markGitHubSyncDirty(_document.file)`. The manager filters
  for `.md`, `.txt`, `.html`, `.htm`, and state/annotation sidecars and applies
  a two-minute debounce.
* Construct `AiAnnotationWebBridge` with a save callback that calls
  `markGitHubSyncDirty(AiAnnotationStore.sidecarFile(noteFile))`. The bridge
  invokes it only after the `.ink.json` write/delete succeeds.

The GitHub Sync settings dialog adds an Auto-Sync switch stored in AI
`SharedPreferences`. Automatic pushes use the existing two-way planner with
deletions disabled, so remote changes are fetched/merged before local changes
are pushed without silently applying deletion plans. Manual plan/execute phases
share the auto-sync single-flight lock and successful manual syncs reset the
cooldown and pending debounce state.

## Standalone HTML browser

Copy `AiHtmlBrowserHelper.java` and the HTML state helper/bridge classes with
this package. They own standalone `.html` / `.htm` detection, raw-file WebView
rendering, browser settings and clients, localStorage hydration and mirroring,
dialogs, external-link routing, file selection, and downloads. No Gradle,
resource, layout, or manifest changes are required.

In `DocumentEditAndViewFragment.java`, keep the following marked hooks together
with the helper:

* The class-field hook stores the active HTML download bridge and file-picker
  callback. The file picker uses the fragment's activity-result callback and
  `FileChooserParams.createIntent()` (`ACTION_GET_CONTENT`); it cancels a prior
  or abandoned chooser callback.
* The post-document-validation hook computes whether the current document is
  standalone HTML. The WebView setup hook selects the HTML WebView/Chrome
  clients, settings and download bridge only for these files. Other formats
  restore Markor's default viewport, mixed-content, and background settings and
  keep Markor's current clients, Android callback and annotation bridge.
* The `onPageFinished` hook skips Markdown annotations for standalone HTML.
  The HTML WebView client adds only a click listener for `blob:` download links.
* The preview-state hook makes HTML open in View Mode by default. An explicit
  launch request (including a line-number request) can still request Edit Mode;
  the existing toolbar Edit action remains available.
* The `updateViewModeText()` hook passes the editor's raw source directly to
  `loadDataWithBaseURL` with the source file's parent directory as base URL.
  This bypasses all Markor converters and injected Markdown templates.
* The Back and activity-result hook navigates WebView history before leaving the
  HTML document, and returns selected URIs or cancellation to the HTML input.
* The `onDestroyView()` hook removes the download interface and cancels any
  outstanding file chooser.

Do not broaden any of these branches to Markdown or other formats. Applying AI
changes already saves the editor and refreshes the visible preview through the
existing callback, so HTML is reloaded from the updated raw source.

For quiz `localStorage` sync, the HTML-only setup hook also attaches
`HtmlStateSyncBridge` before the first page load. `updateViewModeText()` passes
that bridge to `loadRawHtml()`, which inserts the shim immediately after the
opening `<head>` (or creates a head when absent); hydration therefore runs
before quiz scripts. The shim batches localStorage changes and flushes on
`pagehide`, hidden visibility, and the fragment's `onPause()` hook.
`onDestroyView()` removes the JavaScript interface. State is stored in hidden
`.filename.html.state.json` / `.filename.htm.state.json` files; a legacy visible
sidecar is atomically migrated on first read. GitHub sync explicitly includes
these hidden sidecars while continuing to ignore unrelated dotfiles. Successful
sidecar writes mark the state file dirty for event-driven sync. The sync helper
merges per-key tombstones and concurrent JSON objects; a stale branch update is
fetched and merged once before retrying. Quiz source files are never modified.

## View Mode fullscreen

Copy `AiFullscreenHelper.java` with the `ai_assistant/` package. The helper owns
immersive system bars, toolbar and bottom-bar visibility, WebView sizing, the
floating exit control, and exact prior AI-button visibility. `AiAssistantModule`
exposes its existing floating button to this helper; no layout, menu-resource,
string, Gradle, or manifest changes are needed.

In `DocumentEditAndViewFragment.java`, keep the marked fullscreen hooks:

* The field hook holds one controller and a menu item ID. The menu hook adds
  `Fullscreen` programmatically with `SHOW_AS_ACTION_NEVER`, visible only in
  View Mode; its title tracks the active state.
* The mode-switch hook exits fullscreen before Edit Mode changes the toolbar or
  bottom bar.
* The Back hook navigates HTML WebView history first while fullscreen, then
  exits fullscreen rather than closing the document. Back exits immediately
  for other View Mode documents.
* The `onDestroyView()` hook restores bars, toolbar, bottom bar, WebView margin,
  and AI-button visibility before teardown.

Keep all fullscreen layout and system-bar operations inside
`AiFullscreenHelper.java`; the fragment hooks only connect menu, mode, Back,
and lifecycle events.

## HTML-aware AI context

Copy the `ai_assistant/` changes as a unit. `AiHtmlContextHelper.java` extracts
readable study text from standalone `.html` / `.htm` sources, falls back from a
visible WebView DOM after 500 ms, parses HTML sections into the shared
`MarkdownSectionParser.Section` model, and provides HTML-aware logical blocks
and safe HTML insertion for study output. Its section offsets refer to the raw
HTML source; do not apply `MarkdownSectionReplacement` to HTML sections.

`AiAssistantModule.java` selects those HTML-only paths for study tools, section
pickers, editing, note creation, and output insertion. HTML edits use the raw
document and a dedicated JSON-patch instruction; the existing diff preview
validates required closing tags before applying. Study tools receive visible
DOM text when available and readable source text otherwise. The existing
Markdown paths, prompts, and provider context selection remain unchanged.

`AiHtmlBrowserHelper.java` tracks the WebView for each HTML file and retains
the latest ten JavaScript errors/warnings for the active document. The edit
prompt includes those messages when an HTML edit/debug request is submitted.
No new fragment hook, resource, Gradle dependency, or manifest permission is
needed for HTML AI context.

The HTML section parser prioritizes quiz objects in script blocks, then quiz
cards and semantic headings/containers, and finally readable-text chunks. The
JavaScript tokenizer accepts unquoted keys, quoted/template strings, comments,
and trailing commas. In View Mode, a bounded WebView probe adds the visible
question and runtime quiz globals to the Section picker; selected section
content is clean structured question/options/answer/explanation text. HTML
quiz edit prompts include the detected source variable, object keys, count,
and array line range when available.

## Unified vector annotations

Keep the single `#markor-annot-layer` implementation in
`AiAnnotationWebBridge.java`; do not add a second SVG layer or a separate
WebView bridge. It wraps rendered content at runtime, uses a shared
`canvasWidth` with fit-to-width scaling, and persists strokes in
`<notePath>.ink.json` without changing Markdown. The store migrates existing
`.annot` and `.annot.json` companions, and the non-hidden JSON sidecar is
included in GitHub Notes Sync.

The fragment hook remains limited to creating/attaching `AiAnnotationWebBridge`,
injecting it after page load, flushing it during pause/teardown, and removing
its JavaScript interface. Keep layout, SVG, stylus input, and native toolbar
behavior in the `ai_assistant/` package. Print output is CSS-only; do not add
`beforeprint` DOM-mutation loops or touch-gesture interception for scrolling.
