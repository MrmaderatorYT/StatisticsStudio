package com.ccs.statisticstudio;

import android.app.Application;

import com.ccs.statisticstudio.theme.ThemeManager;

public class StatisticStudioApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        ThemeManager.init(this);
        com.ccs.statisticstudio.ui.graphexport.GraphImageExporter.install(this);
    }
}
