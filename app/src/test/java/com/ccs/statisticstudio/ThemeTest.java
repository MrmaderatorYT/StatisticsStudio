package com.ccs.statisticstudio;

import android.graphics.Color;

import com.ccs.statisticstudio.parser.ParsedCommand;
import com.ccs.statisticstudio.parser.CommandParser;
import com.ccs.statisticstudio.theme.ThemeManager;

import org.junit.Test;

import static org.junit.Assert.*;

public class ThemeTest {

    @Test
    public void testThemeFromCode() {
        assertEquals(ThemeManager.AppTheme.DARK, ThemeManager.AppTheme.fromCode("dark"));
        assertEquals(ThemeManager.AppTheme.LIGHT, ThemeManager.AppTheme.fromCode("light"));
        assertEquals(ThemeManager.AppTheme.AMOLED, ThemeManager.AppTheme.fromCode("amoled"));
        assertEquals(ThemeManager.AppTheme.CLASSIC, ThemeManager.AppTheme.fromCode("classic"));
        assertEquals(ThemeManager.AppTheme.SYSTEM, ThemeManager.AppTheme.fromCode("system"));

        // Fuzzy matches
        assertEquals(ThemeManager.AppTheme.AMOLED, ThemeManager.AppTheme.fromCode("oled"));
        assertEquals(ThemeManager.AppTheme.CLASSIC, ThemeManager.AppTheme.fromCode("desktop"));
        assertEquals(ThemeManager.AppTheme.LIGHT, ThemeManager.AppTheme.fromCode("day"));
        assertEquals(ThemeManager.AppTheme.DARK, ThemeManager.AppTheme.fromCode("night"));
        assertEquals(ThemeManager.AppTheme.SYSTEM, ThemeManager.AppTheme.fromCode("auto"));
    }

    @Test
    public void testCommandParserTheme() {
        ParsedCommand cmd1 = CommandParser.parse("theme");
        assertNotNull(cmd1);
        assertEquals("theme", cmd1.getCommandName());

        ParsedCommand cmd2 = CommandParser.parse("theme amoled");
        assertNotNull(cmd2);
        assertEquals("theme", cmd2.getCommandName());
        assertFalse(cmd2.getVarList().isEmpty());
        assertEquals("amoled", cmd2.getVarList().get(0));

        ParsedCommand cmd3 = CommandParser.parse("themes");
        assertNotNull(cmd3);
        assertEquals("theme", cmd3.getCommandName());
    }

    @Test
    public void testPreviewColorsValidity() {
        for (ThemeManager.AppTheme theme : ThemeManager.AppTheme.values()) {
            assertNotNull(theme.getCode());
            assertNotNull(theme.getTitle());
            assertNotNull(theme.getDescription());

            // Ensure preview hex colors are valid 7-character hex colors (#RRGGBB)
            assertTrue(theme.getPreviewBg().startsWith("#"));
            assertTrue(theme.getPreviewPrimary().startsWith("#"));
            assertTrue(theme.getPreviewAccent().startsWith("#"));

            assertEquals(7, theme.getPreviewBg().length());
            assertEquals(7, theme.getPreviewPrimary().length());
            assertEquals(7, theme.getPreviewAccent().length());

            assertNotEquals(theme.getPreviewBg(), theme.getPreviewPrimary());
        }
    }
}
