package com.ccs.statisticstudio.parser;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stata's date and time encodings.
 *
 * <p>A date in Stata is an ordinary number with a display format attached — that is the
 * whole of it. A daily date counts days since 1 January 1960, a monthly date counts
 * months since January 1960, and a {@code %tc} value counts milliseconds since midnight
 * on 1 January 1960. Nothing about the storage says which; only the format does, which is
 * why {@code format birth %td} is the step that turns a column of five-digit numbers into
 * dates.
 *
 * <p>This class is the conversion in both directions, plus the calendar arithmetic the
 * {@code year()}, {@code month()} and {@code dow()} functions need.
 */
public final class StatDate {

    /** Stata's day zero. Every daily date is an offset from here. */
    public static final LocalDate EPOCH = LocalDate.of(1960, 1, 1);

    private static final Pattern DATE_FORMAT =
            Pattern.compile("^%-?(?:t([cCdwmqhy])|d)(.*)$");

    private StatDate() {}

    /** True when {@code fmt} is one of the date and time formats. */
    public static boolean isDateFormat(String fmt) {
        return fmt != null && DATE_FORMAT.matcher(fmt.trim()).matches();
    }

    /**
     * The unit a date format counts in.
     *
     * <p>{@code %td} is days, {@code %tm} months, {@code %tq} quarters, {@code %th}
     * half-years, {@code %ty} calendar years, {@code %tw} weeks and {@code %tc}
     * milliseconds. The bare {@code %d} is Stata's older spelling of {@code %td}.
     */
    public static char unitOf(String fmt) {
        if (fmt == null) return 'd';
        Matcher m = DATE_FORMAT.matcher(fmt.trim());
        if (!m.matches()) return 'd';
        String unit = m.group(1);
        return (unit == null) ? 'd' : unit.charAt(0);
    }

    // ---- Construction -----------------------------------------------------------

    /** Days since 1960 for a calendar date; missing when the date does not exist. */
    public static double mdy(double month, double day, double year) {
        int m = (int) Math.rint(month);
        int d = (int) Math.rint(day);
        int y = (int) Math.rint(year);
        if (m < 1 || m > 12 || d < 1 || y < 1) return Double.NaN;
        try {
            LocalDate date = LocalDate.of(y, m, d);
            return ChronoUnit.DAYS.between(EPOCH, date);
        } catch (Exception invalid) {
            return Double.NaN;
        }
    }

    /** Months since January 1960. */
    public static double ym(double year, double month) {
        int y = (int) Math.rint(year);
        int m = (int) Math.rint(month);
        if (m < 1 || m > 12) return Double.NaN;
        return (y - 1960) * 12.0 + (m - 1);
    }

    /** Quarters since the first quarter of 1960. */
    public static double yq(double year, double quarter) {
        int q = (int) Math.rint(quarter);
        if (q < 1 || q > 4) return Double.NaN;
        return (Math.rint(year) - 1960) * 4.0 + (q - 1);
    }

    /** Half-years since the first half of 1960. */
    public static double yh(double year, double half) {
        int h = (int) Math.rint(half);
        if (h < 1 || h > 2) return Double.NaN;
        return (Math.rint(year) - 1960) * 2.0 + (h - 1);
    }

    /** Weeks since the first week of 1960, counting Stata's way: week 1 starts 1 January. */
    public static double yw(double year, double week) {
        int w = (int) Math.rint(week);
        if (w < 1 || w > 52) return Double.NaN;
        return (Math.rint(year) - 1960) * 52.0 + (w - 1);
    }

    /** Today's daily date. */
    public static double today() {
        return ChronoUnit.DAYS.between(EPOCH, LocalDate.now());
    }

    // ---- Parsing ----------------------------------------------------------------

    private static final Pattern NUMERIC_DATE = Pattern.compile(
            "^\\s*(\\d{1,4})\\s*[-/. ]\\s*(\\d{1,2})\\s*[-/. ]\\s*(\\d{1,4})\\s*$");
    private static final Pattern MONTH_NAME_DATE = Pattern.compile(
            "^\\s*(\\d{1,2})?\\s*([A-Za-z]{3,})\\s*(\\d{1,2})?,?\\s*(\\d{2,4})\\s*$");

