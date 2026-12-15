package net.gsantner.markor.ai_assistant;

import java.util.ArrayDeque;
import java.util.Deque;

final class AiAnnotationHistory {
    private static final int MAX_ENTRIES = 100;
    // shortcut: cap undo snapshots at 8 MB; raise this if very large notes need deeper history.
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private final Deque<String> undo = new ArrayDeque<>();
    private final Deque<String> redo = new ArrayDeque<>();
    private int storedBytes;

    synchronized boolean checkpoint(final String strokesJson) {
        clearRedo();
        add(undo, strokesJson);
        trim();
        return !undo.isEmpty() && undo.peekLast() == strokesJson;
    }

    synchronized String undo(final String currentStrokesJson) {
        if (undo.isEmpty()) {
            return null;
        }
        final String previous = undo.removeLast();
        storedBytes -= previous.length();
        add(redo, currentStrokesJson);
        trim();
        return previous;
    }

    synchronized String redo(final String currentStrokesJson) {
        if (redo.isEmpty()) {
            return null;
        }
        final String next = redo.removeLast();
        storedBytes -= next.length();
        add(undo, currentStrokesJson);
        trim();
        return next;
    }

    synchronized void clear() {
        undo.clear();
        redo.clear();
        storedBytes = 0;
    }

    private void clearRedo() {
        for (String snapshot : redo) {
            storedBytes -= snapshot.length();
        }
        redo.clear();
    }

    private void add(final Deque<String> stack, final String snapshot) {
        stack.addLast(snapshot);
        storedBytes += snapshot.length();
    }

    private void trim() {
        while (undo.size() + redo.size() > MAX_ENTRIES || storedBytes > MAX_BYTES) {
            if (!undo.isEmpty()) {
                storedBytes -= undo.removeFirst().length();
            } else if (!redo.isEmpty()) {
                storedBytes -= redo.removeFirst().length();
            } else {
                break;
            }
        }
    }
}
