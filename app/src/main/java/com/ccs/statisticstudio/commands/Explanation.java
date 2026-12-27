package com.ccs.statisticstudio.commands;

import static com.ccs.statisticstudio.commands.CommandTools.general;

import com.ccs.statisticstudio.engine.EffectSizes;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The sentences {@code explain} says about one {@link Finding}, in English or Ukrainian. */
final class Explanation {

    final List<String> found = new ArrayList<>();
    final List<String> size = new ArrayList<>();
    final List<String> limits = new ArrayList<>();

    private final Finding f;
    private final boolean uk;

    Explanation(Finding finding, boolean ukrainian) {
        f = finding;
        uk = ukrainian;
        switch (f.kind) {
            case MEAN_ONE: meanOne(); break;
            case MEANS_TWO: meansTwo(); break;
            case MEANS_PAIRED: meansPaired(); break;
            case RANKS_TWO: ranksTwo(); break;
            case RANKS_PAIRED: ranksPaired(); break;
            case MEANS_MANY: many(true); break;
            case RANKS_MANY: many(false); break;
            case TABLE: crosstab(); break;
            case CORRELATION: correlation(); break;
            case PROPORTIONS: proportions(); break;
            case NORMALITY: normality(); break;
            case MODEL: model(); break;
            case SURVIVAL: survival(); break;
            case ROC: roc(); break;
            case SAMPLE_SIZE: sampleSize(); break;
            case MISSING: missing(); break;
            case PAIRS: pairs(); break;
        }
    }

    // ------------------------------------------------------------------ wording

    private String t(String english, String ukrainian) {
        return uk ? ukrainian : english;
    }

    private String n(String name) {
        return general(f.num(name));
    }

    private static String percent(double share) {
        return percent(share, 1);
    }

    private static String percent(double share, int digits) {
        return String.format(Locale.US, "%." + digits + "f%%", 100 * share);
    }

    /** How often chance alone would do it, for the middle of a sentence. */
    private String chance(double p) {
        if (p < 0.0001) return t("in fewer than 1 in 10,000", "менш ніж в 1 з 10\u00a0000");
        return t("in about ", "приблизно в ") + percent(p, p < 0.01 ? 2 : p < 0.1 ? 1 : 0) + t(" of", "");
    }

    private double alpha() {
        return f.has("level") ? 1 - f.num("level") : 0.05;
    }

    private boolean significant() {
        return f.num("p") < alpha();
    }

    /** The meaning of the p-value; {@code nothing} is the hypothesis, e.g. "the means were equal". */
    private void pValue(String nothingEn, String nothingUk) {
        double p = f.num("p");
        if (Double.isNaN(p)) return;
        String often = chance(p);
        if (significant()) {
            found.add(t("If " + nothingEn + " in the population, a result this far from it or further would turn up "
                            + often + " samples. Chance alone explains it poorly.",
                    "Якби в сукупності " + nothingUk + ", настільки ж або ще сильніше відхилення траплялося б "
                            + often + " вибірок. Самою випадковістю це пояснити важко."));
        } else {
            boolean near = p < 0.1;
            found.add(t("If " + nothingEn + " in the population, a result this far from it or further would turn up "
                            + often + " samples. " + (near ? "Chance alone could give that, though not often."
                            : "That is well within what chance does."),
                    "Якби в сукупності " + nothingUk + ", настільки ж або ще сильніше відхилення траплялося б "
                            + often + " вибірок. " + (near ? "Сама випадковість могла це дати, хоч і нечасто."
                            : "Випадковість цілком могла дати такий результат.")));
        }
    }

    private void interval(String whatEn, String whatUk, double low, double high) {
        if (Double.isNaN(low)) return;
        size.add(t("Values of " + whatEn + " that agree with the data run from " + general(low) + " to "
                        + general(high) + " (" + level() + ").",
                "З даними узгоджуються значення " + whatUk + " від " + general(low) + " до " + general(high)
                        + " (" + level() + ")."));
    }

    private String level() {
        String share = percent(1 - alpha(), Math.rint(100 * alpha()) == Math.rint(1e4 * alpha()) / 100 ? 0 : 1);
        return t(share + " interval", "довірчий інтервал " + share);
    }

    private String difference(EffectSizes.Magnitude m) {
        switch (m) {
            case NEGLIGIBLE: return t("a very small", "дуже малою");
            case SMALL: return t("a small", "малою");
            case MEDIUM: return t("a medium", "середньою");
            default: return t("a large", "великою");
        }
    }

    private String link(EffectSizes.Magnitude m) {
        switch (m) {
            case NEGLIGIBLE: return t("very weak", "дуже слабкий");
            case SMALL: return t("weak", "слабкий");
            case MEDIUM: return t("moderate", "помірний");
            default: return t("strong", "сильний");
        }
    }

    private void standardized(double d, String unitEn, String unitUk) {
        if (Double.isNaN(d) || Double.isInfinite(d)) return;
        size.add(t("The difference is " + String.format(Locale.US, "%.2f", Math.abs(d)) + " of " + unitEn
                        + " (Cohen's d), usually called " + difference(EffectSizes.ofDifference(d)) + " difference.",
                "Різниця становить " + String.format(Locale.US, "%.2f", Math.abs(d)) + " " + unitUk
                        + " (d Коена). Зазвичай її називають " + difference(EffectSizes.ofDifference(d)) + "."));
    }

    private void notProbability() {
        limits.add(t("The p-value is not the probability that there is no effect. It says how unusual the data are "
                        + "if there is none.",
                "P-значення не є ймовірністю того, що ефекту немає. Воно показує, наскільки незвичні дані, "
                        + "якщо ефекту немає."));
    }

    private void notCause(String whatEn, String whatUk) {
        limits.add(t("This does not show that " + whatEn + ". Unless the groups were assigned at random, something "
                        + "else that differs between them may be the reason.",
                "Це не доводить, що " + whatUk + ". Якщо групи не розподіляли випадково, причиною може бути "
                        + "щось інше, чим вони відрізняються."));
    }

