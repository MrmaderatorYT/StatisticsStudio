package com.ccs.statisticstudio.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.theme.ThemeManager;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.card.MaterialCardView;

public class ThemeBottomSheet extends BottomSheetDialogFragment {

    public static ThemeBottomSheet newInstance() {
        return new ThemeBottomSheet();
    }

    @Override
    public int getTheme() {
        return R.style.Widget_StatisticStudio_BottomSheetDialog;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        dialog.setOnShowListener(d -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
            }
        });
        return dialog;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.layout_theme_sheet, container, false);
        RecyclerView rvThemes = view.findViewById(R.id.rvThemes);
        rvThemes.setLayoutManager(new LinearLayoutManager(getContext()));
        rvThemes.setAdapter(new ThemeAdapter(ThemeManager.AppTheme.values(), ThemeManager.getTheme(requireContext())));

        View graphSettings = view.findViewById(R.id.btnThemeGraphSettings);
        graphSettings.setOnClickListener(v -> {
            com.ccs.statisticstudio.ui.graphexport.GraphSettingsSheet.newInstance()
                    .show(getParentFragmentManager(), "graph_settings");
            dismiss();
        });
        return view;
    }

    private class ThemeAdapter extends RecyclerView.Adapter<ThemeAdapter.ThemeViewHolder> {
        private final ThemeManager.AppTheme[] themes;
        private final ThemeManager.AppTheme currentTheme;

        public ThemeAdapter(ThemeManager.AppTheme[] themes, ThemeManager.AppTheme currentTheme) {
            this.themes = themes;
            this.currentTheme = currentTheme;
        }

        @NonNull
        @Override
        public ThemeViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_theme_card, parent, false);
            return new ThemeViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ThemeViewHolder holder, int position) {
            ThemeManager.AppTheme theme = themes[position];
            // Localised names live in strings.xml (theme_<code>_title/_desc); the enum's
            // own text is only a fallback.
            android.content.Context ctx = holder.itemView.getContext();
            int[] ids = themeStrings(theme);
            holder.tvTitle.setText(ids != null ? ctx.getString(ids[0]) : theme.getTitle());
            holder.tvDesc.setText(ids != null ? ctx.getString(ids[1]) : theme.getDescription());

            // Set preview color swatches
            setCircleColor(holder.viewBg, Color.parseColor(theme.getPreviewBg()));
            setCircleColor(holder.viewPrimary, Color.parseColor(theme.getPreviewPrimary()));
            setCircleColor(holder.viewAccent, Color.parseColor(theme.getPreviewAccent()));

            boolean isActive = (theme == currentTheme);
            holder.tvActiveBadge.setVisibility(isActive ? View.VISIBLE : View.GONE);

            if (isActive) {
                holder.cardTheme.setStrokeColor(Color.parseColor(theme.getPreviewPrimary()));
                holder.cardTheme.setStrokeWidth(4);
            } else {
                holder.cardTheme.setStrokeColor(holder.itemView.getContext().getColor(R.color.md_theme_outlineVariant));
                holder.cardTheme.setStrokeWidth(2);
            }

            holder.cardTheme.setOnClickListener(v -> {
                if (theme != currentTheme) {
                    ThemeManager.setTheme(requireContext(), theme);
                    dismiss();
                    Activity act = getActivity();
                    if (act != null && !act.isFinishing()) {
                        act.recreate();
                    }
                } else {
                    dismiss();
                }
            });
        }

        private void setCircleColor(View v, int color) {
            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);
            shape.setColor(color);
            shape.setStroke(1, Color.parseColor("#44888888"));
            v.setBackground(shape);
        }

        @Override
        public int getItemCount() {
            return themes.length;
        }

        class ThemeViewHolder extends RecyclerView.ViewHolder {
            MaterialCardView cardTheme;
            View viewBg;
            View viewPrimary;
            View viewAccent;
            TextView tvTitle;
            TextView tvDesc;
            TextView tvActiveBadge;

            public ThemeViewHolder(@NonNull View itemView) {
                super(itemView);
                cardTheme = itemView.findViewById(R.id.cardTheme);
                viewBg = itemView.findViewById(R.id.viewColorBg);
                viewPrimary = itemView.findViewById(R.id.viewColorPrimary);
                viewAccent = itemView.findViewById(R.id.viewColorAccent);
                tvTitle = itemView.findViewById(R.id.tvThemeTitle);
                tvDesc = itemView.findViewById(R.id.tvThemeDesc);
                tvActiveBadge = itemView.findViewById(R.id.tvThemeActiveBadge);
            }
        }
    }

    private static int[] themeStrings(ThemeManager.AppTheme theme) {
        switch (theme) {
            case DARK: return new int[]{R.string.theme_dark_title, R.string.theme_dark_desc};
            case LIGHT: return new int[]{R.string.theme_light_title, R.string.theme_light_desc};
            case AMOLED: return new int[]{R.string.theme_amoled_title, R.string.theme_amoled_desc};
            case CLASSIC: return new int[]{R.string.theme_classic_title, R.string.theme_classic_desc};
            case SYSTEM: return new int[]{R.string.theme_system_title, R.string.theme_system_desc};
            default: return null;
        }
    }
}
