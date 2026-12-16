package xyz.lucifer11.neoread.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.lucifer11.neoread.AppContainer
import xyz.lucifer11.neoread.ui.ai.AiHubScreen
import xyz.lucifer11.neoread.ui.ai.AiViewModel
import xyz.lucifer11.neoread.ui.downloader.NetFetchScreen
import xyz.lucifer11.neoread.ui.downloader.NetFetchViewModel
import xyz.lucifer11.neoread.ui.library.LibraryScreen
import xyz.lucifer11.neoread.ui.library.LibraryViewModel
import xyz.lucifer11.neoread.ui.reader.ReaderScreen
import xyz.lucifer11.neoread.ui.reader.ReaderViewModel
import xyz.lucifer11.neoread.ui.settings.SettingsScreen
import xyz.lucifer11.neoread.ui.telemetry.HardwareMonitorScreen
import xyz.lucifer11.neoread.ui.telemetry.PixelHudTicker
import xyz.lucifer11.neoread.ui.theme.CrtIntensity
import xyz.lucifer11.neoread.ui.theme.CyberColors
import xyz.lucifer11.neoread.ui.theme.CyberHeadband
import xyz.lucifer11.neoread.ui.theme.GargantuaAmbientBackdrop
import xyz.lucifer11.neoread.ui.theme.LocalReaderPalette
import xyz.lucifer11.neoread.ui.theme.RetroCrtOverlay

enum class MainNavTab(val code: String, val label: String) {
    VAULT("0x01", "VAULT"),
    NETFETCH("0x02", "FETCH"),
    AI_TERM("0x03", "AI"),
    HW_MON("0x04", "HW_MON"),
    SYS_CFG("0x05", "CFG")
}

@Composable
fun NeoReadRootApp(
    container: AppContainer,
    libraryVm: LibraryViewModel,
    readerVm: ReaderViewModel,
    netFetchVm: NetFetchViewModel,
    aiVm: AiViewModel,
    externalOpenedDocId: String?,
    onExternalDocHandled: () -> Unit,
    onReaderStateChanged: (Boolean) -> Unit
) {
    val settings by container.settingsStore.settings.collectAsState()
    val hwSnapshot by container.hardwareMonitor.snapshot.collectAsState()
    val palette = LocalReaderPalette.current
    var activeTab by remember { mutableStateOf(MainNavTab.VAULT) }
    var openDocId by remember { mutableStateOf<String?>(null) }

    if (externalOpenedDocId != null && openDocId != externalOpenedDocId) {
        openDocId = externalOpenedDocId
        onExternalDocHandled()
    }

    onReaderStateChanged(openDocId != null)

    BackHandler(enabled = openDocId != null) {
        openDocId = null
        libraryVm.syncVaultAndOutline(force = false)
    }

    BackHandler(enabled = openDocId == null && activeTab != MainNavTab.VAULT) {
        activeTab = MainNavTab.VAULT
    }

    if (openDocId != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bg)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            ReaderScreen(
                documentId = openDocId!!,
                viewModel = readerVm,
                settingsStore = container.settingsStore,
                onBack = {
                    openDocId = null
                    libraryVm.syncVaultAndOutline(force = false)
                }
            )
            RetroCrtOverlay(
                enabled = settings.crtEffectEnabled,
                intensity = CrtIntensity.READER_SAFE
            )
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bg)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            GargantuaAmbientBackdrop(enabled = settings.gargantuaAmbientEnabled)

            Column(modifier = Modifier.fillMaxSize()) {
                CyberHeadband()
                PixelHudTicker(
                    hw = hwSnapshot,
                    onClick = { activeTab = MainNavTab.HW_MON }
                )
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeTab) {
                        MainNavTab.VAULT -> LibraryScreen(
                            viewModel = libraryVm,
                            onOpenDocument = { id -> openDocId = id },
                            onToggleNightMode = { container.settingsStore.toggleNightMode() }
                        )
                        MainNavTab.NETFETCH -> NetFetchScreen(
                            viewModel = netFetchVm,
                            onOpenDocument = { id -> openDocId = id }
                        )
                        MainNavTab.AI_TERM -> AiHubScreen(
                            viewModel = aiVm,
                            settingsStore = container.settingsStore
                        )
                        MainNavTab.HW_MON -> HardwareMonitorScreen(
                            monitor = container.hardwareMonitor,
                            booster = container.kernelBooster
                        )
                        MainNavTab.SYS_CFG -> SettingsScreen(
                            settingsStore = container.settingsStore,
                            translationService = container.translationService,
                            vaultPath = container.libraryRepository.vaultDir().absolutePath,
                            onJumpToAiTab = { activeTab = MainNavTab.AI_TERM }
                        )
                    }
                }

                // Bottom Cyberpunk Terminal Navigation Bar (matching lucifer11.xyz .main-menu)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.panel)
                        .border(1.dp, palette.border)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MainNavTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .background(if (selected) CyberColors.MenuActiveBg else palette.card)
                                .border(1.dp, if (selected) palette.accent else palette.border)
                                .clickable { activeTab = tab }
                                .padding(vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = tab.code,
                                color = if (selected) palette.accent else palette.muted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp
                            )
                            Text(
                                text = tab.label,
                                color = if (selected) CyberColors.Brand else palette.text,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
            RetroCrtOverlay(
                enabled = settings.crtEffectEnabled,
                intensity = CrtIntensity.CHROME
            )
        }
    }
}