    /** After a test: importance when it is significant, absence when it is not. */
    private void verdict() {
        if (significant()) {
            limits.add(t("Significant does not mean important. Judge that by the size above.",
                    "Значущий не означає важливий. Про важливість судіть за величиною вище."));
        } else {
            limits.add(t("This does not prove that there is no effect. The sample may simply be too small to show one; "
                            + "power tells how large it should be.",
                    "Це не доводить, що ефекту немає. Можливо, вибірка замала, щоб його помітити; "
                            + "потрібний обсяг підкаже команда power."));
        }
    }

    /** A group's name; a bare number says nothing without its variable. */
    private String group(String label) {
        try {
            Double.parseDouble(label);
            return named(f.word("by"), label);
        } catch (NumberFormatException e) {
            return label;
        }
    }

    // ------------------------------------------------------------------ means

    private void meanOne() {
        String var = f.word("var");
        double diff = f.num("mean1") - f.num("hypothesis");
        found.add(t("The mean of " + var + " in the sample is " + n("mean1") + ", which is " + general(Math.abs(diff))
                        + (diff < 0 ? " below " : " above ") + n("hypothesis") + ".",
                "Середнє " + var + " у вибірці дорівнює " + n("mean1") + ". Це на " + general(Math.abs(diff))
                        + (diff < 0 ? " менше" : " більше") + ", ніж " + n("hypothesis") + "."));
        pValue("the mean were " + n("hypothesis"), "середнє дорівнювало " + n("hypothesis"));
        interval("the population mean", "середнього в сукупності", f.num("hypothesis") + f.num("low"),
                f.num("hypothesis") + f.num("high"));
        standardized(diff / f.num("sd1"), "a standard deviation", "стандартного відхилення");
        notProbability();
        verdict();
    }

    private void meansTwo() {
        String var = f.word("var");
        boolean firstHigher = f.num("diff") >= 0;
        boolean grouped = !f.word("by").isEmpty();
        String high = firstHigher ? "1" : "2";
        String low = firstHigher ? "2" : "1";
        String a = group(f.word("group" + high));
        String b = group(f.word("group" + low));
        String gap = general(Math.abs(f.num("diff")));
        if (grouped) {
            found.add(t("On average " + var + " is " + gap + " higher in " + a + " (" + n("mean" + high) + ") than in "
                            + b + " (" + n("mean" + low) + ").",
                    "У середньому " + var + " на " + gap + " більше в групі " + a + " (" + n("mean" + high)
                            + "), ніж у групі " + b + " (" + n("mean" + low) + ")."));
        } else {
            found.add(t("The mean of " + a + " (" + n("mean" + high) + ") is " + gap + " higher than the mean of " + b
                            + " (" + n("mean" + low) + ").",
                    "Середнє " + a + " (" + n("mean" + high) + ") на " + gap + " більше за середнє " + b
                            + " (" + n("mean" + low) + ")."));
        }
        pValue("the two means were equal", "ці два середні були однакові");
        interval("this difference", "цієї різниці", firstHigher ? f.num("low") : -f.num("high"),
                firstHigher ? f.num("high") : -f.num("low"));
        double d = EffectSizes.twoGroups((int) f.num("n1"), f.num("mean1"), f.num("sd1"),
                (int) f.num("n2"), f.num("mean2"), f.num("sd2"), 1 - alpha()).cohen.value;
        standardized(d, "the typical spread within a group", "типового розкиду всередині групи");
        if (grouped && !Double.isNaN(d)) {
            String share = percent(EffectSizes.superiority(Math.abs(d)), 0);
            size.add(t("Take one from " + a + " and one from " + b + " at random: the first has the larger " + var
                            + " in about " + share + " of such pairs (50% would mean no difference).",
                    "Якщо навмання взяти по одному з груп " + a + " і " + b + ", то " + var + " буде більше в першого "
                            + "приблизно в " + share + " таких пар (50% означало б, що різниці немає)."));
        }
        if (grouped) notCause(f.word("by") + " causes the difference", "різницю спричиняє " + f.word("by"));
        notProbability();
        verdict();
    }

    private void meansPaired() {
        String a = f.word("group1");
        String b = f.word("group2");
        double diff = f.num("diff");
        String gap = general(Math.abs(diff));
        found.add(t("In the same observations " + a + " is on average " + gap + (diff < 0 ? " lower" : " higher")
                        + " than " + b + " (" + n("mean1") + " and " + n("mean2") + ").",
                "У тих самих спостереженнях " + a + " у середньому на " + gap + (diff < 0 ? " менше" : " більше")
                        + " за " + b + " (" + n("mean1") + " і " + n("mean2") + ")."));
        pValue("the average change were zero", "середня зміна дорівнювала нулю");
        interval("the average change", "середньої зміни", f.num("low"), f.num("high"));
        standardized(diff / f.num("sdDiff"), "the spread of the changes", "розкиду самих змін");
        change();
        notProbability();
        verdict();
    }

    private void change() {
        limits.add(t("A change over time is not proof of an effect of what happened in between. Only a comparison "
                        + "group shows what would have changed anyway.",
                "Зміна з часом не доводить, що подіяло те, що сталося між вимірами. Що змінилося б і так, "
                        + "видно лише з групи порівняння."));
    }

    // ------------------------------------------------------------------ ranks

