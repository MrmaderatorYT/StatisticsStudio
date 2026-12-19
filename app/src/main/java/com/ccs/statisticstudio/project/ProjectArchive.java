package com.ccs.statisticstudio.project;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Backs a project folder up to a .zip stream and restores it again. Streams rather than
 * files are used so the UI can hand in Storage Access Framework streams (local storage,
 * Google Drive or any other document provider).
 *
 * <p>The archive holds one top-level folder named after the project. Restoring never
 * overwrites: a clash gets a " (2)", " (3)" ... suffix. Entries that would escape the
 * target folder ("zip slip") are rejected.
 */
public final class ProjectArchive {

    private ProjectArchive() {
    }

    /** Writes {@code projectDir} into {@code out} (which is closed). Returns the file count. */
    public static int backup(File projectDir, OutputStream out) throws IOException {
        if (projectDir == null || !projectDir.isDirectory()) {
            throw new IOException("project folder not found");
        }
        int[] count = {0};
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            String root = projectDir.getName() + "/";
            zip.putNextEntry(new ZipEntry(root));
            zip.closeEntry();
            addDir(zip, projectDir, root, count);
        }
        return count[0];
    }

    private static void addDir(ZipOutputStream zip, File dir, String prefix, int[] count) throws IOException {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        byte[] buf = new byte[16384];
        for (File f : kids) {
            String name = prefix + f.getName();
            if (f.isDirectory()) {
                zip.putNextEntry(new ZipEntry(name + "/"));
                zip.closeEntry();
                addDir(zip, f, name + "/", count);
            } else {
                ZipEntry e = new ZipEntry(name);
                e.setTime(f.lastModified());
                zip.putNextEntry(e);
                try (InputStream in = new FileInputStream(f)) {
                    int n;
                    while ((n = in.read(buf)) > 0) zip.write(buf, 0, n);
                }
                zip.closeEntry();
                count[0]++;
            }
        }
    }

    /**
     * Unpacks an archive made by {@link #backup} (or any zip) as a new project under
     * {@code rootDir}. When the zip has no single top-level folder, {@code fallbackName}
     * names the project. Returns the created project folder.
     */
    public static File restore(InputStream in, File rootDir, String fallbackName) throws IOException {
        File staging = new File(rootDir, ".restore-" + System.nanoTime());
        if (!staging.mkdirs()) throw new IOException("cannot create " + staging);
        try {
            String canonical = staging.getCanonicalPath() + File.separator;
            byte[] buf = new byte[16384];
            int files = 0;
            try (ZipInputStream zin = new ZipInputStream(in)) {
                ZipEntry e;
                while ((e = zin.getNextEntry()) != null) {
                    File target = new File(staging, e.getName());
                    if (!target.getCanonicalPath().startsWith(canonical)) {
                        throw new IOException("archive entry escapes the project folder: " + e.getName());
                    }
                    if (e.isDirectory()) {
                        target.mkdirs();
                        continue;
                    }
                    File parent = target.getParentFile();
                    if (parent != null) parent.mkdirs();
                    try (OutputStream out = new FileOutputStream(target)) {
                        int n;
                        while ((n = zin.read(buf)) > 0) out.write(buf, 0, n);
                    }
                    if (e.getTime() > 0) target.setLastModified(e.getTime());
                    files++;
                }
            }
            if (files == 0) throw new IOException("archive is empty or not a zip file");

            File[] top = staging.listFiles();
            File source;
            String name;
            if (top != null && top.length == 1 && top[0].isDirectory()) {
                source = top[0];
                name = top[0].getName();
            } else {
                source = staging;
                name = fallbackName == null || fallbackName.trim().isEmpty() ? "Restored" : fallbackName.trim();
            }
            name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            File dest = new File(rootDir, name);
            int k = 2;
            while (dest.exists()) dest = new File(rootDir, name + " (" + (k++) + ")");
            if (!source.renameTo(dest)) throw new IOException("cannot move restored project into place");
            dest.setLastModified(System.currentTimeMillis());
            return dest;
        } finally {
            deleteRecursive(staging);
        }
    }

    private static void deleteRecursive(File f) {
        if (!f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }
}
