package com.ccs.statisticstudio.ui.graphexport;

import android.content.res.Resources;

import androidx.appcompat.widget.TooltipCompat;

import com.ccs.statisticstudio.R;
import com.google.android.material.button.MaterialButton;

/**
 * Header buttons of the graph viewers. On narrow windows labelled tonal buttons (Download,
 * Share) would push the title to nothing and squeeze Close, especially with Ukrainian
 * labels, so there they become round icon buttons whose label moves to the tooltip and
 * the content description.
 */
public final class HeaderActions {

    private static final int BUTTON_DP = 40;
    private static final int ICON_DP = 24;

    private HeaderActions() {
    }

    /** Makes each button icon-only unless the window is wide enough for labels. */
    public static void compactIfNarrow(MaterialButton... buttons) {
        if (buttons.length == 0 || buttons[0] == null) return;
        Resources res = buttons[0].getResources();
        if (res.getBoolean(R.bool.graph_viewer_labelled_actions)) return;
        float density = res.getDisplayMetrics().density;
        int side = Math.round(BUTTON_DP * density);
        int pad = Math.round((BUTTON_DP - ICON_DP) / 2f * density);
        for (MaterialButton b : buttons) {
            if (b == null || b.getIcon() == null) continue;
            CharSequence label = b.getText();
            b.setText(null);
            b.setContentDescription(label);
            TooltipCompat.setTooltipText(b, label);
            b.setIconPadding(0);
            b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
            b.setMinWidth(side);
            b.setMinimumWidth(side);
            b.setPaddingRelative(pad, 0, pad, 0);
        }
    }
}
