package com.ccs.statisticstudio.ui;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.appcompat.app.AlertDialog;

import com.ccs.statisticstudio.R;

/** Opens the public policy in the user's browser without granting this app network access. */
public final class PrivacyPolicy {
    public static final String URL = "https://mrmaderatoryt.github.io/docs/policies/statisticstudio.html";

    private PrivacyPolicy() {}

    public static void open(Context context) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(URL)));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            new AlertDialog.Builder(context)
                    .setTitle(R.string.menu_privacy_policy)
                    .setMessage(context.getString(R.string.msg_privacy_browser_unavailable, URL))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }
    }
}
