package com.ccs.statisticstudio;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Looper;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.data.CsvManager;
import com.ccs.statisticstudio.engine.NativeStatEngine;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.project.ProjectManager;
import com.ccs.statisticstudio.project.ProjectMessages;
import com.ccs.statisticstudio.theme.ThemeManager;
import com.ccs.statisticstudio.ui.CommandBuilderSheet;
import com.ccs.statisticstudio.ui.CommandHistoryManager;
import com.ccs.statisticstudio.ui.CommandRunner;
import com.ccs.statisticstudio.ui.DataBrowserActivity;
import com.ccs.statisticstudio.ui.DoFileActivity;
import com.ccs.statisticstudio.ui.GraphViewerDialog;
import com.ccs.statisticstudio.ui.InputUtils;
import com.ccs.statisticstudio.ui.MultiLayerGraphDialog;
import com.ccs.statisticstudio.ui.ProjectsBottomSheet;
import com.ccs.statisticstudio.ui.PrivacyPolicy;
import com.ccs.statisticstudio.ui.StudioIdeController;
import com.ccs.statisticstudio.ui.ThemeBottomSheet;
import com.ccs.statisticstudio.ui.VariablesBottomSheet;
import com.ccs.statisticstudio.ui.autocomplete.AutocompleteController;
import com.ccs.statisticstudio.ui.autocomplete.AutocompleteSettings;
import com.ccs.statisticstudio.ui.NavigationBar;
import com.ccs.statisticstudio.ui.console.ConsoleAdapter;
import com.ccs.statisticstudio.ui.console.ConsoleEntry;
import com.ccs.statisticstudio.ui.console.ConsoleLog;
import com.ccs.statisticstudio.engine.RegressionResult;

