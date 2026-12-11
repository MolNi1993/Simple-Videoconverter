package app.vidconvert

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import app.vidconvert.core.FolderRef
import app.vidconvert.core.Lang
import app.vidconvert.core.Logx
import app.vidconvert.core.MediaRef
import app.vidconvert.core.SettingsStore
import app.vidconvert.core.Storage
import app.vidconvert.queue.ConvertService
import app.vidconvert.queue.QueueRepo
import app.vidconvert.ui.ConfirmDialog
import app.vidconvert.ui.ConvertScreen
import app.vidconvert.ui.EditorScreen
import app.vidconvert.ui.InfoScreen
import app.vidconvert.ui.LanguageSetupScreen
import app.vidconvert.ui.LogScreen
import app.vidconvert.ui.MainViewModel
import app.vidconvert.ui.ProgressPanel
import app.vidconvert.ui.QueueScreen
import app.vidconvert.ui.SettingsScreen
import app.vidconvert.ui.theme.AppTheme
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {

    private lateinit var vm: MainViewModel

    /** Protokolldatei, die über „Speichern unter …“ abgelegt werden soll. */
    private var logToSave: File? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        val refs = uris.mapNotNull { u ->
            runCatching {
                contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            toRef(u, null)
        }
        vm.addRefs(refs)
    }

    private val pickInputFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri ?: return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        val path = Storage.docUriToPath(
            DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        )
        val folder = if (Storage.hasAllFilesAccess() && path != null) FolderRef.PathFolder(File(path))
        else FolderRef.TreeFolder(uri, Storage.folderLabel(this, uri))
        vm.addFolder(folder)
    }

    private val pickOutputFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri ?: return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val path = Storage.docUriToPath(doc)
        val label = Storage.folderLabel(this, uri)
        if (Storage.hasAllFilesAccess() && path != null) {
            SettingsStore.update { it.copy(outputFolder = path, outputIsTree = false, outputLabel = path) }
        } else {
            SettingsStore.update { it.copy(outputFolder = uri.toString(), outputIsTree = true, outputLabel = label) }
        }
        Logx.i("UI", "Ausgabeordner gesetzt (${if (path != null) "Pfad" else "Dokumentbaum"})")
    }

    private val saveLogAs = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val src = logToSave
        logToSave = null
        if (uri == null || src == null) return@registerForActivityResult
        val ok = runCatching {
            Logx.flushBlocking(800)
            contentResolver.openOutputStream(uri, "w")!!.use { o -> src.inputStream().use { it.copyTo(o) } }
        }.isSuccess
        vm.notify(getString(if (ok) R.string.log_saved else R.string.log_save_failed))
    }

    private val askPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Logx.init(applicationContext)
        val firstPicker = Lang.needsFirstStartPicker(this)
        if (!firstPicker && savedInstanceState == null) requestBasePermissions()

        setContent {
            vm = viewModel()
            var showPicker by rememberSaveable { mutableStateOf(firstPicker) }
            AppTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    if (showPicker) {
                        LanguageSetupScreen(
                            current = Lang.code(this),
                            onSelect = { changeLanguage(it) },
                            onContinue = {
                                Lang.markChosen(this)
                                showPicker = false
                                requestBasePermissions()
                            }
                        )
                    } else {
                        AppScaffold(
                            vm = vm,
                            onPickFiles = { pickFiles.launch(arrayOf("video/*", "audio/*", "application/octet-stream")) },
                            onPickFolder = { pickInputFolder.launch(null) },
                            onPickOutput = { pickOutputFolder.launch(null) },
                            onChangeLanguage = { changeLanguage(it) },
                            onSaveLog = { f -> logToSave = f; saveLogAs.launch(f.name) },
                            onExit = { exitApp() }
                        )
                    }
                }
            }
            LaunchedEffect(Unit) { if (savedInstanceState == null) handleIntent(intent) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Sprache wechseln: speichern und die Oberfläche neu aufbauen (Eingaben bleiben im ViewModel). */
    private fun changeLanguage(code: String) {
        if (code == Lang.code(this)) return
        Lang.set(this, code)
        Logx.i("UI", "Sprache gewechselt: $code")
        recreate()
    }

    /** Beenden: laufende Arbeit abbrechen, Dienst und Benachrichtigungen entfernen, Prozess schließen. */
    private fun exitApp() {
        Logx.i("App", "Beenden durch den Nutzer")
        ConvertService.send(this, ConvertService.ACTION_STOP)
        runCatching { stopService(Intent(this, ConvertService::class.java)) }
        runCatching { NotificationManagerCompat.from(this).cancelAll() }
        runCatching { Storage.clearTemp(this) }
        Logx.flushBlocking(800)
        finishAndRemoveTask()
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 300)
    }

    private fun handleIntent(i: Intent?) {
        i ?: return
        val uris = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            )
            Intent.ACTION_SEND_MULTIPLE ->
                (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)) ?: emptyList()
            Intent.ACTION_VIEW -> listOfNotNull(i.data)
            else -> emptyList()
        }
        if (uris.isNotEmpty() && ::vm.isInitialized) {
            vm.addRefs(uris.mapNotNull { toRef(it, null) })
        }
    }

    private fun toRef(uri: Uri, tree: Uri?): MediaRef? {
        var name = "file"
        var size = 0L
        runCatching {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni) ?: name
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        }
        if (Storage.hasAllFilesAccess()) {
            Storage.docUriToPath(uri)?.let { return MediaRef.PathRef(File(it)) }
        }
        return MediaRef.SafRef(uri, name, size, tree)
    }

    private fun requestBasePermissions() {
        val want = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            want += Manifest.permission.POST_NOTIFICATIONS
            want += Manifest.permission.READ_MEDIA_VIDEO
            want += Manifest.permission.READ_MEDIA_AUDIO
        } else {
            want += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        runCatching { askPermissions.launch(want.toTypedArray()) }
    }
}