    private void ranksTwo() {
        String var = f.word("var");
        double share = f.num("porder");
        boolean first = share >= 0.5;
        String a = group(f.word(first ? "group1" : "group2"));
        String b = group(f.word(first ? "group2" : "group1"));
        String medianA = n(first ? "median1" : "median2");
        String medianB = n(first ? "median2" : "median1");
        found.add(t("Values of " + var + " tend to be larger in " + a + " than in " + b + "; the medians are " + medianA
                        + " and " + medianB + ".",
                "Значення " + var + " частіше більші в групі " + a + ", ніж у групі " + b + "; медіани " + medianA
                        + " і " + medianB + "."));
        pValue("both groups had the same distribution", "обидві групи мали однаковий розподіл");
        double p = Math.max(share, 1 - share);
        size.add(t("Take one from " + a + " and one from " + b + " at random: the first is larger in " + percent(p, 0)
                        + " of such pairs, ties counted as half (50% would mean no difference). That is "
                        + difference(EffectSizes.ofCorrelation(2 * p - 1)) + " difference.",
                "Якщо навмання взяти по одному з груп " + a + " і " + b + ", то більшим буде перше в " + percent(p, 0)
                        + " таких пар, а рівні рахуємо за половину (50% означало б, що різниці немає). Таку різницю "
                        + "називають " + difference(EffectSizes.ofCorrelation(2 * p - 1)) + "."));
        limits.add(t("The test compares ranks, not means. Equal medians can still give a small p-value when the shapes "
                        + "differ.",
                "Тест порівнює ранги, а не середні. Навіть за однакових медіан p-значення може бути малим, "
                        + "якщо різна форма розподілів."));
        notCause(f.word("by") + " causes the difference", "різницю спричиняє " + f.word("by"));
        verdict();
    }

    private void ranksPaired() {
        String a = f.word("var");
        String b = f.word("other");
        found.add(t(a + " is larger than " + b + " in " + n("npos") + " of " + n("n") + " observations and smaller in "
                        + n("nneg") + "; the median difference is " + n("median") + ".",
                a + " більше за " + b + " у " + n("npos") + " з " + n("n") + " спостережень і менше в " + n("nneg")
                        + "; медіана різниць " + n("median") + "."));
        pValue("differences up and down were equally likely", "різниці в обидва боки були однаково ймовірні");
        double r = f.num("rank");
        size.add(t("Weighing each difference by its rank, the balance is " + String.format(Locale.US, "%.2f", r)
                        + " on a scale from -1 (always smaller) to 1 (always larger).",
                "Якщо зважити кожну різницю за її рангом, баланс дорівнює " + String.format(Locale.US, "%.2f", r)
                        + " на шкалі від -1 (завжди менше) до 1 (завжди більше)."));
        change();
        verdict();
    }

    // ------------------------------------------------------------------ several groups

    private void many(boolean means) {
        String var = f.word("var");
        String top = group(f.word("top"));
        String bottom = group(f.word("bottom"));
        found.add(t("Of " + n("groups") + " groups, " + top + " has the highest " + (means ? "mean " : "median ") + var
                        + " (" + n("topValue") + ") and " + bottom + " the lowest (" + n("bottomValue") + ").",
                "Груп: " + n("groups") + ". " + (means ? "Найбільше середнє " : "Найбільша медіана ") + var + " у групі "
                        + top + " (" + n("topValue") + "), " + (means ? "найменше" : "найменша") + " у групі " + bottom
                        + " (" + n("bottomValue") + ")."));
        if (means) pValue("all the means were equal", "усі середні були однакові");
        else pValue("all groups had the same distribution", "усі групи мали однаковий розподіл");
        double share = Math.max(0, f.num("share"));
        size.add(t("Knowing the group accounts for about " + percent(share) + " of the variation in "
                        + (means ? "" : "the ranks of ") + var + ", usually called "
                        + difference(EffectSizes.ofShare(share)) + " effect.",
                "Група пояснює приблизно " + percent(share) + " мінливості " + (means ? "" : "рангів ") + var
                        + ". Зазвичай таку частку називають " + difference(EffectSizes.ofShare(share)) + "."));
        limits.add(t("A small p-value says that some groups differ, not which ones. Comparing every pair raises the "
                        + "risk of a false find, so adjust for the number of pairs: see "
                        + (means ? "pwmean" : "dunntest") + ".",
                "Мале p-значення каже, що якісь групи відрізняються, але не які саме. Що більше пар порівнювати, "
                        + "то більший ризик хибної знахідки, тож робіть поправку на кількість пар: "
                        + "для цього є команда " + (means ? "pwmean" : "dunntest") + "."));
        if (means && f.num("bartlett") < 0.05) {
            limits.add(t("The groups differ in spread, which this test assumes they do not. Check with kwallis.",
                    "Розкид у групах різний, а тест припускає однаковий. Перевірте результат командою kwallis."));
        }
        verdict();
    }

    /** Which groups differ once the number of comparisons is allowed for. */
    private void pairs() {
        boolean ranks = f.has("ranks");
        String var = f.word("var");
        int differ = (int) f.num("differ");
        int pairs = (int) f.num("pairs");
        found.add(t("Pairs compared: " + pairs + ", of them clearly different: " + differ + ".",
                "Порівняно пар: " + pairs + ", з них помітно різних: " + differ + "."));
        for (int i = 0; i < Math.min(4, differ); i++) {
            String high = group(f.word("high" + i));
            String low = group(f.word("low" + i));
            String p = f.num("p" + i) < 0.001 ? "p < 0.001" : "p = " + String.format(Locale.US, "%.3f", f.num("p" + i));
            found.add(ranks
                    ? t("Values of " + var + " in " + high + " tend to be higher than in " + low + " (" + p + ").",
                    "Значення " + var + " у групі " + high + " здебільшого більші, ніж у групі " + low + " (" + p + ").")
                    : t("Mean " + var + " in " + high + " is " + n("d" + i) + " higher than in " + low + " (" + p + ").",
                    "Середнє " + var + " у групі " + high + " більше на " + n("d" + i) + ", ніж у групі " + low
                            + " (" + p + ")."));
        }
        if (differ > 4) {
            found.add(t("The table lists the other " + (differ - 4) + ".", "Решта таких пар (" + (differ - 4)
                    + ") є в таблиці."));
        }
        if (f.num("adjusted") == 1) {
            limits.add(t("The p-values already allow for the number of pairs (" + f.word("method")
                            + "), so compare them with " + general(alpha()) + " as usual.",
                    "P-значення вже враховують кількість пар (" + f.word("method") + "), тож порівнюйте їх із "
                            + general(alpha()) + ", як звичайно."));
        } else {
            double chance = 1 - Math.pow(1 - alpha(), pairs);
            limits.add(t("No correction was made. With " + pairs + " comparisons and no real differences, a false find "
                            + "somewhere has a chance of up to about " + percent(chance, 0) + ".",
                    "Поправки не зроблено. Якби справжніх відмінностей не було, за такої кількості порівнянь ("
                            + pairs + ") хоч одна хибна знахідка трапилася б з імовірністю приблизно до "
                            + percent(chance, 0) + "."));
        }
        if (differ < pairs) {
            limits.add(t("A pair without a clear difference is not a pair proven equal: there may be too few "
                            + "observations to tell.",
                    "Якщо різниці не видно, це ще не доводить, що групи однакові: спостережень могло забракнути."));
        }
        if (f.num("bartlett") < 0.05) {
            limits.add(t("The groups differ in spread. Repeat with the option unequal, which takes each pair's own spread.",
                    "Розкид у групах різний. Повторіть з опцією unequal: вона бере власний розкид кожної пари."));
        }
    }

