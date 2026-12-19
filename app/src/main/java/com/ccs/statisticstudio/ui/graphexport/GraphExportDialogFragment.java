package com.ccs.statisticstudio.ui.graphexport;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContract;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.ccs.statisticstudio.graph.GraphExportOptions;
import com.ccs.statisticstudio.graph.GraphSpec;

import java.io.File;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hosts {@link GraphExportDialog} so that it survives an activity restart (rotation, a
 * theme or locale change): the fragment manager recreates the dialog with the user's
 * colour, size and scheme choices, and a "Save as" picker that was open when the activity
 * restarted still delivers its file.
 *
 * <p>The graph itself stays in memory rather than in the saved state: a graph of a large
 * dataset would overflow the saved-state transaction limit. If the process was killed in
 * the meantime the graph is gone, and the restored fragment closes itself.
 */
public class GraphExportDialogFragment extends DialogFragment {

    private static final String TAG = "graph_export";
    private static final String ARG_KEY = "spec_key";
    private static final String ARG_DIR = "project_dir";
    private static final String STATE_OPTIONS = "options";
    private static final String STATE_PENDING = "pending_save";

    /** Graphs of the dialogs currently open, by key; removed when the dialog really closes. */
    private static final Map<String, GraphSpec> SPECS = new ConcurrentHashMap<>();

    @Nullable
    private GraphExportOptions pendingSave;
    private String pendingMime = "application/octet-stream";

    private final ActivityResultLauncher<String> createDocument =
            registerForActivityResult(new CreateDocument(), this::onDocumentChosen);

    public static void show(FragmentManager fm, GraphSpec spec, @Nullable File projectDirectory) {
        String key = UUID.randomUUID().toString();
        SPECS.put(key, spec);
        Bundle args = new Bundle();
        args.putString(ARG_KEY, key);
        if (projectDirectory != null) args.putString(ARG_DIR, projectDirectory.getAbsolutePath());
        GraphExportDialogFragment f = new GraphExportDialogFragment();
        f.setArguments(args);
        f.show(fm, TAG);
    }

    @Nullable
    private GraphSpec spec() {
        Bundle args = getArguments();
        String key = (args != null) ? args.getString(ARG_KEY) : null;
        return (key != null) ? SPECS.get(key) : null;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        GraphSpec spec = spec();
        if (spec == null) {
            // Process death took the graph; nothing to export any more.
            setShowsDialog(false);
            dismissAllowingStateLoss();
            return new Dialog(requireContext());
        }
        GraphExportOptions initial = null;
        if (savedInstanceState != null) {
            String saved = savedInstanceState.getString(STATE_OPTIONS);
            if (saved != null) initial = GraphExportOptions.parse(saved, GraphSettings.exportDefaults(requireContext()));
            String pending = savedInstanceState.getString(STATE_PENDING);
            if (pending != null) pendingSave = GraphExportOptions.parse(pending, null);
        }
        Bundle args = requireArguments();
        String dir = args.getString(ARG_DIR);
        return new GraphExportDialog(requireContext(), spec, (dir != null) ? new File(dir) : null,
                initial, (snapshot, fileName) -> {
                    pendingSave = snapshot;
                    pendingMime = snapshot.format.getMimeType();
                    createDocument.launch(fileName);
                });
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        Dialog d = getDialog();
        if (d instanceof GraphExportDialog) {
            outState.putString(STATE_OPTIONS, ((GraphExportDialog) d).getOptions().serialize());
        }
        if (pendingSave != null) outState.putString(STATE_PENDING, pendingSave.serialize());
    }

    private void onDocumentChosen(@Nullable Uri uri) {
        GraphExportOptions snapshot = pendingSave;
        pendingSave = null;
        Dialog d = getDialog();
        if (uri != null && snapshot != null && d instanceof GraphExportDialog) {
            ((GraphExportDialog) d).writeToDocument(uri, snapshot);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Activity activity = getActivity();
        boolean restarting = activity != null && activity.isChangingConfigurations();
        Bundle args = getArguments();
        if (!restarting && args != null && args.getString(ARG_KEY) != null) {
            SPECS.remove(args.getString(ARG_KEY));
        }
    }

    /** {@code ACTION_CREATE_DOCUMENT} with the MIME type of the format being saved. */
    private final class CreateDocument extends ActivityResultContract<String, Uri> {
        @NonNull
        @Override
        public Intent createIntent(@NonNull Context context, String fileName) {
            return new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(pendingMime)
                    .putExtra(Intent.EXTRA_TITLE, fileName);
        }

        @Override
        public Uri parseResult(int resultCode, @Nullable Intent intent) {
            return (resultCode == Activity.RESULT_OK && intent != null) ? intent.getData() : null;
        }
    }
}
