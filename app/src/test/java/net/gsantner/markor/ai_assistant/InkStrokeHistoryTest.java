package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public class InkStrokeHistoryTest {

    @Test
    public void supportsUndoRedoAndClearsRedoAfterANewCheckpoint() {
        final InkStrokeHistory history = new InkStrokeHistory();
        history.checkpoint("[]");

        assertThat(history.undo("[{\"id\":\"stroke-1\"}]")).isEqualTo("[]");
        assertThat(history.redo("[]")).isEqualTo("[{\"id\":\"stroke-1\"}]");
        assertThat(history.undo("[{\"id\":\"stroke-1\"}]")).isEqualTo("[]");
        history.checkpoint("[]");

        assertThat(history.redo("[]")).isNull();
        assertThat(history.undo("[{\"id\":\"stroke-2\"}]"))
                .isEqualTo("[]");
    }

    @Test
    public void clearingAllStrokesCanBeUndoneAndHistoryCanBeReset() {
        final InkStrokeHistory history = new InkStrokeHistory();
        history.checkpoint("[{\"id\":\"stroke-1\"}]");

        assertThat(history.undo("[]")).isEqualTo("[{\"id\":\"stroke-1\"}]");
        assertThat(history.redo("[{\"id\":\"stroke-1\"}]")).isEqualTo("[]");
        history.clear();

        assertThat(history.undo("[]")).isNull();
        assertThat(history.redo("[]")).isNull();
    }
}
