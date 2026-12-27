package com.ccs.statisticstudio.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.project.ProjectManager;
import com.ccs.statisticstudio.theme.ThemeManager;
import com.ccs.statisticstudio.ui.autocomplete.AutocompleteController;
import com.ccs.statisticstudio.ui.editor.CodeEditorView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class DoFileActivity extends AppCompatActivity {
    public static final String EXTRA_DO_SCRIPT = "extra_do_script";
    public static final int RESULT_RUN_SCRIPT = 101;

    private static final float MIN_FONT_SIZE = 8.0f;
    private static final float MAX_FONT_SIZE = 32.0f;

    private CodeEditorView etDoScript;
    private TextView tvDoProjectSubtitle;
    private Project currentProject;
    private String currentFileName = "analysis.do";
    private float scriptFontSize = 13.0f;
    private ThemeManager.OnThemeChangeListener themeListener;

    /** Help opened over the editor; hands back an example to insert at the caret. */
    private final androidx.activity.result.ActivityResultLauncher<Intent> helpLauncher =
            registerForActivityResult(
                    new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        Intent data = result.getData();
                        if (result.getResultCode() != RESULT_OK || data == null) return;
                        String example = data.getStringExtra(
                                com.ccs.statisticstudio.ui.help.HelpLauncher.EXTRA_INSERT_COMMAND);
                        if (example != null) insertAtCaret(example);
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        // Also gives the clock and the battery a colour that shows on a light theme.
        androidx.activity.EdgeToEdge.enable(this);
        setContentView(R.layout.activity_do_file);
        InputUtils.applySystemBarInsets(findViewById(R.id.doFileRoot));

        etDoScript = findViewById(R.id.etDoScript);
        tvDoProjectSubtitle = findViewById(R.id.tvDoProjectSubtitle);
        ImageButton btnBack = findViewById(R.id.btnBackDo);
        Button btnRun = findViewById(R.id.btnRunDoFile);
        Button btnOpen = findViewById(R.id.btnOpenDo);
        Button btnSave = findViewById(R.id.btnSaveDo);

        // Interactive cursor pointer
        InputUtils.applyHandPointer(btnBack, btnRun, btnOpen, btnSave);

        // Ctrl + Mouse Wheel font zoom on script editor
        etDoScript.setOnGenericMotionListener((v, event) -> {
            if ((event.getSource() & InputDevice.SOURCE_CLASS_POINTER) != 0) {
                if (event.getAction() == MotionEvent.ACTION_SCROLL) {
                    if (InputUtils.isCtrlPressed(event)) {
                        float vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                        if (vScroll > 0) {
                            adjustScriptFontSize(1.0f);
                            return true;
                        } else if (vScroll < 0) {
                            adjustScriptFontSize(-1.0f);
                            return true;
                        }
                    }
                }
            }
            return false;
        });

        currentProject = ProjectManager.getActiveProject(this);
        if (currentProject != null) {
            tvDoProjectSubtitle.setText(currentProject.getName() + " / " + currentFileName);
            loadInitialScript();
        }

        btnBack.setOnClickListener(v -> finish());

        btnOpen.setOnClickListener(v -> showOpenScriptDialog());
        btnOpen.setOnLongClickListener(v -> {
            showExamplesDialog();
            return true;
        });

        btnSave.setOnClickListener(v -> showSaveScriptDialog());

        btnRun.setOnClickListener(v -> executeScript());

        themeListener = newTheme -> {
            if (etDoScript != null) etDoScript.refreshSyntaxHighlighting();
        };
        ThemeManager.addListener(themeListener);

        NavigationBar.attach(this, NavigationBar.Destination.SCRIPT);

        // Completion, parameter hints and parameter info for the line under the caret.
        // A long press on a completion row opens its help page over the editor, so a chosen
        // example comes back into the script like Ctrl+Q.
        AutocompleteController.attach(etDoScript, true).setHelpHandler(topic ->
                helpLauncher.launch(com.ccs.statisticstudio.ui.help.HelpLauncher.scriptHelpIntent(this, topic)));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (themeListener != null) {
            ThemeManager.removeListener(themeListener);
        }
    }

    private void executeScript() {
        int start = etDoScript.getSelectionStart();
        int end = etDoScript.getSelectionEnd();
        String scriptToRun;
        if (start >= 0 && end > start) {
            scriptToRun = etDoScript.getText().subSequence(start, end).toString();
        } else {
            scriptToRun = etDoScript.getText().toString();
        }
        Intent result = new Intent();
        result.putExtra(EXTRA_DO_SCRIPT, scriptToRun);
        setResult(RESULT_RUN_SCRIPT, result);
        finish();
    }

    /** Puts {@code code} on lines of its own at the caret, and leaves the caret after it. */
    private void insertAtCaret(String code) {
        android.text.Editable text = etDoScript.getText();
        if (text == null) return;
        int at = Math.max(0, etDoScript.getSelectionStart());
        StringBuilder piece = new StringBuilder();
        if (at > 0 && text.charAt(at - 1) != '\n') piece.append('\n');
        piece.append(code);
        if (at >= text.length() || text.charAt(at) != '\n') piece.append('\n');
        text.insert(at, piece);
        etDoScript.setSelection(Math.min(text.length(), at + piece.length()));
        etDoScript.requestFocus();
    }

    private void adjustScriptFontSize(float delta) {
        scriptFontSize = Math.max(MIN_FONT_SIZE, Math.min(MAX_FONT_SIZE, scriptFontSize + delta));
        etDoScript.setTextSize(scriptFontSize);
        Toast.makeText(this, getString(R.string.msg_zoom_level, (int) scriptFontSize), Toast.LENGTH_SHORT).show();
    }

    private void resetScriptFontSize() {
        scriptFontSize = 13.0f;
        etDoScript.setTextSize(scriptFontSize);
        Toast.makeText(this, getString(R.string.msg_zoom_level, (int) scriptFontSize), Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            boolean ctrl = event.isCtrlPressed();
            int code = event.getKeyCode();

            if (ctrl) {
                switch (code) {
                    case KeyEvent.KEYCODE_D:
                    case KeyEvent.KEYCODE_ENTER:
                    case KeyEvent.KEYCODE_NUMPAD_ENTER:
                        executeScript();
                        return true;
                    case KeyEvent.KEYCODE_S:
                        showSaveScriptDialog();
                        return true;
                    case KeyEvent.KEYCODE_O:
                        showOpenScriptDialog();
                        return true;
                    case KeyEvent.KEYCODE_SLASH:
                        toggleComment();
                        return true;
                    case KeyEvent.KEYCODE_E:
                        showExamplesDialog();
                        return true;
                    case KeyEvent.KEYCODE_K:
                        InputUtils.showShortcutsDialog(this);
                        return true;
                    case KeyEvent.KEYCODE_Q:
                        // Quick documentation, as in IntelliJ: the page of the command at the
                        // caret. Started for a result: an example comes back into the script,
                        // where a trip to the console would have closed this editor.
                        helpLauncher.launch(com.ccs.statisticstudio.ui.help.HelpLauncher.scriptHelpIntent(
                                this, etDoScript.getText().toString(), etDoScript.getSelectionStart()));
                        return true;
                    case KeyEvent.KEYCODE_PLUS:
                    case KeyEvent.KEYCODE_EQUALS:
                    case KeyEvent.KEYCODE_NUMPAD_ADD:
                        adjustScriptFontSize(1.0f);
                        return true;
                    case KeyEvent.KEYCODE_MINUS:
                    case KeyEvent.KEYCODE_NUMPAD_SUBTRACT:
                        adjustScriptFontSize(-1.0f);
                        return true;
                    case KeyEvent.KEYCODE_0:
                    case KeyEvent.KEYCODE_NUMPAD_0:
                        resetScriptFontSize();
                        return true;
                }
            } else {
                if (code == KeyEvent.KEYCODE_F1) {
                    InputUtils.showShortcutsDialog(this);
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void loadInitialScript() {
        if (currentProject == null) return;
        File scriptFile = new File(currentProject.getProjectDir(), currentFileName);
        if (scriptFile.exists()) {
            loadScriptFromFile(scriptFile);
        } else {
            String demo = "// ========================================================\n" +
                    "// Econometric Analysis Script: " + currentProject.getName() + "\n" +
                    "// ========================================================\n" +
                    "\n" +
                    "* 1. Load sample dataset\n" +
                    "sysuse auto\n" +
                    "describe\n" +
                    "\n" +
                    "* 2. Summary statistics\n" +
                    "summarize price mpg weight, detail\n" +
                    "tabulate foreign\n" +
                    "\n" +
                    "* 3. Feature engineering & macros\n" +
                    "local controls \"mpg weight\"\n" +
                    "generate log_price = ln(price)\n" +
                    "generate id = _n\n" +
                    "\n" +
                    "/* 4. Estimation models */\n" +
                    "correlate price `controls'\n" +
                    "regress price `controls', robust\n" +
                    "test mpg = 0\n" +
                    "predict yhat, xb\n" +
                    "\n" +
                    "* 5. Visual analysis\n" +
                    "scatter price weight\n";
            etDoScript.setText(demo);
        }
    }

    private void loadScriptFromFile(File file) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append("\n");
            }
            etDoScript.setText(sb.toString());
            currentFileName = file.getName();
            tvDoProjectSubtitle.setText(currentProject.getName() + " / " + currentFileName);
            Toast.makeText(this, getString(R.string.msg_file_loaded, file.getName()), Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, getString(R.string.msg_file_read_error,
                    String.valueOf(e.getMessage())), Toast.LENGTH_SHORT).show();
        }
    }

    private void showOpenScriptDialog() {
        if (currentProject == null) return;
        List<File> doFiles = currentProject.getDoFiles();

        // The first entry always opens the bundled examples, so the dialog is useful even
        // in a project that has no scripts yet.
        String[] names = new String[doFiles.size() + 1];
        names[0] = getString(R.string.menu_example_scripts);
        for (int i = 0; i < doFiles.size(); i++) {
            names[i + 1] = doFiles.get(i).getName();
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.title_open_script, currentProject.getName()))
                .setItems(names, (dialog, which) -> {
                    if (which == 0) {
                        showExamplesDialog();
                    } else {
                        loadScriptFromFile(doFiles.get(which - 1));
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    /** Lists assets/examples/*.do and loads the chosen one into the editor. */
    private void showExamplesDialog() {
        List<String> examples = ExampleScripts.list(this);
        if (examples.isEmpty()) {
            Toast.makeText(this, R.string.msg_no_examples, Toast.LENGTH_SHORT).show();
            return;
        }
        String[] titles = new String[examples.size()];
        for (int i = 0; i < examples.size(); i++) {
            titles[i] = ExampleScripts.displayName(examples.get(i));
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.title_example_scripts)
                .setItems(titles, (dialog, which) -> {
                    String name = examples.get(which);
                    try {
                        etDoScript.setText(ExampleScripts.read(this, name));
                        currentFileName = name;
                        if (currentProject != null) {
                            tvDoProjectSubtitle.setText(currentProject.getName() + " / " + currentFileName);
                        }
                    } catch (java.io.IOException e) {
                        Toast.makeText(this, getString(R.string.msg_file_read_error,
                                String.valueOf(e.getMessage())), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    /** Ctrl+/ : comments out the selected lines with "* ", or uncomments them if all are. */
    private void toggleComment() {
        android.text.Editable text = etDoScript.getText();
        if (text == null) return;
        int selStart = Math.max(0, etDoScript.getSelectionStart());
        int selEnd = Math.max(selStart, etDoScript.getSelectionEnd());
        String full = text.toString();
        LineCommenter.Edit edit = LineCommenter.toggle(full, selStart, selEnd);
        text.replace(edit.start, edit.end, edit.replacement);
        etDoScript.setSelection(edit.start, edit.start + edit.replacement.length());
    }

    private void showSaveScriptDialog() {
        if (currentProject == null) return;
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_new_project, null, false);
        EditText etName = dialogView.findViewById(R.id.etNewProjectName);
        View cbSample = dialogView.findViewById(R.id.cbIncludeSampleData);
        if (cbSample != null) cbSample.setVisibility(View.GONE);

        etName.setHint(R.string.hint_script_name);
        etName.setText(currentFileName);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.title_save_script)
                .setView(dialogView)
                .setPositiveButton(R.string.btn_save, (dialog, which) -> {
                    String name = etName.getText().toString().trim();
                    if (name.isEmpty()) name = "script.do";
                    if (!name.toLowerCase().endsWith(".do")) name += ".do";

                    File target = new File(currentProject.getProjectDir(), name);
                    try (FileOutputStream fos = new FileOutputStream(target)) {
                        fos.write(etDoScript.getText().toString().getBytes(StandardCharsets.UTF_8));
                        currentFileName = name;
                        tvDoProjectSubtitle.setText(currentProject.getName() + " / " + currentFileName);
                        Toast.makeText(this, getString(R.string.msg_file_saved, target.getName()), Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, getString(R.string.msg_file_save_error,
                                String.valueOf(e.getMessage())), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }
}