private enum class Tab(val labelRes: Int) {
    CONVERT(R.string.tab_convert), EDIT(R.string.tab_edit), QUEUE(R.string.tab_queue), SETTINGS(R.string.tab_settings)
}

private enum class Overlay(val titleRes: Int) { LOG(R.string.menu_log), INFO(R.string.menu_info) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppScaffold(
    vm: MainViewModel,
    onPickFiles: () -> Unit,
    onPickFolder: () -> Unit,
    onPickOutput: () -> Unit,
    onChangeLanguage: (String) -> Unit,
    onSaveLog: (File) -> Unit,
    onExit: () -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(Tab.CONVERT) }
    var overlay by rememberSaveable { mutableStateOf<Overlay?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    val running by QueueRepo.running.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        vm.notice.collect { scope.launch { snackbar.showSnackbar(it) } }
    }
    BackHandler(enabled = overlay != null) { overlay = null }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(overlay?.titleRes ?: tab.labelRes)) },
                navigationIcon = {
                    if (overlay != null) {
                        IconButton(onClick = { overlay = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                        }
                    }
                },
                actions = {
                    if (overlay == null) {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, stringResource(R.string.menu))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_log)) },
                                onClick = { overlay = Overlay.LOG; menuOpen = false }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_info)) },
                                onClick = { overlay = Overlay.INFO; menuOpen = false }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.RestartAlt, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.btn_reset), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { if (running) confirmExit = true else onExit() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.PowerSettingsNew, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.btn_exit), maxLines = 1)
                    }
                }
                if (overlay == null) {
                    NavigationBar {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                onClick = { tab = t },
                                icon = {
                                    Icon(
                                        when (t) {
                                            Tab.CONVERT -> Icons.Filled.SwapHoriz
                                            Tab.EDIT -> Icons.Filled.ContentCut
                                            Tab.QUEUE -> Icons.AutoMirrored.Filled.List
                                            Tab.SETTINGS -> Icons.Filled.Settings
                                        }, null
                                    )
                                },
                                label = {
                                    Text(stringResource(t.labelRes), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (overlay == null) ProgressPanel()
            Box(Modifier.weight(1f)) {
                when (overlay) {
                    Overlay.LOG -> LogScreen(onSaveAs = onSaveLog)
                    Overlay.INFO -> InfoScreen()
                    null -> when (tab) {
                        Tab.CONVERT -> ConvertScreen(vm, onPickFiles, onPickFolder, onPickOutput)
                        Tab.EDIT -> EditorScreen(vm)
                        Tab.QUEUE -> QueueScreen(vm)
                        Tab.SETTINGS -> SettingsScreen(vm, onPickOutput, onChangeLanguage)
                    }
                }
            }
        }
    }

    if (confirmReset) {
        ConfirmDialog(
            title = stringResource(R.string.reset_confirm_title),
            text = stringResource(R.string.reset_confirm_text),
            confirm = stringResource(R.string.btn_reset),
            onConfirm = { confirmReset = false; vm.resetAll() },
            onDismiss = { confirmReset = false }
        )
    }
    if (confirmExit) {
        ConfirmDialog(
            title = stringResource(R.string.exit_confirm_title),
            text = stringResource(R.string.exit_confirm_text),
            confirm = stringResource(R.string.btn_exit),
            onConfirm = { confirmExit = false; onExit() },
            onDismiss = { confirmExit = false }
        )
    }
}