    // ------------------------------------------------------------------ tables and shares

    private void crosstab() {
        String row = f.word("row");
        String col = f.word("col");
        boolean tested = !Double.isNaN(f.num("p"));
        if (f.has("risk1")) {
            boolean first = f.num("risk1") >= f.num("risk2");
            String a = named(row, f.word(first ? "row1" : "row2"));
            String b = named(row, f.word(first ? "row2" : "row1"));
            double high = f.num(first ? "risk1" : "risk2");
            double low = f.num(first ? "risk2" : "risk1");
            String what = named(col, f.word("event"));
            found.add(t("The share with " + what + " is " + percent(high) + " for " + a + " and " + percent(low)
                            + " for " + b + ".",
                    "Частка з ознакою " + what + ": " + percent(high) + " там, де " + a + ", і " + percent(low)
                            + " там, де " + b + "."));
            size.add(t("That is " + String.format(Locale.US, "%.1f", 100 * (high - low)) + " percentage points"
                            + (low > 0 ? ", or " + String.format(Locale.US, "%.2f", high / low) + " times as often." : "."),
                    "Різниця " + String.format(Locale.US, "%.1f", 100 * (high - low)) + " відсоткового пункту"
                            + (low > 0 ? ", тобто у " + String.format(Locale.US, "%.2f", high / low) + " раза частіше."
                            : ".")));
        } else {
            found.add(t("The table crosses " + row + " with " + col + " in " + n("n") + " observations.",
                    "Таблиця зіставляє " + row + " і " + col + " у " + n("n") + " спостереженнях."));
        }
        pValue(row + " and " + col + " were unrelated", row + " і " + col + " не були пов’язані");
        if (!tested) {
            found.add(t("No test was asked for. Add the option chi2 or exact.",
                    "Тест не замовлено. Додайте опцію chi2 або exact."));
        }
        double v = f.num("v");
        if (!Double.isNaN(v)) {
            String strength = link(EffectSizes.ofCramersV(v, (int) f.num("rows"), (int) f.num("cols")));
            size.add(t("Cramer's V is " + String.format(Locale.US, "%.2f", v) + " on a scale from 0 to 1: a " + strength
                            + " association.",
                    "V Крамера дорівнює " + String.format(Locale.US, "%.2f", v) + " на шкалі від 0 до 1: зв’язок "
                            + strength + "."));
        }
        if (tested && f.num("smallest") < 5 && f.num("exact") == 0) {
            limits.add(t("Some cells expect fewer than 5 observations, so the chi-squared p-value is rough. "
                            + "Use the option exact.",
                    "У деяких клітинках очікується менш як 5 спостережень, тож p-значення хі-квадрат неточне. "
                            + "Скористайтеся опцією exact."));
        }
        limits.add(t("An association does not show which of the two influences the other, or whether either does.",
                "Зв’язок не показує, що на що впливає і чи впливає взагалі."));
        if (tested) verdict();
    }

    /** "sex = 1" for a bare code, the label itself otherwise. */
    private static String named(String var, String label) {
        return label.matches("-?[0-9.]+") ? var + " = " + label : label;
    }

    private void proportions() {
        double p1 = f.num("p1");
        double p2 = f.num("p2");
        boolean two = f.has("group2");
        if (two) {
            boolean first = p1 >= p2;
            String a = group(f.word(first ? "group1" : "group2"));
            String b = group(f.word(first ? "group2" : "group1"));
            found.add(t("The share is " + percent(Math.max(p1, p2)) + " in " + a + " and " + percent(Math.min(p1, p2))
                            + " in " + b + ".",
                    "Частка становить " + percent(Math.max(p1, p2)) + " у групі " + a + " і "
                            + percent(Math.min(p1, p2)) + " у групі " + b + "."));
            pValue("the two shares were equal", "ці дві частки були однакові");
        } else {
            found.add(t("The share in the sample is " + percent(p1) + ", compared with " + percent(p2) + ".",
                    "Частка у вибірці становить " + percent(p1) + ", а порівнюємо її з " + percent(p2) + "."));
            pValue("the share were " + percent(p2), "частка становила " + percent(p2));
        }
        size.add(t("The " + (two ? "difference" : "share") + " that agrees with the data runs from " + percent(f.num("low"))
                        + " to " + percent(f.num("high")) + " (" + level() + ").",
                "З даними узгоджується " + (two ? "різниця" : "частка") + " від " + percent(f.num("low")) + " до "
                        + percent(f.num("high")) + " (" + level() + ")."));
        if (two) notCause("belonging to a group causes the difference", "різницю спричиняє належність до групи");
        notProbability();
        verdict();
    }

    // ------------------------------------------------------------------ correlation

