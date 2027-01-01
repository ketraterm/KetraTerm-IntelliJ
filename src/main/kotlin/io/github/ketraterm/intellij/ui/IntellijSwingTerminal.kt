package io.github.ketraterm.intellij.ui

import com.intellij.ide.KeyboardAwareFocusOwner
import io.github.ketraterm.ui.swing.api.SwingTerminal
import io.github.ketraterm.ui.swing.api.SwingHostServices
import io.github.ketraterm.ui.swing.settings.SwingSettingsProvider
import java.awt.event.InputEvent
import java.awt.event.KeyEvent

/**
 * SwingTerminal variant that tells the IDE key-event dispatcher to skip its keymap for
 * terminal-style chords (Ctrl+T, Ctrl+P, ...), while Command shortcuts still go to the IDE
 * (e.g. Cmd+Esc Quick Launch, Cmd+C/V/F actions).
 */
internal class IntellijSwingTerminal(
    settingsProvider: SwingSettingsProvider,
    hostServices: SwingHostServices,
) : SwingTerminal(settingsProvider, hostServices),
    KeyboardAwareFocusOwner {
    override fun skipKeyEventDispatcher(event: KeyEvent): Boolean {
        val metaDown = event.modifiersEx and InputEvent.META_DOWN_MASK != 0
        return !metaDown
    }
}
