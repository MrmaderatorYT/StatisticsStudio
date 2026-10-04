package com.ccs.statisticstudio.data;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;

/**
 * Random-access byte reader over a memory-mapped file.
 *
 * <p>A {@code .dta} file is read through {@code mmap} rather than being slurped into the
 * Java heap: the operating system pages in only the parts actually touched, so opening a
 * multi-hundred-megabyte panel on a tablet costs virtual address space instead of heap,
 * and never trips {@code OutOfMemoryError}.
 *
 * <p>{@link MappedByteBuffer} addresses at most {@link Integer#MAX_VALUE} bytes, so files
 * larger than that are covered by a series of overlapping windows; reads that straddle a
 * window boundary are stitched together byte by byte.
 */
public class DtaByteSource implements Closeable {

    /** Window size, comfortably below the 2 GiB addressing limit of a single mapping. */
    private static final long WINDOW_SIZE = 1L << 30;
    /**
     * Overlap between consecutive windows, so any single primitive (at most 8 bytes) or
     * short string read that starts inside a window can be completed within it.
     */
    private static final long WINDOW_OVERLAP = 1L << 16;

    private final RandomAccessFile raf;
    private final FileChannel channel;
    private final MappedByteBuffer[] windows;
    private final long size;

    private boolean bigEndian;
    private long position;

    public DtaByteSource(File file) throws IOException {
        this.raf = new RandomAccessFile(file, "r");
        this.channel = raf.getChannel();
        this.size = channel.size();

        int windowCount = (int) Math.max(1, (size + WINDOW_SIZE - 1) / WINDOW_SIZE);
        this.windows = new MappedByteBuffer[windowCount];
        for (int i = 0; i < windowCount; i++) {
            long start = (long) i * WINDOW_SIZE;
            long len = Math.min(WINDOW_SIZE + WINDOW_OVERLAP, size - start);
            windows[i] = channel.map(FileChannel.MapMode.READ_ONLY, start, Math.max(0, len));
        }
        this.position = 0;
    }

    /** Byte order declared by the file's {@code <byteorder>} tag. */
    public void setBigEndian(boolean bigEndian) {
        this.bigEndian = bigEndian;
    }

    public boolean isBigEndian() {
        return bigEndian;
    }

    public long size() {
        return size;
    }

    public long position() {
        return position;
    }

    public void seek(long pos) {
        if (pos < 0 || pos > size) {
            throw new IndexOutOfBoundsException("seek " + pos + " outside file of " + size + " bytes");
        }
        this.position = pos;
    }

    public void skip(long bytes) {
        seek(position + bytes);
    }

    public boolean hasRemaining(long bytes) {
        return position + bytes <= size;
    }

    // ---- Primitive reads ----

    public int readU8() {
        return byteAt(position++) & 0xFF;
    }

    public byte readI8() {
        return byteAt(position++);
    }

