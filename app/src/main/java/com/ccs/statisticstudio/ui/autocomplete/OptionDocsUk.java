package com.ccs.statisticstudio.ui.autocomplete;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Ukrainian explanations of command options, shown in the completion list and the
 * parameter info when the app runs in Ukrainian. The English text comes from the help
 * pages, which translate only their title and description; this table covers the options.
 *
 * <p>Looked up by {@code command:option} first and then by the option name alone, for
 * options that mean the same thing everywhere. An option missing from both keeps its
 * English explanation, as the help page does.
 */
final class OptionDocsUk {

    private static final Map<String, String> DOCS = new HashMap<>();

    private OptionDocsUk() {
    }

    private static void g(String option, String text) {
        DOCS.put(option, text);
    }

    private static void c(String command, String option, String text) {
        DOCS.put(command + ":" + option, text);
    }

    /** The Ukrainian explanation of {@code option} of {@code command}, or null. */
    static String lookup(String command, String option) {
        if (option == null) return null;
        String o = option.toLowerCase(Locale.ROOT);
        String specific = command == null ? null : DOCS.get(command.toLowerCase(Locale.ROOT) + ":" + o);
        return specific != null ? specific : DOCS.get(o);
    }

    static {
        // ---- options that mean the same for every command ----
        g("robust", "Стандартні похибки Губера/Вайта, стійкі до гетероскедастичності.");
        g("vce", "Інший спосіб оцінювання дисперсії.");
        g("cluster", "Стандартні похибки, кластеризовані за змінною.");
        g("by", "Обчислити окремо для кожної групи.");
        g("level", "Рівень довіри (типово 95).");
        g("nodots", "Не показувати крапки реплікацій.");
        g("noconstant", "Без константи.");
        g("trend", "Додати лінійний часовий тренд.");
        g("lags", "Кількість лагів.");
        g("replace", "Перезаписати наявний файл.");
        g("clear", "Відкинути набір даних, що зараз у пам’яті.");
        g("title", "Заголовок графіка; також subtitle(), xtitle(), ytitle(), note(), nolegend.");
        g("subtitle", "Другий рядок під заголовком.");
        g("xtitle", "Назва горизонтальної осі.");
        g("ytitle", "Назва вертикальної осі.");
        g("note", "Примітка під графіком.");
        g("nolegend", "Не показувати легенду.");
        g("intpoints", "Кількість точок квадратури.");
        g("inflate", "Регресори рівняння надлишку нулів (логіт).");
        g("generate", "Записати результат у нові змінні.");
        g("delimiter", "Роздільник полів.");
        g("sheet", "Аркуш таблиці (типово перший).");
        g("firstrow", "Перший рядок містить назви змінних.");
        g("nolabel", "Записувати числові значення замість міток значень.");
        g("outcome", "Для якого результату обчислювати ймовірність.");
        g("exposure", "Знаменник у натуральній шкалі; його логарифм додається до індексу.");
        g("step", "Горизонт прогнозу.");
        g("fe", "Умовні фіксовані ефекти.");
        g("re", "Випадкові ефекти (типово).");
        g("regress", "Показати тестову регресію.");
        g("keep", "Залишити лише вказане.");

        // ---- bootstrap, jackknife ----
        c("bootstrap", "reps", "Кількість реплікацій, типово 50.");
        c("bootstrap", "seed", "Зерно генератора для відтворюваних вибірок.");
        c("bootstrap", "cluster", "Повторно вибирати цілі кластери.");
        c("jackknife", "cluster", "Вилучати по одному кластеру.");

        // ---- descriptive tables ----
        c("tabstat", "statistics", "Статистики для показу, типово mean.");
        c("tabstat", "by", "Окремий блок для кожної категорії.");
        c("tabstat", "columns", "У стовпцях змінні (типово) або статистики.");
        c("tabstat", "nototal", "Без рядка Total при by().");
        c("tabstat", "format", "Формат відображення чисел.");
        c("table", "statistic", "frequency, percent, mean, sd, median, min, max, sum, count, …");
        c("table", "nototals", "Без підсумків рядків і стовпців.");
        c("table", "nformat", "Формат відображення чисел.");
        c("pwcorr", "sig", "Показати рівні значущості.");
        c("pwcorr", "star", "Позначити зірочкою коефіцієнти, значущі на рівні #.");
        c("pwcorr", "obs", "Показати кількість спостережень.");
        c("pwcorr", "print", "Показати лише коефіцієнти, значущі на рівні #.");
        c("pwcorr", "listwise", "Вилучити спостереження з пропуском у будь-якій змінній.");
        c("pwcorr", "bonferroni", "Поправка Бонферроні рівнів значущості.");
        c("pwcorr", "sidak", "Поправка Шидака рівнів значущості.");
        c("tabulate", "chi2", "Критерій хі-квадрат Пірсона.");
        c("tabulate", "exact", "Точний тест Фішера.");
        c("tabulate", "lrchi2", "Хі-квадрат відношення правдоподібності.");
        c("tabulate", "expected", "Показати очікувані частоти в кожній клітинці.");

        // ---- data management ----
        c("egen", "p", "Перцентиль для pctile(); типово 50.");
        c("import", "cellrange", "Читати лише цей блок клітинок; будь-який кінець можна пропустити.");
        c("import", "case", "Перетворити назви змінних на нижній (або верхній) регістр.");
        c("import", "allstring", "Імпортувати всі стовпці як текстові змінні.");
        c("import", "describe", "Показати аркуші книги замість завантаження.");
        c("import", "varnames", "Чи містить перший рядок назви змінних.");
        c("export", "sheet", "Назва аркуша (типово Sheet1).");
        c("export", "firstrow", "Записати назви змінних (або їхні мітки) у перший рядок.");
        c("export", "novarnames", "Не записувати рядок із назвами змінних.");
        c("order", "first", "Перемістити на початок (типово).");
        c("order", "last", "Перемістити в кінець.");
        c("order", "after", "Розмістити змінні одразу після varname.");
        c("order", "before", "Розмістити змінні одразу перед varname.");
        c("recode", "generate", "Записати результат у нові змінні, не змінюючи наявні.");
        c("destring", "replace", "Перетворити на місці, зберігши позицію змінної.");
        c("destring", "generate", "Створити нові змінні.");
        c("destring", "ignore", "Вилучити ці символи перед перетворенням, напр. знаки валют.");
        c("destring", "force", "Перетворити попри все; неперетворювані значення стануть пропусками.");
        c("tostring", "replace", "Перетворити на місці.");
        c("tostring", "generate", "Створити нові змінні.");
        c("tostring", "format", "Використати цей формат відображення замість типового.");
        c("duplicates", "report", "Скільки спостережень мають скільки копій.");
        c("duplicates", "list", "Показати дубльовані спостереження.");
        c("duplicates", "drop", "Залишити перше спостереження кожної групи.");
        c("duplicates", "tag", "Створити змінну з кількістю інших копій.");
        c("duplicates", "generate", "Назва змінної, яку створює tag.");
        c("preserve", "preserve", "Після restore зберегти знімок для наступного restore.");
        c("restore", "preserve", "Після restore зберегти знімок для наступного restore.");
        c("log", "replace", "Перезаписати наявний журнал.");
        c("log", "append", "Дописати до наявного журналу.");
        c("log", "smcl", "Записувати розмітку SMCL замість простого тексту.");
        c("log", "close", "Закрити журнал; on і off призупиняють і відновлюють запис.");
        c("cmdlog", "append", "Дописати до наявного файлу.");
        c("set", "seed", "Зерно генератора runiform() і rnormal() для відтворюваності.");
        c("set", "obs", "Збільшити набір до # спостережень, заповнивши нові пропусками.");
        c("merge", "nogenerate", "Не створювати змінну _merge.");
        c("merge", "generate", "Інша назва змінної походження замість _merge.");
        c("merge", "keepusing", "Перенести лише ці змінні з набору using.");
        c("merge", "keep", "Залишити лише вказані результати: match, master, using.");
        c("reshape", "i", "Змінні, що ідентифікують одиницю спостереження.");
        c("reshape", "j", "Змінна з періодом; long її створює, wide використовує.");
        c("encode", "generate", "Назва нової числової змінної.");
        c("xtset", "delta", "Крок між послідовними періодами; типово 1.");
        c("tsset", "delta", "Крок між послідовними періодами; типово 1.");

        // ---- estimation ----
        c("poisson", "offset", "Доданок уже в логарифмічній шкалі з коефіцієнтом один.");
        c("tobit", "ll", "Нижня межа цензурування; без значення — спостережений мінімум.");
        c("tobit", "ul", "Верхня межа цензурування; без значення — спостережений максимум.");
        c("mlogit", "baseoutcome", "Значення depvar, що є базовим.");
        c("areg", "absorb", "Категоріальна змінна, індикатори якої поглинаються.");
        c("oneway", "tabulate", "Також показати середнє, стандартне відхилення й кількість для кожної групи.");
        c("xtreg", "fe", "Внутрішньогрупова оцінка (фіксовані ефекти).");
        c("xtreg", "re", "Узагальнений МНК з випадковими ефектами (Свамі-Арора).");
        c("xtreg", "be", "Міжгрупова оцінка: МНК на середніх панелей.");
        c("xtreg", "cluster", "Стандартні похибки, кластеризовані за ідентифікатором панелі.");
        c("xtpoisson", "re", "Гамма-розподілені випадкові ефекти (типово).");
        c("xtpoisson", "normal", "Нормально розподілені випадкові ефекти.");
        c("qreg", "quantile", "Квантиль для оцінювання, як .25 або 25; типово .5.");
        c("heckman", "select", "Рівняння відбору (пробіт).");
        c("heckman", "twostep", "Двокрокові оцінки Гекмана замість ММП.");
        c("arima", "arima", "Порядки моделі ARIMA.");
        c("arima", "ar", "Авторегресійні лаги.");
        c("arima", "ma", "Лаги ковзного середнього.");
        c("arima", "vce", "Стандартні похибки за спостережуваною інформацією замість OPG.");
        c("var", "lags", "Лаги моделі; типово lags(1 2).");

        // ---- postestimation ----
        c("margins", "dydx", "Ефект кожного регресора моделі.");
        c("margins", "atmeans", "Обчислити в середніх вибірки замість усереднення по вибірці.");
        c("margins", "at", "Зафіксувати регресори на заданих значеннях; решта — на середніх.");
        c("margins", "over", "Окрема таблиця для кожного рівня varname.");
        c("margins", "predict", "Яку величину прогнозувати.");
        c("predict", "xb", "Лінійний прогноз.");
        c("predict", "pr", "Прогнозована ймовірність; з outcome(#) після порядкової чи мультиноміальної моделі.");
        c("predict", "n", "Очікувана кількість після poisson чи nbreg.");
        c("predict", "residuals", "Спостережене мінус прогнозоване в шкалі залежної змінної.");
        c("predict", "stdp", "Стандартна похибка лінійного прогнозу.");
        c("predict", "leverage", "Діагональ матриці-капелюха; сума важелів дорівнює кількості параметрів.");
        c("predict", "cooksd", "Відстань Кука: вплив кожного спостереження на оцінки.");
        c("predict", "rstandard", "Залишок, поділений на його оцінене стандартне відхилення.");
        c("predict", "rstudent", "Як rstandard, але без самого спостереження в оцінці.");
        c("predict", "dynamic", "Перший період динамічного прогнозу.");
        c("predict", "y", "Прогноз у рівнях залежної змінної.");
        c("estat", "ic", "Інформаційні критерії Акаіке і Шварца для порівняння ненасичених моделей.");
        c("estat", "vce", "Оцінена коваріаційна матриця коефіцієнтів.");
        c("estat", "summarize", "Описові статистики по вибірці оцінювання, а не всьому набору.");
        c("estimates", "store", "Зберегти останнє оцінювання під цією назвою.");
        c("estimates", "dir", "Показати все збережене.");
        c("estimates", "drop", "Видалити один збережений результат.");
        c("estimates", "restore", "Зробити збережений результат знову активним.");
        c("estimates", "clear", "Видалити всі збережені результати.");
        g("se", "Показувати стандартні похибки в дужках.");
        c("esttab", "t", "Показувати t-статистики в дужках замість стандартних похибок.");
        c("esttab", "p", "Показувати p-значення в дужках замість стандартних похибок.");
        c("esttab", "nostar", "Без зірочок значущості.");
        c("esttab", "b", "Кількість знаків після коми для коефіцієнтів.");
        c("esttab", "title", "Підпис таблиці.");
        c("esttab", "mtitles", "Власні заголовки стовпців.");
        c("esttab", "replace", "Перезаписати наявний файл.");
        c("outreg2", "title", "Підпис таблиці.");

        // ---- graphs ----
        c("graph", "over", "Групи для стовпців або секторів.");
        c("graph", "half", "Лише нижній трикутник (graph matrix).");
        c("graph", "width", "Пікселі для SVG/PNG (типово 900/1800), пункти для PDF (типово 648).");
        c("graph", "height", "Висота SVG; PNG/PDF зберігають пропорції графіка.");
        c("graph", "dpi", "Роздільність PNG для фігури завширшки 9 дюймів, якщо width() не задано.");
        c("kdensity", "kernel", "epanechnikov (типово), epan2, gaussian, biweight, triangle, rectangle, cosine.");
        c("kdensity", "bwidth", "Півширина ядра.");
        c("kdensity", "n", "Кількість точок обчислення (типово min(N, 50)).");
        c("kdensity", "normal", "Накласти нормальну щільність із середнім і sd вибірки.");
        c("coefplot", "keep", "Які коефіцієнти показати.");
        c("coefplot", "drop", "Які коефіцієнти пропустити, напр. drop(_cons).");
        c("coefplot", "vertical", "Коефіцієнти вздовж осі x.");
        c("marginsplot", "horizontal", "Ефекти вздовж осі x.");

        // ---- nonparametric tests ----
        c("ranksum", "by", "Групувальна змінна з рівно двома значеннями (обов’язково).");
        c("ranksum", "porder", "Також показати P(змінна в групі 1 > змінна в групі 2).");
        c("kwallis", "by", "Групувальна змінна (обов’язково).");
        c("ksmirnov", "by", "Групувальна змінна з рівно двома значеннями.");
        c("spearman", "stats", "Показати rho, p та/або obs у матриці.");
        c("spearman", "pw", "Попарне вилучення пропусків.");
        c("prtest", "by", "Порівняти дві групи.");
        c("sdtest", "by", "Порівняти дві групи.");

        // ---- time series ----
        c("dfuller", "drift", "Константа без тренду; критичні значення t-розподілу.");
        c("dfuller", "lags", "Кількість лагових різниць (типово 0).");
        c("pperron", "regress", "Показати регресію.");
        c("pperron", "lags", "Лаги Ньюї-Веста.");
        c("corrgram", "lags", "Кількість лагів; типово min(int(n/2)-2, 40).");
        c("corrgram", "noplot", "Без символьного графіка.");
        c("irf", "step", "Горизонт прогнозу; типово 8.");
        c("irf", "irf", "Які результати irf використати; типово останні створені.");
        c("irf", "impulse", "Змінні імпульсу.");
        c("irf", "response", "Змінні відгуку.");
        c("tsappend", "add", "Кількість періодів, що додаються.");
        c("tsappend", "last", "Додати періоди до цього моменту включно.");
        c("fcast", "dynamic", "Перший період прогнозу.");
        c("fcast", "replace", "Замінити наявні змінні прогнозу.");
        c("fcast", "observed", "(fcast graph) Також показати спостережені значення.");

        // ---- reports ----
        c("putdocx", "style", "Стиль абзацу.");
        c("putdocx", "bold", "Жирний шрифт.");
        c("putdocx", "italic", "Курсив.");
        c("putdocx", "underline", "Підкреслення.");
    }
}
