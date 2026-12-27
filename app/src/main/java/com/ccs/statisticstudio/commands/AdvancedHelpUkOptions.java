package com.ccs.statisticstudio.commands;

/**
 * Ukrainian option texts for help pages. The term before " - " is syntax and stays exactly
 * as on the English page; only the explanation is translated.
 */
final class AdvancedHelpUkOptions {

    private AdvancedHelpUkOptions() {
    }

    static void register() {
        AdvancedHelpUk.registerOptions("bootstrap",
                "reps(#) - кількість реплікацій, за замовчуванням 50",
                "seed(#) - початкове значення генератора випадкових чисел для відтворюваних вибірок",
                "cluster(var) - повторна вибірка цілих кластерів",
                "nodots - не виводити крапки реплікацій",
                "level(#) - рівень довіри, за замовчуванням 95");
        AdvancedHelpUk.registerOptions("jackknife",
                "cluster(var) - вилучати по одному кластеру за раз",
                "nodots - не виводити крапки реплікацій");
        AdvancedHelpUk.registerOptions("tabstat",
                "statistics() - статистики для виведення, за замовчуванням mean",
                "by(var) - окремий блок для кожної категорії",
                "columns() - змінні (за замовчуванням) або статистики як стовпці",
                "nototal - не виводити рядок Total при by()");
        AdvancedHelpUk.registerOptions("table",
                "statistic() - frequency, percent, mean, sd, median, min, max, sum, count, ...",
                "nototals - не виводити підсумки рядків і стовпців");
        AdvancedHelpUk.registerOptions("pwcorr",
                "sig - показати рівні значущості",
                "star(#) - позначати зірочкою коефіцієнти, значущі на рівні #",
                "obs - показати кількість спостережень",
                "print(#) - показувати лише коефіцієнти, значущі на рівні #",
                "listwise - вилучати спостереження з пропусками в будь-якій змінній",
                "bonferroni | sidak - коригувати рівні значущості");
        AdvancedHelpUk.registerOptions("egen",
                "by(varlist) - Обчислити статистику окремо в кожній групі.",
                "p(#) - Процентиль для pctile(); за замовчуванням 50.",
                "Row functions - rowtotal, rowmean, rowmax, rowmin, rowsd, rowmiss, rownonmiss, rowfirst, rowlast.",
                "Column functions - mean, sum, total, max, min, sd, count, median, iqr, pctile, mad, std, rank, group, tag, seq.");
        AdvancedHelpUk.registerOptions("by",
                "(sortvars) - Упорядкувати спостереження всередині групи без групування за цими змінними.");
        AdvancedHelpUk.registerOptions("import",
                "sheet(\"name\") - Аркуш для читання; за замовчуванням перший аркуш.",
                "cellrange(A1:D20) - Читати лише цей блок клітинок; будь-яку з меж можна пропустити.",
                "firstrow - Використати перший рядок діапазону як назви змінних.",
                "case(lower) - Перетворити назви змінних на малі (або великі) літери.",
                "allstring - Імпортувати кожен стовпець як текстову змінну.",
                "describe - Показати перелік аркушів у книзі замість її завантаження.",
                "delimiter(char) - (delimited) роздільник полів.",
                "clear - Видалити набір даних, що зараз у пам’яті.");
        AdvancedHelpUk.registerOptions("export",
                "sheet(\"name\") - Назва аркуша (за замовчуванням Sheet1).",
                "firstrow(variables) - Записати назви змінних (або varlabels) у перший рядок.",
                "nolabel - Записувати базові числові значення замість міток значень.",
                "replace - Перезаписати наявний файл.");
        AdvancedHelpUk.registerOptions("order",
                "first - Перемістити на початок (за замовчуванням).",
                "last - Перемістити в кінець.",
                "after(varname) - Розмістити змінні одразу після varname.",
                "before(varname) - Розмістити змінні одразу перед varname.");
        AdvancedHelpUk.registerOptions("recode",
                "generate(stub) - Записати результат у нові змінні замість перезапису.");
        AdvancedHelpUk.registerOptions("destring",
                "replace - Перетворити на місці, зберігши позицію змінної.",
                "generate(stub) - Натомість створити нові змінні.",
                "ignore(\"chars\") - Видалити ці символи перед перетворенням, напр. знаки валют.",
                "force - Перетворити попри все, замінивши неперетворювані значення на пропущені.");
        AdvancedHelpUk.registerOptions("tostring",
                "replace - Перетворити на місці.",
                "generate(stub) - Натомість створити нові змінні.",
                "format(%fmt) - Використати цей формат відображення замість стандартного.");
        AdvancedHelpUk.registerOptions("duplicates",
                "report - Показати таблицю: скільки спостережень мають скільки копій.",
                "list - Показати дубльовані спостереження.",
                "drop - Залишити перше спостереження кожної групи.",
                "tag - Створити змінну з кількістю інших копій.",
                "generate(newvar) - Назва змінної, яку створює tag.");
        AdvancedHelpUk.registerOptions("preserve",
                "preserve - Під час restore зберегти знімок і для наступного restore.");
        AdvancedHelpUk.registerOptions("log",
                "replace - Перезаписати наявний файл журналу.",
                "append - Дописати до наявного файлу журналу.",
                "smcl - Записувати розмітку SMCL замість звичайного тексту.",
                "close - Закрити журнал; on і off призупиняють і відновлюють запис.");
        AdvancedHelpUk.registerOptions("set",
                "seed # - Задати початкове значення генератора для runiform() і rnormal() для відтворюваності.",
                "obs # - Збільшити набір даних до # спостережень, заповнивши нові пропущеними значеннями.",
                "graphlang en|uk|auto - Мова написів на графіках; auto — як в інтерфейсі.");
        AdvancedHelpUk.registerOptions("poisson",
                "robust - Стандартні похибки Губера/Вайта.",
                "exposure(varname) - Знаменник у натуральній шкалі; його логарифм додається до індексу.",
                "offset(varname) - Член, уже в логарифмічній шкалі, що додається з коефіцієнтом один.");
        AdvancedHelpUk.registerOptions("nbreg",
                "robust - Стандартні похибки Губера/Вайта.",
                "exposure(varname) - Знаменник у натуральній шкалі.");
        AdvancedHelpUk.registerOptions("tobit",
                "ll[(#)] - Ліва межа цензурування; без значення — спостережений мінімум.",
                "ul[(#)] - Права межа цензурування; без значення — спостережений максимум.",
                "robust - Стандартні похибки Губера/Вайта.");
        AdvancedHelpUk.registerOptions("ologit",
                "robust - Стандартні похибки Губера/Вайта.");
        AdvancedHelpUk.registerOptions("oprobit",
                "robust - Стандартні похибки Губера/Вайта.");
        AdvancedHelpUk.registerOptions("mlogit",
                "baseoutcome(#) - Значення depvar, що використовується як базове.",
                "robust - Стандартні похибки Губера/Вайта.");
        AdvancedHelpUk.registerOptions("regress",
                "robust - Стандартні похибки Губера/Вайта, стійкі до гетероскедастичності.",
                "vce(cluster v | bootstrap | jackknife) - Альтернативні оцінювачі дисперсії.");
        AdvancedHelpUk.registerOptions("ivregress",
                "robust - Стандартні похибки Губера/Вайта.");
        AdvancedHelpUk.registerOptions("areg",
                "absorb(varname) - Категоріальна змінна, індикатори якої поглинаються.",
                "robust - Стандартні похибки Губера/Вайта.");
        AdvancedHelpUk.registerOptions("oneway",
                "tabulate - Також вивести середнє, стандартне відхилення та кількість для кожної групи.",
                "tukey - Також порівняти всі пари груп; bonferroni, holm, sidak і scheffe роблять те саме з іншою поправкою. Див. pwmean.");
        AdvancedHelpUk.registerOptions("xtset",
                "delta(#) - Інтервал між послідовними періодами часу; за замовчуванням 1.");
        AdvancedHelpUk.registerOptions("xtreg",
                "fe - Внутрішньогруповий оцінювач (фіксовані ефекти).",
                "re - GLS-оцінювач Свамі-Арори з випадковими ефектами.",
                "be - Міжгруповий оцінювач: МНК на середніх панелей.",
                "robust - Стандартні похибки Губера/Вайта, стійкі до гетероскедастичності.",
                "cluster(panelvar) - Стандартні похибки, кластеризовані за ідентифікатором панелі.");
        AdvancedHelpUk.registerOptions("logit",
                "robust - Стандартні похибки Губера/Вайта, стійкі до гетероскедастичності.");
        AdvancedHelpUk.registerOptions("probit",
                "robust - Стандартні похибки Губера/Вайта, стійкі до гетероскедастичності.");
        AdvancedHelpUk.registerOptions("margins",
                "dydx(*) - Показати ефект кожного регресора моделі.",
                "atmeans - Обчислювати в середніх значеннях вибірки замість усереднення за вибіркою.",
                "at(var = #) - Зафіксувати названі регресори на заданих значеннях; решта — на своїх середніх.",
                "over(varname) - Показати окрему таблицю для кожного рівня varname.",
                "outcome(#) - Ймовірність якого результату (після ologit, oprobit або mlogit).");
        AdvancedHelpUk.registerOptions("predict",
                "xb - Лінійний прогноз.",
                "pr - Прогнозована ймовірність; з outcome(#) після порядкової або мультиноміальної моделі.",
                "n - Очікувана кількість, після poisson або nbreg.",
                "residuals - Спостережене значення мінус підігнане, у шкалі залежної змінної.",
                "stdp - Стандартна похибка лінійного прогнозу.",
                "leverage - Діагональ матриці-капелюха; сума левериджів дорівнює кількості параметрів.",
                "cooksd - Відстань Кука, що вимірює вплив кожного спостереження на підгонку.",
                "rstandard - Залишок, поділений на його оцінене стандартне відхилення.",
                "rstudent - Як rstandard, але саме спостереження виключено з цієї оцінки.",
                "outcome(#) - Для якого результату прогнозувати ймовірність.",
                "reffects - Після mixed: випадкові ефекти кожної групи; ім'я для кожного або stub*.",
                "fitted - Після mixed: прогноз для власної групи спостереження.");
        AdvancedHelpUk.registerOptions("estat",
                "ic - Інформаційні критерії Акаїке та Шварца для порівняння невкладених моделей.",
                "vce - Оцінена коваріаційна матриця коефіцієнтів.",
                "summarize - Описові статистики за вибіркою оцінювання, а не за всім набором даних.",
                "classification - Після logit, probit, dtree чи svm: влучання, помилки, чутливість і специфічність.",
                "cutoff(#) - Імовірність, з якої classification оголошує подію (типово 0.5).",
                "phtest - Після stcox: чи не змінюються відношення ризиків із часом.",
                "rank - Для phtest: черговість подій замість часу.",
                "log - Для phtest: логарифм часу.",
                "concordance - Після stcox: як часто модель правильно впорядковує двох людей.",
                "icc - Після mixed: частка розкиду, що припадає на відмінності між групами.");
        AdvancedHelpUk.registerOptions("merge",
                "nogenerate - Не створювати змінну _merge.",
                "generate(newvar) - Дати змінній походження іншу назву, ніж _merge.",
                "keepusing(varlist) - Переносити з using-даних лише ці змінні.",
                "keep(...) - Залишити лише перелічені результати: match, master, using.");
        AdvancedHelpUk.registerOptions("reshape",
                "i(idvars) - Змінні, що ідентифікують одиницю спостереження.",
                "j(newvar) - Змінна з періодом; створюється в long, використовується в wide.");
        AdvancedHelpUk.registerOptions("confirm",
                "exact - Розрізняти великі й малі літери в назвах змінних.");
        AdvancedHelpUk.registerOptions("collapse",
                "by(groupvars) - Обчислити статистики окремо в кожній групі.");
        AdvancedHelpUk.registerOptions("estimates",
                "store name - Зберегти останню оцінку під цією назвою.",
                "dir - Показати все, що зараз збережено.",
                "drop name - Видалити один збережений результат.",
                "restore name - Знову зробити збережений результат активним.",
                "clear - Видалити всі збережені результати.");
        AdvancedHelpUk.registerOptions("esttab",
                "t - Виводити t-статистики в дужках замість стандартних похибок.",
                "p - Виводити p-значення в дужках замість стандартних похибок.",
                "nostar - Не виводити зірочки значущості.",
                "b(#) - Кількість знаків після коми для коефіцієнтів.",
                "title(\"...\") - Заголовок таблиці.",
                "mtitles(\"...\") - Власні заголовки стовпців.",
                "replace - Перезаписати наявний вихідний файл.");
        AdvancedHelpUk.registerOptions("twoway",
                "title(\"...\") - Заголовок графіка.",
                "subtitle(\"...\") - Другий рядок під заголовком.",
                "xtitle(\"...\") - Назва горизонтальної осі.",
                "ytitle(\"...\") - Назва вертикальної осі.",
                "note(\"...\") - Примітка під графіком.",
                "nolegend - Не показувати легенду.");
        AdvancedHelpUk.registerOptions("ranksum",
                "by(groupvar) - Групувальна змінна рівно з двома значеннями (обов’язкова).",
                "porder - Також показати P(var у групі 1 > var у групі 2).");
        AdvancedHelpUk.registerOptions("kwallis",
                "by(groupvar) - Групувальна змінна (обов’язкова).");
        AdvancedHelpUk.registerOptions("spearman",
                "stats(list) - Показати rho, p та/або obs у матриці.",
                "pw - Попарне вилучення пропущених значень.");
        AdvancedHelpUk.registerOptions("ksmirnov",
                "by(groupvar) - Групувальна змінна рівно з двома значеннями.");
        AdvancedHelpUk.registerOptions("prtest",
                "by(groupvar) - Порівняти дві групи.",
                "level(#) - Рівень довіри.");
        AdvancedHelpUk.registerOptions("sdtest",
                "by(groupvar) - Порівняти дві групи.",
                "level(#) - Рівень довіри.");
        AdvancedHelpUk.registerOptions("tabulate",
                "chi2 - Тест chi2 Пірсона.",
                "exact - Точний тест Фішера.",
                "lrchi2 - chi2 відношення правдоподібності.",
                "V - V Крамера.",
                "expected - Показати очікувані частоти в кожній клітинці.",
                "missing - Рахувати й пропуски; без цього параметра їх не враховано.");
        AdvancedHelpUk.registerOptions("dfuller",
                "noconstant - Без константи в тестовій регресії.",
                "trend - Додати лінійний часовий тренд.",
                "drift - Константа без тренду; критичні значення t-розподілу.",
                "regress - Показати тестову регресію.",
                "lags(#) - Кількість лагових різниць (за замовчуванням 0).");
        AdvancedHelpUk.registerOptions("pperron",
                "noconstant - Без константи.",
                "trend - Додати лінійний часовий тренд.",
                "regress - Показати регресію.",
                "lags(#) - Лаги Ньюї-Веста.");
        AdvancedHelpUk.registerOptions("corrgram",
                "lags(#) - Кількість лагів; за замовчуванням min(int(n/2)-2, 40).",
                "noplot - Не показувати символьний графік.");
        AdvancedHelpUk.registerOptions("ac",
                "lags(#) - Кількість лагів.");
        AdvancedHelpUk.registerOptions("pac",
                "lags(#) - Кількість лагів.");
        AdvancedHelpUk.registerOptions("arima",
                "arima(#p,#d,#q) - Порядки моделі ARIMA.",
                "ar(numlist) - Авторегресійні лаги.",
                "ma(numlist) - Лаги ковзного середнього.",
                "noconstant - Без константи.",
                "vce(oim) - Стандартні похибки за спостережуваною інформацією замість OPG.");
        AdvancedHelpUk.registerOptions("var",
                "lags(numlist) - Лаги, які слід включити; за замовчуванням lags(1 2).",
                "noconstant - Без констант.");
        AdvancedHelpUk.registerOptions("irf",
                "step(#) - Горизонт прогнозу; за замовчуванням 8.",
                "irf(name) - Які результати irf використовувати; за замовчуванням останні створені.",
                "impulse(varlist) - Імпульсні змінні.",
                "response(varlist) - Змінні відгуку.");
        AdvancedHelpUk.registerOptions("tsappend",
                "add(#) - Кількість періодів, які потрібно додати.",
                "last(time) - Додати періоди до цього моменту включно.");
        AdvancedHelpUk.registerOptions("fcast",
                "step(#) - Горизонт прогнозу.",
                "dynamic(time) - Перший період прогнозу.",
                "replace - Замінити наявні змінні прогнозу.",
                "observed - (fcast graph) Також показати спостережені значення.");
        AdvancedHelpUk.registerOptions("qreg",
                "quantile(#) - Квантиль для оцінювання, напр. .25 або 25; за замовчуванням .5.");
        AdvancedHelpUk.registerOptions("heckman",
                "select() - Рівняння відбору (probit).",
                "twostep - Двокрокові оцінки Гекмана замість методу максимальної правдоподібності.");
        AdvancedHelpUk.registerOptions("zip",
                "inflate() - Регресори рівняння надлишкових нулів (logit).");
        AdvancedHelpUk.registerOptions("zinb",
                "inflate() - Регресори рівняння надлишкових нулів (logit).");
        AdvancedHelpUk.registerOptions("xtlogit",
                "re - Випадкові ефекти (за замовчуванням).",
                "fe - Умовні фіксовані ефекти.",
                "intpoints(#) - Кількість точок квадратури.");
        AdvancedHelpUk.registerOptions("xtprobit",
                "intpoints(#) - Кількість точок квадратури.");
        AdvancedHelpUk.registerOptions("xtpoisson",
                "re - Випадкові ефекти з гамма-розподілом (за замовчуванням).",
                "normal - Випадкові ефекти з нормальним розподілом.",
                "fe - Умовні фіксовані ефекти.");
        AdvancedHelpUk.registerOptions("putdocx",
                "style(name) - Стиль абзацу.",
                "bold italic underline - Форматування символів тексту.",
                "replace - Перезаписати наявний файл.");
        AdvancedHelpUk.registerOptions("scatter",
                "over(varname) - Свій колір для кожної групи.",
                "by(varname) - Окрема панель для кожної групи, осі однакові.",
                "lfit - Разом з over(): лінія для кожної групи.",
                "nofit - Без підібраної лінії.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("histogram",
                "bins(#) - Кількість стовпчиків (за замовчуванням 10).",
                "percent - Відсотки замість кількостей.",
                "density - Загальна площа стовпчиків дорівнює одиниці.",
                "over(varname) - Накладені гістограми, свій колір для кожної групи.",
                "by(varname) - Окрема панель для кожної групи, осі однакові.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("line",
                "over(varname) - Лінія для кожної групи.",
                "by(varname) - Окрема панель для кожної групи, осі однакові.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("box",
                "over(varname) - Ящик для кожної групи.",
                "by(varname) - Окрема панель для кожної групи, осі однакові.",
                "horizontal - Ящики лежать на боці.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("dtree",
                "maxdepth(#) - Найбільша кількість запитань поспіль, від 1 до 12 (за замовчуванням 3).",
                "minsplit(#) - Скільки спостережень потрібно, щоб ділити групу (за замовчуванням 20).",
                "minleaf(#) - Найменша кількість спостережень у листку (за замовчуванням 7).",
                "cp(#) - Яке покращення має дати поділ, як частка загального (за замовчуванням 0.01).",
                "class - Вважати результат групами.",
                "regression - Вважати результат величиною; листки показують середні.",
                "cv(#) - Точність за перехресною перевіркою на # частинах.",
                "seed(#) - Випадковий поділ на частини; те саме число повторює результат.",
                "generate(newvar) - Зберегти передбачення.",
                "nograph - Лише таблиця.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("svm",
                "kernel(name) - rbf (вигнута межа, за замовчуванням), linear або poly.",
                "c(#) - Ціна помилки (за замовчуванням 1); більша точніше повторює вибірку.",
                "gamma(#) - Дальність впливу спостереження; за замовчуванням 1 / кількість предикторів.",
                "degree(#) - Степінь ядра poly (за замовчуванням 3).",
                "cv(#) - Точність за перехресною перевіркою на # частинах.",
                "seed(#) - Випадковий поділ на частини; те саме число повторює результат.",
                "generate(newvar) - Зберегти передбачену групу.",
                "bw - Сірі ділянки з білими й чорними точками, для друку.",
                "nograph - Лише таблиця.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("regionplot",
                "bw - Сірі ділянки з білими й чорними точками; лише для двох груп.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("cluster",
                "k(#) - Кількість груп для kmeans, не більше 12.",
                "standardize - Спершу звести кожну змінну до середнього 0 і відхилення 1.",
                "groups(#) - Розрізати дерево на стільки груп і пофарбувати їх.",
                "generate(newvar) - Зберегти номери груп.",
                "labels(var) - Змінна з назвами спостережень для дендрограми.",
                "cutnumber(#) - Показати лише # верхніх гілок (за замовчуванням 30).",
                "seed(#) - Випадкові початкові точки; те саме число повторює результат.",
                "nograph - Лише таблиця.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("pca",
                "components(#) - Скільки компонент залишити (за замовчуванням усі).",
                "covariance - Коваріації замість кореляцій, тож одиниці виміру мають значення.",
                "generate(stub) - Зберегти оцінки компонент як stub1, stub2, ...");
        AdvancedHelpUk.registerOptions("screeplot",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("scoreplot",
                "over(varname) - Свій колір для кожної групи.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("biplot",
                "over(varname) - Свій колір для кожної групи.",
                "covariance - Коваріації замість кореляцій.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("graph",
                "over(varname) - Групи для стовпців, ящиків, скрипок або секторів діаграми.",
                "by(varname) - Окрема панель для кожної групи, осі однакові.",
                "stack - Стовпчики груп один на одному.",
                "percent - Кожен стовпчик або бік піраміди в сумі дає 100.",
                "bins(#) - Кількість класів у піраміді (за замовчуванням близько 12).",
                "half - Лише нижній трикутник (graph matrix, graph heatmap).",
                "listwise - Кореляції лише за спостереженнями без пропусків у всіх змінних.",
                "width(#), height(#) - Розмір експорту в пікселях, від 100 до 8000; якщо задано лише один, зберігається пропорція 8:5.",
                "scale(#) - Масштаб тексту й ліній під час експорту; за замовчуванням зростає з розміром.",
                "dpi(#) - Роздільність друку, будь-яке значення від 36 до 2400. Без width() і height() PNG "
                        + "отримує стільки пікселів, скільки треба для фігури 6,4 × 4 дюйми: 300 дає 1920x1200, "
                        + "500 — 3200x2000, 1024 — 6554x4096 (щонайбільше 1250). Якщо розмір задано, пікселі не "
                        + "змінюються, а dpi() лише записується у файл. У PDF визначає розмір сторінки.",
                "background(none|white|theme|#RRGGBB) - Заливка полотна; none означає прозорий фон.",
                "scheme(name) - default, s2color, okabeito (безпечна для дальтоніків), grayscale, mono.",
                "linewidth(#), fontscale(#) - Множники для ліній і тексту.",
                "legend(bottom|top|right|off) - Розташування легенди.",
                "nogrid - Не показувати лінії сітки.",
                "replace - Перезаписати наявний файл експорту.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("kdensity",
                "kernel() - epanechnikov (за замовчуванням), epan2, gaussian, biweight, triangle, rectangle, cosine.",
                "bwidth(#) - Напівширина ядра.",
                "n(#) - Кількість точок оцінювання (за замовчуванням min(N, 50)).",
                "normal - Накласти нормальну щільність із вибірковими середнім і sd.",
                "over(varname) - Крива для кожної групи.",
                "by(varname) - Окрема панель для кожної групи, осі однакові.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("qnorm",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("pnorm",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("coefplot",
                "keep(names) / drop(names) - Вибрати коефіцієнти, напр. drop(_cons).",
                "level(#) - Рівень довіри (за замовчуванням 95).",
                "vertical - Коефіцієнти вздовж осі x.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("marginsplot",
                "horizontal - Ефекти вздовж осі x.",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("rvfplot",
                "title(\"...\") subtitle() xtitle() ytitle() note() nolegend");
        AdvancedHelpUk.registerOptions("sysuse",
                "auto - 75 моделей автомобілів: price, mpg, weight, foreign та інші.",
                "census - 50 штатів США: населення, медіанний вік, шлюби, розлучення.",
                "nlsw_panel - 400 жінок x 5 хвиль: ln_wage, age, grade, tenure, union, south.",
                "tsmacro - 120 кварталів: gdp, growth, inflation, interest.",
                "clinic - 240 пацієнтів: drug, bp_before, bp_after, marker, weeks, relapse.");
        AdvancedHelpUk.registerOptions("use",
                "clear - Замінити дані в пам’яті, навіть якщо є незбережені зміни.");
        AdvancedHelpUk.registerOptions("save",
                "replace - Перезаписати файл, якщо він уже існує.");
        AdvancedHelpUk.registerOptions("summarize",
                "detail - Також процентилі, дисперсія, асиметрія та ексцес.");
        AdvancedHelpUk.registerOptions("list",
                "nolabel - Показати коди замість міток значень.");
        AdvancedHelpUk.registerOptions("label",
                "add - Додати коди до вже наявної мітки.",
                "modify - Змінити або додати коди; порожній текст вилучає код.",
                "replace - Визначити мітку заново, відкинувши старе визначення.");
        AdvancedHelpUk.registerOptions("encode",
                "generate(newvar) - Назва числової змінної, яку буде створено (обов’язкова).");
        AdvancedHelpUk.registerOptions("ttest",
                "by(groupvar) - Змінна, що поділяє вибірку на дві групи.",
                "unequal - Не припускати рівності дисперсій (ступені свободи за Саттертвейтом).",
                "welch - Те саме зі ступенями свободи за формулою Велча.",
                "unpaired - Дві змінні належать різним групам, а не тим самим об'єктам.",
                "level(#) - Рівень довіри (типово 95).");
        AdvancedHelpUk.registerOptions("tsoperators",
                "L#. - Лаг: значення на # періодів раніше.",
                "F#. - Випередження: значення на # періодів пізніше.",
                "D#. - Різниця, застосована # разів.",
                "S#. - Сезонна різниця: x мінус його значення на # періодів раніше.");
    }
}
