package com.ccs.statisticstudio.ui.autocomplete;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.List;

/** Reading session state the command thread is changing never fails the typing thread. */
public class AndroidDataSourceReadTest {

    @Test
    public void retriesOnceWhenTheDataChangesUnderTheCopy() {
        int[] calls = {0};
        List<String> got = AndroidDataSource.read(() -> {
            if (calls[0]++ == 0) throw new ConcurrentModificationException();
            return Arrays.asList("price", "mpg");
        }, Collections.<String>emptyList());
        assertEquals(Arrays.asList("price", "mpg"), got);
        assertEquals(2, calls[0]);
    }

    @Test
    public void keepsTheLastGoodListWhileTheDataKeepsChanging() {
        List<String> last = Arrays.asList("price");
        List<String> got = AndroidDataSource.read(() -> {
            throw new ArrayIndexOutOfBoundsException();
        }, last);
        assertSame(last, got);
    }
}
