package xyz.lucifer11.neoread

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import xyz.lucifer11.neoread.ui.ai.AiViewModel
import xyz.lucifer11.neoread.ui.downloader.NetFetchViewModel
import xyz.lucifer11.neoread.ui.library.LibraryViewModel
import xyz.lucifer11.neoread.ui.navigation.NeoReadRootApp
import xyz.lucifer11.neoread.ui.reader.ReaderViewModel
import xyz.lucifer11.neoread.ui.theme.NeoReadCyberTheme

class MainActivity : ComponentActivity() {

    private lateinit var container: AppContainer
    private lateinit var libraryVm: LibraryViewModel
    private lateinit var readerVm: ReaderViewModel
    private lateinit var netFetchVm: NetFetchViewModel
    private lateinit var aiVm: AiViewModel

    private val externalOpenedDocId = mutableStateOf<String?>(null)
    private var isInReader: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0A080B")),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0A080B"))
        )

        container = (application as NeoReadApp).container
        libraryVm = LibraryViewModel(container.libraryRepository, container.settingsStore)
        readerVm = ReaderViewModel(
            appContext = applicationContext,
            libraryRepo = container.libraryRepository,
            aiRepo = container.aiRepository,
            settingsStore = container.settingsStore,
            translationService = container.translationService,
            aiClient = container.aiStreamingClient
        )
        netFetchVm = NetFetchViewModel(container.db, container.catalogClient, container.downloader)
        aiVm = AiViewModel(container.aiRepository, container.settingsStore, container.aiAuthManager, container.aiStreamingClient)

        // Automatically engage safe PID-scoped KernelSU process boost (nice -10, oom_adj -500, top-app, RT-IO)
        lifecycleScope.launch {
            container.kernelBooster.applyProcessKernelBoost()
        }

        handleIncomingIntent(intent)

        setContent {
            val settings by container.settingsStore.settings.collectAsState()
            NeoReadCyberTheme(themeId = settings.themeId) {
                NeoReadRootApp(
                    container = container,
                    libraryVm = libraryVm,
                    readerVm = readerVm,
                    netFetchVm = netFetchVm,
                    aiVm = aiVm,
                    externalOpenedDocId = externalOpenedDocId.value,
                    onExternalDocHandled = { externalOpenedDocId.value = null },
                    onReaderStateChanged = { inReader -> isInReader = inReader }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Auto-detect any updated README.md outline or newly pushed files in Vault on resume
        libraryVm.syncVaultAndOutline(force = false)
        container.hardwareMonitor.start(allowRoot = true)
    }

    override fun onPause() {
        super.onPause()
        container.hardwareMonitor.stop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isInReader && container.settingsStore.settings.value.volumeKeyPaging) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    readerVm.nextUnit()
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    readerVm.prevUnit()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val uri = intent.data ?: return
            libraryVm.importDocumentUri(uri) { doc ->
                externalOpenedDocId.value = doc.id
            }
        }
    }
}
