package com.ccs.statisticstudio;

import android.app.Application;

import com.ccs.statisticstudio.theme.ThemeManager;

public class StatisticStudioApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        ThemeManager.init(this);
        com.ccs.statisticstudio.ui.graphexport.GraphImageExporter.install(this);
        com.ccs.statisticstudio.commands.AdvancedHelpUk.setLocaleSource(
                () -> getResources().getConfiguration().getLocales().get(0));
        com.ccs.statisticstudio.project.ProjectManager.addListener(
                p -> com.ccs.statisticstudio.ui.RecentProjectWidget.refreshAll(this));
    }
}
