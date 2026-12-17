package net.gsantner.markor.ai_assistant;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class GitHubAutoSyncManager {
    static final long AUTO_PULL_COOLDOWN_MS = 10 * 60 * 1000L;
    static final long AUTO_PUSH_DEBOUNCE_MS = 120_000L;
    static final long ERROR_BACKOFF_MS = 5 * 60 * 1000L;
    private static final String LOG_TAG = "GitHubAutoSync";
    private static final String GITHUB_API_HOST = "api.github.com";
    private static final int CONNECT_TIMEOUT_MS = 2_000;
    private static final AtomicBoolean SYNC_RUNNING = new AtomicBoolean(false);

    interface Clock {
        long now();
    }

    interface Cancellable {
        void cancel();
    }

    interface Scheduler {
        Cancellable schedule(Runnable task, long delayMs);

        void shutdown();
    }

    interface StateStore {
        boolean isAutoSyncEnabled();

        String getGitHubPat();

        String getGitHubRepo();

        String getGitHubBranch();

        long getLastSyncMs();

        void setLastSyncMs(long timestampMs);

        boolean isDirty();

        long getDirtySinceMs();

        void setDirty(boolean dirty, long dirtySinceMs);

        long getBackoffUntilMs();

        void setBackoffUntilMs(long timestampMs);
    }

    interface RootProvider {
        File getSyncRoot();
    }

    interface CurrentFileProvider {
        File getCurrentFile();
    }

    interface ReachabilityProbe {
        boolean isOnline();
    }

    interface SyncRunner {
        SyncResult run(File root, GitHubNotesSyncHelper.SyncConfig config,
                GitHubNotesSyncHelper.SyncMode mode) throws IOException;
    }

    interface Listener {
        void onPulledFiles(int count);

        void onAuthenticationFailure();
    }

    static final class SyncResult {
        final int pulledCount;
        final int conflictCount;

        SyncResult(final int pulledCount, final int conflictCount) {
            this.pulledCount = pulledCount;
            this.conflictCount = conflictCount;
        }
    }

    static final class SyncLease {
        private final AtomicBoolean released = new AtomicBoolean(false);

        void release() {
            if (released.compareAndSet(false, true)) {
                SYNC_RUNNING.set(false);
            }
        }
    }

    private static final class ExecutorScheduler implements Scheduler {
        private ScheduledThreadPoolExecutor executor;

        @Override
        public synchronized Cancellable schedule(final Runnable task, final long delayMs) {
            if (executor == null || executor.isShutdown()) {
                final ThreadFactory threadFactory = runnable -> {
                    final Thread thread = new Thread(runnable, "markor-github-auto-sync");
                    thread.setDaemon(true);
                    return thread;
                };
                executor = new ScheduledThreadPoolExecutor(1, threadFactory);
                executor.setRemoveOnCancelPolicy(true);
            }
            final ScheduledFuture<?> future = executor.schedule(
                    task, Math.max(0L, delayMs), TimeUnit.MILLISECONDS);
            return () -> future.cancel(false);
        }

        @Override
        public synchronized void shutdown() {
            if (executor != null) {
                executor.shutdown();
                executor = null;
            }
        }
    }

    private static final class SettingsState implements StateStore {
        private final AiSettingsStore settings;

        SettingsState(final AiSettingsStore settings) {
            this.settings = settings;
        }

        @Override
        public boolean isAutoSyncEnabled() {
            return settings.isGitHubAutoSyncEnabled();
        }

        @Override
        public String getGitHubPat() {
            return settings.getGitHubPat();
        }

        @Override
        public String getGitHubRepo() {
            return settings.getGitHubRepo();
        }

        @Override
        public String getGitHubBranch() {
            return settings.getGitHubBranch();
        }

        @Override
        public long getLastSyncMs() {
            return settings.getGitHubLastSyncMs();
        }

        @Override
        public void setLastSyncMs(final long timestampMs) {
            settings.saveGitHubLastSyncMs(timestampMs);
        }

        @Override
        public boolean isDirty() {
            return settings.isGitHubAutoSyncDirty();
        }

        @Override
        public long getDirtySinceMs() {
            return settings.getGitHubAutoSyncDirtySinceMs();
        }

        @Override
        public void setDirty(final boolean dirty, final long dirtySinceMs) {
            settings.saveGitHubAutoSyncDirty(dirty, dirtySinceMs);
        }

        @Override
        public long getBackoffUntilMs() {
            return settings.getGitHubAutoSyncBackoffUntilMs();
        }

        @Override
        public void setBackoffUntilMs(final long timestampMs) {
            settings.saveGitHubAutoSyncBackoffUntilMs(timestampMs);
        }
    }

    private final Object taskLock = new Object();
    private final Object dirtyLock = new Object();
    private final StateStore state;
    private final RootProvider rootProvider;
    private final Clock clock;
    private final Scheduler scheduler;
    private final SyncRunner syncRunner;
    private final ReachabilityProbe reachabilityProbe;
    private final Listener listener;
    private Cancellable pendingTask;
    private long taskGeneration;
    private boolean resumed;
    private boolean stopped = true;

    public GitHubAutoSyncManager(final Context context, final AiSettingsStore settings,
            final RootProvider rootProvider, final CurrentFileProvider currentFileProvider,
            final Listener listener) {
        if (context == null || settings == null || rootProvider == null
                || currentFileProvider == null) {
            throw new IllegalArgumentException("Context, settings, and sync paths are required.");
        }
        final Context appContext = context.getApplicationContext();
        this.state = new SettingsState(settings);
        this.rootProvider = rootProvider;
        this.clock = System::currentTimeMillis;
        this.scheduler = new ExecutorScheduler();
        this.reachabilityProbe = GitHubAutoSyncManager::canReachGitHub;
        this.listener = listener == null ? noOpListener() : listener;
        this.syncRunner = (root, config, mode) -> {
            final GitHubNotesSyncHelper helper =
                    new GitHubNotesSyncHelper(appContext, currentFileProvider.getCurrentFile());
            final GitHubNotesSyncHelper.SyncPlan plan =
                    helper.planSync(root, config, mode, null);
            final GitHubNotesSyncHelper.SyncReport report = helper.executeSync(plan, false, null);
            return new SyncResult(report.getPulledCount(), report.getConflictCount());
        };
    }

    GitHubAutoSyncManager(final StateStore state, final RootProvider rootProvider,
            final Clock clock, final Scheduler scheduler, final SyncRunner syncRunner,
            final ReachabilityProbe reachabilityProbe, final Listener listener) {
        if (state == null || rootProvider == null || clock == null || scheduler == null
                || syncRunner == null || reachabilityProbe == null) {
            throw new IllegalArgumentException("Auto-sync dependencies are required.");
        }
        this.state = state;
        this.rootProvider = rootProvider;
        this.clock = clock;
        this.scheduler = scheduler;
        this.syncRunner = syncRunner;
        this.reachabilityProbe = reachabilityProbe;
        this.listener = listener == null ? noOpListener() : listener;
    }

    static SyncLease tryAcquireSyncLock() {
        return SYNC_RUNNING.compareAndSet(false, true) ? new SyncLease() : null;
    }

    public void onResume() {
        synchronized (taskLock) {
            resumed = true;
            stopped = false;
        }
        scheduleForCurrentState();
    }

    public void onStop() {
        synchronized (taskLock) {
            if (stopped) {
                return;
            }
            resumed = false;
            stopped = true;
            cancelPendingLocked();
            if (state.isDirty() && isConfiguredAndEnabled()) {
                scheduleLocked(GitHubNotesSyncHelper.SyncMode.TWO_WAY, 0L, true, true);
            } else {
                scheduler.shutdown();
            }
        }
    }

    public void onSettingsChanged() {
        scheduleForCurrentState();
    }

    public void markDirty(final File file) {
        if (!isTrackedFile(file)) {
            return;
        }
        final long now = clock.now();
        final long dirtySince;
        synchronized (dirtyLock) {
            dirtySince = state.isDirty()
                    ? Math.max(now, safeAdd(state.getDirtySinceMs(), 1L)) : now;
            state.setDirty(true, dirtySince);
        }
        synchronized (taskLock) {
            if (resumed && !stopped && isConfiguredAndEnabled()) {
                scheduleLocked(GitHubNotesSyncHelper.SyncMode.TWO_WAY,
                        remainingDelay(safeAdd(dirtySince, AUTO_PUSH_DEBOUNCE_MS), now),
                        false, false);
            }
        }
    }

    long getDirtySinceMs() {
        synchronized (dirtyLock) {
            return state.getDirtySinceMs();
        }
    }

    void onManualSyncCompleted(final GitHubNotesSyncHelper.SyncMode mode,
            final GitHubNotesSyncHelper.SyncReport report, final long dirtySinceAtStart) {
        if (report != null) {
            state.setLastSyncMs(report.getSyncTimeMs());
            state.setBackoffUntilMs(0L);
            synchronized (dirtyLock) {
                if (mode != GitHubNotesSyncHelper.SyncMode.PULL_ONLY
                        && report.getConflictCount() == 0
                        && state.getDirtySinceMs() == dirtySinceAtStart) {
                    state.setDirty(false, 0L);
                }
            }
        }
        scheduleForCurrentState();
    }

    void onManualSyncFinished() {
        scheduleForCurrentState();
    }

    private void scheduleForCurrentState() {
        final long now = clock.now();
        synchronized (taskLock) {
            if (!isConfiguredAndEnabled()) {
                cancelPendingLocked();
                return;
            }
            if (!resumed || stopped) {
                return;
            }
            if (state.isDirty()) {
                final long dirtyDue = state.getDirtySinceMs() <= 0L ? now
                        : safeAdd(state.getDirtySinceMs(), AUTO_PUSH_DEBOUNCE_MS);
                final long due = Math.max(dirtyDue, state.getBackoffUntilMs());
                scheduleLocked(GitHubNotesSyncHelper.SyncMode.TWO_WAY,
                        remainingDelay(due, now), false, false);
            } else if (isAutoPullDue(now)) {
                final long due = Math.max(safeAdd(state.getLastSyncMs(),
                        AUTO_PULL_COOLDOWN_MS), state.getBackoffUntilMs());
                scheduleLocked(GitHubNotesSyncHelper.SyncMode.PULL_ONLY,
                        state.getLastSyncMs() <= 0L
                                ? remainingDelay(state.getBackoffUntilMs(), now)
                                : remainingDelay(due, now),
                        false, false);
            } else {
                cancelPendingLocked();
            }
        }
    }

    private void scheduleLocked(final GitHubNotesSyncHelper.SyncMode mode, final long delayMs,
            final boolean allowWhenStopped, final boolean flush) {
        if (stopped && !allowWhenStopped) {
            return;
        }
        cancelPendingLocked();
        final long generation = ++taskGeneration;
        pendingTask = scheduler.schedule(() -> {
            synchronized (taskLock) {
                if (generation != taskGeneration) {
                    return;
                }
                pendingTask = null;
            }
            runAutomaticSync(mode, flush);
        }, delayMs);
        if (stopped) {
            scheduler.shutdown();
        }
    }

    private void cancelPendingLocked() {
        taskGeneration++;
        if (pendingTask != null) {
            pendingTask.cancel();
            pendingTask = null;
        }
    }

    private void runAutomaticSync(final GitHubNotesSyncHelper.SyncMode mode,
            final boolean flush) {
        if (!isConfiguredAndEnabled()) {
            return;
        }
        final long now = clock.now();
        if (now < state.getBackoffUntilMs()) {
            return;
        }
        if (mode == GitHubNotesSyncHelper.SyncMode.PULL_ONLY) {
            if (state.isDirty() || !isAutoPullDue(now)) {
                return;
            }
        } else if (!state.isDirty()
                || (!flush && !isPushDebounceDue(now))) {
            return;
        }

        final SyncLease lease = tryAcquireSyncLock();
        if (lease == null) {
            return;
        }
        boolean syncAttemptCompleted = false;
        try {
            if (!reachabilityProbe.isOnline()) {
                return;
            }
            final long syncStart = clock.now();
            if (!isConfiguredAndEnabled() || syncStart < state.getBackoffUntilMs()) {
                return;
            }
            if (mode == GitHubNotesSyncHelper.SyncMode.PULL_ONLY) {
                if (state.isDirty() || !isAutoPullDue(syncStart)) {
                    return;
                }
            } else if (!state.isDirty()
                    || (!flush && !isPushDebounceDue(syncStart))) {
                return;
            }
            final File root = rootProvider.getSyncRoot();
            if (root == null || !root.isDirectory()) {
                Log.w(LOG_TAG, "Automatic sync skipped because the local notes folder is unavailable.");
                return;
            }
            final GitHubNotesSyncHelper.SyncConfig config = new GitHubNotesSyncHelper.SyncConfig(
                    state.getGitHubPat(), state.getGitHubRepo(), state.getGitHubBranch());
            final long dirtySinceAtStart = state.getDirtySinceMs();
            final SyncResult result = syncRunner.run(root, config, mode);
            syncAttemptCompleted = true;
            final long completedAt = clock.now();
            state.setLastSyncMs(completedAt);
            state.setBackoffUntilMs(0L);
            synchronized (dirtyLock) {
                if (mode != GitHubNotesSyncHelper.SyncMode.PULL_ONLY
                        && result.conflictCount == 0 && state.isDirty()
                        && state.getDirtySinceMs() == dirtySinceAtStart) {
                    state.setDirty(false, 0L);
                }
            }
            if (result.pulledCount > 0) {
                listener.onPulledFiles(result.pulledCount);
            }
        } catch (IOException exception) {
            syncAttemptCompleted = true;
            final long failedAt = clock.now();
            state.setBackoffUntilMs(safeAdd(failedAt, ERROR_BACKOFF_MS));
            synchronized (dirtyLock) {
                if (!state.isDirty()) {
                    state.setDirty(true, failedAt);
                }
            }
            Log.w(LOG_TAG, "Automatic GitHub sync failed; waiting for a later app event.", exception);
            if (GitHubNotesSyncHelper.isAuthenticationFailure(exception)) {
                listener.onAuthenticationFailure();
            }
        } finally {
            lease.release();
            if (syncAttemptCompleted) {
                scheduleForCurrentState();
            }
        }
    }

    private boolean isConfiguredAndEnabled() {
        return state.isAutoSyncEnabled()
                && !isEmpty(state.getGitHubPat())
                && !isEmpty(state.getGitHubRepo());
    }

    private boolean isAutoPullDue(final long now) {
        final long lastSyncMs = state.getLastSyncMs();
        return lastSyncMs <= 0L
                || (now >= lastSyncMs && now - lastSyncMs >= AUTO_PULL_COOLDOWN_MS);
    }

    private boolean isPushDebounceDue(final long now) {
        final long dirtySinceMs = state.getDirtySinceMs();
        return dirtySinceMs <= 0L
                || now >= safeAdd(dirtySinceMs, AUTO_PUSH_DEBOUNCE_MS);
    }

    private static boolean isTrackedFile(final File file) {
        if (file == null) {
            return false;
        }
        final String name = file.getName().toLowerCase(java.util.Locale.ROOT);
        return name.endsWith(".md") || name.endsWith(".txt") || name.endsWith(".ink.json")
                || name.endsWith(".html") || name.endsWith(".htm")
                || HtmlStateStorageHelper.isHtmlStatePath(name);
    }

    private static boolean canReachGitHub() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(GITHUB_API_HOST, 443), CONNECT_TIMEOUT_MS);
            return true;
        } catch (IOException exception) {
            return false;
        }
    }

    private static Listener noOpListener() {
        return new Listener() {
            @Override
            public void onPulledFiles(final int count) {
            }

            @Override
            public void onAuthenticationFailure() {
            }
        };
    }

    private static boolean isEmpty(final String value) {
        return value == null || value.trim().isEmpty();
    }

    private static long remainingDelay(final long dueAtMs, final long now) {
        return dueAtMs <= now ? 0L : dueAtMs - now;
    }

    private static long safeAdd(final long first, final long second) {
        return first > Long.MAX_VALUE - second ? Long.MAX_VALUE : first + second;
    }
}