    /**
     * Reads a date written as text, the way Stata's {@code date()} does.
     *
     * <p>{@code mask} says which field comes first: {@code "MDY"}, {@code "DMY"} or
     * {@code "YMD"}. Guessing instead would make 03/04/2020 mean different things on
     * different datasets, so the mask is required, exactly as in Stata.
     *
     * @return days since 1960, or missing when the text is not a date
     */
    public static double date(String text, String mask) {
        if (text == null) return Double.NaN;
        String order = (mask == null) ? "MDY" : mask.trim().toUpperCase(Locale.US);
        order = order.replaceAll("[^YMD]", "");
        if (order.length() < 3) order = "MDY";

        Matcher named = MONTH_NAME_DATE.matcher(text);
        if (named.matches()) {
            int month = monthFromName(named.group(2));
            if (month > 0) {
                String dayText = (named.group(1) != null) ? named.group(1) : named.group(3);
                if (dayText == null) return Double.NaN;
                return mdy(month, Integer.parseInt(dayText), expandYear(named.group(4)));
            }
        }

        Matcher numeric = NUMERIC_DATE.matcher(text);
        if (!numeric.matches()) return Double.NaN;

        String[] parts = {numeric.group(1), numeric.group(2), numeric.group(3)};
        int year = 0, month = 0, day = 0;
        for (int i = 0; i < 3; i++) {
            char field = order.charAt(i);
            int value = Integer.parseInt(parts[i]);
            if (field == 'Y') year = expandYear(parts[i]);
            else if (field == 'M') month = value;
            else day = value;
        }
        return mdy(month, day, year);
    }

    /** A two-digit year means this century when it is plausible, the last one otherwise. */
    private static int expandYear(String text) {
        int year = Integer.parseInt(text);
        if (text.length() > 2) return year;
        return (year <= 69) ? 2000 + year : 1900 + year;
    }

    private static int monthFromName(String name) {
        String prefix = name.trim().toLowerCase(Locale.US);
        String[] months = {"january", "february", "march", "april", "may", "june", "july",
                "august", "september", "october", "november", "december"};
        for (int i = 0; i < months.length; i++) {
            if (months[i].startsWith(prefix.substring(0, Math.min(3, prefix.length())))
                    && (prefix.length() <= 3 || months[i].startsWith(prefix))) {
                return i + 1;
            }
        }
        return 0;
    }

    // ---- Extraction -------------------------------------------------------------

    public static LocalDate toLocalDate(double daily) {
        if (Double.isNaN(daily)) return null;
        return EPOCH.plusDays((long) Math.floor(daily));
    }

    public static double year(double daily) {
        LocalDate d = toLocalDate(daily);
        return (d == null) ? Double.NaN : d.getYear();
    }

    public static double month(double daily) {
        LocalDate d = toLocalDate(daily);
        return (d == null) ? Double.NaN : d.getMonthValue();
    }

    public static double day(double daily) {
        LocalDate d = toLocalDate(daily);
        return (d == null) ? Double.NaN : d.getDayOfMonth();
    }

    /** Day of week, Sunday = 0, as Stata counts it. */
    public static double dow(double daily) {
        LocalDate d = toLocalDate(daily);
        if (d == null) return Double.NaN;
        return d.getDayOfWeek() == DayOfWeek.SUNDAY ? 0 : d.getDayOfWeek().getValue();
    }

    public static double doy(double daily) {
        LocalDate d = toLocalDate(daily);
        return (d == null) ? Double.NaN : d.getDayOfYear();
    }

    public static double quarter(double daily) {
        LocalDate d = toLocalDate(daily);
        return (d == null) ? Double.NaN : ((d.getMonthValue() - 1) / 3) + 1;
    }

    public static double halfyear(double daily) {
        LocalDate d = toLocalDate(daily);
        return (d == null) ? Double.NaN : ((d.getMonthValue() - 1) / 6) + 1;
    }

    /** Week of year, Stata style: week 1 begins on 1 January and week 52 absorbs the rest. */
    public static double week(double daily) {
        LocalDate d = toLocalDate(daily);
        if (d == null) return Double.NaN;
        return Math.min(52, ((d.getDayOfYear() - 1) / 7) + 1);
    }