    public int readU16() {
        byte[] b = readBytes(2);
        if (bigEndian) {
            return ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);
        }
        return ((b[1] & 0xFF) << 8) | (b[0] & 0xFF);
    }

    public short readI16() {
        return (short) readU16();
    }

    public long readU32() {
        return readI32() & 0xFFFFFFFFL;
    }

    public int readI32() {
        byte[] b = readBytes(4);
        if (bigEndian) {
            return ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
        }
        return ((b[3] & 0xFF) << 24) | ((b[2] & 0xFF) << 16) | ((b[1] & 0xFF) << 8) | (b[0] & 0xFF);
    }

    public long readI64() {
        byte[] b = readBytes(8);
        long v = 0;
        if (bigEndian) {
            for (int i = 0; i < 8; i++) {
                v = (v << 8) | (b[i] & 0xFF);
            }
        } else {
            for (int i = 7; i >= 0; i--) {
                v = (v << 8) | (b[i] & 0xFF);
            }
        }
        return v;
    }

    /** Reads an unsigned little/big-endian integer of {@code n} bytes (used for strL offsets). */
    public long readUInt(int n) {
        byte[] b = readBytes(n);
        long v = 0;
        if (bigEndian) {
            for (int i = 0; i < n; i++) {
                v = (v << 8) | (b[i] & 0xFF);
            }
        } else {
            for (int i = n - 1; i >= 0; i--) {
                v = (v << 8) | (b[i] & 0xFF);
            }
        }
        return v;
    }

    public float readFloat() {
        return Float.intBitsToFloat(readI32());
    }

    public double readDouble() {
        return Double.longBitsToDouble(readI64());
    }

    public byte[] readBytes(int n) {
        byte[] out = new byte[n];
        readInto(out, n);
        return out;
    }

    public void readInto(byte[] dst, int n) {
        if (position + n > size) {
            throw new IndexOutOfBoundsException("read of " + n + " bytes at " + position
                    + " runs past the end of a " + size + "-byte file");
        }
        int wi = windowIndex(position);
        int offset = (int) (position - (long) wi * WINDOW_SIZE);
        MappedByteBuffer w = windows[wi];
        if (offset + n <= w.limit()) {
            // Fast path: the whole read lives inside one mapping.
            ByteBuffer dup = w.duplicate();
            dup.position(offset);
            dup.get(dst, 0, n);
        } else {
            for (int i = 0; i < n; i++) {
                dst[i] = byteAt(position + i);
            }
        }
        position += n;
    }

    private byte byteAt(long pos) {
        if (pos < 0 || pos >= size) {
            throw new IndexOutOfBoundsException("byte " + pos + " outside file of " + size + " bytes");
        }
        int wi = windowIndex(pos);
        int offset = (int) (pos - (long) wi * WINDOW_SIZE);
        return windows[wi].get(offset);
    }

    private int windowIndex(long pos) {
        return (int) Math.min(windows.length - 1, pos / WINDOW_SIZE);
    }

    // ---- Text helpers ----

    /**
     * Reads a fixed-width, null-padded field and trims it at the first NUL, the way every
     * name and label field in a {@code .dta} file is stored.
     */
    public String readFixedString(int width) {
        byte[] raw = readBytes(width);
        int end = raw.length;
        for (int i = 0; i < raw.length; i++) {
            if (raw[i] == 0) {
                end = i;
                break;
            }
        }
        return new String(raw, 0, end, StandardCharsets.UTF_8).trim();
    }

    /** Reads {@code n} raw bytes and decodes them as UTF-8 text, trimming trailing NULs. */
    public String readText(int n) {
        return readFixedString(n);
    }

    /** Reads the next {@code n} bytes and compares them with {@code expected}. */
    public boolean matches(String expected) {
        byte[] want = expected.getBytes(StandardCharsets.US_ASCII);
        if (!hasRemaining(want.length)) return false;
        long start = position;
        byte[] got = readBytes(want.length);
        for (int i = 0; i < want.length; i++) {
            if (got[i] != want[i]) {
                position = start;
                return false;
            }
        }
        return true;
    }

    /**
     * Consumes an XML-style tag such as {@code <header>}, failing loudly when the file
     * does not contain what the specification says it should at this offset.
     */
    public void expectTag(String tag) {
        long start = position;
        if (!matches(tag)) {
            byte[] preview = new byte[(int) Math.min(24, size - start)];
            long saved = position;
            position = start;
            readInto(preview, preview.length);
            position = saved;
            throw new IllegalStateException("malformed .dta file: expected " + tag + " at byte "
                    + start + " but found \"" + new String(preview, StandardCharsets.ISO_8859_1).trim() + "\"");
        }
    }

    /** Reads everything up to the next {@code '<'}, which closes a value-carrying tag. */
    public String readUntilTagStart() {
        StringBuilder sb = new StringBuilder();
        while (position < size) {
            byte b = byteAt(position);
            if (b == '<') break;
            sb.append((char) (b & 0xFF));
            position++;
        }
        return sb.toString();
    }

    /** Searches forward for a byte pattern, returning its absolute offset or -1. */
    public long indexOf(String needle, long from) {
        byte[] pattern = needle.getBytes(StandardCharsets.US_ASCII);
        outer:
        for (long i = Math.max(0, from); i + pattern.length <= size; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (byteAt(i + j) != pattern[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    @Override
    public void close() throws IOException {
        try {
            channel.close();
        } finally {
            raf.close();
        }
    }
}
