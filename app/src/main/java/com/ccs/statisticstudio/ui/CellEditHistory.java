package com.ccs.statisticstudio.ui;

import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.StatMissingValue;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Undo/redo stack for cell edits in the Data Browser.
 *
 * <p>Editing a value in place is only safe if it can be taken back, so every edit is
 * recorded as the pair (old value, new value) for one cell. Applying an undo pushes the
 * edit onto the redo stack and vice versa, which is the behaviour a spreadsheet user
 * expects from Ctrl+Z and Ctrl+Y.
 *
 * <p>The stack is bounded: a long editing session cannot grow without limit, and the
 * oldest edits fall off the far end.
 */
public class CellEditHistory {

    /** How many edits can be taken back. */
    private static final int MAX_DEPTH = 200;

    /** A single reversible change to one cell. */
    public static class Edit {
        public final Series column;
        public final int row;
        private final boolean numeric;
        private final double oldNumber;
        private final double newNumber;
        private final String oldText;
        private final String newText;

        private Edit(Series column, int row, boolean numeric,
                     double oldNumber, double newNumber, String oldText, String newText) {
            this.column = column;
            this.row = row;
            this.numeric = numeric;
            this.oldNumber = oldNumber;
            this.newNumber = newNumber;
            this.oldText = oldText;
            this.newText = newText;
        }

        static Edit numeric(Series column, int row, double oldValue, double newValue) {
            return new Edit(column, row, true, oldValue, newValue, null, null);
        }

        static Edit text(Series column, int row, String oldValue, String newValue) {
            return new Edit(column, row, false, Double.NaN, Double.NaN, oldValue, newValue);
        }

        void applyOld() {
            if (numeric) {
                column.setDouble(row, oldNumber);
            } else {
                column.setString(row, oldText);
            }
        }

        void applyNew() {
            if (numeric) {
                column.setDouble(row, newNumber);
            } else {
                column.setString(row, newText);
            }
        }

        /** True when the edit would not actually change anything. */
        boolean isNoOp() {
            if (numeric) {
                boolean bothMissing = StatMissingValue.isMissing(oldNumber)
                        && StatMissingValue.isMissing(newNumber);
                if (bothMissing) return true;
                if (StatMissingValue.isMissing(oldNumber) != StatMissingValue.isMissing(newNumber)) {
                    return false;
                }
                return oldNumber == newNumber;
            }
            return oldText != null && oldText.equals(newText);
        }

        public String describe() {
            return column.getName();
        }
    }

    private final Deque<Edit> undoStack = new ArrayDeque<>();
    private final Deque<Edit> redoStack = new ArrayDeque<>();

    /**
     * Writes {@code newValue} into a numeric cell and records the change.
     *
     * @return the recorded edit, or {@code null} when the value did not change
     */
    public Edit setNumeric(Series column, int row, double newValue) {
        Edit edit = Edit.numeric(column, row, column.getDouble(row), newValue);
        return commit(edit);
    }

    /**
     * Writes {@code newValue} into a string cell and records the change.
     *
     * @return the recorded edit, or {@code null} when the value did not change
     */
    public Edit setText(Series column, int row, String newValue) {
        Edit edit = Edit.text(column, row, column.getString(row), newValue);
        return commit(edit);
    }

    private Edit commit(Edit edit) {
        if (edit.isNoOp()) return null;
        edit.applyNew();
        push(undoStack, edit);
        // A fresh edit invalidates whatever the user had undone.
        redoStack.clear();
        return edit;
    }

    private static void push(Deque<Edit> stack, Edit edit) {
        stack.push(edit);
        while (stack.size() > MAX_DEPTH) {
            stack.removeLast();
        }
    }

    public boolean canUndo() {
        return !undoStack.isEmpty();
    }

    public boolean canRedo() {
        return !redoStack.isEmpty();
    }

    /** Reverts the most recent edit; returns it, or {@code null} when there is nothing to undo. */
    public Edit undo() {
        if (undoStack.isEmpty()) return null;
        Edit edit = undoStack.pop();
        edit.applyOld();
        push(redoStack, edit);
        return edit;
    }

    /** Re-applies the most recently undone edit; returns it, or {@code null} when there is none. */
    public Edit redo() {
        if (redoStack.isEmpty()) return null;
        Edit edit = redoStack.pop();
        edit.applyNew();
        push(undoStack, edit);
        return edit;
    }

    /** Forgets every recorded edit, for use when the dataset is replaced wholesale. */
    public void clear() {
        undoStack.clear();
        redoStack.clear();
    }

    public int undoDepth() {
        return undoStack.size();
    }

    public int redoDepth() {
        return redoStack.size();
    }
}
