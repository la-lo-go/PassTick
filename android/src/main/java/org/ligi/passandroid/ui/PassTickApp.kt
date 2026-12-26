package org.ligi.passandroid.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.navigation3.runtime.rememberNavBackStack
import org.ligi.passandroid.imports.ImportSource
import org.ligi.passandroid.navigation.AppDestination
import org.ligi.passandroid.navigation.passCustomizationDestination
import org.ligi.passandroid.navigation.PassDeepLinkRequest
import org.ligi.passandroid.repository.backupFileExtension
import org.ligi.passandroid.repository.backupMimeType
import org.ligi.passandroid.repository.isBackupUri
import org.ligi.passandroid.repository.passFileImportMimeTypes
import org.ligi.passandroid.ui.compose.HomeAction
import org.ligi.passandroid.ui.compose.AppSnackbarHost
import org.ligi.passandroid.ui.compose.ImportReviewScreen
import org.ligi.passandroid.ui.compose.ImportSourceSheet
import org.ligi.passandroid.ui.compose.PartSheet
import org.ligi.passandroid.ui.compose.codeSnapshots
import org.ligi.passandroid.ui.compose.offersParts
import org.ligi.passandroid.ui.compose.rememberHomeListPosition
import org.ligi.passandroid.ui.compose.toAppAction
import org.ligi.passandroid.ui.state.AppAction
import org.ligi.passandroid.ui.state.MainViewModel
import org.ligi.passandroid.ui.state.PROTECTED_PASSES_CATEGORY_ID
import org.ligi.passandroid.ui.state.PassDetailAction
import org.ligi.passandroid.ui.state.PendingCalendarUpdate
import org.ligi.passandroid.ui.state.ESPASS_MIME_TYPE
import org.ligi.passandroid.ui.state.PassUiModel
import org.ligi.passandroid.ui.state.hasDisplayableCode
import org.ligi.passandroid.ui.theme.PassTheme
import org.ligi.passandroid.repository.StartupAppearanceStore
import org.ligi.passandroid.platform.PassAuthenticator
import org.ligi.passandroid.export.PassExportRequest
import org.ligi.passandroid.export.PassPart
import org.ligi.passandroid.export.exportBaseName
import org.ligi.passandroid.functions.resultOf
import org.ligi.passandroid.platform.createDownload
import org.ligi.passandroid.repository.partFileName
import org.ligi.passandroid.platform.PassImageExporter
import org.ligi.passandroid.platform.exportLabels
import org.ligi.passandroid.repository.PassExportFormat
import org.ligi.passandroid.repository.PassExportTemplate
import org.ligi.passandroid.reminder.reminderNotificationsAvailable
import androidx.compose.runtime.Composable
import org.ligi.passandroid.MainActivity
import org.ligi.passandroid.R
import org.threeten.bp.Instant
import org.threeten.bp.ZoneId
import org.threeten.bp.format.DateTimeFormatter
import org.ligi.passandroid.repository.StartupAppearance

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PassTickApp(
    activity: MainActivity,
    viewModel: MainViewModel,
    deepLinkRequest: MutableStateFlow<PassDeepLinkRequest?>,
    documentImportRequest: MutableStateFlow<Uri?>,
    startupAppearance: StartupAppearance,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val displayedThemeMode = if (state.isContentLoading) startupAppearance.themeMode else state.settings.themeMode
    val displayedAmoled = if (state.isContentLoading) {
        startupAppearance.amoledBlackBackground
    } else {
        state.settings.amoledBlackBackground
    }
    val displayedAccentColor = if (state.isContentLoading) {
        startupAppearance.accentColor
    } else {
        state.settings.accentColor
    }
    val displayedDynamicColors = if (state.isContentLoading) {
        startupAppearance.dynamicColors
    } else {
        state.settings.dynamicColors
    }
    val displayedColorStyle = if (state.isContentLoading) {
        startupAppearance.colorStyle
    } else {
        state.settings.colorStyle
    }
    val darkSystemBars = displayedThemeMode == org.ligi.passandroid.repository.ThemeMode.DARK ||
        displayedThemeMode == org.ligi.passandroid.repository.ThemeMode.SYSTEM && isSystemInDarkTheme()
    SideEffect {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars = !darkSystemBars
    }
    LaunchedEffect(
        state.isContentLoading,
        state.settings.themeMode,
        state.settings.amoledBlackBackground,
        state.settings.dynamicColors,
        state.settings.accentColor,
        state.settings.colorStyle,
    ) {
        if (!state.isContentLoading) {
            StartupAppearanceStore.write(
                activity,
                state.settings.themeMode,
                state.settings.amoledBlackBackground,
                state.settings.dynamicColors,
                state.settings.accentColor,
                state.settings.colorStyle,
            )
        }
    }
    val requestedPass by deepLinkRequest.collectAsStateWithLifecycle()
    val requestedDocumentImport by documentImportRequest.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val backStack = rememberNavBackStack(AppDestination.PassList)
    // Hoisted so the home scroll position survives navigation and configuration changes.
    val homeListPosition = rememberHomeListPosition()
    fun popBackStack() {
        if (backStack.size > 1) backStack.removeLastOrNull()
    }
    var appUnlocked by remember { mutableStateOf(false) }
    var protectedSectionUnlocked by remember { mutableStateOf(false) }
    val inProtectedSection = state.selectedCategoryId == PROTECTED_PASSES_CATEGORY_ID
    val protectedPassesRevealed = (state.settings.lockAllPasses && appUnlocked) ||
        (inProtectedSection && protectedSectionUnlocked)
    LaunchedEffect(state.selectedCategoryId) {
        if (state.selectedCategoryId != PROTECTED_PASSES_CATEGORY_ID) protectedSectionUnlocked = false
    }
    fun requiresProtection(pass: PassUiModel): Boolean = state.settings.lockAllPasses || pass.isProtected
    val protectionSourcePasses = state.passes + state.trashedPasses.takeIf {
        state.selectedCategoryId == org.ligi.passandroid.ui.state.TRASHED_PASSES_CATEGORY_ID
    }.orEmpty()
    val protectedContentVisible = when (val destination = backStack.lastOrNull()) {
        is AppDestination.PassDetail -> state.passes.any { it.id == destination.passId && requiresProtection(it) }
        is AppDestination.EditPass -> state.passes.any { it.id == destination.passId && requiresProtection(it) }
        is AppDestination.PassCustomization -> state.passes.any { it.id == destination.passId && requiresProtection(it) }
        AppDestination.PassList, AppDestination.Timeline -> state.passes.any(::requiresProtection) &&
            (!state.settings.separateProtectedPasses || protectedPassesRevealed)
        else -> false
    }
    val secureContentVisible = protectedContentVisible && state.settings.blockScreenshots
    DisposableEffect(secureContentVisible) {
        if (secureContentVisible) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (secureContentVisible) activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    val codeDetailPassId = (backStack.lastOrNull() as? AppDestination.PassDetail)?.passId
    val keepScreenOn = state.settings.codeKeepScreenOn && codeDetailPassId != null &&
        state.passes.firstOrNull { it.id == codeDetailPassId }?.hasDisplayableCode() == true
    DisposableEffect(keepScreenOn) {
        if (keepScreenOn) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (keepScreenOn) activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val passAuthenticator = remember { PassAuthenticator(activity) }
    var showCalendarPermissionWarning by remember { mutableStateOf(false) }
    var expandedCodePassId by remember { mutableStateOf<String?>(null) }
    var scrollSettingsToNotifications by rememberSaveable { mutableStateOf(false) }
    var authenticatedPassIds by remember { mutableStateOf(emptySet<String>()) }
    val appLocked = state.settings.lockAllPasses && !appUnlocked
    var startupUnlockRequested by remember { mutableStateOf(false) }
    fun requestAppUnlock() {
        if (!passAuthenticator.canAuthenticate()) {
            coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(activity.getString(R.string.app_set_screen_lock_before_protecting_every_pass))
            }
        } else {
            passAuthenticator.authenticate { authenticated ->
                if (authenticated) {
                    appUnlocked = true
                }
            }
        }
    }
    LaunchedEffect(appLocked) {
        if (appLocked && !startupUnlockRequested) {
            startupUnlockRequested = true
            requestAppUnlock()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val (backups, passFiles) = uris.partition { isBackupUri(context, it) }
            // A restore action carries one archive; pass files keep the multi-select import.
            backups.firstOrNull()?.let { viewModel.onAction(AppAction.ImportArchive(it)) }
            if (passFiles.isNotEmpty()) viewModel.onAction(AppAction.ImportFiles(passFiles))
        }
    }
    var showImportSourceSheet by remember { mutableStateOf(false) }
    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCaptureFile by remember { mutableStateOf<java.io.File?>(null) }
    fun prepareDocumentImport(uri: Uri, source: ImportSource) {
        coroutineScope.launch {
            if (viewModel.prepareDocumentImport(uri, source).isSuccess) {
                backStack.removeAll { it == AppDestination.ImportReview }
                backStack.add(AppDestination.ImportReview)
            }
        }
    }
    LaunchedEffect(requestedDocumentImport) {
        val uri = requestedDocumentImport ?: return@LaunchedEffect
        documentImportRequest.value = null
        if (isBackupUri(context, uri)) {
            viewModel.onAction(AppAction.ImportArchive(uri))
            return@LaunchedEffect
        }
        val mimeType = context.contentResolver.getType(uri)
        val source = if (mimeType == "application/pdf") ImportSource.PDF else ImportSource.IMAGE
        prepareDocumentImport(uri, source)
    }
    val photoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { prepareDocumentImport(it, ImportSource.IMAGE) }
    }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { prepareDocumentImport(it, ImportSource.PDF) }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = pendingCaptureUri
        val file = pendingCaptureFile
        pendingCaptureUri = null
        pendingCaptureFile = null
        when {
            success && uri != null -> prepareDocumentImport(uri, ImportSource.CAMERA)
            else -> file?.delete()
        }
    }
    fun launchCamera() {
        val file = java.io.File(
            java.io.File(activity.cacheDir, "capture").apply { mkdirs() },
            "capture-${System.currentTimeMillis()}.jpg",
        )
        val uri = runCatching {
            FileProvider.getUriForFile(activity, activity.getString(R.string.authority_fileprovider), file)
        }.getOrNull()
        if (uri == null) {
            file.delete()
        } else {
            pendingCaptureUri = uri
            pendingCaptureFile = file
            cameraLauncher.launch(uri)
        }
    }
    var exportPassId by remember { mutableStateOf<String?>(null) }
    var exportPart by remember { mutableStateOf<PassPart>(PassPart.Whole) }
    val exportPassLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ESPASS_MIME_TYPE),
    ) { uri ->
        val passId = exportPassId
        exportPassId = null
        if (uri != null && passId != null) viewModel.onAction(AppAction.Export(passId, uri, exportPart))
    }
    // The pass whose tickets the user selects before a share or a save.
    var partSheetPassId by rememberSaveable { mutableStateOf<String?>(null) }
    var partSheetSaves by rememberSaveable { mutableStateOf(false) }
    // The position of the only code that the sheet offers. It is null when the user selects the tickets.
    var partSheetCode by rememberSaveable { mutableStateOf<Int?>(null) }
    val exportArchiveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(backupMimeType),
    ) { uri ->
        if (uri != null) viewModel.onAction(AppAction.ExportArchive(uri))
    }
    val importArchiveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let { viewModel.onAction(AppAction.ImportArchive(it)) }
    }
    var imageExporting by remember { mutableStateOf(false) }
    fun runExport(
        returnToPass: Boolean,
        savedMessage: Int,
        failureMessage: Int = R.string.app_image_export_failed,
        write: suspend () -> Unit,
    ) {
        coroutineScope.launch {
            imageExporting = true
            try {
                resultOf { withContext(Dispatchers.IO) { write() } }
                    .onSuccess {
                        if (returnToPass) popBackStack()
                        snackbarHostState.showSnackbar(activity.getString(savedMessage))
                    }.onFailure { error ->
                        snackbarHostState.showSnackbar(activity.getString(failureMessage, error.message.orEmpty()))
                    }
            } finally {
                imageExporting = false
            }
        }
    }
    var pendingPdfExport by remember { mutableStateOf<Pair<String, PassExportRequest>?>(null) }
    val exportPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PassImageExporter.mimeType(PassExportFormat.PDF)),
    ) { uri ->
        val (passId, request) = pendingPdfExport ?: return@rememberLauncherForActivityResult
        pendingPdfExport = null
        if (uri != null) {
            runExport(returnToPass = true, R.string.app_pdf_saved) {
                val pass = viewModel.partPass(passId, request.parts.single())
                PassImageExporter.write(activity.contentResolver, uri, pass, request, exportLabels(activity, pass))
            }
        }
    }
    suspend fun savePng(pass: PassUiModel, part: PassPart, request: PassExportRequest) {
        val shown = viewModel.partPass(pass.id, part)
        PassImageExporter.writeToGallery(
            activity.contentResolver,
            exportedFileName(activity.partFileName(shown.description, part), PassExportFormat.PNG),
            shown,
            request,
            exportLabels(activity, shown),
        )
    }
    // Several files cannot ask for a place each, so their PDF files go to the downloads.
    suspend fun saveSeparate(pass: PassUiModel, request: PassExportRequest) = request.parts.forEach { part ->
        if (request.options.format == PassExportFormat.PNG) {
            savePng(pass, part, request)
        } else {
            val shown = viewModel.partPass(pass.id, part)
            val name = exportedFileName(activity.partFileName(shown.description, part), PassExportFormat.PDF)
            activity.contentResolver.createDownload(name, PassImageExporter.mimeType(PassExportFormat.PDF)) { uri ->
                PassImageExporter.write(activity.contentResolver, uri, shown, request, exportLabels(activity, shown))
            }
        }
    }
    // A PNG goes to the gallery. A PDF is a document, so the user picks its place.
    fun saveExport(pass: PassUiModel, request: PassExportRequest, returnToPass: Boolean) {
        val part = request.parts.singleOrNull()
        if (part == null) {
            val png = request.options.format == PassExportFormat.PNG
            val message = if (png) R.string.app_image_saved_to_gallery else R.string.app_files_saved_to_downloads
            runExport(returnToPass, message) { saveSeparate(pass, request) }
        } else if (request.options.format == PassExportFormat.PNG) {
            runExport(returnToPass, R.string.app_image_saved_to_gallery) { savePng(pass, part, request) }
        } else {
            pendingPdfExport = pass.id to request
            val name = activity.partFileName(pass.description, part, pass.codeSnapshots())
            exportPdfLauncher.launch(exportedFileName(name, PassExportFormat.PDF))
        }
    }
    fun savePassFiles(pass: PassUiModel, parts: List<PassPart>) {
        val part = parts.singleOrNull()
        if (part != null) {
            exportPassId = pass.id
            exportPart = part
            exportPassLauncher.launch(exportFileName(activity.partFileName(pass.description, part, pass.codeSnapshots())))
            return
        }
        runExport(returnToPass = false, R.string.app_files_saved_to_downloads, R.string.app_export_failed) {
            parts.forEach { item ->
                val name = exportFileName(activity.partFileName(pass.description, item, pass.codeSnapshots()))
                activity.contentResolver.createDownload(name, ESPASS_MIME_TYPE) { uri ->
                    viewModel.exportPart(pass.id, uri, item)
                }
            }
        }
    }
    fun givePassFile(passId: String, saves: Boolean) {
        val pass = state.passes.firstOrNull { it.id == passId }
        if (pass?.offersParts == true) {
            partSheetPassId = passId
            partSheetSaves = saves
            partSheetCode = null
        } else if (saves) {
            exportPassId = passId
            exportPart = PassPart.Whole
            exportPassLauncher.launch(exportFileName(pass?.description))
        } else {
            viewModel.onAction(AppAction.SharePass(passId))
        }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted && reminderNotificationsAvailable(context)) {
            viewModel.onAction(AppAction.SetRemindersEnabled(true))
        } else {
            viewModel.onAction(AppAction.SetRemindersEnabled(false))
        }
    }
    var pendingCalendarPassId by remember { mutableStateOf<String?>(null) }
    // Reading the calendar lets the pass screen show that the event is already there. The event is added either way.
    val calendarReadPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        pendingCalendarPassId?.let { viewModel.onAction(AppAction.AddToCalendar(it)) }
        pendingCalendarPassId = null
    }
    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        val granted = permissions[Manifest.permission.READ_CALENDAR] == true &&
            permissions[Manifest.permission.WRITE_CALENDAR] == true
        viewModel.onAction(AppAction.SetOfferCalendarAfterImport(granted))
        if (!granted) coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(activity.getString(R.string.app_calendar_permission_required))
        }
    }

    // The dialog closes on a refusal, so the message is visible.
    val calendarWritePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.onAction(AppAction.UpdateCalendarEvent)
        } else {
            viewModel.onAction(AppAction.KeepCalendarEvent)
            coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(activity.getString(R.string.app_calendar_update_permission_required))
            }
        }
    }

    fun requestDelete(passId: String) {
        val trashEnabled = state.settings.trashEnabled
        viewModel.onAction(AppAction.SetPassPendingDeletion(passId, true))
        // Trash is a reversible move, so it happens now; only a permanent delete waits for the undo window.
        if (trashEnabled) viewModel.onAction(AppAction.TrashPass(passId))
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val timeout = launch {
                delay(5_000)
                snackbarHostState.currentSnackbarData?.dismiss()
            }
            val result = snackbarHostState.showSnackbar(
                            message = activity.getString(
                                if (trashEnabled) R.string.app_pass_moved_to_trash else R.string.app_pass_deleted,
                            ),
                            actionLabel = activity.getString(R.string.home_undo),
                withDismissAction = false,
                duration = SnackbarDuration.Indefinite,
            )
            timeout.cancel()
            val undone = result == SnackbarResult.ActionPerformed
            when {
                trashEnabled -> if (undone) viewModel.onAction(AppAction.RestoreFromTrash(passId))
                undone -> viewModel.onAction(AppAction.SetPassPendingDeletion(passId, false))
                else -> viewModel.onAction(AppAction.DeletePass(passId))
            }
        }
    }

    fun openPass(passId: String, showCode: Boolean = false, replaceCurrent: Boolean = false) {
        val pass = state.passes.firstOrNull { it.id == passId } ?: return
        fun navigate() {
            if (showCode) expandedCodePassId = passId
            if (replaceCurrent) popBackStack()
            backStack.add(AppDestination.PassDetail(passId))
        }
        if (!requiresProtection(pass) || protectedPassesRevealed) {
            navigate()
        } else if (!passAuthenticator.canAuthenticate()) {
            coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(activity.getString(R.string.app_set_screen_lock_before_opening_protected_passes))
            }
        } else {
            passAuthenticator.authenticate { authenticated ->
                if (authenticated) {
                    authenticatedPassIds = authenticatedPassIds + passId
                    navigate()
                }
            }
        }
    }

    fun setProtectedWithAuthentication(passId: String, protect: Boolean) {
        if (!passAuthenticator.canAuthenticate()) {
            coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(activity.getString(R.string.app_set_screen_lock_before_protecting_passes))
            }
            return
        }
        passAuthenticator.authenticate { authenticated ->
            if (authenticated) {
                authenticatedPassIds = if (protect) {
                    authenticatedPassIds + passId
                } else {
                    authenticatedPassIds - passId
                }
                viewModel.onAction(AppAction.SetPassProtected(passId, protect))
            }
        }
    }

    // A finished import shows its passes: one pass opens, several scroll into view on the home list. The import can
    // come from another app while any screen is open, so the home list becomes the base of the back stack.
    LaunchedEffect(state.importFocus, state.passes) {
        val ids = state.importFocus?.passIds ?: return@LaunchedEffect
        // The pass list can update after the import result; the effect runs again when it does.
        if (ids.none { id -> state.passes.any { it.id == id } }) return@LaunchedEffect
        while (backStack.size > 1) backStack.removeLastOrNull()
        if (ids.size == 1) {
            openPass(ids.single())
            viewModel.onAction(AppAction.ConsumeImportFocus)
        }
    }

    fun handleHomeAction(action: HomeAction) {
        when (action) {
            is HomeAction.OpenPass -> openPass(action.id)
            HomeAction.ImportFocusShown -> viewModel.onAction(AppAction.ConsumeImportFocus)
            HomeAction.UnlockProtectedPasses -> {
                if (!passAuthenticator.canAuthenticate()) {
                    coroutineScope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(activity.getString(R.string.app_set_screen_lock_before_opening_protected_passes))
                    }
                } else {
                    passAuthenticator.authenticate { authenticated ->
                        if (authenticated) {
                            protectedSectionUnlocked = true
                            viewModel.onAction(AppAction.SelectCategory(PROTECTED_PASSES_CATEGORY_ID))
                        }
                    }
                }
            }
            is HomeAction.ToggleFavorite -> {
                val pass = state.passes.firstOrNull { it.id == action.id } ?: return
                viewModel.onAction(AppAction.SetPassPinned(action.id, !pass.isPinned))
            }
            is HomeAction.ToggleProtected -> {
                val pass = state.passes.firstOrNull { it.id == action.id } ?: return
                setProtectedWithAuthentication(action.id, !pass.isProtected)
            }
            is HomeAction.SelectCategory -> viewModel.onAction(AppAction.SelectCategory(action.categoryId))
            is HomeAction.SetTagPinned -> viewModel.onAction(AppAction.SetTagPinned(action.id, action.pinned))
            is HomeAction.RecordUse -> viewModel.onAction(AppAction.RecordPassUse(action.id))
            is HomeAction.SetSortOrder -> viewModel.onAction(AppAction.SetSortOrder(action.order))
            is HomeAction.ReorderPass -> viewModel.onAction(AppAction.ReorderPass(action.orderedVisibleIds))
            is HomeAction.Archive -> {
                viewModel.onAction(AppAction.SetPassArchived(action.id, true, announce = false))
            }
            is HomeAction.Restore -> {
                viewModel.onAction(AppAction.SetPassArchived(action.id, false, announce = false))
            }
            is HomeAction.Delete -> {
                requestDelete(action.id)
            }
            is HomeAction.RestoreFromTrash -> viewModel.onAction(AppAction.RestoreFromTrash(action.id))
            is HomeAction.DeleteForever -> viewModel.onAction(AppAction.DeleteForever(action.id))
            is HomeAction.SetTrashEnabled -> viewModel.onAction(AppAction.SetTrashEnabled(action.value))
            HomeAction.EmptyTrash -> viewModel.onAction(AppAction.EmptyTrash)
            is HomeAction.Undo -> viewModel.onAction(action.operation.toAppAction().copy(announce = false))
            HomeAction.ImportPass -> showImportSourceSheet = true
            HomeAction.OpenSettings -> backStack.add(AppDestination.Settings)
            HomeAction.OpenPassViewSettings -> backStack.add(AppDestination.PassDetailLayoutSettings)
            HomeAction.OpenHomeCardSettings -> backStack.add(AppDestination.HomeCardLayoutSettings)
            HomeAction.OpenTimeline -> backStack.add(AppDestination.Timeline)
            is HomeAction.OpenUrl -> viewModel.onAction(AppAction.OpenUrl(action.url))
        }
    }

    fun handlePassDetailAction(passId: String, action: PassDetailAction) {
        when (action) {
            PassDetailAction.Back -> popBackStack()
            PassDetailAction.Edit -> backStack.add(AppDestination.EditPass(passId))
            is PassDetailAction.EditDate -> backStack.add(AppDestination.EditPass(passId, action.field))
            PassDetailAction.Share -> givePassFile(passId, saves = false)
            is PassDetailAction.ShareCode -> {
                partSheetPassId = passId
                partSheetSaves = false
                partSheetCode = action.index
            }
            PassDetailAction.Export -> givePassFile(passId, saves = true)
            PassDetailAction.OpenImageExport -> backStack.add(AppDestination.ExportImage(passId))
            PassDetailAction.AddToCalendar -> {
                if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
                    viewModel.onAction(AppAction.AddToCalendar(passId))
                } else {
                    pendingCalendarPassId = passId
                    calendarReadPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                }
            }
            PassDetailAction.OpenReminderSettings -> {
                scrollSettingsToNotifications = true
                backStack.add(AppDestination.Settings)
            }
            PassDetailAction.OpenPassViewSettings -> backStack.add(AppDestination.PassDetailLayoutSettings)
            PassDetailAction.OpenPassCustomization -> {
                val pass = state.passes.firstOrNull { it.id == passId }
                val artworkKinds = pass?.artwork.orEmpty().map { it.kind }
                // Imported documents only carry one image at two sizes; nothing to choose.
                backStack.add(
                    if (pass?.isDocumentPass == true) {
                        AppDestination.PassDetailLayoutSettings
                    } else {
                        passCustomizationDestination(passId, artworkKinds)
                    },
                )
            }
            PassDetailAction.OpenTagSettings -> backStack.add(AppDestination.CategorySettings)
            is PassDetailAction.ConfigureReminder -> {
                val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    activity.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
                if (!action.exactAtEvent || exactAllowed) {
                    viewModel.onAction(
                        AppAction.ConfigurePassReminder(
                            passId,
                            action.enabled,
                            action.leadMinutes,
                            action.exactAtEvent,
                        ),
                    )
                } else {
                    activity.startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            "package:${activity.packageName}".toUri(),
                        ),
                    )
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(activity.getString(R.string.app_allow_exact_alarms_then_select_again))
                    }
                }
            }
            is PassDetailAction.SetReminderActions -> viewModel.onAction(
                AppAction.SetPassReminderActions(passId, action.actions),
            )
            is PassDetailAction.OpenLocation -> viewModel.onAction(AppAction.OpenLocation(passId, action.index))
            is PassDetailAction.MoveToCategory -> viewModel.onAction(
                AppAction.MovePass(passId, action.categoryId),
            )
            is PassDetailAction.SetTags -> viewModel.onAction(AppAction.SetPassTags(passId, action.tagIds))
            is PassDetailAction.SetNotes -> viewModel.onAction(AppAction.SetPassNotes(passId, action.text))
            is PassDetailAction.SetShowCodeHighlights -> viewModel.onAction(AppAction.SetShowCodeHighlights(action.value))
            PassDetailAction.RecordUse -> viewModel.onAction(AppAction.RecordPassUse(passId))
            PassDetailAction.Duplicate -> viewModel.onAction(AppAction.DuplicatePass(passId))
            is PassDetailAction.SetProtected -> setProtectedWithAuthentication(passId, action.isProtected)
            is PassDetailAction.SetArchived -> viewModel.onAction(
                AppAction.SetPassArchived(passId, action.isArchived, announce = false),
            )
            PassDetailAction.Delete -> {
                requestDelete(passId)
                popBackStack()
            }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(it)
            viewModel.onAction(AppAction.ClearMessage)
        }
    }
    LaunchedEffect(requestedPass, state.passes) {
        val request = requestedPass ?: return@LaunchedEffect
        if (state.passes.any { it.id == request.passId }) {
            deepLinkRequest.value = null
            openPass(request.passId, request.showCode)
        }
    }
    LaunchedEffect(state.settings.remindersEnabled) {
        if (state.settings.remindersEnabled) {
            val needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    activity,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            val remindersUnavailable = !reminderNotificationsAvailable(activity)
            if (needsNotificationPermission || remindersUnavailable) {
                viewModel.onAction(AppAction.SetRemindersEnabled(false))
            }
        }
    }
    LaunchedEffect(state.settings.offerCalendarAfterImport) {
        if (
            state.settings.offerCalendarAfterImport &&
            (
                ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_CALENDAR) !=
                    PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_CALENDAR) !=
                    PackageManager.PERMISSION_GRANTED
                )
        ) {
            viewModel.onAction(AppAction.SetOfferCalendarAfterImport(false))
        }
    }

    PassTheme(
        displayedThemeMode,
        displayedAmoled,
        displayedDynamicColors,
        displayedAccentColor,
        displayedColorStyle,
    ) {
        if (showCalendarPermissionWarning) {
            AlertDialog(
                onDismissRequest = { showCalendarPermissionWarning = false },
                title = { Text(stringResource(R.string.app_add_events_automatically)) },
                text = {
                            Text(
                                stringResource(R.string.app_calendar_auto_add_message),
                            )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showCalendarPermissionWarning = false
                            val permissions = arrayOf(
                                Manifest.permission.READ_CALENDAR,
                                Manifest.permission.WRITE_CALENDAR,
                            )
                            if (permissions.all {
                                    ContextCompat.checkSelfPermission(activity, it) ==
                                        PackageManager.PERMISSION_GRANTED
                                }
                            ) {
                                viewModel.onAction(AppAction.SetOfferCalendarAfterImport(true))
                            } else {
                                calendarPermissionLauncher.launch(permissions)
                            }
                        },
                    ) { Text(stringResource(R.string.app_allow)) }
                },
                dismissButton = {
                    TextButton(onClick = { showCalendarPermissionWarning = false }) { Text(stringResource(R.string.pass_detail_cancel)) }
                },
            )
        }
        // A locked app keeps the question until the unlock.
        state.pendingCalendarUpdate?.takeUnless { appLocked }?.let { pending ->
            CalendarUpdateDialog(
                update = pending,
                onUpdate = {
                    if (ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_CALENDAR) ==
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        viewModel.onAction(AppAction.UpdateCalendarEvent)
                    } else {
                        calendarWritePermissionLauncher.launch(Manifest.permission.WRITE_CALENDAR)
                    }
                },
                onKeep = { viewModel.onAction(AppAction.KeepCalendarEvent) },
            )
        }
        Surface {
            Box(Modifier.fillMaxSize()) {
            if (appLocked) {
                Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(Icons.Default.Lock, null)
                    Text(stringResource(R.string.protected_pass_message, stringResource(R.string.app_name)))
                    Button(onClick = ::requestAppUnlock) { Text(stringResource(R.string.app_unlock)) }
                }
            } else {
            AppNavDisplay(
                AppNavigationDependencies(
                    state = state,
                    viewModel = viewModel,
                    activity = activity,
                    backStack = backStack,
                    onBack = { popBackStack() },
                    onOpenPass = { passId, replaceCurrent -> openPass(passId, replaceCurrent = replaceCurrent) },
                    onHomeAction = ::handleHomeAction,
                    onPassDetailAction = ::handlePassDetailAction,
                    protectedPassIds = protectionSourcePasses.filter(::requiresProtection).mapTo(mutableSetOf(), PassUiModel::id),
                    protectedPassesUnlocked = protectedPassesRevealed,
                    authenticatedPassIds = authenticatedPassIds,
                    passAuthenticator = passAuthenticator,
                    onPassAuthenticated = { passId -> authenticatedPassIds = authenticatedPassIds + passId },
                    onResetProtectedState = {
                        appUnlocked = false
                        protectedSectionUnlocked = false
                        authenticatedPassIds = emptySet()
                    },
                    onExportImage = { pass, request -> saveExport(pass, request, returnToPass = true) },
                    imageExporting = imageExporting,
                    onExportArchive = { exportArchiveLauncher.launch(backupArchiveFileName()) },
                    onImportArchive = { importArchiveLauncher.launch(arrayOf(backupMimeType, "application/zip")) },
                    expandedCodePassId = expandedCodePassId,
                    onExpandedCodeShown = { expandedCodePassId = null },
                    onShowCalendarPermissionWarning = { showCalendarPermissionWarning = true },
                    onRequestNotificationPermission = {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    onOpenNotificationSettings = {
                        scrollSettingsToNotifications = true
                        backStack.add(AppDestination.Settings)
                    },
                    scrollSettingsToNotifications = scrollSettingsToNotifications,
                    onSettingsScrollConsumed = { scrollSettingsToNotifications = false },
                    coroutineScope = coroutineScope,
                    snackbarHostState = snackbarHostState,
                    homeListPosition = homeListPosition,
                ),
            )
            state.passes.firstOrNull { it.id == partSheetPassId }?.let { pass ->
                // The sheet survives a rotation and the unlock does not.
                if (requiresProtection(pass) && pass.id !in authenticatedPassIds && !protectedPassesRevealed) {
                    LaunchedEffect(pass.id) { partSheetPassId = null }
                } else {
                    PartSheet(
                        pass = pass,
                        saves = partSheetSaves,
                        code = partSheetCode,
                        codeScan = viewModel::codeScan,
                        onDismiss = { partSheetPassId = null },
                        onConfirm = { parts ->
                            partSheetPassId = null
                            if (partSheetSaves) savePassFiles(pass, parts) else viewModel.onAction(AppAction.SharePass(pass.id, parts))
                        },
                    )
                }
            }
            if (showImportSourceSheet) {
                ImportSourceSheet(
                    onDismiss = { showImportSourceSheet = false },
                    onPickPassFile = { importLauncher.launch(passFileImportMimeTypes.toTypedArray()) },
                    onPickPhoto = {
                        photoLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onPickPdf = { pdfLauncher.launch(arrayOf("application/pdf")) },
                    onTakePhoto = ::launchCamera,
                    onCreateManually = { backStack.add(AppDestination.CreatePass) },
                )
            }
            }
            if (state.isPreparingImport) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                ) {
                    LoadingIndicator()
                }
            }
            AppSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp),
            )
            }
        }
    }
}

@Composable
private fun CalendarUpdateDialog(update: PendingCalendarUpdate, onUpdate: () -> Unit, onKeep: () -> Unit) {
    // The same 24-hour pattern as the date fields of the editor.
    val format = DateTimeFormatter.ofPattern("EEE, d MMM yyyy · HH:mm")
    fun text(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(format)
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(stringResource(R.string.app_update_calendar_event_title)) },
        text = { Text(stringResource(R.string.app_update_calendar_event_message, text(update.beginTimeMillis), text(update.endTimeMillis))) },
        confirmButton = { TextButton(onClick = onUpdate) { Text(stringResource(R.string.app_update)) } },
        dismissButton = { TextButton(onClick = onKeep) { Text(stringResource(R.string.app_keep_as_is)) } },
    )
}

private fun exportedFileName(description: String?, format: PassExportFormat): String =
    "${exportBaseName(description)} ${org.threeten.bp.LocalDate.now()}.${PassImageExporter.extension(format)}"

private fun backupArchiveFileName(): String =
    "passtick-backup-${org.threeten.bp.LocalDate.now()}$backupFileExtension"

private fun exportFileName(description: String?): String = "${exportBaseName(description)}.espass"