    private void correlation() {
        String a = f.word("a");
        String b = f.word("b");
        double r = f.num("r");
        boolean ranks = f.word("method").equals("ranks");
        if (f.num("pairs") > 1) {
            found.add(t("Of " + n("pairs") + " pairs the strongest is " + a + " with " + b + ".",
                    "Пар змінних: " + n("pairs") + ". Найсильніший зв’язок у пари " + a + " і " + b + "."));
        }
        found.add(t("Where " + a + " is larger, " + b + " tends to be " + (r < 0 ? "smaller" : "larger")
                        + ": the correlation is " + String.format(Locale.US, "%.2f", r) + ".",
                "Де більше " + a + ", там " + b + " зазвичай " + (r < 0 ? "менше" : "більше") + ": кореляція "
                        + String.format(Locale.US, "%.2f", r) + "."));
        pValue("the two were unrelated", "ці змінні не були пов’язані");
        size.add(t("On a scale from -1 to 1 that is a " + link(EffectSizes.ofCorrelation(r)) + " association.",
                "На шкалі від -1 до 1 це " + link(EffectSizes.ofCorrelation(r)) + " зв’язок."));
        if (!ranks) {
            size.add(t("A straight line through the points would account for " + percent(r * r, 0)
                            + " of the variation in either variable.",
                    "Пряма, проведена через точки, пояснила б " + percent(r * r, 0) + " мінливості кожної зі змінних."));
        }
        limits.add(t("Correlation is not causation: " + a + " may influence " + b + ", " + b + " may influence " + a
                        + ", or something else may move both.",
                "Кореляція не означає причину: " + a + " може впливати на " + b + ", " + b + " на " + a
                        + ", або на обидві змінні впливає щось третє."));
        if (!ranks) {
            limits.add(t("It measures a straight-line relation only and one outlier can create or hide it. "
                            + "Look at scatter " + b + " " + a + ".",
                    "Вона вимірює лише прямолінійний зв’язок, і один викид може його створити або сховати. "
                            + "Подивіться на scatter " + b + " " + a + "."));
        }
        if (f.num("pairs") > 2) {
            limits.add(t("Among many pairs some look related by luck, so the strongest looks better than it is.",
                    "Серед багатьох пар деякі здаються пов’язаними випадково, тож найсильніша виглядає краще, "
                            + "ніж є."));
        }
    }

    private void normality() {
        String var = f.word("var");
        if (significant()) {
            found.add(t("The values of " + var + " depart from a normal curve by more than chance would explain.",
                    "Значення " + var + " відхиляються від нормальної кривої сильніше, ніж пояснює випадковість."));
        } else {
            found.add(t("Nothing in the values of " + var + " contradicts a normal curve.",
                    "Ніщо у значеннях " + var + " не суперечить нормальній кривій."));
        }
        pValue("the distribution were normal", "розподіл був нормальним");
        size.add(t("W is " + String.format(Locale.US, "%.3f", f.num("w")) + "; 1 would be a perfect fit. How it departs is "
                        + "easier to see on qnorm " + var + ".",
                "W дорівнює " + String.format(Locale.US, "%.3f", f.num("w")) + "; 1 означало б ідеальну відповідність. "
                        + "Характер відхилень краще видно на qnorm " + var + "."));
        limits.add(f.num("n") > 200
                ? t("In a large sample the test notices departures too small to matter.",
                "У великій вибірці тест помічає й відхилення, які ні на що не впливають.")
                : t("In a small sample the test misses even clear departures.",
                "У малій вибірці тест пропускає навіть помітні відхилення."));
        limits.add(t("Tests of means do not need normal data when the groups are large: averages settle to a normal "
                        + "curve by themselves (see demo clt).",
                "Для порівняння середніх у великих групах нормальність даних не потрібна: середні самі "
                        + "наближаються до нормальної кривої (див. demo clt)."));
    }

    // ------------------------------------------------------------------ models

    /** What the groups of a mixed model account for. */
    private void grouped() {
        String group = f.word("group");
        if (f.has("icc")) {
            double icc = f.num("icc");
            String names = f.word("groupNames").replace(" ", ", ");
            size.add(t("Of the variation the predictors leave unexplained, " + percent(icc) + " lies between groups ("
                            + names + ") and the rest within them.",
                    "З мінливості, яку не пояснили предиктори, " + percent(icc) + " припадає на відмінності між групами ("
                            + names + "), решта — на розкид усередині груп."));
            if (icc < 0.01) {
                size.add(t("The groups hardly differ, so an ordinary regress would say nearly the same.",
                        "Групи майже не відрізняються, тож звичайний regress дав би майже те саме."));
            }
        } else {
            size.add(t("The effect of some predictors is allowed to differ from one " + group + " to another; the table "
                            + "of random effects shows by how much.",
                    "Вплив деяких предикторів може бути різним у різних групах " + group
                            + "; наскільки саме, показує таблиця випадкових ефектів."));
        }
        if (f.num("groupCount") < 10) {
            limits.add(t("There are only " + n("groupCount") + " groups of " + group + ". With fewer than about ten, the "
                            + "variance between them and the p-values are rough.",
                    "Груп " + group + " лише " + n("groupCount") + ". Коли їх менш як десять, розкид між групами й "
                            + "p-значення дуже приблизні."));
        }
    }

