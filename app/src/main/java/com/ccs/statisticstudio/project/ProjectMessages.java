package com.ccs.statisticstudio.project;

import android.content.Context;

import com.ccs.statisticstudio.R;

/** Localized errors shared by the project dialogs and the command console. */
public final class ProjectMessages {
    private ProjectMessages() {}

    public static String error(Context context, ProjectManager.ProjectOperationException error) {
        switch (error.getReason()) {
            case NAME_EXISTS:
                return context.getString(R.string.msg_project_name_exists);
            case INVALID_NAME:
                return context.getString(R.string.msg_project_name_invalid);
            default:
                return context.getString(R.string.msg_project_storage_error);
        }
    }
}