import android.widget.LinearLayout;
import android.widget.PopupMenu;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import android.util.TypedValue;
import android.view.ContextMenu;
import android.view.InputDevice;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.widget.HorizontalScrollView;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity
        implements ExecutionContext.OutputListener, CommandBuilderSheet.Host,
        com.ccs.statisticstudio.ui.report.ReportSheet.Host, com.ccs.statisticstudio.ui.lessons.LessonsSheet.Host,
        NavigationBar.VariablesHost {
    private static final int REQUEST_DO_FILE = 201;
    public static final String EXTRA_SAMPLE_DATASET = "com.ccs.statisticstudio.SAMPLE_DATASET";

    private static final List<String> COMMAND_KEYWORDS = Arrays.asList(
            "summarize", "describe", "correlate", "tabulate", "regress",
            "list", "generate", "replace", "drop", "keep", "sort", "clear",
            "sysuse", "use", "import", "export", "scatter", "histogram",
            "line", "box", "ttest", "predict", "test", "encode", "label",
            "browse", "do", "help", "cls", "save", "pwd", "cd", "dir",
            "project", "mkdir", "theme", "welcome",
            // Panel, choice and the estimators layered on top of OLS
            "xtset", "xtdescribe", "xtreg", "hausman", "logit", "probit", "margins",
            "poisson", "nbreg", "tobit", "ologit", "oprobit", "mlogit", "ivregress",
            "areg", "oneway", "anova",
            // Extended generation and data management
            "egen", "bysort", "by", "rename", "order", "count", "recode", "destring",
            "tostring", "duplicates", "gsort", "format", "codebook", "inspect", "notes",
            "assert", "preserve", "restore", "merge", "append", "reshape", "collapse",
            // Session infrastructure
            "log", "cmdlog", "program", "matrix", "tempfile", "tempvar", "set",
            "local", "global", "foreach", "forvalues", "while", "quietly", "capture", "confirm",
            "estimates", "esttab", "outreg2", "twoway", "graph", "display", "return",
            "dtree", "svm", "regionplot", "cluster", "pca", "screeplot", "scoreplot", "biplot",
            "explain", "esize", "pwmean", "dunntest", "mixed", "mi", "power", "ciwidth", "misstable", "roctab", "roccomp", "lroc", "lsens",
            "stset", "sts", "stsum", "stcox", "demo",
            // Postestimation
            "predict", "margins", "lincom", "nlcom", "estat"
    );

    private static ExecutionContext sSharedContext;

    /**
     * The session every screen shares. Navigating straight to another destination has to
     * be able to reach the active dataset without the console handing it over first.
     */
    public static ExecutionContext sharedContext() {
        return sSharedContext;
    }

    /** The results of the session, kept across configuration changes like the log before it. */
    /**
     * Package-private rather than private so the instrumented tests can read the cards the
     * console is showing. Asserting on the model is steadier than matching rendered text
     * inside a RecyclerView, and it is the model the threading bugs corrupted.
     */
    static final ConsoleLog sConsoleLog = new ConsoleLog();

    private TextView tvDatasetStatus;
    private TextView tvProjectName;
    private RecyclerView rvConsole;
    private ConsoleAdapter consoleAdapter;
    private View scrollSuggestions;
    private LinearLayout rowSuggestions;
    private EditText etCommandInput;
    private ImageButton btnRunCommand;
    private ImageButton btnCommandBuilder;
    private ImageButton btnDatasetMenu;
    private NavigationBar navigationBar;

    private float terminalFontSize = 13f;

    /** Runs commands off the main thread so a large dataset cannot freeze the interface. */
    private CommandRunner commandRunner;
    private com.google.android.material.progressindicator.LinearProgressIndicator progressRunning;
    /**
     * Console mutations produced on the worker thread, applied on the main thread in the
     * order they happened. Queueing the whole operation rather than just the text is what
     * keeps a result's table attached to the command that produced it.
     */
    private final java.util.concurrent.ConcurrentLinkedQueue<Runnable> pendingConsoleOps =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final java.util.concurrent.atomic.AtomicBoolean drainScheduled =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    /** Posts console redraws to the main thread from whichever thread produced them. */
    private final android.os.Handler mainHandler = new android.os.Handler(Looper.getMainLooper());
    private ExecutionContext executionContext;
    private CommandHistoryManager historyManager;
    /**
     * Drives the Review and Variables panels of the Studio layout. On a phone the panels
     * are absent, the controller reports itself inactive, and every call becomes a no-op.
     */
    private StudioIdeController ideController;
    private ActivityResultLauncher<String> importCsvLauncher;
    /** IDE-style completion, inline parameter hints and parameter info on the command field. */
    private AutocompleteController autocomplete;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.init(this);
        ThemeManager.applyTheme(this);

        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            // Edge-to-edge ignores adjustResize, so lift the input bar above the keyboard here.
            int imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            v.setPadding(systemBars.left, systemBars.top, systemBars.right,
                    Math.max(systemBars.bottom, imeBottom));
            return insets;
        });

        tvDatasetStatus = findViewById(R.id.tvDatasetStatus);
        tvProjectName = findViewById(R.id.tvProjectName);
        etCommandInput = findViewById(R.id.etCommandInput);
        btnRunCommand = findViewById(R.id.btnRunCommand);
        btnCommandBuilder = findViewById(R.id.btnCommandBuilder);
        btnDatasetMenu = findViewById(R.id.btnDatasetMenu);
        rvConsole = findViewById(R.id.rvConsole);
        scrollSuggestions = findViewById(R.id.scrollSuggestions);
        rowSuggestions = findViewById(R.id.rowSuggestions);

        setupResultsList();

        // Zoom the fixed-width text with Ctrl + wheel, as before.
        rvConsole.setOnGenericMotionListener((v, event) -> {
            if (event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)
                    && event.getAction() == MotionEvent.ACTION_SCROLL) {
                float vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if (InputUtils.isCtrlPressed(event) && vScroll != 0) {
                    adjustTerminalFontSize(vScroll > 0 ? 1f : -1f);
                    return true;
                }
            }
            return false;
        });

        registerForContextMenu(rvConsole);
        registerForContextMenu(etCommandInput);

        Project activeProject;
        try {
            ProjectManager.init(this);
            activeProject = ProjectManager.getActiveProject(this);
        } catch (ProjectManager.ProjectOperationException e) {
            Toast.makeText(this, ProjectMessages.error(this, e), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (tvProjectName != null && activeProject != null) {
            tvProjectName.setText(activeProject.getName());
        }
        if (tvProjectName != null) {
            tvProjectName.setOnClickListener(v -> showProjectsSheet());
        }

        importCsvLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) {
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    if (is != null) {
                        String name = "imported";
                        String path = uri.getPath();
                        if (path != null && path.contains("/")) {
                            name = path.substring(path.lastIndexOf('/') + 1);
                            if (name.contains(":")) {
                                name = name.substring(name.lastIndexOf(':') + 1);
                            }
                            if (name.toLowerCase().endsWith(".csv")) {
                                name = name.substring(0, name.length() - 4);
                            }
                        }
                        DataFrame importedDf = CsvManager.loadFromStream(is, name);
                        executionContext.loadDataFrame(importedDf);
                        onOutput(". import delimited \"" + name + ".csv\"", false);
                        onOutput(String.format(Locale.US, "(%d vars, %d obs)", importedDf.getColumnCount(), importedDf.getRowCount()), false);
                        offerDataCheck();
                    }
                } catch (Exception e) {
                    onOutput("Error importing CSV: " + e.getMessage(), true);
                }
            }
        });

        historyManager = new CommandHistoryManager(this);

        String sampleDataset = savedInstanceState == null
                ? getIntent().getStringExtra(EXTRA_SAMPLE_DATASET) : null;
        boolean hasSampleRequest = "auto".equals(sampleDataset) || "census".equals(sampleDataset);
        boolean newSession = sSharedContext == null;
        if (sSharedContext != null) {
            executionContext = sSharedContext;
            executionContext.setOutputListener(this);
            executionContext.setProject(activeProject);
            consoleAdapter.notifyDataSetChanged();
            scrollToLatest();
            DataFrame currentDf = executionContext.getActiveDataFrame();
            if (currentDf != null) {
                onDatasetChanged(currentDf);
            }
        } else {
            sConsoleLog.clear();
            executionContext = new ExecutionContext(this, this);
            executionContext.setProject(activeProject);
            sSharedContext = executionContext;
            showWelcomeBanner();
        }
        if (newSession || hasSampleRequest) {
            CommandDispatcher.execute("sysuse " + (hasSampleRequest ? sampleDataset : "auto"), executionContext);
        }

        progressRunning = findViewById(R.id.progressRunning);
        commandRunner = new CommandRunner(executionContext, new CommandRunner.Callbacks() {
            @Override
            public void onCommandStarted(String command) {
                setRunning(true);
            }

            @Override
            public void onCommandFinished(String command, boolean interrupted) {
                drainConsole();
                setRunning(false);
                updateSuggestions();
                // Data brought in by a command deserve the same look as those picked in the menu.
                if (command.trim().startsWith("import ") && !interrupted && !executionContext.hasCommandFailed()) {
                    offerDataCheck();
                }
            }
        });

        setupInputHandlers();
        autocomplete = AutocompleteController.attach(etCommandInput, false);
        setupOverflowMenu();
        // Tablet (sw720dp) header tabs; absent on phones, which use the bottom bar.
        android.view.View menuAnalysis = findViewById(R.id.btnMenuAnalysis);
        if (menuAnalysis != null) menuAnalysis.setOnClickListener(v -> showCommandBuilder());
        android.view.View menuGraphs = findViewById(R.id.btnMenuGraphs);
        if (menuGraphs != null) menuGraphs.setOnClickListener(v -> showGraphGallery());
        android.view.View menuData = findViewById(R.id.btnMenuData);
        if (menuData != null) menuData.setOnClickListener(v -> openFromHeader(
                com.ccs.statisticstudio.ui.DataBrowserActivity.class));
        android.view.View menuScript = findViewById(R.id.btnMenuScript);
        if (menuScript != null) menuScript.setOnClickListener(v -> openFromHeader(
                com.ccs.statisticstudio.ui.DoFileActivity.class));
        navigationBar = NavigationBar.attach(this, NavigationBar.Destination.CONSOLE);
        updateSuggestions();

        // Present only in the sw720dp Studio layout; a no-op on phones.
        ideController = new StudioIdeController(this, new StudioIdeController.Host() {
            @Override
            public void runCommand(String command) {
                runCommandDirect(command);
            }

            @Override
            public void insertAtCursor(String text) {
                insertIntoCommandInput(text);
            }
        });
        ideController.onDatasetChanged(executionContext.getActiveDataFrame());

        InputUtils.applyHandPointer(btnRunCommand, btnCommandBuilder, btnDatasetMenu, tvProjectName);

        setupHelpEntryPoints();
        if (savedInstanceState == null) {
            handleHelpIntent(getIntent());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleHelpIntent(intent);
    }

    /**
     * Runs or types what a help page or the welcome screen sent: an example, a quick-start
     * guide, a sample dataset to open.
     */
    private void handleHelpIntent(Intent intent) {
        if (intent == null || commandRunner == null) return;
        String script = intent.getStringExtra(com.ccs.statisticstudio.ui.help.HelpLauncher.EXTRA_RUN_SCRIPT);
        String insert = intent.getStringExtra(com.ccs.statisticstudio.ui.help.HelpLauncher.EXTRA_INSERT_COMMAND);
        // Consumed once: a configuration change must not run the example a second time.
        intent.removeExtra(com.ccs.statisticstudio.ui.help.HelpLauncher.EXTRA_RUN_SCRIPT);
        intent.removeExtra(com.ccs.statisticstudio.ui.help.HelpLauncher.EXTRA_INSERT_COMMAND);
        boolean openEditor = intent.getBooleanExtra(
                com.ccs.statisticstudio.ui.help.HelpLauncher.EXTRA_OPEN_SCRIPT_EDITOR, false);
        intent.removeExtra(com.ccs.statisticstudio.ui.help.HelpLauncher.EXTRA_OPEN_SCRIPT_EDITOR);
        if (openEditor) {
            startActivityForResult(new Intent(this, DoFileActivity.class), REQUEST_DO_FILE);
            return;
        }
        if (script != null && !script.trim().isEmpty()) {
            runScript(script.trim());
        }
        // Both may come together: a tip loads the data it needs, then types its command.
        if (insert != null && etCommandInput != null) {
            etCommandInput.setText(insert);
            etCommandInput.setSelection(insert.length());
            etCommandInput.requestFocus();
        }
    }

    /** One line through the normal path, so it lands in the history; several as a script. */
    private void runScript(String script) {
        if (!script.contains("\n")) {
            dispatch(script);
            return;
        }
        if (!commandRunner.submitScript(script, "help")) {
            Toast.makeText(this, R.string.msg_command_busy, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * The ways into the help browser from the console: the Studio header's Help button, and
     * a long press on a command name in the command line.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void setupHelpEntryPoints() {
        View headerHelp = findViewById(R.id.btnMenuHelp);
        if (headerHelp != null) {
            headerHelp.setOnClickListener(v -> openHelpForInput());
            InputUtils.applyHandPointer(headerHelp);
        }
        if (etCommandInput == null) return;
        final float[] lastTouch = new float[2];
        etCommandInput.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                lastTouch[0] = event.getX();
                lastTouch[1] = event.getY();
            }
            return false;
        });
        etCommandInput.setOnLongClickListener(v -> {
            int offset = etCommandInput.getOffsetForPosition(lastTouch[0], lastTouch[1]);
            String text = etCommandInput.getText().toString();
            // Only a command word in command position: a variable or a qualifier such as
            // `if' keeps the ordinary long press, which selects it.
            String topic = com.ccs.statisticstudio.help.HelpCatalog.commandAt(text, offset);
            if (topic == null) return false;
            com.ccs.statisticstudio.ui.help.HelpLauncher.openHelp(this, topic);
            return true;
        });
    }

    /** Opens help on the command being typed, or the index when the line is empty. */
    private void openHelpForInput() {
        String typed = etCommandInput != null ? etCommandInput.getText().toString() : "";
        int caret = etCommandInput != null ? etCommandInput.getSelectionStart() : 0;
        com.ccs.statisticstudio.ui.help.HelpLauncher.openHelpAt(this, typed, caret);
    }

    /** Builds the results list and routes what its cards ask for back into the session. */
    private void setupResultsList() {
        consoleAdapter = new ConsoleAdapter(sConsoleLog.getEntries(), new ConsoleAdapter.Listener() {
            @Override
            public void onRunCommand(String command) {
                runCommandDirect(command);
            }

            @Override
            public void onInsertCommand(String command) {
                insertIntoCommandInput(command);
            }

            @Override
            public void onCopy(String text) {
                copyToClipboard(text);
            }

            @Override
            public void onOpenGraph(ConsoleEntry entry) {
                openGraphViewer(entry);
            }

            @Override
            public DataFrame getDataFrame() {
                return executionContext.getActiveDataFrame();
            }

            @Override
            public void onRunScript(String script) {
                runScript(script);
            }

            @Override
            public void onOpenHelp(String topic) {
                com.ccs.statisticstudio.ui.help.HelpLauncher.openHelp(MainActivity.this, topic);
            }

            @Override
            public void onCreateReport(ConsoleEntry entry) {
                showReport(sConsoleLog.getEntries().indexOf(entry));
            }

            @Override
            public File getExportDirectory() {
                return (executionContext != null) ? executionContext.getWorkingDir() : getFilesDir();
            }
        });
        consoleAdapter.setMonoTextSize(terminalFontSize);

        // Not stackFromEnd: with only a few cards that pins them to the bottom and
        // leaves a screen-high empty band above. Scrolling to the newest card after each
        // command gives the same behaviour once the list is long, without the gap.
        LinearLayoutManager lm = new LinearLayoutManager(this);
        rvConsole.setLayoutManager(lm);
        rvConsole.setAdapter(consoleAdapter);
        rvConsole.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) updateTextColumns();
        });
    }

    /** Tells commands how long a line of explanation may be before it runs off the card. */
    private void updateTextColumns() {
        int width = rvConsole.getWidth() - rvConsole.getPaddingStart() - rvConsole.getPaddingEnd();
        if (executionContext == null || width <= 0) return;
        executionContext.setTextColumns(consoleAdapter.textColumns(this, width));
    }

    private void copyToClipboard(String text) {
        android.content.ClipboardManager clipboard =
                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Statistics Studio Output", text));
        Toast.makeText(this, R.string.msg_terminal_copied, Toast.LENGTH_SHORT).show();
    }

    private void scrollToLatest() {
        if (consoleAdapter.getItemCount() == 0) return;
        mainHandler.post(() -> {
            if (consoleAdapter.getItemCount() > 0) {
                rvConsole.scrollToPosition(consoleAdapter.getItemCount() - 1);
            }
        });
    }

    /**
     * Two or three commands that follow naturally from the last one.
     *
     * <p>This replaces a fixed strip of thirty-three chips: a suggestion earns its place
     * by being relevant now, and the whole catalogue lives in the builder instead.
     */
    private void updateSuggestions() {
        if (rowSuggestions == null) return;
        rowSuggestions.removeAllViews();

        List<String> suggestions = new ArrayList<>();
        DataFrame df = (executionContext != null) ? executionContext.getActiveDataFrame() : null;
        boolean hasData = df != null && df.getRowCount() > 0;

        if (executionContext != null && com.ccs.statisticstudio.commands.Explain.isReady(executionContext)) {
            suggestions.add("explain");
        }
        if (!hasData) {
            suggestions.add("sysuse auto");
            suggestions.add("import delimited \"data.csv\", clear");
        } else if (executionContext.getLastModelFit() != null) {
            suggestions.add("predict yhat, xb");
            suggestions.add("margins, dydx(*)");
            suggestions.add("estat ic");
        } else {
            suggestions.add("summarize");
            suggestions.add("describe");
            suggestions.add("regress " + firstNumericVariable(df));
        }

        if (suggestions.isEmpty()) {
            scrollSuggestions.setVisibility(View.GONE);
            return;
        }
        scrollSuggestions.setVisibility(View.VISIBLE);

        TextView label = new TextView(this);
        label.setText(R.string.suggestions_label);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        label.setPadding(0, 0, (int) (8 * getResources().getDisplayMetrics().density), 0);
        rowSuggestions.addView(label);

        com.ccs.statisticstudio.ui.lessons.Lesson lesson =
                com.ccs.statisticstudio.ui.lessons.LessonProgress.current(this);
        if (lesson != null) {
            com.google.android.material.chip.Chip chip =
                    suggestionChip(getString(R.string.lessons_chip, getString(lesson.title)));
            chip.setChipIconResource(R.drawable.ic_check_16);
            chip.setOnClickListener(v -> showLessons());
            rowSuggestions.addView(chip);
        }
        if (hasData) {
            com.google.android.material.chip.Chip advisor = suggestionChip(getString(R.string.advisor_open));
            advisor.setChipIconResource(R.drawable.ic_help_outline_24);
            advisor.setOnClickListener(v -> showTestAdvisor());
            rowSuggestions.addView(advisor);
            com.google.android.material.chip.Chip gallery = suggestionChip(getString(R.string.gallery_open));
            gallery.setChipIconResource(R.drawable.ic_show_chart_24);
            gallery.setOnClickListener(v -> showGraphGallery());
            rowSuggestions.addView(gallery);
        }
        for (String suggestion : suggestions) {
            com.google.android.material.chip.Chip chip = suggestionChip(suggestion);
            chip.setTypeface(android.graphics.Typeface.MONOSPACE);
            chip.setOnClickListener(v -> insertIntoCommandInput(suggestion));
            rowSuggestions.addView(chip);
        }
    }

    /** A compact chip for the row above the command line. */
    private com.google.android.material.chip.Chip suggestionChip(String text) {
        com.google.android.material.chip.Chip chip = new com.google.android.material.chip.Chip(this);
        chip.setText(text);
        chip.setTextSize(12f);
        chip.setEnsureMinTouchTargetSize(false);
        chip.setChipMinHeight(32 * getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd((int) (6 * getResources().getDisplayMetrics().density));
        chip.setLayoutParams(lp);
        InputUtils.applyHandPointer(chip);
        return chip;
    }

    private String firstNumericVariable(DataFrame df) {
        for (com.ccs.statisticstudio.model.Series s : df.getColumns()) {
            if (s.isNumeric() && !com.ccs.statisticstudio.ui.gallery.GraphGallery.Variables.isRowNumber(s)) {
                return s.getName();
            }
        }
        return "";
    }

    /** The menu that replaced eight unlabelled icons. */
    private void setupOverflowMenu() {
        View.OnClickListener open = anchor -> {
            PopupMenu menu = new PopupMenu(this, anchor);
            menu.inflate(R.menu.menu_main_overflow);
            syncAutocompleteMenuItem(menu);
            menu.setOnMenuItemClickListener(this::onOverflowItemSelected);
            menu.show();
        };
        if (btnDatasetMenu != null) btnDatasetMenu.setOnClickListener(open);
    }

    /** Opens the same menu from the navigation bar's "More" destination. */
    public void showOverflowMenu(View anchor) {
        if (autocomplete != null) autocomplete.dismiss();
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.inflate(R.menu.menu_main_overflow);
        syncAutocompleteMenuItem(menu);
        menu.setOnMenuItemClickListener(this::onOverflowItemSelected);
        menu.show();
    }

    private boolean onOverflowItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_import_csv) {
            importCsvLauncher.launch("*/*");
            return true;
        } else if (id == R.id.action_projects) {
            showProjectsSheet();
            return true;
        } else if (id == R.id.action_history) {
            showHistoryDialog();
            return true;
        } else if (id == R.id.action_themes) {
            new ThemeBottomSheet().show(getSupportFragmentManager(), "themes");
            return true;
        } else if (id == R.id.action_shortcuts) {
            runCommandDirect("help shortcuts");
            return true;
        } else if (id == R.id.action_copy_output) {
            StringBuilder sb = new StringBuilder();
            for (ConsoleEntry entry : sConsoleLog.getEntries()) {
                sb.append(entry.getCopyText());
            }
            copyToClipboard(sb.toString());
            return true;
        } else if (id == R.id.action_clear_console) {
            onClearConsole();
            return true;
        } else if (id == R.id.action_help) {
            openHelpForInput();
            return true;
        } else if (id == R.id.action_privacy_policy) {
            PrivacyPolicy.open(this);
            return true;
        } else if (id == R.id.action_test_advisor) {
            showTestAdvisor();
            return true;
        } else if (id == R.id.action_data_check) {
            showDataCheck();
            return true;
        } else if (id == R.id.action_lessons) {
            showLessons();
            return true;
        } else if (id == R.id.action_report) {
            showReport(-1);
            return true;
        } else if (id == R.id.action_graph_gallery) {
            showGraphGallery();
            return true;
        } else if (id == R.id.action_graph_settings) {
            com.ccs.statisticstudio.ui.graphexport.GraphSettingsSheet.newInstance()
                    .show(getSupportFragmentManager(), "graph_settings");
            return true;
        } else if (id == R.id.action_autocomplete) {
            boolean enable = !AutocompleteSettings.isEnabled(this);
            AutocompleteSettings.setEnabled(this, enable);
            if (autocomplete != null) autocomplete.setEnabled(enable);
            Toast.makeText(this, enable ? R.string.ac_enabled : R.string.ac_disabled, Toast.LENGTH_SHORT).show();
            return true;
        }
        return false;
    }

    private void syncAutocompleteMenuItem(PopupMenu menu) {
        MenuItem item = menu.getMenu().findItem(R.id.action_autocomplete);
        if (item != null) item.setChecked(AutocompleteSettings.isEnabled(this));
    }

    private void showWelcomeBanner() {
        boolean isNdk = NativeStatEngine.isAvailable();
        String engineName = isNdk ? "C++ NDK Acceleration Active" : "Java Statistical Engine";
        String banner = "Statistics Studio v" + BuildConfig.VERSION_NAME + "\n" + engineName;
        sConsoleLog.appendBanner(banner);
        consoleAdapter.notifyDataSetChanged();
    }

    private void adjustTerminalFontSize(float delta) {
        terminalFontSize = Math.max(8f, Math.min(30f, terminalFontSize + delta));
        consoleAdapter.setMonoTextSize(terminalFontSize);
        updateTextColumns();
        Toast.makeText(this, getString(R.string.msg_zoom_level, (int) terminalFontSize), Toast.LENGTH_SHORT).show();
    }

    private void resetTerminalFontSize() {
        terminalFontSize = 13f;
        consoleAdapter.setMonoTextSize(terminalFontSize);
        updateTextColumns();
        Toast.makeText(this, getString(R.string.shortcuts_ctrl_zero_desc), Toast.LENGTH_SHORT).show();
    }

    private void handleTabAutocomplete() {
        int cursor = etCommandInput.getSelectionStart();
        String fullText = etCommandInput.getText().toString();
        if (cursor < 0) cursor = fullText.length();

        String beforeCursor = fullText.substring(0, cursor);
        int lastSpace = beforeCursor.lastIndexOf(' ');
        int lastComma = beforeCursor.lastIndexOf(',');
        int tokenStart = Math.max(lastSpace, lastComma) + 1;
        String prefix = beforeCursor.substring(tokenStart).trim();

        if (prefix.isEmpty()) return;

        List<String> candidates = new ArrayList<>();
        if (tokenStart == 0) {
            // First token: match command keywords
            for (String kw : COMMAND_KEYWORDS) {
                if (kw.toLowerCase().startsWith(prefix.toLowerCase())) {
                    candidates.add(kw);
                }
            }
        } else {
            // Argument token: match DataFrame column names
            if (executionContext != null && executionContext.getActiveDataFrame() != null) {
                for (String col : executionContext.getActiveDataFrame().getColumnNames()) {
                    if (col.toLowerCase().startsWith(prefix.toLowerCase())) {
                        candidates.add(col);
                    }
                }
            }
        }

        if (!candidates.isEmpty()) {
            String match = candidates.get(0);
            String afterCursor = fullText.substring(cursor);
            String replacement = match + " ";
            String newText = beforeCursor.substring(0, tokenStart) + replacement + afterCursor;
            etCommandInput.setText(newText);
            etCommandInput.setSelection(tokenStart + replacement.length());
            if (candidates.size() > 1) {
                Toast.makeText(this, getString(R.string.msg_autocomplete_hint, candidates.toString()), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void setupInputHandlers() {
        btnRunCommand.setOnClickListener(v -> {
            if (commandRunner.isBusy()) {
                commandRunner.interrupt();
            } else {
                submitCommand();
            }
        });

        etCommandInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND ||
                    (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                submitCommand();
                return true;
            }
            return false;
        });

        etCommandInput.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    String prev = historyManager.getPrevious();
                    if (prev != null) {
                        etCommandInput.setText(prev);
                        etCommandInput.setSelection(prev.length());
                        return true;
                    }
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    String next = historyManager.getNext();
                    if (next != null) {
                        etCommandInput.setText(next);
                        etCommandInput.setSelection(next.length());
                        return true;
                    }
                } else if (keyCode == KeyEvent.KEYCODE_TAB) {
                    handleTabAutocomplete();
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
                    etCommandInput.setText("");
                    return true;
                }
            }
            return false;
        });

        btnCommandBuilder.setOnClickListener(v -> showCommandBuilder());
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // Inside a command, Ctrl+P is parameter info rather than the projects sheet.
        if (autocomplete != null && autocomplete.handlePriorityKey(event)) return true;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            boolean isCtrl = event.isCtrlPressed() || event.isMetaPressed();
            int keyCode = event.getKeyCode();

            if (isCtrl) {
                if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    submitCommand();
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_L) {
                    runCommandDirect("cls");
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_B) {
                    onBrowseRequested();
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_D) {
                    Intent intent = new Intent(this, DoFileActivity.class);
                    startActivityForResult(intent, REQUEST_DO_FILE);
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_P) {
                    showProjectsSheet();
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_O) {
                    importCsvLauncher.launch("text/*");
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_S) {
                    runCommandDirect("save");
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_T) {
                    ThemeBottomSheet.newInstance().show(getSupportFragmentManager(), "theme_sheet");
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_H) {
                    showHistoryDialog();
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_K) {
                    InputUtils.showShortcutsDialog(this);
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_Q) {
                    // Quick documentation for the command being typed.
                    openHelpForInput();
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_F || keyCode == KeyEvent.KEYCODE_SLASH) {
                    etCommandInput.requestFocus();
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_W) {
                    startActivity(new Intent(this, com.ccs.statisticstudio.ui.WelcomeActivity.class));
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_EQUALS || keyCode == KeyEvent.KEYCODE_PLUS || keyCode == KeyEvent.KEYCODE_NUMPAD_ADD) {
                    adjustTerminalFontSize(1f);
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_MINUS || keyCode == KeyEvent.KEYCODE_NUMPAD_SUBTRACT) {
                    adjustTerminalFontSize(-1f);
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_0 || keyCode == KeyEvent.KEYCODE_NUMPAD_0) {
                    resetTerminalFontSize();
                    return true;
                }
            }

            if (keyCode == KeyEvent.KEYCODE_F1) {
                InputUtils.showShortcutsDialog(this);
                return true;
            } else if (keyCode == KeyEvent.KEYCODE_PAGE_UP) {
                if (rvConsole != null) rvConsole.smoothScrollBy(0, -rvConsole.getHeight());
                return true;
            } else if (keyCode == KeyEvent.KEYCODE_PAGE_DOWN) {
                if (rvConsole != null) rvConsole.smoothScrollBy(0, rvConsole.getHeight());
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo) {
        super.onCreateContextMenu(menu, v, menuInfo);
        if (v == rvConsole) {
            menu.setHeaderTitle(R.string.terminal_output_header);
            menu.add(0, 1, 0, R.string.menu_copy_output);
            menu.add(0, 2, 1, R.string.menu_clear_terminal);
            menu.add(0, 3, 2, R.string.menu_zoom_in);
            menu.add(0, 4, 3, R.string.menu_zoom_out);
            menu.add(0, 5, 4, R.string.menu_reset_zoom);
            menu.add(0, 6, 5, R.string.menu_shortcuts_sheet);
        } else if (v == etCommandInput) {
            menu.setHeaderTitle(R.string.hint_type_command);
            menu.add(1, 10, 0, R.string.menu_paste);
            menu.add(1, 11, 1, R.string.title_command_history);
            menu.add(1, 12, 2, R.string.menu_shortcuts_sheet);
        }
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == 1) {
            StringBuilder sb = new StringBuilder();
            for (ConsoleEntry entry : sConsoleLog.getEntries()) {
                sb.append(entry.getCopyText());
            }
            copyToClipboard(sb.toString());
            return true;
        } else if (id == 2) {
            runCommandDirect("cls");
            return true;
        } else if (id == 3) {
            adjustTerminalFontSize(1f);
            return true;
        } else if (id == 4) {
            adjustTerminalFontSize(-1f);
            return true;
        } else if (id == 5) {
            resetTerminalFontSize();
            return true;
        } else if (id == 6 || id == 12) {
            InputUtils.showShortcutsDialog(this);
            return true;
        } else if (id == 10) {
            android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (clipboard != null && clipboard.hasPrimaryClip() && clipboard.getPrimaryClip().getItemCount() > 0) {
                CharSequence text = clipboard.getPrimaryClip().getItemAt(0).getText();
                if (text != null) {
                    etCommandInput.append(text);
                }
            }
            return true;
        } else if (id == 11) {
            showHistoryDialog();
            return true;
        }
        return super.onContextItemSelected(item);
    }

    private void submitCommand() {
        String cmd = etCommandInput.getText().toString().trim();
        if (cmd.isEmpty()) return;

        if (autocomplete != null) autocomplete.onCommandSubmitted(cmd);
        etCommandInput.setText("");
        dispatch(cmd);
    }

    private void runCommandDirect(String cmd) {
        dispatch(cmd);
    }

    /** Sends one command to the worker, refusing politely while another is running. */
    private void dispatch(String cmd) {
        historyManager.addCommand(cmd);
        if (ideController != null) {
            ideController.onCommandExecuted(cmd);
        }
        if (!commandRunner.submit(cmd)) {
            Toast.makeText(this, R.string.msg_command_busy, Toast.LENGTH_SHORT).show();
        }
    }

    /** Shows the busy state and turns the send button into a stop button. */
    private void setRunning(boolean running) {
        if (progressRunning != null) {
            progressRunning.setVisibility(running ? View.VISIBLE : View.GONE);
        }
        if (btnRunCommand != null) {
            btnRunCommand.setImageResource(running ? R.drawable.ic_stop_24 : R.drawable.ic_send_24);
            btnRunCommand.setContentDescription(
                    getString(running ? R.string.desc_btn_stop : R.string.desc_btn_run));
        }
    }

    /**
     * Applies everything the worker produced since the last pass, then redraws once.
     *
     * <p>Notifying the list per line would post thousands of messages to the main thread
     * for a long listing; one redraw per batch keeps the interface responsive while the
     * command is still running.
     */
    private void drainConsole() {
        // RecyclerView refuses a data-set change raised while it is laying out or
        // settling a scroll; the redraw simply waits for the next frame.
        if (rvConsole.isComputingLayout()
                || rvConsole.getScrollState() != androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE) {
            mainHandler.postDelayed(this::drainConsole, 32);
            return;
        }
        drainScheduled.set(false);
        boolean changed = false;
        Runnable op;
        while ((op = pendingConsoleOps.poll()) != null) {
            op.run();
            changed = true;
        }
        if (changed) {
            consoleAdapter.notifyDataSetChanged();
            scrollToLatest();
        }
    }

    /** Queues a console mutation and makes sure a redraw is coming. */
    private void postConsoleOp(Runnable op) {
        pendingConsoleOps.add(op);
        if (drainScheduled.compareAndSet(false, true)) {
            // A short delay batches the burst a single command produces. Posted through
            // the main handler rather than the view, because the producer is the worker
            // thread and the view may not be attached yet.
            mainHandler.postDelayed(this::drainConsole, 60);
        }
    }

    /** Inserts text at the caret of the command line, appending a trailing space. */
    private void insertIntoCommandInput(String text) {
        if (etCommandInput == null || text == null) return;
        int start = Math.max(etCommandInput.getSelectionStart(), 0);
        int end = Math.max(etCommandInput.getSelectionEnd(), 0);
        String insertion = text + " ";
        etCommandInput.getText().replace(Math.min(start, end), Math.max(start, end),
                insertion, 0, insertion.length());
        etCommandInput.requestFocus();
    }

    private void showHistoryDialog() {
        List<String> list = historyManager.getHistoryList();
        if (list.isEmpty()) {
            Toast.makeText(this, R.string.msg_history_empty_toast, Toast.LENGTH_SHORT).show();
            return;
        }

        String[] items = list.toArray(new String[0]);
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.title_command_history);
        builder.setItems(items, (dialog, which) -> {
            String selected = items[which];
            etCommandInput.setText(selected);
            etCommandInput.setSelection(selected.length());
        });
        builder.setNegativeButton(R.string.btn_cancel, null);
        builder.show();
    }

    @Override
    public void onOutput(String text, boolean isError) {
        if (text == null) return;
        postConsoleOp(() -> {
            sConsoleLog.append(text, isError);
            if (isError && ideController != null) {
                ideController.onCommandFailed();
            }
        });
    }

    @Override
    public void onEstimationResult(RegressionResult result) {
        // Lets the card render a real coefficient table rather than the traditional 78-column
        // text, which does not fit a phone.
        // Through the same queue as the output lines, so the table lands on the card the
        // command echo opened rather than on the one before it, and so the adapter is
        // touched from the main thread: building the suggestion filter off it constructs
        // a Handler on a thread with no looper.
        postConsoleOp(() -> {
            sConsoleLog.attachEstimation(result);
            updateSuggestions();
        });
    }

    @Override
    public void onExplanationReady(com.ccs.statisticstudio.commands.Explain.Words words) {
        postConsoleOp(() -> sConsoleLog.attachWords(words));
    }

    @Override
    public void onGraphRequested(String type, String yVar, String xVar, double slope, double intercept) {
        // The plot becomes part of the result card. A modal on every graph command
        // interrupted the session; the card can be tapped when a closer look is wanted.
        postConsoleOp(() -> sConsoleLog.attachGraph(type, yVar, xVar, slope, intercept));
    }

    @Override
    public void onGraphSpecRequested(com.ccs.statisticstudio.graph.GraphSpec spec) {
        if (spec == null || spec.isEmpty()) return;
        postConsoleOp(() -> sConsoleLog.attachGraph(spec));
    }

    /** Opens the full-size viewer for the graph a result card is showing. */
    private void openGraphViewer(ConsoleEntry entry) {
        if (entry.getGraphSpec() != null) {
            File exportDir = (executionContext != null) ? executionContext.getWorkingDir() : getFilesDir();
            new MultiLayerGraphDialog(this, entry.getGraphSpec(), exportDir).show();
            return;
        }
        DataFrame df = executionContext.getActiveDataFrame();
        if (df == null || entry.getGraphType() == null) return;
        new GraphViewerDialog(this, df, entry.getGraphType(), entry.getGraphY(),
                entry.getGraphX(), entry.getGraphSlope(), entry.getGraphIntercept())
                .setExportDirectory(executionContext.getWorkingDir()).show();
    }

    @Override
    public void onBrowseRequested() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(this::onBrowseRequested);
            return;
        }
        DataFrame df = executionContext.getActiveDataFrame();
        if (df == null || df.getColumnCount() == 0) {
            Toast.makeText(this, R.string.msg_no_dataset_to_browse, Toast.LENGTH_SHORT).show();
            return;
        }
        DataBrowserActivity.currentDataFrame = df;
        Intent intent = new Intent(this, DataBrowserActivity.class);
        startActivity(intent);
    }

    @Override
    public void onDatasetChanged(DataFrame df) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(() -> onDatasetChanged(df));
            return;
        }
        updateSuggestions();
        if (df != null && df.getColumnCount() > 0) {
            boolean isNdk = NativeStatEngine.isAvailable();
            String badge = getString(isNdk ? R.string.engine_ndk : R.string.engine_java);
            tvDatasetStatus.setText(getString(R.string.status_dataset_line,
                    df.getProperties().getName(), df.getRowCount(), df.getColumnCount(), badge));
        } else {
            tvDatasetStatus.setText(R.string.msg_no_dataset);
        }
        if (ideController != null) {
            ideController.onDatasetChanged(df);
        }
    }

    @Override
    public void onClearConsole() {
        postConsoleOp(sConsoleLog::clear);
    }

    @Override
    public void onProjectChanged(Project project) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(() -> onProjectChanged(project));
            return;
        }
        if (project != null) {
            if (tvProjectName != null) {
                tvProjectName.setText(project.getName());
            }
            onOutput(". cd \"" + project.getName() + "\"", false);
            onOutput("Active project: " + project.getName() + " (" + project.getProjectDir().getAbsolutePath() + ")", false);
        }
    }

    @Override
    public void showVariables() {
        DataFrame df = executionContext.getActiveDataFrame();
        if (df == null || df.getColumnCount() == 0) {
            Toast.makeText(this, R.string.msg_no_dataset, Toast.LENGTH_SHORT).show();
            return;
        }
        new VariablesBottomSheet(df, this::insertIntoCommandInput)
                .show(getSupportFragmentManager(), "variables");
    }

    /** Opens the menu-driven command builder. */
    private void showCommandBuilder() {
        new CommandBuilderSheet().show(getSupportFragmentManager(), "builder");
    }

    /** Opens the assistant that leads from a question to a test. */
    private void showTestAdvisor() {
        String tag = "test_advisor";
        if (getSupportFragmentManager().findFragmentByTag(tag) != null) return;
        new com.ccs.statisticstudio.ui.assistant.TestAdvisorSheet().show(getSupportFragmentManager(), tag);
    }

    private void showDataCheck() {
        String tag = "data_check";
        if (getSupportFragmentManager().isStateSaved()
                || getSupportFragmentManager().findFragmentByTag(tag) != null) return;
        new com.ccs.statisticstudio.ui.assistant.DataCheckSheet().show(getSupportFragmentManager(), tag);
    }

    /** After an import says how much there is to check, if anything. */
    private void offerDataCheck() {
        com.ccs.statisticstudio.ui.assistant.DataCheckSheet.check(executionContext.getActiveDataFrame(), issues -> {
            if (issues.isEmpty() || isFinishing() || isDestroyed()) return;
            com.google.android.material.snackbar.Snackbar.make(rvConsole,
                            getString(R.string.check_offer, issues.size()), 8000)
                    .setAction(R.string.check_offer_open, v -> showDataCheck()).show();
        });
    }

    private void showLessons() {
        String tag = "lessons";
        if (getSupportFragmentManager().findFragmentByTag(tag) != null) return;
        new com.ccs.statisticstudio.ui.lessons.LessonsSheet().show(getSupportFragmentManager(), tag);
    }

    @Override
    public void onLessonsClosed() {
        // The way back to a lesson under way is a chip above the command line.
        updateSuggestions();
    }

    /** Opens the report with one result chosen, or with every analysis of the session. */
    private void showReport(int only) {
        String tag = "report";
        if (getSupportFragmentManager().findFragmentByTag(tag) != null) return;
        com.ccs.statisticstudio.ui.report.ReportSheet.newInstance(only).show(getSupportFragmentManager(), tag);
    }

    @Override
    public List<ConsoleEntry> getReportEntries() {
        return sConsoleLog.getEntries();
    }

    /** Opens the wall of pictures that writes graph commands. */
    private void showGraphGallery() {
        String tag = "graph_gallery";
        // A double tap must not stack two sheets.
        if (getSupportFragmentManager().findFragmentByTag(tag) != null) return;
        new com.ccs.statisticstudio.ui.gallery.GraphGallerySheet().show(getSupportFragmentManager(), tag);
    }

    @Override
    public void onBuilderRun(String command) {
        if (command.contains("\n")) runScript(command);
        else runCommandDirect(command);
    }

    @Override
    public void onBuilderInsert(String command) {
        insertIntoCommandInput(command);
    }

    @Override
    public DataFrame getBuilderDataFrame() {
        return executionContext.getActiveDataFrame();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isFinishing() && commandRunner != null) {
            commandRunner.shutdown();
        }
    }

    private void showProjectsSheet() {
        ProjectsBottomSheet sheet = new ProjectsBottomSheet(project -> {
            executionContext.setProject(project);
        });
        sheet.show(getSupportFragmentManager(), "projects_sheet");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_DO_FILE && resultCode == DoFileActivity.RESULT_RUN_SCRIPT && data != null) {
            String script = data.getStringExtra(DoFileActivity.EXTRA_DO_SCRIPT);
            if (script != null && !script.trim().isEmpty()) {
                // Through the script runner rather than line by line: splitting on
                // newlines broke every loop and program body in the file.
                if (!commandRunner.submitScript(script, "do")) {
                    Toast.makeText(this, R.string.msg_command_busy, Toast.LENGTH_SHORT).show();
                }
            }
        }
    }

    private void openFromHeader(Class<?> destination) {
        android.content.Intent intent = new android.content.Intent(this, destination);
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
    }

    @Override
    protected void onPause() {
        if (autocomplete != null) autocomplete.dismiss();
        super.onPause();
    }
}
