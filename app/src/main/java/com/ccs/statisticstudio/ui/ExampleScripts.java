package com.ccs.statisticstudio.ui;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Example do-files bundled under assets/examples. */
public final class ExampleScripts {

    public static final String DIR = "examples";

    private ExampleScripts() {
    }

    public static List<String> list(Context ctx) {
        List<String> out = new ArrayList<>();
        try {
            String[] files = ctx.getAssets().list(DIR);
            if (files != null) {
                Arrays.sort(files);
                for (String f : files) {
                    if (f.toLowerCase(Locale.ROOT).endsWith(".do")) out.add(f);
                }
            }
        } catch (IOException ignored) {
            // No examples folder: return the empty list.
        }
        return out;
    }

    /** "02_panel_wages.do" -> "panel wages". */
    public static String displayName(String file) {
        String n = file;
        if (n.toLowerCase(Locale.ROOT).endsWith(".do")) n = n.substring(0, n.length() - 3);
        n = n.replaceFirst("^\\d+_", "");
        return n.replace('_', ' ');
    }

    public static String read(Context ctx, String file) throws IOException {
        try (InputStream is = ctx.getAssets().open(DIR + "/" + file)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = is.read(buf)) > 0) bos.write(buf, 0, r);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
