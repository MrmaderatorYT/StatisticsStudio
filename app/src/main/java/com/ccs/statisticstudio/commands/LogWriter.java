package com.ccs.statisticstudio.commands;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The destination opened by {@code log using}. Everything the console shows is mirrored
 * here, so a session can be replayed or attached to a paper.
 *
 * <p>Writes are flushed as they arrive rather than buffered until {@code log close}: on a
 * phone the process can be killed at any moment, and a log that only exists in memory
 * when that happens is worse than useless.
 */
public final class LogWriter {

    private final File file;
    private final boolean smcl;
    /** True for {@code cmdlog}: only the echoed command lines are recorded. */
    private final boolean commandsOnly;
    private Writer writer;
    private boolean suspended;

    public LogWriter(File file, boolean append, boolean smcl) throws IOException {
        this(file, append, smcl, false);
    }

    public LogWriter(File file, boolean append, boolean smcl, boolean commandsOnly) throws IOException {
        this.file = file;
        this.smcl = smcl;
        this.commandsOnly = commandsOnly;
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("could not create " + parent.getAbsolutePath());
        }
        this.writer = new OutputStreamWriter(new FileOutputStream(file, append), StandardCharsets.UTF_8);
        writeHeader(append);
    }

    private void writeHeader(boolean append) {
        String stamp = new SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.US).format(new Date());
        StringBuilder sb = new StringBuilder();
        if (smcl) sb.append("{smcl}\n");
        sb.append(append ? "-- log resumed --\n" : "-- log --\n");
        sb.append("       log: ").append(file.getAbsolutePath()).append('\n');
        sb.append("  log type: ").append(commandsOnly ? "cmdlog" : (smcl ? "smcl" : "text")).append('\n');
        sb.append(" opened on: ").append(stamp).append("\n\n");
        writeRaw(sb.toString());
    }

    public File getFile() {
        return file;
    }

    public boolean isSuspended() {
        return suspended;
    }

    /** {@code log off}: keeps the file open but stops recording. */
    public void suspend() {
        suspended = true;
    }

    /** {@code log on}: resumes recording into the already-open file. */
    public void resume() {
        suspended = false;
    }

    public void write(String text) {
        if (suspended || writer == null || text == null) return;
        if (commandsOnly) {
            // Commands are echoed with Stata's leading period; everything else is output.
            String trimmed = text.trim();
            if (!trimmed.startsWith(". ")) return;
            writeRaw(trimmed.substring(2).trim() + "\n");
            return;
        }
        writeRaw(text.endsWith("\n") ? text : text + "\n");
    }

    private void writeRaw(String text) {
        if (writer == null) return;
        try {
            writer.write(text);
            writer.flush();
        } catch (IOException e) {
            // A log that cannot be written must not take the session down with it.
            close();
        }
    }

    public void close() {
        if (writer == null) return;
        try {
            String stamp = new SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.US).format(new Date());
            writer.write("\n closed on: " + stamp + "\n");
            writer.flush();
            writer.close();
        } catch (IOException ignored) {
            // Already unwritable; nothing useful left to do.
        } finally {
            writer = null;
        }
    }
}