    private void model() {
        String kind = f.word("model");
        String y = kind.equals("cox") ? t("the time to the event", "час до події") : f.word("outcome");
        int terms = (int) f.num("terms");
        if (terms == 0) {
            found.add(t("The model has no predictors, only an average level of " + y + ".",
                    "У моделі немає предикторів, лише середній рівень " + y + "."));
        }
        boolean several = f.num("predictors") > 1;
        String heldEn = several ? ", the other predictors held equal" : "";
        String heldUk = several ? ", якщо решта предикторів незмінні" : "";
        for (int i = 0; i < terms; i++) {
            String name = f.word("name" + i);
            String odds = y;
            if (kind.equals("mlogit") && name.indexOf(':') > 0) {
                odds = named(y, name.substring(0, name.indexOf(':')))
                        + t(" against the reference outcome", " проти базового наслідку");
                name = name.substring(name.indexOf(':') + 1);
            }
            boolean factor = f.has("base" + i);
            String base = f.word("base" + i);
            if (!factor && name.matches("\\d+\\.[^.#]+")) {
                factor = true;
                int dot = name.indexOf('.');
                name = name.substring(dot + 1) + " = " + name.substring(0, dot);
                base = t("the reference level", "базового рівня");
            }
            double b = f.num("b" + i);
            String range = " (" + t("from ", "від ") + (ratio(kind) ? ratioText(f.num("low" + i)) : n("low" + i))
                    + t(" to ", " до ") + (ratio(kind) ? ratioText(f.num("high" + i)) : n("high" + i)) + ")";
            String whenEn = factor ? "With " + name + " instead of " + base : "With " + name + " one unit larger";
            String whenUk = factor ? "За " + name + " замість " + base : "Коли " + name + " більше на одиницю";
            String text;
            if (ratio(kind)) {
                String whatEn = kind.equals("cox") ? "the hazard" : kind.endsWith("logit") ? "the odds of " + odds
                        : "the expected " + y;
                String whatUk = kind.equals("cox") ? "інтенсивність події" : kind.endsWith("logit") ? "шанси " + odds
                        : "очікуване " + y;
                text = t(whenEn + ", " + whatEn + (kind.endsWith("logit") ? " are" : " is") + " multiplied by "
                                + ratioText(b) + range + heldEn + ".",
                        whenUk + ", " + whatUk + " слід помножити на " + ratioText(b) + range + heldUk + ".");
            } else if (kind.equals("linear")) {
                text = t(whenEn + ", " + y + " is on average " + general(Math.abs(b)) + (b < 0 ? " lower" : " higher")
                                + range + heldEn + ".",
                        whenUk + ", " + y + " у середньому " + (b < 0 ? "менше" : "більше") + " на "
                                + general(Math.abs(b)) + range + heldUk + ".");
            } else {
                boolean yesNo = kind.equals("probit") || kind.equals("cloglog");
                text = t(whenEn + ", " + y + (yesNo ? b < 0 ? " is less likely" : " is more likely"
                                : b < 0 ? " tends to be lower" : " tends to be higher") + heldEn
                                + (kind.equals("tobit") ? ". The coefficient refers to " + y + " as it would be without the limit."
                                : ". The coefficient itself is not on the scale of " + y + "."),
                        whenUk + ", " + y + (yesNo ? b < 0 ? " менш імовірне" : " більш імовірне"
                                : b < 0 ? " здебільшого менше" : " здебільшого більше") + heldUk
                                + (kind.equals("tobit") ? ". Коефіцієнт стосується " + y + " таким, яким воно було б без межі."
                                : ". Сам коефіцієнт не в одиницях " + y + "."));
            }
            if (!(f.num("p" + i) < 0.05)) {
                text += t(" The data do not rule out that there is no relation.", " Дані не виключають, що зв’язку немає.");
            }
            found.add(text);
        }
        if (f.num("more") > 0) {
            found.add(t("Other terms in the table: " + n("more") + ". They read the same way.",
                    "Інших рядків у таблиці: " + n("more") + ". Читаються так само."));
        }
        if (f.has("group")) grouped();
        if (f.has("imputations")) {
            limits.add(t("Missing values were filled " + n("imputations") + " times and the results combined. That is fair "
                            + "only if the variables used for filling explain why values are missing.",
                    "Пропуски заповнено " + n("imputations") + " разів, а результати зведено. Це чесно лише тоді, коли "
                            + "змінні, за якими заповнювали, пояснюють, чому значень бракує."));
            if (f.num("lost") > 0.3) {
                limits.add(t("Up to " + percent(f.num("lost"), 0) + " of the information was lost with the missing values, "
                                + "so the answer leans heavily on the filling.",
                        "Разом із пропусками втрачено до " + percent(f.num("lost"), 0) + " інформації, тож відповідь дуже "
                                + "залежить від способу заповнення."));
            }
        }
        double r2 = f.num("r2");
        if (kind.equals("linear") && !Double.isNaN(r2)) {
            size.add(t("Together the predictors account for " + percent(r2) + " of the variation in " + y + ".",
                    "Разом предиктори пояснюють " + percent(r2) + " мінливості " + y + "."));
        } else if (kind.equals("logit") || f.word("model").equals("probit")) {
            size.add(t("How well the model tells the two outcomes apart is shown by lroc and estat classification.",
                    "Наскільки добре модель розрізняє два наслідки, покажуть lroc та estat classification."));
        } else if (kind.equals("cox")) {
            size.add(t("How well the model orders the subjects is shown by estat concordance; whether the ratios hold "
                            + "over time, by estat phtest.",
                    "Наскільки добре модель упорядковує спостереження, покаже estat concordance, а чи сталі "
                            + "відношення в часі, estat phtest."));
        }
        limits.add(t("A coefficient describes a difference between observations. It is an effect only if nothing that "
                        + "influences both " + y + " and the predictor was left out.",
                "Коефіцієнт описує відмінність між спостереженнями. Впливом він є лише тоді, коли не пропущено "
                        + "нічого, що діє і на " + y + ", і на предиктор."));
        limits.add(t("Coefficients cannot be ranked by size: each depends on the units of its variable.",
                "Коефіцієнти не можна порівнювати за величиною: кожен залежить від одиниць своєї змінної."));
        limits.add(t("The model says nothing about values outside the range in the data.",
                "Модель нічого не каже про значення поза межами, які є в даних."));
    }

    private static boolean ratio(String kind) {
        return kind.equals("logit") || kind.equals("mlogit") || kind.equals("count") || kind.equals("cox");
    }

