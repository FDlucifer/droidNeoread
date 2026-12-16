package xyz.lucifer11.neoread

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import xyz.lucifer11.neoread.data.db.NeoReadDatabase
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import xyz.lucifer11.neoread.data.repository.AiRepository
import xyz.lucifer11.neoread.data.repository.LibraryRepository
import xyz.lucifer11.neoread.network.AiStreamingClient
import xyz.lucifer11.neoread.network.BookCatalogClient
import xyz.lucifer11.neoread.network.NativeAiAuthManager
import xyz.lucifer11.neoread.network.StreamingDownloader
import xyz.lucifer11.neoread.network.TranslationService
import xyz.lucifer11.neoread.system.HardwareTelemetryMonitor
import xyz.lucifer11.neoread.system.KernelPerformanceBooster

class AppContainer(app: Application) {
    val db = NeoReadDatabase(app)
    val settingsStore = SettingsStore(app)
    val libraryRepository = LibraryRepository(app, db)
    val aiRepository = AiRepository(db)
    val aiAuthManager = NativeAiAuthManager(settingsStore)
    val aiStreamingClient = AiStreamingClient(settingsStore, aiAuthManager)
    val translationService = TranslationService(db, settingsStore, aiStreamingClient)
    val catalogClient = BookCatalogClient(settingsStore)
    val downloader = StreamingDownloader(settingsStore, libraryRepository)
    val hardwareMonitor = HardwareTelemetryMonitor(app)
    val kernelBooster = KernelPerformanceBooster(app.packageName)
}

class NeoReadApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        runCatching { PDFBoxResourceLoader.init(applicationContext) }
        container = AppContainer(this)
    }
}
