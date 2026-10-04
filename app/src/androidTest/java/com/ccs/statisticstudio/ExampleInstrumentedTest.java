package com.ccs.statisticstudio;

import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Checks that the instrumentation is talking to this app at all. */
@RunWith(AndroidJUnit4.class)
public class ExampleInstrumentedTest {

    @Test
    public void useAppContext() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        // A debug build carries an applicationIdSuffix so it can sit beside a release one,
        // so the package name is a prefix match rather than an equality.
        assertTrue("unexpected package " + context.getPackageName(),
                context.getPackageName().startsWith("com.ccs.statisticstudio"));
    }
}
