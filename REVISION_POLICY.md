# Стандарт розробки та обов'язкова ревізія оновлень / Development Standards & Revision Policy
> **Statistics Studio (Android & ChromeOS)**
> *Версія документа: 1.0 | Обов'язково до виконання для кожного PR, коміту та релізу.*

---

## Зміст / Table of Contents
1. [Частина 1: Обов'язковий регламент ревізії (Українська)](#частина-1-обов\язковий-регламент-ревізії-українська)
   - [1. Чек-лист обов'язкової ревізії перед кожним оновленням](#1-чек-лист-обов\язкової-ревізії-перед-кожним-оновленням)
   - [2. Стандарт 1: Локалізація та нульовий хардкод (UA + EN)](#2-стандарт-1-локалізація-та-нульовий-хардкод-ua--en)
   - [3. Стандарт 2: Синхронізація аналітичних команд з документацією](#3-стандарт-2-синхронізація-аналітичних-команд-з-документацією)
   - [4. Стандарт 3: 100% підтримка 5 тем оформлення Material Design 3](#4-стандарт-3-100-підтримка-5-тем-оформлення-material-design-3)
   - [5. Стандарт 4: Оптимізація під апаратну клавіатуру та мишу (Desktop/Tablet UX)](#5-стандарт-4-оптимізація-під-апаратну-клавіатуру-та-мишу-desktoptablet-ux)
   - [6. Стандарт 5: Оптимізація під архітектуру x86 / x86_64 (Chromebook & Emulators)](#6-стандарт-5-оптимізація-під-архітектуру-x86--x86_64-chromebook--emulators)
2. [Part 2: Mandatory Revision Guidelines (English)](#part-2-mandatory-revision-guidelines-english)
   - [1. Mandatory Pre-Release Revision Checklist](#1-mandatory-pre-release-revision-checklist)
   - [2. Standard 1: Full Bilingual Localization & Zero-Hardcode Policy](#2-standard-1-full-bilingual-localization--zero-hardcode-policy)
   - [3. Standard 2: Command & Documentation Synchronization](#3-standard-2-command--documentation-synchronization)
   - [4. Standard 3: Universal 5-Theme Material Design 3 Compliance](#4-standard-3-universal-5-theme-material-design-3-compliance)
   - [5. Standard 4: Hardware Keyboard & Mouse Optimization (Desktop Mode & DeX)](#5-standard-4-hardware-keyboard--mouse-optimization-desktop-mode--dex)
   - [6. Standard 5: x86 / x86_64 Architecture Optimization (ChromeOS & Chromebooks)](#6-standard-5-x86--x86_64-architecture-optimization-chromeos--chromebooks)

---

# Частина 1: Обов'язковий регламент ревізії (Українська)

## 1. Чек-лист обов'язкової ревізії перед кожним оновленням

Кожен розробник або агент перед злиттям змін у гілку `main` або випуском релізу зобов'язаний верифікувати наступний список вимог:

- [ ] **Локалізація (i18n)**: Жодного хардкоду рядків у коді (`.java`, `.kt`) або розмітці (`.xml`). Усі нові рядки додано у `values/strings.xml` (EN) та `values-uk/strings.xml` (UA).
- [ ] **Документація команд**: Будь-яка нова аналітична команда зареєстрована у `CommandParser`, оброблена в `CommandDispatcher`, додана у вивід команди `help`, оновлена у списку швидких чіпів та покрита тестами.
- [ ] **Підтримка тем**: Новий UI-компонент коректно виглядає у всіх 5 темах (`dark`, `light`, `amoled`, `classic`, `system`). Жодного захардкодженного кольору `#HEX` у розмітках — тільки семантичні атрибути `?attr/...` або методи `ThemeManager`.
- [ ] **Клавіатура та миша**: Елементи доступні для Tab-навігації, підтримують фокус, шорткати (`Enter`, `Ctrl+C`, `Ctrl+V`, `Ctrl+S`, `Esc`), зміну курсора миші на `pointer` при наведенні, ефекти hover та скрол колесом.
- [ ] **Сумісність з x86/x86_64**: NDK бібліотека `libstatengine.so` успішно збирається для `x86` та `x86_64` без помилок трансляції інструкцій, підтримуючи роботу на Chromebook (Intel/AMD) та емуляторах без оверхеду трансляції Houdini.
- [ ] **Автоматичні тести**: Команда `./gradlew testDebugUnitTest` виконується на 100% без помилок (`BUILD SUCCESSFUL`).
- [ ] **Фізична валідація**: Програма встановлюється та запускається на тестовому пристрої (`Samsung Galaxy Tab S5e` / `Chromebook`) без крашів у логах Logcat.

---

## 2. Стандарт 1: Локалізація та нульовий хардкод (UA + EN)

> **Правило:** У додатку категорично **ЗАБОРОНЕНО** використання захардкодженних рядків у користувацькому інтерфейсі. Будь-який текст має бути винесений у ресурси з обов'язковим перекладом англійською та українською мовами.

### 2.1 Файлова структура ресурсів:
```text
app/src/main/res/
├── values/
│   └── strings.xml        <-- Базові рядки англійською мовою (English - Default)
└── values-uk/
    └── strings.xml        <-- Повний український переклад (Ukrainian)
```

### 2.2 Правила для XML-розмітки:
- **Заборонено:** `android:text="Run Analysis"`, `android:hint="Type command"`
- **Обов'язково:** `android:text="@string/btn_run_analysis"`, `android:hint="@string/hint_type_command"`
- Контентні описи для доступності (`contentDescription`): також обов'язково через `@string/...` або `@null` для суто декоративних елементів.

### 2.3 Правила для Java / Kotlin коду:
- **Заборонено:** `Toast.makeText(context, "Saved successfully", Toast.LENGTH_SHORT).show();`
- **Обов'язково:** `Toast.makeText(context, R.string.msg_saved_successfully, Toast.LENGTH_SHORT).show();`
- Для рядків з параметрами використовувати стрінгові плейсхолдери:
  ```xml
  <!-- values/strings.xml -->
  <string name="status_dataset_info">%1$s · %2$d obs, %3$d vars · %4$s</string>

  <!-- values-uk/strings.xml -->
  <string name="status_dataset_info">%1$s · %2$d спост., %3$d змінних · %4$s</string>
  ```
  Виклик у коді: `getString(R.string.status_dataset_info, name, obs, vars, engine)`.

---

## 3. Стандарт 2: Синхронізація аналітичних команд з документацією

Кожна реалізована аналітична чи системна аналітична команда повинна відповідати стандартам аналітичного CLI та мати повну документацію.

### 3.1 Обов'язкові кроки при додаванні команди `<cmd>`:
1. **Парсер ([`CommandParser.java`](app/src/main/java/com/ccs/statisticstudio/parser/CommandParser.java))**:
   - Додати канонічне ім'я команди та всі загальноприйняті скорочення/синоніми (наприклад, `summarize` -> `sum`, `su`; `regress` -> `reg`).
   - Підтримка списків змінних (`varList`), опцій після коми (`, robust`, `, detail`, `, by(...)`).
2. **Диспетчер ([`CommandDispatcher.java`](app/src/main/java/com/ccs/statisticstudio/commands/CommandDispatcher.java))**:
   - Реалізувати метод-обробник `handle<Cmd>(ParsedCommand cmd, ExecutionContext context)`.
   - Забезпечити детермінований вивід у консоль у класичному табличному моноширинному форматі з моноширинним шрифтом (`monospace`).
3. **Вбудована довідка (`help`)**:
   - Оновити метод `handleHelp` у `CommandDispatcher.java`:
     - Додати команду в загальний перелік `help`.
     - Створити окрему контекстну довідку для виклику `help <cmd>`: синтаксис, опис аргументів, опцій та приклад використання:
       ```text
       . help regress
       Title: Linear regression
       Syntax: regress depvar [indepvars] [, robust]
       Description: Fits a linear model of depvar on indepvars via OLS.
       Options:
         robust  - Computes Huber/White/sandwich heteroskedasticity-consistent SE.
       Example:
         regress price mpg weight, robust
       ```
4. **Юніт-тести**:
   - Створити тест у `app/src/test/java/...` для перевірки парсингу синтаксису, виконання розрахунків та валідації математичних результатів.

---

## 4. Стандарт 3: 100% підтримка 5 тем оформлення Material Design 3

Будь-який новий елемент інтерфейсу (екран, діалог, картка, таблиця, графік) повинен бездоганно адаптуватись до кожної з 5 тем додатку:

### 4.1 Перелік підтримуваних тем:
1. **Dark M3 Studio (`dark`)**: Темна тема Material You.
2. **Light M3 Studio (`light`)**: Чистий денний інтерфейс Material 3.
3. **Super AMOLED Black (`amoled`)**: Чистий чорний `#000000` для Samsung Galaxy Tab S5e та економії батареї.
4. **Класична десктопна (`classic`)**: Десктопний сіро-синій стиль (`#E2E8F0`, `#000080`).
5. **Системна (`system`)**: Автоматичне слідування за темою ОС.

### 4.2 Правила для стилізації:
- **Ніколи не хардкодити кольори у Background/TextColor**:
  - `android:background="#191C20"`
  - `android:background="?attr/colorSurfaceContainerLow"` або `android:background="?attr/colorSurface"`
- **Користуватись семантичними токенами M3**:
  - Поверхні: `?attr/colorSurface`, `?attr/colorSurfaceContainer`, `?attr/colorSurfaceContainerHigh`, `?attr/colorSurfaceContainerLowest`.
  - Текст та іконки: `?attr/colorOnSurface`, `?attr/colorOnSurfaceVariant`, `?attr/colorOutline`.
  - Акценти: `?attr/colorPrimary`, `?attr/colorSecondary`, `?attr/colorTertiary`.
- **Власний Canvas / Графіка ([`StatChartView.java`](app/src/main/java/com/ccs/statisticstudio/ui/StatChartView.java))**:
  - Отримувати кольори для пензлів через методи [`ThemeManager`](app/src/main/java/com/ccs/statisticstudio/theme/ThemeManager.java): `ThemeManager.isDarkMode(context)`, `ThemeManager.getTerminalTextColor(context)` тощо.
- **Динамічний вивід консолі**:
  - Усі нові системні повідомлення терміналу повинні зберігатись у `sConsoleLogs` у `MainActivity`, щоб при зміні теми відбувалось автоматичне перефарбовування (`rebuildConsoleOutput()`).

---

## 5. Стандарт 4: Оптимізація під апаратну клавіатуру та мишу (Desktop/Tablet UX)

Statistics Studio розрахована на використання як портативна робоча станція економетриста (Samsung DeX, планшети з чохлом-клавіатурою, Chromebook).

### 5.1 Апаратна клавіатура:
1. **Фокусування та навігація**:
   - Усі інтерактивні елементи (`Button`, `EditText`, `CardView`, `Chip`) мають бути позначені `android:focusable="true"` та `android:focusableInTouchMode="true"`.
   - Навігація клавішами `Tab` та `Shift+Tab` повинна логічно переміщувати фокус.
   - Візуальний контур фокусу (`focus highlight`) повинен бути чітко помітним у кожній темі.
2. **Гарячі клавіші (Shortcuts)**:
   - `Enter` / `Ctrl+Enter` у полі введення — миттєвий запуск команди.
   - `Стрілки Вгору/Вниз (↑/↓)` у командному рядку — навігація по історії виконаних команд.
   - `Ctrl + C` — копіювання виділеного тексту або повного логу терміналу (`btnCopyTerminal`).
   - `Ctrl + V` — вставка команди або блоку скрипта в do-файл.
   - `Ctrl + L` — швидке очищення консолі (еквівалент команди `cls`).
   - `Ctrl + B` — відкриття браузера даних (Data Browser).
   - `Ctrl + D` — відкриття редактора скриптів (Do-File Editor).
   - `Escape (Esc)` — закриття активного Bottom Sheet, модального діалогу чи зняття фокусу.

### 5.2 Миша та трекпад:
1. **Стани наведення (Hover Effects)**:
   - Кнопки, чіпи та клікабельні рядки повинні змінювати колір/підсвітку при наведенні курсора (`android:state_hovered="true"` у selector drawable).
   - Наведення курсора миші на інтерактивні компоненти повинно встановлювати вказівник у вигляді руки:
     ```java
     view.setPointerIcon(PointerIcon.getSystemIcon(context, PointerIcon.TYPE_HAND));
     ```
2. **Права кнопка миші (Secondary Click)**:
   - Контекстне меню на клітинках Data Browser (копіювати значення, фільтрувати по значенню).
   - Контекстне меню в терміналі (копіювати, очистити).
3. **Колесо прокрутки**:
   - Плавний вертикальний скрол у терміналі, редакторі коду та таблиці даних.
   - Горизонтальний скрол (`Shift + коліщатко` або двопальцевий жест трекпада) для широких таблиць даних та стрічки швидких чіпів.

---

## 6. Стандарт 5: Оптимізація під архітектуру x86 / x86_64 (Chromebook & Emulators)

Багато сучасних пристроїв ChromeOS (Chromebook) працюють на процесорах Intel Core, Celeron або AMD Ryzen (архітектура x86_64).

### 6.1 Нативні бібліотеки (NDK / C++):
1. **Повна підтримка ABI**:
   - Файл [`app/build.gradle`](app/build.gradle) зобов'язаний містити всі 4 цільові архітектури:
     ```groovy
     ndk {
         abiFilters 'arm64-v8a', 'armeabi-v7a', 'x86_64', 'x86'
     }
     ```
   - Заборонено залишати тільки ARM-фільтри: запуск ARM-бібліотек на x86 Chromebook змушує ОС використовувати шар емуляції Houdini, що призводить до втрати 40–60% продуктивності на матричних розрахунках та швидкого розряду батареї.
2. **Переносимість коду C++ ([`stat_engine.cpp`](app/src/main/cpp/stat_engine.cpp))**:
   - Усі оптимізації SIMD векторних інструкцій повинні мати кросплатформні або скалярні альтернативи:
     ```cpp
     #if defined(__ARM_NEON)
         // ARM NEON оптимізація для Android смартфонів/планшетів
     #elif defined(__SSE2__) || defined(__AVX2__)
         // Intel/AMD SSE2/AVX2 оптимізація для Chromebook
     #else
         // Чиста оптимізована скалярна реалізація C++17
     #endif
     ```
   - Прапорці збірки в CMake повинні використовувати переносимий стандарт `-O3 -fexceptions -frtti`.
3. **Вирівнювання пам'яті (Memory Alignment)**:
   - Для 64-бітних платформ (як x86_64, так і arm64-v8a) виділення пам'яті під великі вектори спостережень (`DataFrame`) має бути вирівняно по межі 16/32 байт (`alignas(32)` або `std::vector`), щоб уникнути помилок `SIGBUS` / неспіввісного доступу.

### 6.2 Вільні вікна та мультизадачність на ChromeOS:
- Додаток повинен підтримувати вільну зміну розміру вікна (`freeform window mode`):
  - `android:resizeableActivity="true"` у маніфесті.
  - Адаптація розмітки (`ConstraintLayout` з відносними відступами) без фіксованої орієнтації portrait/landscape.

---

# Part 2: Mandatory Revision Guidelines (English)

## 1. Mandatory Pre-Release Revision Checklist

Every developer and autonomous coding agent must verify this checklist prior to merging code into the main branch or shipping a release:

- [ ] **Full Localization (Zero-Hardcode)**: No user-facing string literals in `.java`, `.kt`, or `.xml`. Every string is declared in `res/values/strings.xml` (English) and translated in `res/values-uk/strings.xml` (Ukrainian).
- [ ] **Command Documentation**: Any newly introduced command is registered in `CommandParser`, handled in `CommandDispatcher`, included in `help`, added to the quick chip strip if relevant, and tested in unit tests.
- [ ] **100% 5-Theme Compliance**: New views, sheets, dialogs, charts, and console lines render cleanly in all 5 themes (`dark`, `light`, `amoled`, `classic`, `system`). Zero hardcoded hex colors in layout files.
- [ ] **Keyboard & Mouse Optimization**: Tab navigation, focus rings, keyboard shortcuts (`Enter`, `Ctrl+C`, `Ctrl+V`, `Ctrl+S`, `Ctrl+L`, `Esc`), mouse hover selectors, hand pointer icon, and mouse-wheel scrolling are operational.
- [ ] **x86 / x86_64 Architecture Target**: C++ NDK library `libstatengine.so` compiles for `x86_64` and `x86` natively, ensuring zero-overhead native execution on Intel/AMD Chromebooks.
- [ ] **Automated Test Suite**: `./gradlew testDebugUnitTest` passes 100% (`BUILD SUCCESSFUL`).
- [ ] **Physical Device Validation**: Deployed to hardware (`Samsung Galaxy Tab S5e` / `Chromebook`) with clean Logcat execution.

---

## 2. Standard 1: Full Bilingual Localization & Zero-Hardcode Policy

> **Policy:** Hardcoding text strings directly in Java code or XML layouts is strictly **PROHIBITED**. All UI strings must use Android string resource tables.

### 2.1 Resource Organization:
- Default / English: `app/src/main/res/values/strings.xml`
- Ukrainian: `app/src/main/res/values-uk/strings.xml`

### 2.2 Rules for Layouts:
- **Forbidden:** `android:text="Run"`
- **Required:** `android:text="@string/btn_run"`

### 2.3 Rules for Source Code:
- **Forbidden:** `Toast.makeText(this, "File exported", Toast.LENGTH_SHORT).show();`
- **Required:** `Toast.makeText(this, R.string.msg_file_exported, Toast.LENGTH_SHORT).show();`

---

## 3. Standard 2: Command & Documentation Synchronization

1. **Parser Registration**:
   - Define canonical command token and common abbreviations in [`CommandParser.java`](app/src/main/java/com/ccs/statisticstudio/parser/CommandParser.java).
2. **Execution Engine**:
   - Implement handler in [`CommandDispatcher.java`](app/src/main/java/com/ccs/statisticstudio/commands/CommandDispatcher.java). Output must use monospace tabular alignment matching classical desktop statistics aesthetics.
3. **Interactive Help System**:
   - Update `help` dispatcher with summary and detailed page: `help <command_name>`. Must include title, syntax, options, and working example.
4. **Unit Verification**:
   - Add automated test verifying parsing, calculation accuracy, and error handling.

---

## 4. Standard 3: Universal 5-Theme Material Design 3 Compliance

All UI components must natively support all 5 theme schemes:
1. **Dark M3 Studio (`dark`)**: Material You dark surfaces.
2. **Light M3 Studio (`light`)**: High-contrast daytime palette.
3. **Super AMOLED Black (`amoled`)**: Pure `#000000` background for battery conservation on OLED panels.
4. **Classic Desktop (`classic`)**: Desktop classical navy/slate palette (`#E2E8F0`, `#000080`).
5. **System Default (`system`)**: Automatic day/night OS synchronization.

Use semantic Material 3 tokens (`?attr/colorSurface`, `?attr/colorOnSurface`, `?attr/colorPrimary`) rather than fixed colors. Terminal lines must be recorded in `sConsoleLogs` to support real-time palette re-coloring.

---

## 5. Standard 4: Hardware Keyboard & Mouse Optimization (Desktop Mode & DeX)

1. **Focus & Keyboard Navigation**:
   - `android:focusable="true"` on interactive elements.
   - Logical `Tab` key traversal.
   - Shortcuts:
     - `Enter`: Execute command.
     - `Up/Down`: Cycle command history.
     - `Ctrl+C`: Copy text or entire console.
     - `Ctrl+L`: Clear console (`cls`).
     - `Ctrl+B`: Launch Data Browser.
     - `Ctrl+D`: Launch Do-File Editor.
     - `Esc`: Dismiss sheets and dialogs.
2. **Mouse & Trackpad Interactions**:
   - Hover states for buttons and list items (`android:state_hovered="true"`).
   - Hand cursor pointer (`PointerIcon.TYPE_HAND`).
   - Smooth two-axis mouse-wheel scrolling in data grids and consoles.
   - Right-click context menus.

---

## 6. Standard 5: x86 / x86_64 Architecture Optimization (ChromeOS & Chromebooks)

1. **Native ABI Coverage**:
   - [`app/build.gradle`](app/build.gradle) must specify `arm64-v8a`, `armeabi-v7a`, `x86_64`, and `x86`.
   - Running native x86/x86_64 binaries avoids CPU instruction translation layers on Intel/AMD Chromebooks.
2. **C++ Portability**:
   - SIMD operations in [`stat_engine.cpp`](app/src/main/cpp/stat_engine.cpp) must guard architecture-specific headers (`#if defined(__ARM_NEON)` vs `#elif defined(__SSE2__)`).
   - Memory allocation for large matrices must maintain 32-byte alignment.
3. **Multi-Window & Resizeable Mode**:
   - Ensure `android:resizeableActivity="true"` in [`AndroidManifest.xml`](app/src/main/AndroidManifest.xml) for seamless desktop window resizing on Chromebooks.

---
*Документ є обов'язковим технічним стандартом репозиторію Statistics Studio.*
