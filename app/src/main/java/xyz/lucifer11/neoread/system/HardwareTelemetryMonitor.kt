package xyz.lucifer11.neoread.system

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.os.StatFs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class CpuCoreFreq(
    val coreIndex: Int,
    val curMhz: Int,
    val maxMhz: Int
) {
    val ratio: Float get() = if (maxMhz > 0) (curMhz.toFloat() / maxMhz.toFloat()).coerceIn(0f, 1f) else 0f
}

data class ThermalReading(
    val name: String,
    val tempC: Float
)

data class SensorLiveReading(
    val key: String,
    val label: String,
    val values: List<Float>,
    val unit: String
)

data class DiscoveredSensorInfo(
    val name: String,
    val typeName: String,
    val vendor: String,
    val powerMa: Float
)

data class HardwareSnapshot(
    val timestampMs: Long = System.currentTimeMillis(),
    val isRootGranted: Boolean = false,
    val selinuxMode: String = "UNKNOWN",
    val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}",
    val hardwareBoard: String = Build.HARDWARE,
    val socModel: String = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE,
    val androidVersion: String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
    val kernelVersion: String = System.getProperty("os.version").orEmpty(),
    val uptimeSeconds: Long = 0L,
    val loadAvg: String = "0.00 0.00 0.00",
    // CPU
    val cpuUsagePercent: Float = 0f,
    val cpuCores: List<CpuCoreFreq> = emptyList(),
    // GPU
    val gpuInfo: String = "N/A",
    val gpuCurMhz: Int = 0,
    val gpuMaxMhz: Int = 0,
    val gpuGovernor: String = "",
    val gpuMemMb: Float = 0f,
    // Memory
    val ramTotalMb: Long = 0L,
    val ramUsedMb: Long = 0L,
    val ramCachedMb: Long = 0L,
    val swapTotalMb: Long = 0L,
    val swapUsedMb: Long = 0L,
    val appJvmHeapMb: Float = 0f,
    val appNativeHeapMb: Float = 0f,
    // Battery & Power
    val batteryPercent: Int = 0,
    val batteryStatus: String = "UNKNOWN",
    val batteryTempC: Float = 0f,
    val batteryVoltageV: Float = 0f,
    val batteryCurrentMa: Float = 0f,
    val batteryPowerW: Float = 0f,
    val batteryCycleCount: Int = -1,
    // Thermal
    val thermalZones: List<ThermalReading> = emptyList(),
    // Storage
    val storageUsedGb: Float = 0f,
    val storageTotalGb: Float = 0f,
    val storageFreeGb: Float = 0f,
    // Network
    val netType: String = "OFFLINE",
    val netRxKbps: Float = 0f,
    val netTxKbps: Float = 0f,
    // Sensors
    val liveSensors: List<SensorLiveReading> = emptyList(),
    val allHardwareSensors: List<DiscoveredSensorInfo> = emptyList(),
    // History rings for retro pixel oscilloscopes (last 28 samples)
    val cpuHistory: List<Float> = emptyList(),
    val ramHistory: List<Float> = emptyList(),
    val tempHistory: List<Float> = emptyList()
) {
    val peakTempC: Float
        get() = thermalZones.maxOfOrNull { it.tempC } ?: batteryTempC

    val ramUsageRatio: Float
        get() = if (ramTotalMb > 0L) (ramUsedMb.toFloat() / ramTotalMb.toFloat()).coerceIn(0f, 1f) else 0f

    val ambientLux: Float?
        get() = liveSensors.firstOrNull { it.key == "LIGHT" }?.values?.firstOrNull()
}

/**
 * Low-level hardware & kernel telemetry collector supporting Root (`su`) batched sysfs reads
 * with automatic safe fallback to non-root Android APIs + live Android SensorManager streams.
 */
