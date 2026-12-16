package xyz.lucifer11.neoread.system

import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

data class KernelBoostState(
    val rootReady: Boolean = false,
    val pid: Int = Process.myPid(),
    val niceValue: Int = 0,
    val oomScoreAdj: Int = 0,
    val cpusetGroup: String = "unknown",
    val ioPriority: String = "default",
    val readAheadKb: Int = 0,
    val processBoostActive: Boolean = false,
    val turboSocBoostActive: Boolean = false,
    val aotStatus: String = "未触发",
    val lastActionLog: String = ""
)

/**
 * KernelSU Root Performance Optimizer for DroidNeoRead.
 *
 * Tier 1 (Safe PID-scoped, auto-applied on root):
 *  - renice -10 on app PID (reduces UI/render thread scheduling latency)
 *  - ionice -c 1 -n 0 (high-priority flash I/O for instant large PDF/EPUB/MOBI reads)
 *  - oom_score_adj = -500 (shields active reading & full-book AI translation from Android LMKD kills)
 *  - Pins app PID to /dev/cpuset/top-app so Tensor BIG/MID cores schedule render threads cleanly
 *
 * Tier 2 (On-demand toggles with saved defaults & clean restore):
 *  - Turbo SoC/Storage Boost: boosts UFS/dm read_ahead_kb to 512KB + raises BIG cluster / Mali GPU floor freq
 *  - ART AOT Speed Compile: `cmd package compile -m speed -f <pkg>` compiles DEX to 100% native ARM64
 */
class KernelPerformanceBooster(private val packageName: String) {

    private val _state = MutableStateFlow(KernelBoostState(pid = Process.myPid()))
    val state: StateFlow<KernelBoostState> = _state.asStateFlow()

    @Volatile
    private var savedReadAheadKb: Int = 128

    @Volatile
    private var savedBigMinFreq: Int = 500000

    private fun resolveSu(): String =
        listOf("/system/bin/su", "/sbin/su", "/debug_ramdisk/su", "su")
            .firstOrNull { it == "su" || File(it).exists() } ?: "su"

    private fun execRoot(script: String, timeoutMs: Long = 4000L): String? {
        return runCatching {
            val proc = ProcessBuilder(resolveSu()).redirectErrorStream(true).start()
            proc.outputStream.bufferedWriter(Charsets.UTF_8).use { w ->
                w.write(script)
                if (!script.endsWith("\n")) w.write("\n")
                w.write("echo ---KEND---\nexit 0\n")
                w.flush()
            }
            val output = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (output.contains("---KEND---")) output else null
        }.getOrNull()
    }

    /**
     * Tier 1: Safe PID-scoped kernel optimization (zero system-wide side effects).
     */
    suspend fun applyProcessKernelBoost(): KernelBoostState = withContext(Dispatchers.IO) {
        val pid = Process.myPid()
        val script = """
            id
            renice -n -10 -p $pid 2>/dev/null
            for t in /proc/$pid/task/*; do
              tid=${'$'}(basename "${'$'}t")
              renice -n -6 -p "${'$'}tid" 2>/dev/null
            done
            ionice -c 1 -n 0 -p $pid 2>/dev/null || ionice -c 2 -n 0 -p $pid 2>/dev/null
            echo -500 > /proc/$pid/oom_score_adj 2>/dev/null
            [ -w /dev/cpuset/top-app/tasks ] && echo $pid > /dev/cpuset/top-app/tasks 2>/dev/null
            [ -w /dev/cpuset/top-app/cgroup.procs ] && echo $pid > /dev/cpuset/top-app/cgroup.procs 2>/dev/null
            ${readbackSnippet(pid)}
        """.trimIndent()

        val out = execRoot(script)
        val parsed = parseReadback(out, pid, _state.value).copy(
            processBoostActive = out?.contains("uid=0") == true,
            lastActionLog = if (out?.contains("uid=0") == true) {
                "内核进程加速已生效: nice=-10, oom_adj=-500, top-app cpuset, RT-IO"
            } else {
                "未获取到 Root 权限，跳过内核优化"
            }
        )
        _state.value = parsed
        parsed
    }

    /**
     * Tier 2: Toggle Turbo SoC + Storage Readahead boost (saves & restores original kernel defaults).
     */
    suspend fun setTurboSocBoost(enable: Boolean): KernelBoostState = withContext(Dispatchers.IO) {
        val pid = Process.myPid()
        val script = if (enable) {
            """
                id
                echo "ORIG_RA=${'$'}(cat /sys/block/sda/queue/read_ahead_kb 2>/dev/null)"
                echo "ORIG_BIGMIN=${'$'}(cat /sys/devices/system/cpu/cpu6/cpufreq/scaling_min_freq 2>/dev/null)"
                for q in /sys/block/sda/queue/read_ahead_kb /sys/block/dm-*/queue/read_ahead_kb; do
                  [ -w "${'$'}q" ] && echo 512 > "${'$'}q" 2>/dev/null
                done
                for c in /sys/devices/system/cpu/cpu[67]/cpufreq/scaling_min_freq; do
                  [ -w "${'$'}c" ] && echo 1200000 > "${'$'}c" 2>/dev/null
                done
                for m in /sys/devices/platform/*.mali/hint_min_freq; do
                  [ -w "${'$'}m" ] && echo 471000 > "${'$'}m" 2>/dev/null
                done
                ${readbackSnippet(pid)}
            """.trimIndent()
        } else {
            val ra = savedReadAheadKb.coerceIn(64, 512)
            val bm = savedBigMinFreq.coerceIn(300000, 1200000)
            """
                id
                for q in /sys/block/sda/queue/read_ahead_kb /sys/block/dm-*/queue/read_ahead_kb; do
                  [ -w "${'$'}q" ] && echo $ra > "${'$'}q" 2>/dev/null
                done
                for c in /sys/devices/system/cpu/cpu[67]/cpufreq/scaling_min_freq; do
                  [ -w "${'$'}c" ] && echo $bm > "${'$'}c" 2>/dev/null
                done
                for m in /sys/devices/platform/*.mali/hint_min_freq; do
                  [ -w "${'$'}m" ] && echo 0 > "${'$'}m" 2>/dev/null
                done
                ${readbackSnippet(pid)}
            """.trimIndent()
        }

        val out = execRoot(script)
        if (enable && out != null) {
            out.lines().forEach { l ->
                if (l.startsWith("ORIG_RA=")) l.removePrefix("ORIG_RA=").trim().toIntOrNull()?.let { savedReadAheadKb = it }
                if (l.startsWith("ORIG_BIGMIN=")) l.removePrefix("ORIG_BIGMIN=").trim().toIntOrNull()?.let { savedBigMinFreq = it }
            }
        }
        val ok = out?.contains("uid=0") == true
        val parsed = parseReadback(out, pid, _state.value).copy(
            turboSocBoostActive = ok && enable,
            lastActionLog = when {
                !ok -> "Root 执行失败"
                enable -> "TURBO 极速模式开启: UFS 预读 512KB · BIG 大核下限 1.2GHz · Mali 锁频加速"
                else -> "已还原默认 SoC / 预读内核参数 (节能均衡)"
            }
        )
        _state.value = parsed
        parsed
    }