    /** Converts a daily date to the monthly date containing it. */
    public static double mofd(double daily) {
        LocalDate d = toLocalDate(daily);
        if (d == null) return Double.NaN;
        return (d.getYear() - 1960) * 12.0 + (d.getMonthValue() - 1);
    }

    /** Converts a monthly date to the daily date of its first day. */
    public static double dofm(double monthly) {
        if (Double.isNaN(monthly)) return Double.NaN;
        long months = (long) Math.floor(monthly);
        LocalDate d = LocalDate.of(1960, 1, 1).plusMonths(months);
        return ChronoUnit.DAYS.between(EPOCH, d);
    }

    public static double qofd(double daily) {
        LocalDate d = toLocalDate(daily);
        if (d == null) return Double.NaN;
        return (d.getYear() - 1960) * 4.0 + ((d.getMonthValue() - 1) / 3);
    }

    public static double dofq(double quarterly) {
        if (Double.isNaN(quarterly)) return Double.NaN;
        long quarters = (long) Math.floor(quarterly);
        LocalDate d = LocalDate.of(1960, 1, 1).plusMonths(quarters * 3);
        return ChronoUnit.DAYS.between(EPOCH, d);
    }

    public static double yofd(double daily) {
        return year(daily);
    }

    /** Milliseconds since 1960 for a daily date at midnight. */
    public static double cofd(double daily) {
        if (Double.isNaN(daily)) return Double.NaN;
        return daily * 86_400_000.0;
    }

    public static double dofc(double millis) {
        if (Double.isNaN(millis)) return Double.NaN;
        return Math.floor(millis / 86_400_000.0);
    }

    // ---- Rendering --------------------------------------------------------------

    /**
     * Renders {@code value} in the given date format.
     *
     * <p>Only the default layout of each format is produced. Stata lets the format carry
     * a layout string — {@code %tdDay_Mon_DD,_CCYY} — and that is not read here; a value
     * with such a format prints in the default layout for its unit instead of failing.
     */
    public static String format(String fmt, double value) {
        if (Double.isNaN(value)) return ".";
        char unit = unitOf(fmt);
        switch (unit) {
            case 'm': {
                long months = (long) Math.floor(value);
                LocalDate d = LocalDate.of(1960, 1, 1).plusMonths(months);
                return d.getYear() + "m" + d.getMonthValue();
            }
            case 'q': {
                long quarters = (long) Math.floor(value);
                long year = 1960 + Math.floorDiv(quarters, 4);
                long quarter = Math.floorMod(quarters, 4) + 1;
                return year + "q" + quarter;
            }
            case 'h': {
                long halves = (long) Math.floor(value);
                long year = 1960 + Math.floorDiv(halves, 2);
                long half = Math.floorMod(halves, 2) + 1;
                return year + "h" + half;
            }
            case 'w': {
                long weeks = (long) Math.floor(value);
                long year = 1960 + Math.floorDiv(weeks, 52);
                long week = Math.floorMod(weeks, 52) + 1;
                return year + "w" + week;
            }
            case 'y':
                return String.valueOf((long) Math.floor(value));
            case 'c':
            case 'C': {
                LocalDateTime moment = LocalDateTime.ofEpochSecond(
                        (long) Math.floor(value / 1000.0)
                                + EPOCH.toEpochDay() * 86_400L,
                        0, ZoneOffset.UTC);
                return String.format(Locale.US, "%02d%s%04d %02d:%02d:%02d",
                        moment.getDayOfMonth(),
                        moment.getMonth().getDisplayName(TextStyle.SHORT, Locale.US).toLowerCase(Locale.US),
                        moment.getYear(), moment.getHour(), moment.getMinute(), moment.getSecond());
            }
            case 'd':
            default: {
                LocalDate d = toLocalDate(value);
                if (d == null) return ".";
                return String.format(Locale.US, "%02d%s%04d", d.getDayOfMonth(),
                        d.getMonth().getDisplayName(TextStyle.SHORT, Locale.US).toLowerCase(Locale.US),
                        d.getYear());
            }
        }
    }
}
