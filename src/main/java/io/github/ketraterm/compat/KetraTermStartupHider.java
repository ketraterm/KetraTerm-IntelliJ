package io.github.ketraterm.compat;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManagerListener;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;

/**
 * PyCharm restores the KetraTerm tool window as visible if the previous session left it open,
 * including the huge fullscreen geometry. OpenCode launches KetraTerm only on demand, so hide
 * any restored KetraTerm window once the project has finished opening.
 */
public final class KetraTermStartupHider implements ProjectManagerListener {
    @Override
    public void projectOpened(Project project) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (project == null || project.isDisposed()) return;
            try {
                ToolWindowManager manager = ToolWindowManager.getInstance(project);
                ToolWindow toolWindow = manager.getToolWindow("KetraTerm");
                if (toolWindow != null) {
                    if (manager.isMaximized(toolWindow)) manager.setMaximized(toolWindow, false);
                    if (toolWindow.isVisible()) toolWindow.hide();
                }
            } catch (Throwable ignored) {
                // Best effort: never break project opening.
            }
        });
    }
}