    /**
     * Compiles this app via Android ART `cmd package compile -m speed -f` to 100% native ARM64 machine code!
     */
    suspend fun runArtAotSpeedCompile(): KernelBoostState = withContext(Dispatchers.IO) {
        _state.value = _state.value.copy(aotStatus = "编译中 (ART speed)...", lastActionLog = "正在执行全量 ARM64 AOT 本地编译...")
        val out = execRoot("id; cmd package compile -m speed -f $packageName 2>&1", timeoutMs = 45_000L)
        val ok = out?.contains("Success", ignoreCase = true) == true
        val next = _state.value.copy(
            rootReady = out?.contains("uid=0") == true || _state.value.rootReady,
            aotStatus = if (ok) "AOT: speed (100% ARM64 原生)" else "失败",
            lastActionLog = if (ok) "ART AOT speed 全量原生编译完成！滑动与 PDF 渲染零 JIT 抖动" else "AOT 编译返回: ${out?.take(120).orEmpty()}"
        )
        _state.value = next
        next
    }

    /**
     * Safe kernel memory compaction (defragments physical pages for large contiguous Bitmap allocations).
     */
    suspend fun triggerMemoryCompaction(): KernelBoostState = withContext(Dispatchers.IO) {
        val pid = Process.myPid()
        val out = execRoot("id; echo 1 > /proc/sys/vm/compact_memory 2>/dev/null; ${readbackSnippet(pid)}")
        val ok = out?.contains("uid=0") == true
        val parsed = parseReadback(out, pid, _state.value).copy(
            lastActionLog = if (ok) "内核内存碎片整理 (vm.compact_memory) 已执行" else "需要 Root 权限"
        )
        _state.value = parsed
        parsed
    }

    suspend fun refreshStatus(): KernelBoostState = withContext(Dispatchers.IO) {
        val pid = Process.myPid()
        val out = execRoot("id\n${readbackSnippet(pid)}")
        val parsed = parseReadback(out, pid, _state.value)
        _state.value = parsed
        parsed
    }

    private fun readbackSnippet(pid: Int): String = """
        echo "OOM=${'$'}(cat /proc/$pid/oom_score_adj 2>/dev/null)"
        echo "CPUSET=${'$'}(cat /proc/$pid/cpuset 2>/dev/null)"
        echo "STAT_PROC=${'$'}(cat /proc/$pid/stat 2>/dev/null)"
        echo "RA=${'$'}(cat /sys/block/sda/queue/read_ahead_kb 2>/dev/null)"
        echo "IOPRIO=${'$'}(ionice -p $pid 2>/dev/null)"
    """.trimIndent()

    private fun parseReadback(raw: String?, pid: Int, cur: KernelBoostState): KernelBoostState {
        if (raw == null || !raw.contains("uid=0")) {
            return cur.copy(rootReady = false, pid = pid)
        }
        var oom = cur.oomScoreAdj
        var cpuset = cur.cpusetGroup
        var nice = cur.niceValue
        var ra = cur.readAheadKb
        var ioprio = cur.ioPriority

        for (line in raw.lines()) {
            val t = line.trim()
            when {
                t.startsWith("OOM=") -> t.removePrefix("OOM=").trim().toIntOrNull()?.let { oom = it }
                t.startsWith("CPUSET=") -> cpuset = t.removePrefix("CPUSET=").trim().ifBlank { "/" }
                t.startsWith("RA=") -> t.removePrefix("RA=").trim().toIntOrNull()?.let { ra = it }
                t.startsWith("IOPRIO=") -> ioprio = t.removePrefix("IOPRIO=").trim().ifBlank { "best-effort" }
                t.startsWith("STAT_PROC=") -> {
                    val afterComm = t.substringAfterLast(')', "").trim()
                    val fields = afterComm.split(Regex("\\s+"))
                    // In /proc/[pid]/stat, field index 16 after ')' is nice (field #19 total)
                    fields.getOrNull(16)?.toIntOrNull()?.let { nice = it }
                }
            }
        }
        return cur.copy(
            rootReady = true,
            pid = pid,
            niceValue = nice,
            oomScoreAdj = oom,
            cpusetGroup = cpuset,
            ioPriority = ioprio,
            readAheadKb = ra,
            processBoostActive = nice < 0 || oom < 0
        )
    }
}