class HardwareTelemetryMonitor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val liveSensorMap = ConcurrentHashMap<String, SensorLiveReading>()

    private val _snapshot = MutableStateFlow(HardwareSnapshot())
    val snapshot: StateFlow<HardwareSnapshot> = _snapshot.asStateFlow()

    private var pollJob: Job? = null
    private var sensorsRegistered = false
    private var rootProbeAttempted = false
    private var rootAvailable = false
    private var nonRootProcStatAllowed: Boolean? = null
    private var nonRootLoadAvgAllowed: Boolean? = null
    private var nonRootThermalAllowed: Boolean? = null

    // Delta trackers for CPU & Network throughput
    private var prevCpuTotal = 0L
    private var prevCpuIdle = 0L
    private var prevRxBytes = -1L
    private var prevTxBytes = -1L
    private var prevNetTs = 0L

    private val cpuHist = ArrayDeque<Float>(32)
    private val ramHist = ArrayDeque<Float>(32)
    private val tempHist = ArrayDeque<Float>(32)

    private val discoveredSensors: List<DiscoveredSensorInfo> by lazy {
        sensorManager?.getSensorList(Sensor.TYPE_ALL).orEmpty().map { s ->
            DiscoveredSensorInfo(
                name = s.name,
                typeName = sensorTypeShortName(s.type, s.stringType),
                vendor = s.vendor,
                powerMa = s.power
            )
        }
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val (key, label, unit, count) = when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> Quad("ACCEL", "ACCEL (XYZ)", "m/s²", 3)
                Sensor.TYPE_GYROSCOPE -> Quad("GYRO", "GYRO (XYZ)", "rad/s", 3)
                Sensor.TYPE_MAGNETIC_FIELD -> Quad("MAG", "MAGNET (XYZ)", "μT", 3)
                Sensor.TYPE_LIGHT -> Quad("LIGHT", "AMBIENT LIGHT", "lux", 1)
                Sensor.TYPE_PRESSURE -> Quad("BARO", "BAROMETER", "hPa", 1)
                Sensor.TYPE_PROXIMITY -> Quad("PROX", "PROXIMITY", "cm", 1)
                Sensor.TYPE_GRAVITY -> Quad("GRAV", "GRAVITY (XYZ)", "m/s²", 3)
                Sensor.TYPE_STEP_COUNTER -> Quad("STEP", "STEP COUNTER", "steps", 1)
                Sensor.TYPE_AMBIENT_TEMPERATURE -> Quad("AMB_T", "AMBIENT TEMP", "°C", 1)
                else -> return
            }
            val vals = event.values.take(count).toList()
            liveSensorMap[key] = SensorLiveReading(key, label, vals, unit)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private data class Quad(val key: String, val label: String, val unit: String, val count: Int)

    fun start(allowRoot: Boolean = true) {
        registerSensors()
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                val next = collectSnapshot(allowRoot)
                _snapshot.value = next
                delay(1500L)
            }
        }
    }

    fun requestRootRefresh() {
        rootProbeAttempted = false
        scope.launch {
            _snapshot.value = collectSnapshot(allowRoot = true)
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        unregisterSensors()
    }

    private fun registerSensors() {
        if (sensorsRegistered || sensorManager == null) return
        val types = listOf(
            Sensor.TYPE_ACCELEROMETER,
            Sensor.TYPE_GYROSCOPE,
            Sensor.TYPE_MAGNETIC_FIELD,
            Sensor.TYPE_LIGHT,
            Sensor.TYPE_PRESSURE,
            Sensor.TYPE_PROXIMITY,
            Sensor.TYPE_GRAVITY,
            Sensor.TYPE_STEP_COUNTER,
            Sensor.TYPE_AMBIENT_TEMPERATURE
        )
        types.forEach { t ->
            sensorManager.getDefaultSensor(t)?.let { s ->
                sensorManager.registerListener(sensorListener, s, SensorManager.SENSOR_DELAY_UI)
            }
        }
        sensorsRegistered = true
    }

    private fun unregisterSensors() {
        if (!sensorsRegistered) return
        runCatching { sensorManager?.unregisterListener(sensorListener) }
        sensorsRegistered = false
    }

    private fun collectSnapshot(allowRoot: Boolean): HardwareSnapshot {
        val rootDump = if (allowRoot && (!rootProbeAttempted || rootAvailable)) {
            val out = runBatchedRootProbe()
            rootProbeAttempted = true
            rootAvailable = out != null
            out
        } else null

        // 1. Per-core frequencies first (readable even without root on Android 16!)
        val cores = rootDump?.cpuCores?.takeIf { it.isNotEmpty() } ?: readCpuFreqNonRoot()

        // 2. Parse /proc/stat CPU utilization when available, otherwise compute real frequency-scaling load %
        val statLine = when {
            rootDump != null -> rootDump.statLine
            nonRootProcStatAllowed != false -> {
                val line = readFileFirstLine("/proc/stat")
                nonRootProcStatAllowed = line.startsWith("cpu")
                line
            }
            else -> ""
        }
        val cpuPct = if (statLine.startsWith("cpu")) {
            computeCpuUsagePercent(statLine)
        } else if (cores.isNotEmpty()) {
            (cores.map { it.ratio }.average().toFloat() * 100f).coerceIn(0f, 100f)
        } else 0f

        // 3. Memory & App Heap
        val memInfoText = rootDump?.memInfo ?: readFileText("/proc/meminfo")
        val memStats = parseMemInfo(memInfoText)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mi)
        val ramTotalMb = if (memStats.totalMb > 0) memStats.totalMb else (mi.totalMem / (1024 * 1024))
        val ramAvailMb = if (memStats.availMb > 0) memStats.availMb else (mi.availMem / (1024 * 1024))
        val ramUsedMb = (ramTotalMb - ramAvailMb).coerceAtLeast(0L)

        val rt = Runtime.getRuntime()
        val jvmHeapMb = (rt.totalMemory() - rt.freeMemory()) / (1024f * 1024f)
        val nativeHeapMb = Debug.getNativeHeapAllocatedSize() / (1024f * 1024f)

        // 4. Battery & Power
        val batIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: 0
        val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batPct = rootDump?.batCapacity ?: if (scale > 0) (level * 100 / scale) else 0
        val batTempIntent = (batIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val batTempC = rootDump?.batTempC ?: batTempIntent
        val batVoltIntent = (batIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0) / 1000f
        val batVoltV = rootDump?.batVoltageV ?: batVoltIntent
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val curUa = rootDump?.batCurrentUa ?: bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        val curMa = if (kotlin.math.abs(curUa) > 10000) curUa / 1000f else curUa.toFloat()
        val powerW = kotlin.math.abs(batVoltV * curMa / 1000f)
        val batStatus = rootDump?.batStatus?.takeIf { it.isNotBlank() } ?: when (batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "CHARGING"
            BatteryManager.BATTERY_STATUS_FULL -> "FULL"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "DISCHARGING"
            else -> "IDLE"
        }

        // 5. Thermal zones (avoid spamming SELinux denials if non-root thermal sysfs is restricted)
        val rawThermals = when {
            rootDump != null -> rootDump.thermals
            nonRootThermalAllowed != false -> {
                val list = readThermalNonRoot()
                nonRootThermalAllowed = list.isNotEmpty()
                list
            }
            else -> emptyList()
        }
        val thermals = rawThermals
            .filter { it.tempC in 5f..115f }
            .sortedByDescending { it.tempC }
            .ifEmpty {
                if (batTempC > 0f) listOf(ThermalReading("BATTERY", batTempC)) else emptyList()
            }

        // 6. Storage
        val statFs = StatFs(Environment.getDataDirectory().path)
        val totalGb = statFs.totalBytes / (1024f * 1024f * 1024f)
        val freeGb = statFs.availableBytes / (1024f * 1024f * 1024f)
        val usedGb = (totalGb - freeGb).coerceAtLeast(0f)

        // 7. Network throughput
        val now = System.currentTimeMillis()
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        var rxKbps = 0f
        var txKbps = 0f
        if (prevNetTs > 0 && now > prevNetTs && rx >= 0 && tx >= 0 && prevRxBytes >= 0) {
            val dtSec = (now - prevNetTs) / 1000f
            rxKbps = ((rx - prevRxBytes).coerceAtLeast(0L) / 1024f) / dtSec
            txKbps = ((tx - prevTxBytes).coerceAtLeast(0L) / 1024f) / dtSec
        }
        prevRxBytes = rx
        prevTxBytes = tx
        prevNetTs = now

        val peakT = thermals.maxOfOrNull { it.tempC } ?: batTempC
        pushHistory(cpuHist, cpuPct)
        pushHistory(ramHist, if (ramTotalMb > 0) (ramUsedMb * 100f / ramTotalMb) else 0f)
        pushHistory(tempHist, peakT)

        val orderedSensorKeys = listOf("ACCEL", "GYRO", "MAG", "LIGHT", "BARO", "PROX", "GRAV", "STEP", "AMB_T")
        val liveSensorsList = orderedSensorKeys.mapNotNull { liveSensorMap[it] }

        return HardwareSnapshot(
            timestampMs = now,
            isRootGranted = rootDump != null,
            selinuxMode = rootDump?.selinux ?: "RESTRICTED",
            deviceModel = "${Build.MANUFACTURER.uppercase(Locale.US)} ${Build.MODEL}",
            hardwareBoard = Build.HARDWARE,
            socModel = if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL.isNotBlank()) Build.SOC_MODEL else Build.HARDWARE,
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            kernelVersion = rootDump?.kernel?.takeIf { it.isNotBlank() } ?: System.getProperty("os.version").orEmpty(),
            uptimeSeconds = rootDump?.uptimeSec ?: (android.os.SystemClock.elapsedRealtime() / 1000L),
            loadAvg = when {
                !rootDump?.loadAvg.isNullOrBlank() -> rootDump!!.loadAvg
                nonRootLoadAvgAllowed != false -> {
                    val l = readFileFirstLine("/proc/loadavg").split(" ").take(3).joinToString(" ").trim()
                    nonRootLoadAvgAllowed = l.isNotEmpty()
                    l
                }
                else -> ""
            },
            cpuUsagePercent = cpuPct,
            cpuCores = cores,
            gpuInfo = rootDump?.gpuInfo.orEmpty().ifBlank { "Mali / Adreno" },
            gpuCurMhz = rootDump?.gpuCurMhz ?: 0,
            gpuMaxMhz = rootDump?.gpuMaxMhz ?: 0,
            gpuGovernor = rootDump?.gpuGov.orEmpty(),
            gpuMemMb = rootDump?.gpuMemMb ?: 0f,
            ramTotalMb = ramTotalMb,
            ramUsedMb = ramUsedMb,
            ramCachedMb = memStats.cachedMb,
            swapTotalMb = memStats.swapTotalMb,
            swapUsedMb = (memStats.swapTotalMb - memStats.swapFreeMb).coerceAtLeast(0L),
            appJvmHeapMb = jvmHeapMb,
            appNativeHeapMb = nativeHeapMb,
            batteryPercent = batPct,
            batteryStatus = batStatus,
            batteryTempC = batTempC,
            batteryVoltageV = batVoltV,
            batteryCurrentMa = curMa,
            batteryPowerW = powerW,
            batteryCycleCount = rootDump?.batCycles ?: -1,
            thermalZones = thermals,
            storageUsedGb = usedGb,
            storageTotalGb = totalGb,
            storageFreeGb = freeGb,
            netType = detectNetType(),
            netRxKbps = rxKbps,
            netTxKbps = txKbps,
            liveSensors = liveSensorsList,
            allHardwareSensors = discoveredSensors,
            cpuHistory = cpuHist.toList(),
            ramHistory = ramHist.toList(),
            tempHistory = tempHist.toList()
        )
    }

    private data class RootDump(
        val selinux: String,
        val kernel: String,
        val uptimeSec: Long,
        val loadAvg: String,
        val statLine: String,
        val memInfo: String,
        val cpuCores: List<CpuCoreFreq>,
        val thermals: List<ThermalReading>,
        val gpuInfo: String,
        val gpuCurMhz: Int,
        val gpuMaxMhz: Int,
        val gpuGov: String,
        val gpuMemMb: Float,
        val batCycles: Int,
        val batCurrentUa: Int?,
        val batVoltageV: Float?,
        val batTempC: Float?,
        val batCapacity: Int?,
        val batStatus: String
    )

    /**
     * Executes ONE fast batched `su` script via stdin (eliminating arg-quoting bugs,
     * pipe buffer deadlocks, and stray subcommand non-zero exit codes).
     */
    private fun runBatchedRootProbe(): RootDump? {
        val suBin = listOf("/system/bin/su", "/sbin/su", "/debug_ramdisk/su", "su")
            .firstOrNull { it == "su" || File(it).exists() } ?: "su"

        val script = """
            id
            echo "SELINUX=${'$'}(getenforce 2>/dev/null)"
            echo "KERNEL=${'$'}(uname -r 2>/dev/null)"
            echo "UPTIME=${'$'}(cut -d' ' -f1 /proc/uptime 2>/dev/null)"
            echo "LOADAVG=${'$'}(cut -d' ' -f1-3 /proc/loadavg 2>/dev/null)"
            echo "STAT=${'$'}(head -n 1 /proc/stat 2>/dev/null)"
            echo "---MEM---"
            grep -E '^(MemTotal|MemAvailable|Cached|SwapTotal|SwapFree):' /proc/meminfo 2>/dev/null
            echo "---CPU---"
            for c in /sys/devices/system/cpu/cpu[0-9]*/cpufreq; do
              [ -d "${'$'}c" ] || continue
              idx=${'$'}(basename ${'$'}(dirname "${'$'}c"))
              echo "${'$'}idx=${'$'}(cat "${'$'}c/scaling_cur_freq" 2>/dev/null)/${'$'}(cat "${'$'}c/cpuinfo_max_freq" 2>/dev/null)"
            done
            echo "---THERM---"
            for z in /sys/class/thermal/thermal_zone*; do
              [ -d "${'$'}z" ] || continue
              echo "${'$'}(cat "${'$'}z/type" 2>/dev/null)=${'$'}(cat "${'$'}z/temp" 2>/dev/null)"
            done
            echo "---GPU---"
            for m in /sys/devices/platform/*.mali; do
              [ -d "${'$'}m" ] || continue
              echo "GPU_INFO=${'$'}(cat "${'$'}m/gpuinfo" 2>/dev/null)"
              echo "GPU_CUR=${'$'}(cat "${'$'}m/cur_freq" 2>/dev/null)"
              echo "GPU_MAX=${'$'}(cat "${'$'}m/max_freq" 2>/dev/null)"
              echo "GPU_GOV=${'$'}(cat "${'$'}m/governor" 2>/dev/null)"
              echo "GPU_MEM=${'$'}(cat "${'$'}m/dma_buf_gpu_mem" 2>/dev/null)"
            done
            if [ -d /sys/class/kgsl/kgsl-3d0 ]; then
              echo "GPU_INFO=Adreno"
              echo "GPU_CUR=${'$'}(cat /sys/class/kgsl/kgsl-3d0/gpuclk 2>/dev/null)"
              echo "GPU_MAX=${'$'}(cat /sys/class/kgsl/kgsl-3d0/max_gpuclk 2>/dev/null)"
            fi
            echo "---BAT---"
            for f in cycle_count current_now voltage_now temp capacity status; do
              echo "${'$'}f=${'$'}(cat /sys/class/power_supply/battery/${'$'}f 2>/dev/null)"
            done
            echo "---END---"
            exit 0
        """.trimIndent() + "\n"

        return runCatching {
            val proc = ProcessBuilder(suBin).redirectErrorStream(true).start()
            proc.outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(script)
                writer.flush()
            }
            // Drain stdout BEFORE waitFor so large sysfs output can never deadlock the pipe!
            val text = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            proc.waitFor(2500, TimeUnit.MILLISECONDS)
            if (!text.contains("uid=0") || !text.contains("---END---")) return null
            parseRootOutput(text)
        }.getOrNull()
    }

    private fun parseRootOutput(raw: String): RootDump {
        var selinux = "UNKNOWN"
        var kernel = ""
        var uptime = 0L
        var loadAvg = ""
        var statLine = ""
        val memSb = StringBuilder()
        val cores = mutableListOf<CpuCoreFreq>()
        val thermals = mutableListOf<ThermalReading>()
        var gpuInfo = ""
        var gpuCur = 0
        var gpuMax = 0
        var gpuGov = ""
        var gpuMemMb = 0f
        var batCycles = -1
        var batCurUa: Int? = null
        var batVoltV: Float? = null
        var batTempC: Float? = null
        var batCap: Int? = null
        var batStatus = ""

        var section = "TOP"
        val skipTherm = setOf("battery_cycle", "soc", "smpl_gm", "ocp_gpu", "soft_ocp_gpu", "vdroop1", "vdroop2", "batoilo", "mdis_morepower", "thb_hda")

        for (line in raw.lines()) {
            val t = line.trim()
            if (t.isEmpty() || t == "---END---") continue
            when (t) {
                "---MEM---" -> { section = "MEM"; continue }
                "---CPU---" -> { section = "CPU"; continue }
                "---THERM---" -> { section = "THERM"; continue }
                "---GPU---" -> { section = "GPU"; continue }
                "---BAT---" -> { section = "BAT"; continue }
            }
            when (section) {
                "TOP" -> when {
                    t.startsWith("SELINUX=") -> selinux = t.removePrefix("SELINUX=")
                    t.startsWith("KERNEL=") -> kernel = t.removePrefix("KERNEL=")
                    t.startsWith("UPTIME=") -> uptime = t.removePrefix("UPTIME=").substringBefore('.').toLongOrNull() ?: 0L
                    t.startsWith("LOADAVG=") -> loadAvg = t.removePrefix("LOADAVG=")
                    t.startsWith("STAT=") -> statLine = t.removePrefix("STAT=")
                }
                "MEM" -> memSb.appendLine(t)
                "CPU" -> {
                    val idxStr = t.substringBefore('=').removePrefix("cpu")
                    val idx = idxStr.toIntOrNull() ?: continue
                    val freqs = t.substringAfter('=').split('/')
                    val curKhz = freqs.getOrNull(0)?.toIntOrNull() ?: 0
                    val maxKhz = freqs.getOrNull(1)?.toIntOrNull() ?: 0
                    cores.add(CpuCoreFreq(idx, curKhz / 1000, maxKhz / 1000))
                }
                "THERM" -> {
                    val name = t.substringBefore('=').trim()
                    val vRaw = t.substringAfter('=').trim().toLongOrNull() ?: continue
                    if (name.isBlank() || name.lowercase(Locale.US) in skipTherm) continue
                    // Only accept genuine millidegree Celsius readings (10.0°C .. 120.0°C)
                    if (vRaw !in 10000..120000) continue
                    thermals.add(ThermalReading(name, vRaw / 1000f))
                }
                "GPU" -> when {
                    t.startsWith("GPU_INFO=") -> gpuInfo = t.removePrefix("GPU_INFO=").trim()
                    t.startsWith("GPU_CUR=") -> gpuCur = normalizeMhz(t.removePrefix("GPU_CUR=").trim().toLongOrNull() ?: 0L)
                    t.startsWith("GPU_MAX=") -> gpuMax = normalizeMhz(t.removePrefix("GPU_MAX=").trim().toLongOrNull() ?: 0L)
                    t.startsWith("GPU_GOV=") -> gpuGov = t.removePrefix("GPU_GOV=").trim()
                    t.startsWith("GPU_MEM=") -> {
                        val bytes = t.removePrefix("GPU_MEM=").trim().toLongOrNull() ?: 0L
                        gpuMemMb = bytes / (1024f * 1024f)
                    }
                }
                "BAT" -> when {
                    t.startsWith("cycle_count=") -> batCycles = t.removePrefix("cycle_count=").toIntOrNull() ?: -1
                    t.startsWith("current_now=") -> batCurUa = t.removePrefix("current_now=").toIntOrNull()
                    t.startsWith("voltage_now=") -> {
                        val uv = t.removePrefix("voltage_now=").toLongOrNull()
                        if (uv != null && uv > 0) batVoltV = if (uv > 100000) uv / 1_000_000f else uv / 1000f
                    }
                    t.startsWith("temp=") -> {
                        val tv = t.removePrefix("temp=").toIntOrNull()
                        if (tv != null && tv > 0) batTempC = tv / 10f
                    }
                    t.startsWith("capacity=") -> batCap = t.removePrefix("capacity=").toIntOrNull()
                    t.startsWith("status=") -> batStatus = t.removePrefix("status=").uppercase(Locale.US)
                }
            }
        }

        return RootDump(
            selinux = selinux,
            kernel = kernel,
            uptimeSec = uptime,
            loadAvg = loadAvg,
            statLine = statLine,
            memInfo = memSb.toString(),
            cpuCores = cores.sortedBy { it.coreIndex },
            thermals = thermals.distinctBy { it.name },
            gpuInfo = gpuInfo,
            gpuCurMhz = gpuCur,
            gpuMaxMhz = gpuMax,
            gpuGov = gpuGov,
            gpuMemMb = gpuMemMb,
            batCycles = batCycles,
            batCurrentUa = batCurUa,
            batVoltageV = batVoltV,
            batTempC = batTempC,
            batCapacity = batCap,
            batStatus = batStatus
        )
    }

    private fun computeCpuUsagePercent(statLine: String): Float {
        if (!statLine.startsWith("cpu")) return 0f
        val parts = statLine.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (parts.size < 4) return 0f
        val idle = parts[3] + (parts.getOrNull(4) ?: 0L)
        val total = parts.sum()
        val pct = if (prevCpuTotal > 0L && total > prevCpuTotal) {
            val dTotal = total - prevCpuTotal
            val dIdle = (idle - prevCpuIdle).coerceAtLeast(0L)
            (((dTotal - dIdle).toFloat() / dTotal.toFloat()) * 100f).coerceIn(0f, 100f)
        } else 0f
        prevCpuTotal = total
        prevCpuIdle = idle
        return pct
    }

    private data class MemParsed(val totalMb: Long, val availMb: Long, val cachedMb: Long, val swapTotalMb: Long, val swapFreeMb: Long)

    private fun parseMemInfo(raw: String): MemParsed {
        val map = mutableMapOf<String, Long>()
        raw.lines().forEach { line ->
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size >= 2) {
                val key = parts[0].removeSuffix(":")
                val kb = parts[1].toLongOrNull() ?: return@forEach
                map[key] = kb / 1024L
            }
        }
        return MemParsed(
            totalMb = map["MemTotal"] ?: 0L,
            availMb = map["MemAvailable"] ?: 0L,
            cachedMb = map["Cached"] ?: 0L,
            swapTotalMb = map["SwapTotal"] ?: 0L,
            swapFreeMb = map["SwapFree"] ?: 0L
        )
    }

    private fun readCpuFreqNonRoot(): List<CpuCoreFreq> {
        val count = Runtime.getRuntime().availableProcessors()
        return (0 until count).mapNotNull { i ->
            val cur = readFileFirstLine("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq").toIntOrNull() ?: return@mapNotNull null
            val max = readFileFirstLine("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").toIntOrNull() ?: cur
            CpuCoreFreq(i, cur / 1000, max / 1000)
        }
    }

    private fun readThermalNonRoot(): List<ThermalReading> {
        val dir = File("/sys/class/thermal")
        val zones = dir.listFiles { f -> f.name.startsWith("thermal_zone") } ?: return emptyList()
        return zones.mapNotNull { z ->
            val type = readFileFirstLine(File(z, "type").path)
            val v = readFileFirstLine(File(z, "temp").path).toLongOrNull() ?: return@mapNotNull null
            if (type.isBlank() || v !in 5000..120000) return@mapNotNull null
            ThermalReading(type, v / 1000f)
        }
    }

    private fun detectNetType(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "N/A"
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "OFFLINE"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETH"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "ONLINE"
        }
    }

    private fun normalizeMhz(raw: Long): Int = when {
        raw >= 1_000_000L -> (raw / 1_000_000L).toInt() // Hz -> MHz
        raw >= 10_000L -> (raw / 1_000L).toInt()        // kHz -> MHz
        else -> raw.toInt()
    }

    private fun pushHistory(deque: ArrayDeque<Float>, value: Float) {
        if (deque.size >= 28) deque.removeFirst()
        deque.addLast(value)
    }

    private fun readFileFirstLine(path: String): String =
        runCatching { File(path).bufferedReader().use { it.readLine()?.trim().orEmpty() } }.getOrDefault("")

    private fun readFileText(path: String): String =
        runCatching { File(path).readText() }.getOrDefault("")

    private fun sensorTypeShortName(type: Int, stringType: String): String = when (type) {
        Sensor.TYPE_ACCELEROMETER -> "ACCEL"
        Sensor.TYPE_GYROSCOPE -> "GYRO"
        Sensor.TYPE_MAGNETIC_FIELD -> "MAG"
        Sensor.TYPE_LIGHT -> "LIGHT"
        Sensor.TYPE_PRESSURE -> "BARO"
        Sensor.TYPE_PROXIMITY -> "PROX"
        Sensor.TYPE_GRAVITY -> "GRAV"
        Sensor.TYPE_LINEAR_ACCELERATION -> "LIN_ACC"
        Sensor.TYPE_ROTATION_VECTOR -> "ROT_VEC"
        Sensor.TYPE_STEP_COUNTER -> "STEP"
        Sensor.TYPE_STEP_DETECTOR -> "STEP_DET"
        else -> stringType.substringAfterLast('.').uppercase(Locale.US).take(14)
    }
}