    private static String ratioText(double v) {
        return v > 0.9 && v < 1.1 ? String.format(Locale.US, "%.4f", v)
                : v >= 1000 ? general(v) : String.format(Locale.US, "%.3g", v);
    }

    // ------------------------------------------------------------------ survival, ROC

    private void survival() {
        int groups = (int) f.num("groups");
        String by = f.word("by");
        StringBuilder medians = new StringBuilder();
        for (int g = 0; g < Math.min(groups, 6); g++) {
            if (g > 0) medians.append(", ");
            double m = f.num("median" + g);
            medians.append(f.word("label" + g)).append(": ")
                    .append(Double.isNaN(m) ? t("not reached", "не досягнуто") : general(m));
        }
        found.add(t("Time by which half of each group has had the event: " + medians + ".",
                "Час, до якого подія сталася в половини кожної групи: " + medians + "."));
        pValue("the curves of all groups were the same", "криві всіх груп були однакові");
        if (groups == 2) {
            boolean first = f.num("ratio0") >= f.num("ratio1");
            String a = f.word(first ? "label0" : "label1");
            String b = f.word(first ? "label1" : "label0");
            double ratio = first ? f.num("ratio0") / f.num("ratio1") : f.num("ratio1") / f.num("ratio0");
            if (!Double.isInfinite(ratio) && !Double.isNaN(ratio)) {
                size.add(t("At any moment the event is roughly " + String.format(Locale.US, "%.1f", ratio)
                                + " times as frequent in " + a + " as in " + b + ". stcox gives this ratio with an interval.",
                        "У кожен момент подія трапляється приблизно в " + String.format(Locale.US, "%.1f", ratio)
                                + " раза частіше в групі " + a + ", ніж у групі " + b
                                + ". Це відношення з інтервалом дасть stcox."));
            }
        }
        size.add(t(n("events") + " events in " + n("n") + " subjects. Precision depends on the events, not on the subjects.",
                "Подій " + n("events") + " на " + n("n") + " спостережень. Точність залежить від кількості подій, "
                        + "а не спостережень."));
        limits.add(t("Those who left early are assumed to run the same risk as those who stayed. If they left because "
                        + "they were doing badly, the curves are too optimistic.",
                "Вважається, що ті, хто вибув раніше, мали такий самий ризик, як і решта. Якщо вони вибули, бо їм "
                        + "ставало гірше, криві надто оптимістичні."));
        limits.add(t("The test may miss curves that cross. Look at sts graph, by(" + by + ").",
                "Тест може не помітити кривих, що перетинаються. Подивіться на sts graph, by(" + by + ")."));
        notCause(by + " causes the difference", "різницю спричиняє " + by);
        verdict();
    }

    private void roc() {
        String positive = named(f.word("outcome"), f.word("positive"));
        if (f.word("mode").equals("compare")) {
            curves(positive);
            return;
        }
        String score = f.word("score").startsWith("the ") ? t(f.word("score"),
                f.word("score").endsWith("probability") ? "передбачена ймовірність" : "оцінка моделі") : f.word("score");
        double area = f.num("area");
        String rating = area < 0.5 ? t("worse than guessing: small values point to the outcome instead",
                "гірша за вгадування, бо на подію вказують малі значення")
                : area < 0.6 ? t("hardly better than guessing", "майже як у вгадування")
                : area < 0.7 ? t("weak", "слабка") : area < 0.8 ? t("acceptable", "прийнятна")
                : area < 0.9 ? t("good", "добра") : t("excellent", "відмінна");
        found.add(t("Take one case with " + positive + " and one without: " + score + " is higher in the first in "
                        + percent(area, 0) + " of such pairs. Guessing gives 50%.",
                "Візьмімо один випадок, де " + positive + ", і один, де ні: у першому " + score + " більше в "
                        + percent(area, 0) + " таких пар. Вгадування дає 50%."));
        found.add(t("Between " + percent(f.num("low"), 0) + " and " + percent(f.num("high"), 0) + " agrees with the data ("
                        + level() + ").",
                "З даними узгоджується від " + percent(f.num("low"), 0) + " до " + percent(f.num("high"), 0) + " ("
                        + level() + ")."));
        size.add(t("By a common rule of thumb this separation is " + rating + ".",
                "За поширеним орієнтиром така здатність розрізняти " + rating + "."));
        size.add(t("With the cutoff at " + n("cutoff") + ", " + percent(f.num("sens"), 0) + " of the cases with " + positive
                        + " are recognised, and " + percent(1 - f.num("spec"), 0) + " of the others raise a false alarm.",
                "За порога " + n("cutoff") + " буде розпізнано " + percent(f.num("sens"), 0) + " випадків, де " + positive
                        + ", а серед решти " + percent(1 - f.num("spec"), 0) + " дадуть хибну тривогу."));
        limits.add(t("The best cutoff here treats a miss and a false alarm as equally bad. When they cost differently, "
                        + "choose another one with roctab, detail.",
                "Найкращий поріг тут вважає пропуск і хибну тривогу однаково поганими. Якщо їхня ціна різна, "
                        + "оберіть інший за roctab, detail."));
        limits.add(t("When the outcome is rare, most alarms are false even with a good test.",
                "Якщо подія рідкісна, більшість тривог будуть хибними навіть за доброго показника."));
        limits.add(t("The cutoff was chosen on these same data, so new data will show a slightly worse result.",
                "Поріг підібрано на цих самих даних, тож на нових результат буде трохи гіршим."));
    }

