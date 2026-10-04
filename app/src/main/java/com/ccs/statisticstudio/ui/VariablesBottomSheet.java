package com.ccs.statisticstudio.ui;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.model.DataFrame;
import com.ccs.statisticstudio.model.Series;
import com.ccs.statisticstudio.model.VariableMeta;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.util.ArrayList;
import java.util.List;

public class VariablesBottomSheet extends BottomSheetDialogFragment {
    private final DataFrame df;
    private final OnVariableClickListener listener;
    private List<VariableMeta> allVars = new ArrayList<>();
    private List<VariableMeta> filteredVars = new ArrayList<>();
    private VariablesAdapter adapter;

    public interface OnVariableClickListener {
        void onVariableClick(String varName);
    }

    public VariablesBottomSheet(DataFrame df, OnVariableClickListener listener) {
        this.df = df;
        this.listener = listener;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() instanceof com.google.android.material.bottomsheet.BottomSheetDialog) {
            com.google.android.material.bottomsheet.BottomSheetDialog dialog =
                    (com.google.android.material.bottomsheet.BottomSheetDialog) getDialog();
            com.google.android.material.bottomsheet.BottomSheetBehavior<?> behavior = dialog.getBehavior();
            behavior.setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.layout_variables_sheet, container, false);

        TextView tvCount = view.findViewById(R.id.tvVariablesCount);
        EditText etFilter = view.findViewById(R.id.etFilterVars);
        RecyclerView rv = view.findViewById(R.id.rvVariables);

        allVars.clear();
        if (df != null) {
            for (Series s : df.getColumns()) {
                allVars.add(s.getMeta());
            }
        }
        filteredVars = new ArrayList<>(allVars);

        tvCount.setText(getString(R.string.variables_count_hint, allVars.size()));

        rv.setLayoutManager(new LinearLayoutManager(getContext()));
        adapter = new VariablesAdapter();
        rv.setAdapter(adapter);

        etFilter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filter(s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        return view;
    }

    private void filter(String query) {
        filteredVars.clear();
        String q = query.toLowerCase().trim();
        for (VariableMeta m : allVars) {
            if (m.getName().toLowerCase().contains(q) || m.getLabel().toLowerCase().contains(q)) {
                filteredVars.add(m);
            }
        }
        adapter.notifyDataSetChanged();
    }

    private class VariablesAdapter extends RecyclerView.Adapter<VariablesAdapter.VarViewHolder> {
        @NonNull
        @Override
        public VarViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_variable, parent, false);
            return new VarViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VarViewHolder holder, int position) {
            VariableMeta m = filteredVars.get(position);
            holder.tvName.setText(m.getName());
            holder.tvLabel.setText(m.getLabel());
            holder.tvType.setText(m.getType().name().toLowerCase());

            holder.itemView.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onVariableClick(m.getName());
                }
                dismiss();
            });
        }

        @Override
        public int getItemCount() {
            return filteredVars.size();
        }

        class VarViewHolder extends RecyclerView.ViewHolder {
            TextView tvName, tvLabel, tvType;
            public VarViewHolder(@NonNull View itemView) {
                super(itemView);
                tvName = itemView.findViewById(R.id.tvVarName);
                tvLabel = itemView.findViewById(R.id.tvVarLabel);
                tvType = itemView.findViewById(R.id.tvVarType);
            }
        }
    }
}
