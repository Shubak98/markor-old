package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class GitHubAutoSyncManagerTest {
    @Test
    public void autoPullHonorsCooldownConfigurationAndConnectivity() {
        final TestEnvironment environment = new TestEnvironment();
        environment.state.lastSyncMs =
                environment.clock.now() - GitHubAutoSyncManager.AUTO_PULL_COOLDOWN_MS + 1L;
        environment.manager.onResume();
        environment.scheduler.runDue();
        assertThat(environment.runner.callCount).isZero();

        environment.state.lastSyncMs =
                environment.clock.now() - GitHubAutoSyncManager.AUTO_PULL_COOLDOWN_MS;
        environment.manager.onResume();
        environment.scheduler.runDue();
        assertThat(environment.runner.modes)
                .containsExactly(GitHubNotesSyncHelper.SyncMode.PULL_ONLY);

        final TestEnvironment unconfigured = new TestEnvironment();
        unconfigured.state.repo = "";
        unconfigured.manager.onResume();
        unconfigured.scheduler.runDue();
        assertThat(unconfigured.runner.callCount).isZero();

        final TestEnvironment offline = new TestEnvironment();
        offline.online = false;
        offline.manager.onResume();
        offline.scheduler.runDue();
        assertThat(offline.runner.callCount).isZero();
    }

    @Test
    public void autoPushDebouncesEditsAndSkipsWhenClean() {
        final TestEnvironment environment = new TestEnvironment();
        environment.state.lastSyncMs = environment.clock.now();
        environment.manager.onResume();
        environment.scheduler.runDue();
        assertThat(environment.runner.callCount).isZero();

        environment.manager.markDirty(new File("quiz.html.state.json"));
        environment.scheduler.advanceBy(60_000L);
        environment.manager.markDirty(new File("second.txt"));
        environment.scheduler.advanceBy(GitHubAutoSyncManager.AUTO_PUSH_DEBOUNCE_MS - 1L);
        assertThat(environment.runner.callCount).isZero();
        environment.scheduler.advanceBy(1L);

        assertThat(environment.runner.modes)
                .containsExactly(GitHubNotesSyncHelper.SyncMode.TWO_WAY);
        assertThat(environment.state.dirty).isFalse();
    }

    @Test
    public void onStopFlushesDirtyNotesImmediately() {
        final TestEnvironment environment = new TestEnvironment();
        environment.manager.onResume();
        environment.manager.markDirty(new File("notes.md"));
        environment.manager.onStop();

        environment.scheduler.runDue();

        assertThat(environment.runner.modes)
                .containsExactly(GitHubNotesSyncHelper.SyncMode.TWO_WAY);
    }

    @Test
    public void manualSyncLeasePreventsAnAutomaticSyncFromOverlapping() {
        final TestEnvironment environment = new TestEnvironment();
        final GitHubAutoSyncManager.SyncLease lease =
                GitHubAutoSyncManager.tryAcquireSyncLock();
        assertThat(lease).isNotNull();
        try {
            environment.manager.onResume();
            environment.scheduler.runDue();
            assertThat(environment.runner.callCount).isZero();
        } finally {
            lease.release();
        }

        environment.manager.onManualSyncFinished();
        environment.scheduler.runDue();
        assertThat(environment.runner.callCount).isEqualTo(1);
    }

    @Test
    public void automaticFailureKeepsDirtyStateUntilBackoffExpires() {
        final TestEnvironment environment = new TestEnvironment();
        environment.runner.failNext = true;
        environment.manager.onResume();
        environment.scheduler.runDue();

        assertThat(environment.state.dirty).isTrue();
        assertThat(environment.state.backoffUntilMs)
                .isEqualTo(environment.clock.now() + GitHubAutoSyncManager.ERROR_BACKOFF_MS);

        environment.manager.onResume();
        environment.scheduler.advanceBy(GitHubAutoSyncManager.ERROR_BACKOFF_MS - 1L);
        assertThat(environment.runner.callCount).isEqualTo(1);
        assertThat(environment.state.dirty).isTrue();

        environment.scheduler.advanceBy(1L);
        assertThat(environment.runner.callCount).isEqualTo(2);
        assertThat(environment.runner.modes.get(1))
                .isEqualTo(GitHubNotesSyncHelper.SyncMode.TWO_WAY);
        assertThat(environment.state.dirty).isFalse();
    }

    private static final class TestEnvironment {
        final TestState state = new TestState();
        final TestClock clock = new TestClock();
        final TestScheduler scheduler = new TestScheduler(clock);
        final TestRunner runner = new TestRunner();
        boolean online = true;
        final GitHubAutoSyncManager manager = new GitHubAutoSyncManager(
                state, () -> new File("."), clock, scheduler, runner, () -> online, null);
    }

    private static final class TestState implements GitHubAutoSyncManager.StateStore {
        boolean enabled = true;
        String pat = "test-token";
        String repo = "owner/notes";
        String branch = "main";
        long lastSyncMs;
        boolean dirty;
        long dirtySinceMs;
        long backoffUntilMs;

        @Override
        public boolean isAutoSyncEnabled() {
            return enabled;
        }

        @Override
        public String getGitHubPat() {
            return pat;
        }

        @Override
        public String getGitHubRepo() {
            return repo;
        }

        @Override
        public String getGitHubBranch() {
            return branch;
        }

        @Override
        public long getLastSyncMs() {
            return lastSyncMs;
        }

        @Override
        public void setLastSyncMs(final long timestampMs) {
            lastSyncMs = timestampMs;
        }

        @Override
        public boolean isDirty() {
            return dirty;
        }

        @Override
        public long getDirtySinceMs() {
            return dirtySinceMs;
        }

        @Override
        public void setDirty(final boolean value, final long timestampMs) {
            dirty = value;
            dirtySinceMs = value ? timestampMs : 0L;
        }

        @Override
        public long getBackoffUntilMs() {
            return backoffUntilMs;
        }

        @Override
        public void setBackoffUntilMs(final long timestampMs) {
            backoffUntilMs = timestampMs;
        }
    }

    private static final class TestClock implements GitHubAutoSyncManager.Clock {
        private long nowMs = 1_000_000L;

        @Override
        public long now() {
            return nowMs;
        }

        void advanceBy(final long deltaMs) {
            nowMs += deltaMs;
        }
    }

    private static final class TestScheduler implements GitHubAutoSyncManager.Scheduler {
        private final TestClock clock;
        private final List<ScheduledTask> tasks = new ArrayList<>();

        TestScheduler(final TestClock clock) {
            this.clock = clock;
        }

        @Override
        public GitHubAutoSyncManager.Cancellable schedule(final Runnable task,
                final long delayMs) {
            final ScheduledTask scheduled = new ScheduledTask(
                    task, clock.now() + Math.max(0L, delayMs));
            tasks.add(scheduled);
            return () -> scheduled.cancelled = true;
        }

        @Override
        public void shutdown() {
        }

        void advanceBy(final long deltaMs) {
            clock.advanceBy(deltaMs);
            runDue();
        }

        void runDue() {
            while (true) {
                ScheduledTask next = null;
                for (ScheduledTask task : tasks) {
                    if (!task.cancelled && !task.ran && task.dueAtMs <= clock.now()
                            && (next == null || task.dueAtMs < next.dueAtMs)) {
                        next = task;
                    }
                }
                if (next == null) {
                    return;
                }
                next.ran = true;
                next.task.run();
            }
        }
    }

    private static final class ScheduledTask {
        final Runnable task;
        final long dueAtMs;
        boolean cancelled;
        boolean ran;

        ScheduledTask(final Runnable task, final long dueAtMs) {
            this.task = task;
            this.dueAtMs = dueAtMs;
        }
    }

    private static final class TestRunner implements GitHubAutoSyncManager.SyncRunner {
        final List<GitHubNotesSyncHelper.SyncMode> modes = new ArrayList<>();
        int callCount;
        boolean failNext;

        @Override
        public GitHubAutoSyncManager.SyncResult run(final File root,
                final GitHubNotesSyncHelper.SyncConfig config,
                final GitHubNotesSyncHelper.SyncMode mode) throws IOException {
            callCount++;
            modes.add(mode);
            if (failNext) {
                failNext = false;
                throw new IOException("temporary network failure");
            }
            return new GitHubAutoSyncManager.SyncResult(0, 0);
        }
    }
}