    /** Several markers of one outcome against each other. */
    private void curves(String positive) {
        String best = f.word("score");
        String worst = f.word("other");
        found.add(t(best + " separates the cases with " + positive + " from the rest best: it is higher in "
                        + percent(f.num("area"), 0) + " of the pairs of one such case and one other. For " + worst + " it is "
                        + percent(f.num("otherArea"), 0) + "; guessing gives 50%.",
                "Випадки, де " + positive + ", від решти найкраще відрізняє " + best + ": значення більше в "
                        + percent(f.num("area"), 0) + " пар з одного такого випадку й одного іншого. Для " + worst + " це "
                        + percent(f.num("otherArea"), 0) + ", а вгадування дає 50%."));
        pValue("the markers separated the cases equally well", "показники розрізняли випадки однаково добре");
        size.add(t("The difference between them is " + percent(f.num("area") - f.num("otherArea"), 0)
                        .replace("%", " percentage points") + ".",
                "Різниця між ними: " + percent(f.num("area") - f.num("otherArea"), 0).replace("%", " в. п.") + "."));
        if (f.num("curves") > 2) {
            limits.add(t("The test speaks of all the markers together and does not say which of them differ.",
                    "Тест стосується всіх показників разом і не каже, котрі саме різняться."));
        }
        limits.add(t("A marker for which small values point to the outcome looks bad here. Change its sign first.",
                "Показник, у якому на подію вказують малі значення, тут виглядає поганим. Спершу змініть його знак."));
        limits.add(t("The areas do not count the cost of mistakes. Choose the cutoff separately, with roctab, detail.",
                "Площі не враховують ціни помилок. Поріг обирайте окремо за roctab, detail."));
    }

    // ------------------------------------------------------------------ planning, missing data

    private void sampleSize() {
        String mode = f.word("mode");
        if (mode.equals("width")) {
            boolean share = f.word("method").contains("proportion");
            String margin = share ? percent(f.num("margin")).replace("%", t(" percentage points", " відсоткового пункту"))
                    : n("margin");
            found.add(t(n("n") + " observations give an estimate with a margin of plus or minus " + margin + " ("
                            + level() + ").",
                    "Якщо спостережень " + n("n") + ", похибка оцінки становить плюс-мінус " + margin + " (" + level()
                            + ")."));
            size.add(t("Halving the margin takes about four times as many observations.",
                    "Щоб зменшити похибку вдвічі, потрібно приблизно вчетверо більше спостережень."));
            limits.add(t("The margin covers chance only. It does not cover a badly chosen sample, refusals or a leading "
                            + "question.",
                    "Похибка враховує лише випадковість. Невдало дібрану вибірку, відмови чи навідне запитання "
                            + "вона не враховує."));
            return;
        }
        String total = n("n");
        String perEn = f.num("groups") > 1 ? " in all, " + n("n1") + " in the first group" : "";
        String perUk = f.num("groups") > 1 ? " загалом, із них " + n("n1") + " у першій групі" : "";
        String power = percent(f.num("power"), 0);
        String alpha = percent(f.num("alpha"), f.num("alpha") < 0.01 ? 1 : 0);
        if (mode.equals("n")) {
            found.add(t("To notice the difference you described, " + total + " observations are needed" + perEn + ".",
                    "Щоб помітити описану різницю, потрібно спостережень: " + total + perUk + "."));
        } else if (mode.equals("power")) {
            found.add(t("With " + total + " observations" + perEn + ", a study would notice the difference you described in "
                            + power + " of cases.",
                    "Якщо спостережень " + total + perUk + ", дослідження помітить описану різницю в " + power
                            + " випадків."));
        } else {
            found.add(t("With " + total + " observations" + perEn + ", the smallest difference a study can be expected to "
                            + "notice corresponds to " + n("effect") + ".",
                    "Якщо спостережень " + total + perUk + ", найменша різниця, яку дослідження здатне помітити, "
                            + "відповідає значенню " + n("effect") + "."));
        }
        size.add(t("If the difference is real, " + power + " of such studies find it and the rest miss it. If there is none, "
                        + alpha + " still report one.",
                "Якщо різниця справді є, її знайдуть " + power + " таких досліджень, решта пропустять. Якщо її немає, "
                        + alpha + " усе одно про неї повідомлять."));
        limits.add(t("The answer is only as good as the guesses put in. Try a smaller difference and a larger spread as well.",
                "Відповідь не краща за припущення, на яких вона стоїть. Спробуйте також меншу різницю й більший розкид."));
        limits.add(t("These are complete observations. Add some for those who will drop out.",
                "Ідеться про повні спостереження. Додайте запас на тих, хто вибуде."));
    }

    private void missing() {
        double n = f.num("n");
        double complete = f.num("complete");
        if (f.num("variables") == 0) {
            found.add(t("Every value is present in all " + general(n) + " observations.",
                    "Жодного пропуску: усі значення є в кожному з " + general(n) + " спостережень."));
            limits.add(t("Codes such as 99 or -1 for \"no answer\" count as values. Check them with summarize.",
                    "Коди на кшталт 99 чи -1 для «немає відповіді» рахуються як значення. Перевірте їх командою summarize."));
            return;
        }
        found.add(t("Variables with missing values: " + n("variables") + ". The most affected is " + f.word("worst")
                        + ", missing in " + percent(f.num("worstShare")) + " of the observations.",
                "Змінних із пропусками: " + n("variables") + ". Найбільше їх у " + f.word("worst") + ": "
                        + percent(f.num("worstShare")) + " спостережень."));
        size.add(t("A model that uses all these variables would keep " + general(complete) + " of " + general(n)
                        + " observations and silently drop " + general(n - complete) + " ("
                        + percent((n - complete) / n) + ").",
                "Модель з усіма цими змінними залишить " + general(complete) + " із " + general(n)
                        + " спостережень і мовчки відкине " + general(n - complete) + " ("
                        + percent((n - complete) / n) + ")."));
        limits.add(t("The share alone does not say whether this is harmful. It is when those with missing values differ "
                        + "from the rest, and the data themselves cannot rule that out.",
                "Сама частка не каже, чи це шкодить. Шкодить тоді, коли ті, у кого є пропуски, відрізняються від решти, "
                        + "а самі дані цього виключити не можуть."));
        limits.add(t("Replacing gaps with the mean makes the spread look smaller than it is.",
                "Якщо заповнити пропуски середнім, розкид здаватиметься меншим, ніж є."));
    }
}
