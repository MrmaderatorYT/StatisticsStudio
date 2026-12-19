package com.ccs.statisticstudio.ui;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import com.ccs.statisticstudio.MainActivity;
import com.ccs.statisticstudio.R;
import com.ccs.statisticstudio.project.Project;
import com.ccs.statisticstudio.project.ProjectManager;

/**
 * Home-screen widget showing the most recently used project; tapping it opens that
 * project in the console.
 */
public class RecentProjectWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            manager.updateAppWidget(id, buildViews(context));
        }
    }

    /** Refreshes every placed widget, e.g. after the active project changes. */
    public static void refreshAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, RecentProjectWidget.class));
        if (ids == null || ids.length == 0) return;
        RemoteViews views = buildViews(context);
        for (int id : ids) manager.updateAppWidget(id, views);
    }

    static RemoteViews buildViews(Context context) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_recent_project);
        String name;
        try {
            ProjectManager.init(context);
            Project p = ProjectManager.getActiveProject(context);
            name = p != null ? p.getName() : context.getString(R.string.widget_no_project);
        } catch (RuntimeException e) {
            name = context.getString(R.string.widget_no_project);
        }
        views.setTextViewText(R.id.widgetProjectName, name);

        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widgetRoot, pi);
        return views;
    }
}
