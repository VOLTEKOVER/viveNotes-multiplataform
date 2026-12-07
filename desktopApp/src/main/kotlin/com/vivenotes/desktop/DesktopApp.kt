package com.vivenotes.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.vivenotes.App
import com.vivenotes.desktop.pen.WindowsPenHaptics
import com.vivenotes.desktop.update.DesktopUpdates
import com.vivenotes.diagnostics.DebugLog
import com.vivenotes.workspace.LocalPenHaptics
import com.vivenotes.workspace.PenHaptics
import java.awt.Frame

/**
 * The app in one window, whichever host shows it: the standard window and native Wayland's frame
 * both compose this, so the notes' services reach the app the same way in each. [window] owns the
 * file dialogs its pictures, notebooks, PDFs and imports open.
 */
@Composable
internal fun DesktopApp(
    notes: DesktopNotes,
    window: Frame?,
    log: DebugLog,
    developmentBuild: Boolean,
    updates: DesktopUpdates?,
    onDarkThemeChange: (Boolean) -> Unit,
) {
    // The pen's own motor, where Windows offers one. The setting gates what reaches the workspace
    // rather than the driver, so turning it off is felt without a restart.
    var penHaptics by remember { mutableStateOf<PenHaptics?>(null) }
    DisposableEffect(window) {
        val haptics = WindowsPenHaptics.create(log)
        penHaptics = haptics
        onDispose {
            penHaptics = null
            haptics?.close()
        }
    }
    CompositionLocalProvider(
        LocalPenHaptics provides penHaptics?.takeIf { notes.inputSettings.penHaptics },
    ) {
        App(notes.session, remember(window) { notes.pictures(window) }, notes.interfaceSettings,
            notes::updateInterfaceSettings, notes.viewSettings, notes::updateViewSettings,
            notes.keyBindings, notes::updateKeyBindings,
            inputSettings = notes.inputSettings, onInputSettingsChange = notes::updateInputSettings,
            notebookFiles = remember(window) { notes.notebookFiles(window) }, thumbnails = notes.thumbnails,
            pdfExporter = remember(window) { notes.pdfExporter(window) },
            fileImporter = remember(window) { notes.fileImporter(window) },
            onEditorDefaultsChange = notes::updateEditorDefaults,
            onShapeSettingsChange = notes::updateShapeSettings, onInkSettingsChange = notes::updateInkSettings,
            onRecognitionSettingsChange = notes::updateRecognitionSettings,
            accountHost = notes.sync?.accountHost,
            aiModels = notes.aiModels, drawMath = notes.drawMath, pictureReader = notes.pictureReader,
            search = notes.search,
            mdTypistConverter = notes.mdTypistConverter,
            mdTypistExporter = notes.mdTypistExporter,
            mdTypistAiSettings = notes.localAiSettings,
            onMdTypistAiSettingsChange = notes::updateLocalAiSettings,
            appVersion = DesktopBuildInfo.version, debugLog = log, developmentBuild = developmentBuild,
            clipboardHtml = notes.clipboardHtml, onDarkThemeChange = onDarkThemeChange, updates = updates,
            firstLaunchTasks = notes.firstLaunchTasks)
    }
}
