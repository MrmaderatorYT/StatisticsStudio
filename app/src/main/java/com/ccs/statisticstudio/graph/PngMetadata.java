package com.ccs.statisticstudio.graph;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

/**
 * Small edits and checks on encoded PNG files.
 *
 * <p>Android's encoder writes no resolution, so a 3000-pixel export opens in Word at an
 * arbitrary physical size. {@link #withDpi} adds the standard {@code pHYs} chunk so the
 * figure lands at the intended print size. {@link #colorType} lets tests confirm that a
 * transparent export really carries an alpha channel.
 */
public final class PngMetadata {

    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    /** IHDR colour type for 8-bit RGBA. */
    public static final int COLOR_TYPE_RGBA = 6;
    /** IHDR colour type for 8-bit RGB without alpha. */
    public static final int COLOR_TYPE_RGB = 2;

    private PngMetadata() {
    }

    public static boolean isPng(byte[] data) {
        if (data == null || data.length < 8 + 25) return false;
        for (int i = 0; i < 8; i++) {
            if (data[i] != SIGNATURE[i]) return false;
        }
        return true;
    }

    /** The IHDR colour type, or -1 when {@code data} is not a PNG. */
    public static int colorType(byte[] data) {
        if (!isPng(data)) return -1;
        // Signature (8) + length (4) + "IHDR" (4) + width (4) + height (4) + bit depth (1).
        return data[8 + 8 + 8 + 1] & 0xFF;
    }

    public static int width(byte[] data) {
        return isPng(data) ? readInt(data, 16) : -1;
    }

    public static int height(byte[] data) {
        return isPng(data) ? readInt(data, 20) : -1;
    }

    /**
     * Returns a copy of {@code png} declaring {@code dpi} dots per inch, replacing any
     * existing {@code pHYs} chunk. Data that is not a PNG is returned unchanged.
     */
    public static byte[] withDpi(byte[] png, int dpi) {
        if (!isPng(png) || dpi <= 0) return png;
        long pixelsPerMetre = Math.round(dpi / 0.0254);

        ByteArrayOutputStream out = new ByteArrayOutputStream(png.length + 21);
        out.write(png, 0, 8);
        int pos = 8;
        boolean written = false;
        while (pos + 12 <= png.length) {
            int length = readInt(png, pos);
            if (length < 0 || pos + 12 + length > png.length) break;
            String type = new String(png, pos + 4, 4, StandardCharsets.US_ASCII);
            int chunkSize = 12 + length;
            if (!type.equals("pHYs")) {
                out.write(png, pos, chunkSize);
            }
            if (type.equals("IHDR") && !written) {
                byte[] data = new byte[9];
                putInt(data, 0, (int) pixelsPerMetre);
                putInt(data, 4, (int) pixelsPerMetre);
                data[8] = 1; // unit: metre
                writeChunk(out, "pHYs", data);
                written = true;
            }
            pos += chunkSize;
        }
        if (pos < png.length) out.write(png, pos, png.length - pos);
        return out.toByteArray();
    }

    /** Dots per inch declared by a {@code pHYs} chunk, or -1 when there is none. */
    public static int dpi(byte[] png) {
        if (!isPng(png)) return -1;
        int pos = 8;
        while (pos + 12 <= png.length) {
            int length = readInt(png, pos);
            if (length < 0 || pos + 12 + length > png.length) break;
            String type = new String(png, pos + 4, 4, StandardCharsets.US_ASCII);
            if (type.equals("pHYs") && length == 9 && png[pos + 8 + 8] == 1) {
                long ppm = readInt(png, pos + 8) & 0xFFFFFFFFL;
                return (int) Math.round(ppm * 0.0254);
            }
            pos += 12 + length;
        }
        return -1;
    }

    private static void writeChunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] header = new byte[8];
        putInt(header, 0, data.length);
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(typeBytes, 0, header, 4, 4);
        out.write(header, 0, 8);
        out.write(data, 0, data.length);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        byte[] c = new byte[4];
        putInt(c, 0, (int) crc.getValue());
        out.write(c, 0, 4);
    }

    private static int readInt(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }

    private static void putInt(byte[] b, int off, int v) {
        b[off] = (byte) (v >>> 24);
        b[off + 1] = (byte) (v >>> 16);
        b[off + 2] = (byte) (v >>> 8);
        b[off + 3] = (byte) v;
    }
}
