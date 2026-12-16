package xyz.lucifer11.neoread.ui.telemetry

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import xyz.lucifer11.neoread.system.HardwareTelemetryMonitor
import xyz.lucifer11.neoread.system.KernelPerformanceBooster
import xyz.lucifer11.neoread.ui.theme.CyberBrandTitle
import xyz.lucifer11.neoread.ui.theme.CyberButton
import xyz.lucifer11.neoread.ui.theme.CyberColors
import xyz.lucifer11.neoread.ui.theme.CyberPanelCard
import xyz.lucifer11.neoread.ui.theme.HexTagBadge
import xyz.lucifer11.neoread.ui.theme.LocalReaderPalette
import java.util.Locale

@Composable
fun HardwareMonitorScreen(
    monitor: HardwareTelemetryMonitor,
    booster: KernelPerformanceBooster
) {
    val hw by monitor.snapshot.collectAsState()
    val boost by booster.state.collectAsState()
    val palette = LocalReaderPalette.current
    val scope = rememberCoroutineScope()
    var showAllSensorRegistry by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.panel.copy(alpha = 0.92f))
                .border(1.dp, palette.border)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CyberBrandTitle(
                title = "HW_MON // 0xSYS",
                subtitle = "${hw.deviceModel} · ${hw.socModel} · ${if (hw.isRootGranted) "ROOT UID=0" else "USERLAND"}",
                modifier = Modifier.weight(1f)
            )
            CyberButton(
                text = if (hw.isRootGranted) "SU:UID=0" else "REQ SU",
                active = hw.isRootGranted,
                compact = true,
                onClick = {
                    monitor.requestRootRefresh()
                    scope.launch { booster.applyProcessKernelBoost() }
                }
            )
        }

        // 0x00 // KERNELSU PERFORMANCE TUNER & ROOT POSTURE
        CyberPanelCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelSpriteIcon(PixelIconType.ROOT, tint = CyberColors.Red)
                    Text("0x00 // KERNELSU ROOT & PERFORMANCE TUNER", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HexTagBadge(
                        text = if (hw.isRootGranted) "ROOT: GRANTED [uid=0]" else "ROOT: FALLBACK",
                        accent = if (hw.isRootGranted) CyberColors.Success else CyberColors.Warning
                    )
                    HexTagBadge(text = "SELINUX: ${hw.selinuxMode}", accent = CyberColors.Info)
                    if (boost.processBoostActive) {
                        HexTagBadge(text = "NICE:${boost.niceValue} OOM:${boost.oomScoreAdj}", accent = CyberColors.RedLight)
                    }
                }
                PixelKvLine("DEVICE / SOC", "${hw.deviceModel} // ${hw.socModel} (${hw.hardwareBoard})")
                PixelKvLine("OS / KERNEL", "${hw.androidVersion} · ${hw.kernelVersion}")
                PixelKvLine(
                    "UPTIME${if (hw.loadAvg.isNotBlank()) " / LOAD" else ""}",
                    if (hw.loadAvg.isNotBlank()) "${formatUptime(hw.uptimeSeconds)}  |  LOAD: ${hw.loadAvg}" else formatUptime(hw.uptimeSeconds)
                )
                PixelKvLine(
                    "PID ${boost.pid} KERNEL STATE",
                    "nice=${boost.niceValue} · oom_adj=${boost.oomScoreAdj} · cpuset=${boost.cpusetGroup} · readahead=${boost.readAheadKb}KB · AOT=${boost.aotStatus}"
                )
                if (boost.lastActionLog.isNotBlank()) {
                    Text(
                        text = ">> ${boost.lastActionLog}",
                        color = CyberColors.Success,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton(
                        text = if (boost.processBoostActive) "进程加速:ON" else "内核进程加速",
                        active = boost.processBoostActive,
                        compact = true,
                        onClick = { scope.launch { booster.applyProcessKernelBoost() } },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = if (boost.turboSocBoostActive) "TURBO:ON" else "SoC+I/O TURBO",
                        active = boost.turboSocBoostActive,
                        compact = true,
                        onClick = { scope.launch { booster.setTurboSocBoost(!boost.turboSocBoostActive) } },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton(
                        text = "ART AOT 全量原生编译",
                        compact = true,
                        onClick = { scope.launch { booster.runArtAotSpeedCompile() } },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = "内存碎片整理",
                        compact = true,
                        onClick = { scope.launch { booster.triggerMemoryCompaction() } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 0x01 // CPU MATRIX & PER-CORE FREQ EQUALIZER
        CyberPanelCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelSpriteIcon(PixelIconType.CPU, tint = CyberColors.Info)
                    Text(
                        text = String.format(Locale.US, "0x01 // CPU LOAD: %4.1f%% (%d CORES)", hw.cpuUsagePercent, hw.cpuCores.size),
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                PixelSparkline(values = hw.cpuHistory, minVal = 0f, maxVal = 100f, lineColor = CyberColors.Info)

                hw.cpuCores.forEach { core ->
                    val clusterTag = when {
                        core.maxMhz >= 2500 -> "BIG"
                        core.maxMhz >= 2000 -> "MID"
                        else -> "LIT"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "C${core.coreIndex}[$clusterTag]",
                            color = palette.muted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            modifier = Modifier.width(54.dp)
                        )
                        PixelMeterBar(
                            fraction = core.ratio,
                            segments = 14,
                            useThermalRamp = true,
                            height = 8.dp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = String.format(Locale.US, "%4d/%4dM", core.curMhz, core.maxMhz),
                            color = palette.text,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            modifier = Modifier.width(74.dp)
                        )
                    }
                }
            }
        }

        // 0x02 // MEMORY, ZRAM, GPU & APP ZERO-OOM HEAP
        CyberPanelCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelSpriteIcon(PixelIconType.RAM, tint = CyberColors.NumberLiteral)
                    Text(
                        text = String.format(
                            Locale.US,
                            "0x02 // RAM: %.2f / %.2f GB (%d%%)",
                            hw.ramUsedMb / 1024f,
                            hw.ramTotalMb / 1024f,
                            (hw.ramUsageRatio * 100).toInt()
                        ),
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                PixelMeterBar(
                    fraction = hw.ramUsageRatio,
                    segments = 20,
                    activeColor = CyberColors.Red,
                    warnColor = CyberColors.NumberLiteral,
                    lowColor = CyberColors.Info,
                    useThermalRamp = true,
                    height = 11.dp
                )
                PixelSparkline(values = hw.ramHistory, minVal = 0f, maxVal = 100f, lineColor = CyberColors.NumberLiteral, height = 36.dp)
                PixelKvLine("CACHED / ZRAM", "Cache ${hw.ramCachedMb} MB  |  Swap ${hw.swapUsedMb}/${hw.swapTotalMb} MB")
                PixelKvLine(
                    "APP HEAP (ZERO-OOM)",
                    String.format(Locale.US, "JVM %.1f MB  |  Native %.1f MB", hw.appJvmHeapMb, hw.appNativeHeapMb)
                )
                HorizontalDivider(color = palette.border)
                PixelKvLine(
                    "GPU ENGINE",
                    "${hw.gpuInfo}  |  ${hw.gpuCurMhz}/${hw.gpuMaxMhz} MHz (${hw.gpuGovernor.ifBlank { "dvfs" }})"
                )
                if (hw.gpuMemMb > 0f) {
                    PixelKvLine("GPU DMA-BUF MEM", String.format(Locale.US, "%.1f MB", hw.gpuMemMb))
                }
            }
        }

        // 0x03 // THERMAL ARRAY (°C)
        CyberPanelCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelSpriteIcon(PixelIconType.THERM, tint = CyberColors.Red)
                    Text(
                        text = String.format(Locale.US, "0x03 // THERMAL ZONES (PEAK %.1f°C)", hw.peakTempC),
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                PixelSparkline(values = hw.tempHistory, minVal = 20f, maxVal = 80f, lineColor = CyberColors.Red, height = 38.dp)

                hw.thermalZones.take(12).forEach { z ->
                    val frac = ((z.tempC - 15f) / 65f).coerceIn(0f, 1f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = z.name.take(14).uppercase(Locale.US),
                            color = palette.muted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(96.dp)
                        )
                        PixelMeterBar(
                            fraction = frac,
                            segments = 12,
                            useThermalRamp = true,
                            height = 8.dp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = String.format(Locale.US, "%4.1f°C", z.tempC),
                            color = if (z.tempC >= 48f) CyberColors.Red else palette.text,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            modifier = Modifier.width(46.dp)
                        )
                    }
                }
            }
        }

        // 0x04 // POWER, BATTERY, STORAGE & NETWORK
        CyberPanelCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelSpriteIcon(PixelIconType.BATTERY, tint = CyberColors.Success)
                    Text(
                        text = "0x04 // POWER · STORAGE · NET I/O",
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                PixelMeterBar(
                    fraction = hw.batteryPercent / 100f,
                    segments = 20,
                    activeColor = if (hw.batteryPercent < 20) CyberColors.Red else CyberColors.Success,
                    height = 10.dp
                )
                PixelKvLine(
                    "BATTERY",
                    String.format(
                        Locale.US,
                        "%d%% [%s] · %.3fV · %.0fmA · %.2fW · %.1f°C",
                        hw.batteryPercent,
                        hw.batteryStatus,
                        hw.batteryVoltageV,
                        hw.batteryCurrentMa,
                        hw.batteryPowerW,
                        hw.batteryTempC
                    )
                )
                if (hw.batteryCycleCount >= 0) {
                    PixelKvLine("CYCLE COUNT", "${hw.batteryCycleCount} cycles")
                }
                HorizontalDivider(color = palette.border)
                val storageRatio = if (hw.storageTotalGb > 0f) (hw.storageUsedGb / hw.storageTotalGb).coerceIn(0f, 1f) else 0f
                PixelMeterBar(fraction = storageRatio, segments = 20, activeColor = CyberColors.Warning, height = 8.dp)
                PixelKvLine(
                    "STORAGE (/data)",
                    String.format(Locale.US, "USED %.1f GB / TOTAL %.1f GB (FREE %.1f GB)", hw.storageUsedGb, hw.storageTotalGb, hw.storageFreeGb)
                )
                PixelKvLine(
                    "NETWORK [${hw.netType}]",
                    String.format(Locale.US, "RX %6.1f KB/s  |  TX %6.1f KB/s", hw.netRxKbps, hw.netTxKbps)
                )
            }
        }

        // 0x05 // LIVE HARDWARE SENSORS
        CyberPanelCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelSpriteIcon(PixelIconType.SENSOR, tint = CyberColors.Warning)
                    Text(
                        text = "0x05 // LIVE SENSORS (${hw.allHardwareSensors.size} HW DETECTED)",
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = if (showAllSensorRegistry) "收起列表" else "全传感器",
                        compact = true,
                        onClick = { showAllSensorRegistry = !showAllSensorRegistry }
                    )
                }

                hw.liveSensors.forEach { s ->
                    val formatted = s.values.joinToString("  ") { String.format(Locale.US, "%+6.2f", it) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.codeBg)
                            .border(1.dp, palette.border)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = s.label,
                            color = CyberColors.Warning,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            modifier = Modifier.width(102.dp)
                        )
                        Text(
                            text = "$formatted ${s.unit}",
                            color = palette.text,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (showAllSensorRegistry) {
                    Spacer(Modifier.height(4.dp))
                    HorizontalDivider(color = palette.border)
                    Text(
                        text = "HARDWARE SENSOR REGISTRY (${hw.allHardwareSensors.size}):",
                        color = palette.muted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                    hw.allHardwareSensors.forEach { info ->
                        Text(
                            text = "[${info.typeName}] ${info.name} (${info.vendor} · ${String.format(Locale.US, "%.2f", info.powerMa)}mA)",
                            color = palette.muted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PixelKvLine(key: String, value: String) {
    val palette = LocalReaderPalette.current
    Column {
        Text(text = key, color = palette.muted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
        Text(text = value, color = palette.text, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
    }
}

private fun formatUptime(sec: Long): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return String.format(Locale.US, "%02dh:%02dm:%02ds", h, m, s)
}
