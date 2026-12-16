<div align="center">

# `0xFD // DroidNeoRead`

**本地优先 · 赛博暗红极客美学 · 全格式零 OOM 流式阅读器 · 纯原生三通道 AI 助读 · KernelSU 8-bit 硬件遥测**

[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026--36)-ff3856?style=for-the-badge&logo=android&logoColor=white&labelColor=110b10)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2.10%20%2B%20Compose-ff5267?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=110b10)](https://kotlinlang.org/)
[![AGP](https://img.shields.io/badge/AGP-9.0.1%20%7C%20Gradle%209.4.1-d94661?style=for-the-badge&logo=gradle&logoColor=white&labelColor=110b10)](https://gradle.org/)
[![KernelSU](https://img.shields.io/badge/Root%20%2F%20KernelSU-UID%3A0%20Tuner-3ad68a?style=for-the-badge&logo=linux&logoColor=white&labelColor=110b10)](#root--kernelsu-满血特性专区uid0-内核加速与硬件遥测)
[![Zero-OOM](https://img.shields.io/badge/Zero--OOM-WAL%2064MB%20MMAP-ff758f?style=for-the-badge&logo=sqlite&logoColor=white&labelColor=110b10)](#极致性能优化体系zero-oom--高吞吐架构)
[![Release](https://img.shields.io/github/v/release/FDlucifer/droidNeoread?style=for-the-badge&color=ff3856&labelColor=110b10)](https://github.com/FDlucifer/droidNeoread/releases)

<br/>

<img src="docs/screenshots/00_hero_showcase.png" alt="DroidNeoRead 0xFD Real-Device Hero Showcase" width="100%"/>

<br/>

> **所有截图均通过 `adb` 从真机 Google Pixel 6a (Android 16 / Tensor / KernelSU Root) 实时抓取。**  
> 参考 [cynicalight/NeoRead](https://github.com/cynicalight/NeoRead) 双库助读架构，视觉风格 1:1 复刻 [lucifer11.xyz](https://lucifer11.xyz)（`0xfd's blog`）赛博暗红终端美学。

</div>

---

## 目录导航

- [核心特性矩阵](#核心特性矩阵)
- [极致性能优化体系（Zero-OOM & 高吞吐架构）](#极致性能优化体系zero-oom--高吞吐架构)
- [Root / KernelSU 满血特性专区（UID:0 内核加速与硬件遥测）](#root--kernelsu-满血特性专区uid0-内核加速与硬件遥测)
- [真机实拍功能画廊](#真机实拍功能画廊)
  - [0x01 双库书库、文库与动态 README 大纲](#0x01-双库书库文库与动态-readme-大纲)
  - [0x02 暗红夜间流式阅读、双语精翻、译文 PDF 导出与 NeoVim 命令面板](#0x02-暗红夜间流式阅读双语精翻译文-pdf-导出与-neovim-命令面板)
  - [0x03 网络抓书终端 NETFETCH](#0x03-网络抓书终端-netfetch)
  - [0x04 纯原生三通道 AI 助读核心](#0x04-纯原生三通道-ai-助读核心)
  - [0x05 KernelSU 内核加速与 8-bit 像素硬件监控](#0x05-kernelsu-内核加速与-8-bit-像素硬件监控)
  - [0x06 视觉主题、SQLite v2 译文缓存与系统配置](#0x06-视觉主题sqlite-v2-译文缓存与系统配置)
- [NeoVim 命令面板速查](#neovim-命令面板速查)
- [凭证与隐私安全声明](#凭证与隐私安全声明)
- [编译环境要求与构建指南](#编译环境要求与构建指南)
- [源码架构总览](#源码架构总览)

---

## 核心特性矩阵

> **为什么做 DroidNeoRead？** 面向系统安全、内核研究、计算机与硬核技术读者，把 **超大技术 PDF/EPUB/MOBI 无卡顿流式阅读**、**纯原生多模型 AI 精翻与译文 PDF 导出**、**NeoVim 极客交互** 以及 **Root / KernelSU 底层性能调优与 8-bit 硬件遥测** 融合在同一个纯本地优先 App 中。

| 模块 | 代号 | 核心能力 |
| :--- | :--- | :--- |
| **双库与动态大纲** | `0x01 // VAULT` | **书库 (`BOOKS`) + 文库 (`PAPERS`) + 动态分类大纲 (`README.md`)**，支持 `grep` 实时检索（标题 / 作者 / 分类 / arXiv / DOI）、按格式筛选（`EPUB / PDF / MOBI / MD / TXT`）、回收站恢复、外部文件管理器直开（`ACTION_VIEW`）与 **SAF 零拷贝直连导入**。 |
| **零 OOM 全格式引擎** | `READER // ENGINE` | **PDF**（原生 `PdfRenderer` 硬件级随机页渲染 + 智能暗红反相滤镜 + 1–2ms 自动切白边 + 双栏论文几何重排 + `PdfBox-Android` 磁盘流式文本/目录提取）、**EPUB2/3**（`ZipFile` 按章随机流式直出图片不解压落盘）、**MOBI/PRC/AZW**（自研 `RandomAccessFile` PalmDB / LZ77 / HUFF-CDIC 分片解压）、**TXT/MD**（字节偏移分块随机读取 + `.code-frame` 代码高亮）。 |
| **双语精翻与 PDF 导出** | `TRANSLATE // PDF` | 原文 / 双语对照 / 精排译文一键切换，自动跳过代码块保护原始代码，支持整书整篇后台 AI 批量精翻、**SQLite v2 索引 + 64MB MMAP + 24 页 LRU** 永久本地缓存，并支持**一键导出精排中文/双语 PDF**（`DroidNeoRead 0xFD Translated Edition`）。 |
| **极客交互与赛博美学** | `0xFD // CHROME` | 5 套护眼/赛博主题（赛博暗红 / OLED 极夜 / 琥珀终端 / 羊皮纸 / 日间高对比）、Gargantua 黑洞氛围背景、复古 CRT 扫描线/微噪点层（阅读器自动降级 `READER_SAFE` 保护阅读清晰度）、NeoVim `:` 命令面板与音量键翻页。 |
| **网络抓书终端** | `0x02 // NETFETCH` | **arXiv** 学术论文实时检索直下（预置内核/Fuzzing/混淆等安全极客词条）、**Project Gutenberg (Gutendex)** 公版书库、**OPDS 1.2** 自定义书源（兼容 Standard Ebooks / Calibre-Web）与直链 / arXiv ID 流式下载队列。 |
| **纯原生三通道 AI** | `0x03 // AI_CORE` | **零 WebView 封装**，100% 原生 SSE 流式对话与学术翻译。支持 **ChatGPT**（官方 Codex OAuth PKCE 本地回环 `127.0.0.1:1455` / 导入 `~/.codex/auth.json` / OpenAI API Key）、**Google Gemini API**、**DeepSeek API**，支持实时官方模型目录拉取、思考链与正文严格隔离、多会话管理与 `[P.N]` / `[§N]` 原文引用一键跳回。 |
| **KernelSU 加速与遥测** | `0x04 // HW_MON` | **原生支持 Root / KernelSU (`uid=0`)**：支持自动 PID 级内核调度/IO/防杀优化、SoC+UFS 预读 Turbo、ART AOT 100% ARM64 原生编译、物理内存碎片整理，并内置顶部 `PixelHudTicker` + 8-bit CRT 像素硬件监控面板（非 Root 设备自动优雅降级）。 |

---

## 极致性能优化体系（Zero-OOM & 高吞吐架构）

DroidNeoRead 针对 **数百 MB 级扫描/排版技术 PDF、海量译文段落持久化、高刷移动端流畅度** 做了全链路工程级优化：

### 1. 超大文档零 OOM 流式架构
- **PDF 双层零堆加载 (`PdfBookEngine`)**：
  - **渲染层**：基于 Android 原生 `PdfRenderer` + `ParcelFileDescriptor`（底层 C++ PDFium `mmap` 映射），**不把整份 PDF 读入 Java 堆**；配合严格 `Mutex` 串行保护与 **有界 4 页 LRU `Bitmap` 缓存**，真机阅读数百页技术大部头时 App 堆内存稳定在 **~40 MB JVM / ~70 MB Native**。
  - **文本与大纲提取层**：`PdfBox-Android` 强制启用 `MemoryUsageSetting.setupTempFileOnly()` 磁盘临时文件流模式，把解析 scratch buffer 放到磁盘而非 Java Heap，避免百 MB 教材 OOM 闪退。
  - **1–2 ms 快速自动切白边 & 双栏学术重排**：渲染后通过步进亮度采样（`autoCropWhiteMargins`）毫秒级裁掉论文/教材多余白边，手机屏正文可视面积提升约 **25–35%**；提取层通过几何坐标列排序（`assembleGeometricPageText`）自动还原 IEEE/ACM 双栏论文阅读顺序并修复跨行连字符断词。
- **零解压 / 分片随机读取引擎**：
  - **EPUB2/3**：直接基于 `ZipFile` 按章随机寻址读取，章节内插图经 `WebView` `shouldInterceptRequest` 内存流式拦截直出，**零整包解压落盘**。
  - **MOBI / PRC / AZW**：自研 `RandomAccessFile` PalmDB 分片窗口解压引擎，支持无压缩、PalmDOC LZ77、HUFF/CDIC 与 EXTH 元数据，按需解码当前窗口。
  - **TXT / Markdown**：按字节偏移分块随机读取，超大纯文本秒开。
  - **SAF 零拷贝直连模式 (`DIRECT_SAF_URI`)**：导入大体积 PDF/EPUB 时可选零拷贝持久化 URI 权限，避免重复占用机身存储。

### 2. SQLite v2 高吞吐持久化 + 二级译文缓存
- **内核级 SQLite WAL 调优 (`NeoReadDatabase`)**：
  - 启用 `WAL`（Write-Ahead Logging）并发读写；启动时自动配置 `PRAGMA synchronous = NORMAL`、`PRAGMA cache_size = -8000`（8 MB RAM 页缓存）、`PRAGMA temp_store = MEMORY`、**`PRAGMA mmap_size = 67108864`（64 MB `mmap` 零拷贝读取）**、`PRAGMA busy_timeout = 5000`，支撑 **10 万+ 译段**高速检索不阻塞主线程。
- **RAM + SQLite 二级命中**：
  - `TranslationService` 内置 **24 页/章有界内存 `LruCache`**（上限约 200 KB），已翻阅的双语/译文页面切换做到**亚毫秒级直出**；冷启动直接命中 SQLite 永久译文缓存，离线可读且零重复 Token 消耗。
  - `SYS_CFG` 内置实时缓存遥测与**一键深度瘦身 + `VACUUM` + `ANALYZE`**，支持按单份文档精准清理缓存而不影响原书与笔记。

### 3. AI 翻译合批提速与协议净化
- **智能语义合批（5–8× 提速）**：单次付费 AI 翻译自动按语义块打包最多 **8 个段落（约 2600 字符）** 并行保持上下文连贯，相比逐段请求提速 **5–8 倍**并显著降低术语漂移。
- **代码块零污染保护**：自动识别 `CODE` 语义块原样保留不送翻，确保内核源码、汇编与命令行片段 100% 精准。
- **推理链与正文严格隔离**：深度适配 OpenAI Codex Responses、Gemini `thought: true` 思考块与 DeepSeek `reasoning_content`，彻底过滤流式思考内容与 JSON `content: null` 字符串污染，保证译文与导出 PDF 纯净无杂音。

---

## Root / KernelSU 满血特性专区（UID:0 内核加速与硬件遥测）

> **Root 友好 · 非 Root 零门槛**：在已获取 **KernelSU / Magisk (`su`, `uid=0`)** 权限的设备（如已实测的 Google Pixel 6a / Android 16 / Tensor）上，DroidNeoRead 可解锁全部内核级加速与底层硬件节点遥测；**在未 Root 设备上自动优雅降级为用户态采集与标准阅读模式，且自动规避受限 `sysfs` 路径避免刷屏 SELinux Denial 日志。**

### 1. Tier 1 — 安全进程级内核加速（Root 授权后自动生效，零系统级副作用）

仅作用于 DroidNeoRead 自身进程 PID，退出即自动释放，不影响系统稳定性与待机功耗：

| 优化项 | 底层内核动作 | 实际收益 |
| :--- | :--- | :--- |
| **进程与渲染线程降延迟** | `renice -n -10 -p <PID>` + 遍历 `/proc/<PID>/task/*` 全部线程 `renice -n -6` | 降低 Compose UI 与 PDF 渲染线程调度抢占延迟，快速翻页跟手不掉帧 |
| **实时高优先级闪存 I/O** | `ionice -c 1 -n 0 -p <PID>`（不支持实时队列时回退 `-c 2 -n 0`） | 大体量 PDF/EPUB 随机寻址与 SQLite WAL 落盘获得最高闪存 I/O 调度权重 |
| **LMKD 防杀后台护盾** | `echo -500 > /proc/<PID>/oom_score_adj` | 后台整书 AI 批量精翻、导出长篇译文 PDF 或挂起阅读时免遭系统 LMKD 强杀 |
| **大核调度组绑定** | 写入 `/dev/cpuset/top-app/tasks` 与 `cgroup.procs` | 将渲染与解码线程绑定至 `top-app` 大/中核簇，避免被调度器丢到小核卡顿 |

### 2. Tier 2 — 按需内核调优工具箱（`HW_MON // 0x00`，自动备份原值、一键无损还原）

| 开关 / 动作 | 底层内核动作 | 适用场景与安全保障 |
| :--- | :--- | :--- |
| **SoC + I/O TURBO** | `read_ahead_kb → 512KB`（`/sys/block/sda` & `dm-*`）· BIG 大核集群 `scaling_min_freq → 1.2 GHz` · Mali GPU `hint_min_freq → 471 MHz` | 连续快翻百 MB 扫描版 PDF 或集中导出译文 PDF 时拉满吞吐；**开启前自动读取并保存内核原始值，关闭一键还原节能状态** |
| **ART AOT 全量原生编译** | `cmd package compile -m speed -f <package>` | 将 App DEX 100% 编译为本地 ARM64 机器码，彻底消除冷启动与高速滑动时的 JIT 编译抖动 |
| **内核内存碎片整理** | `echo 1 > /proc/sys/vm/compact_memory` | 主动合并碎片化物理页框，减少高分辨率大尺寸 PDF 页面 `Bitmap` 连续分配卡顿 |

### 3. 单壳批处理 8-bit 硬件/全传感器遥测引擎（`HW_MON // 0xSYS`）

- **单次批处理 `su` 采样（低开销设计）**：`HardwareTelemetryMonitor` 每 1.5 秒通过单次 `su` 批处理脚本一次性抓取所有底层节点，避免频繁 fork 子进程拖慢系统。
- **全维度实时遥测数据**：
  - **内核姿态**：`ROOT UID:0` 权限状态、SELinux Enforcing/Permissive 模式、内核版本、系统 Uptime 与 `loadavg`、当前 PID 实时 `nice` / `oom_adj` / `cpuset` / `readahead` / AOT 状态回读。
  - **CPU / GPU / 内存**：8 核 `LIT / MID / BIG` 实时频点像素均衡器 + 28 点历史 CRT 波形示波器、Mali/Adreno GPU 实时频率/调速器/DMA-BUF 显存、物理 RAM + Cache + ZRAM Swap + App 自身 JVM/Native 堆实时监控。
  - **热区 / 功耗 / 全传感器**：全 SoC 热区温度阵列（`MID` / `LITTLE` / `BIG` / `G3D` / `TPU` / `ISP` / 机身皮肤等）、电池精确电压/电流/瞬时功率（W）/循环次数、`/data` 存储与 Wi-Fi 吞吐、以及加速度/陀螺仪/磁力计/环境光/气压计/距离/重力等全硬件传感器实时数据流（支持一键展开全设备传感器注册表）。
  - **全局常驻顶栏 HUD**：应用主界面顶部常驻 `PixelHudTicker`（`# UID:0 · CPU% · RAM · 温度 · 电量 · 光照`），点击直达 `HW_MON` 工作台。

---

## 真机实拍功能画廊

### 0x01 双库书库、文库与动态 README 大纲

原生兼容 `## 电子书` / `## 论文` / `### 分类` / `- [标题](相对路径)` 结构化大纲，支持书库与论文库自由切换、在线编辑大纲与实时同步统计。

| 书库视图 (`BOOKS`) | 动态分类大纲 (`README.md`) | 论文文库 (`PAPERS`) |
| :---: | :---: | :---: |
| <img src="docs/screenshots/01_vault_books.png" width="270"/> | <img src="docs/screenshots/02_vault_outline.png" width="270"/> | <img src="docs/screenshots/03_vault_papers.png" width="270"/> |
| 顶部实时硬件 HUD + 分类/格式多维筛选 + 阅读进度条与 SHA 指纹 | 树状分类大纲，支持在线编辑 `README.md`、外部导入与自动扫描回写 | 论文题录管理，支持一键识别与管理已导出的 `[精排译本]` PDF |

---

### 0x02 暗红夜间流式阅读、双语精翻、译文 PDF 导出与 NeoVim 命令面板

支持超大 PDF 硬件级随机页渲染与暗红夜间智能反相；已翻译段落持久化写入 SQLite v2 缓存，切到双语模式毫秒级直出，并可导出可分享的精排中文译文 PDF。

| 硬件 PDF 暗红夜间渲染 | 段落级中英双语对照 | 导出精排译文 PDF 实拍 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/04_reader_pdf_night.png" width="270"/> | <img src="docs/screenshots/05_reader_bilingual.png" width="270"/> | <img src="docs/screenshots/06_reader_exported_pdf.png" width="270"/> |
| 智能暗红反相滤镜 + 自动切白边 + 译文缓存数 (`译缓:198`) 实时角标 | 原文与 `§N // TRANSLATED` 译段卡片逐段对照，支持 AI 整篇后台精翻 | 内置 `TranslatedPdfExporter` 导出精排学术论文中文 PDF，支持直接阅读与分享 |

| NeoVim 风格 `:` 命令面板 | 目录导航 (`TOC`) & 全文检索 (`GREP`) |
| :---: | :---: |
| <img src="docs/screenshots/07_reader_neovim_cmd.png" width="290"/> | <img src="docs/screenshots/08_reader_toc_grep.png" width="290"/> |
| 支持 `:goto` / `:trall` / `:pdf` / `:tr` / `:theme oled` / `:chatgpt` 等快捷宏 | 树状目录快速定位当前章节并支持实时关键词过滤与全文流式 `GREP` |

---

### 0x03 网络抓书终端 (`NETFETCH`)

内置 arXiv、Project Gutenberg、OPDS 1.2 与直链流式抓取引擎，直接将论文或电子书流式拉取入库并归档到 `PAPERS` / `BOOKS`。

| arXiv 实时论文检索与流式直下 (`NETFETCH // 0xDL`) |
| :---: |
| <img src="docs/screenshots/09_netfetch_arxiv.png" width="300"/> |
| 预置 `Linux kernel exploit` / `Android fuzzing` / `LLVM obfuscation` 等安全极客词条，展示年份、分类标签 (`cs.CR` / `cs.OS`)、arXiv ID 与一键流式下载 |

---

### 0x04 纯原生三通道 AI 助读核心

> **隐私提示**：以下截图已对本机演示账号的 API Key 尾号与 OAuth 邮箱执行脱敏处理（显示为 `***REDACTED` / `oauth_user@0xfd.local`）。

| 纯原生三通道 AI 终端 (`AI_CORE // NATIVE`) |
| :---: |
| <img src="docs/screenshots/10_ai_core_native.png" width="300"/> |
| 零 WebView 浏览器封装，支持 ChatGPT (Codex OAuth / API Key)、Gemini、DeepSeek 三通道无缝切换、思考链折叠展示与多会话管理 |

---

### 0x05 KernelSU 内核加速与 8-bit 像素硬件监控

复古 8-bit CRT 像素风格的系统遥测与内核调优工作台。在具备 Root (`su` / KernelSU) 权限的设备上解锁全量内核加速与底层节点采集；非 Root 设备自动降级为安全用户态监控。

| KernelSU 调优 + 8 核 CPU 均衡器 | RAM / ZRAM / Mali GPU / 热区矩阵 | 电池功率 / 存储 / 34 硬件传感器流 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/11_hw_mon_kernelsu.png" width="270"/> | <img src="docs/screenshots/12_hw_mon_gpu_thermal.png" width="270"/> | <img src="docs/screenshots/13_hw_mon_power_sensors.png" width="270"/> |
| `ROOT: GRANTED [uid=0]` · `nice=-20` · `oom_adj=-500` · ART AOT 全量编译 + 8 核频点条 | 内存/ZRAM/App 堆（零 OOM 监控）、GPU 频点与 DMA-BUF、全热区温度示波器 | 电池电压/电流/瞬时功率/循环次数、`/data` 空间、Wi-Fi 吞吐与 34 路实时硬件传感器 |

---

### 0x06 视觉主题、SQLite v2 译文缓存与系统配置

| 5 套主题 + 高清排版 + SQLite v2 缓存监控 | 三通道 AI 总览 + HTTP 代理 + Vault 路径 |
| :---: | :---: |
| <img src="docs/screenshots/14_sys_cfg_themes_cache.png" width="290"/> | <img src="docs/screenshots/15_sys_cfg_channels_vault.png" width="290"/> |
| 实时监控已缓存文档/页数/译段/DB/WAL 体积，支持一键深度瘦身 + `VACUUM` + `ANALYZE` | 三通道在线状态与默认通道切换（截图中邮箱/Key 尾号已脱敏）、HTTP 代理与导入模式配置 |

---

## NeoVim 命令面板速查

在阅读器顶部点击终端图标打开 `0xFD // COMMAND PALETTE`，支持以下指令：

| 指令 | 别名 | 功能说明 |
| :--- | :--- | :--- |
| `:goto 42` | `:g 42` / `:p 42` / `42` | 跳转到第 42 页（PDF）或第 42 章（EPUB/MOBI/TXT） |
| `/ptmalloc` | `:find` / `:grep` | 全文流式检索指定关键词 |
| `:tr` | `:bilingual` / `:bi` | 切换到中英双语对照模式 |
| `:trans` | `:translation` | 切换到精排译文模式 |
| `:orig` | `:original` | 切回纯原文视图 |
| `:trall` | `:fulltr` / `:translate-all` | 启动当前文档 AI 整书/整篇后台批量翻译 |
| `:pdf` | `:export-pdf` / `:topdf` | 导出精排中文/双语译文 PDF |
| `:bm 重点标记` | `:bookmark` / `:mark` | 在当前页/章添加书签 |
| `:theme oled` | `cyber` / `oled` / `amber` / `sepia` / `day` | 即时切换 5 套视觉主题 |
| `:gpt` / `:gem` / `:dsk` | `:chatgpt` / `:gemini` / `:deepseek` | 切换当前原生 AI 引擎通道 |
| `:ai 总结当前页` | `:ask ...` | 携带当前阅读上下文直接向原生 AI 提问 |
| `:toc` / `:export` | `:outline` / `:md` | 打开目录抽屉 / 导出全部笔记为 Markdown |

---

## 凭证与隐私安全声明

本项目严格遵守 **Local-First（本地优先、零密钥硬编码）** 原则：

1. **仓库与发布 APK 零个人凭证**：源码仓库及 GitHub Release 中编译发布的 APK **不包含任何个人 API Key、OAuth Access/Refresh Token、`auth.json`、代理配置或个人账号数据**。
2. **纯设备本地存储**：安装 APK 后，用户在 `0x03 AI` 页面的「账号/模型」面板中自行配置个人凭证（ChatGPT OAuth PKCE 登录 / 导入本机 `~/.codex/auth.json` / OpenAI API Key / Google Gemini API Key / DeepSeek API Key），所有凭证仅保存在设备私有 `SharedPreferences`（`neoread_0xfd_prefs`）中，仅在用户发起请求时直连对应官方 API 端点。
3. **关于 `OPENAI_CODEX_CLIENT_ID`**：源码 [NativeAiAuthManager.kt](app/src/main/java/xyz/lucifer11/neoread/network/NativeAiAuthManager.kt) 中仅包含 OpenAI 官方 Codex CLI 公开的 OAuth PKCE 公共 `client_id`（无 `client_secret`），用于标准 RFC 7636 PKCE 浏览器回环授权流程，不包含任何个人身份或令牌。

---

## 编译环境要求与构建指南

### 1. 详细环境依赖清单（已验证基线）

| 组件 | 最低要求 | 推荐 / 本机实测验证版本 | 说明 |
| :--- | :--- | :--- | :--- |
| **操作系统** | Windows 10/11 (x64) / Linux (x64/arm64) / macOS | Windows 11 x64 | 均支持通过 Gradle Wrapper 命令行直接编译 |
| **JDK (编译运行环境)** | **JDK 17+** | **JDK 21 (`jdk-21.0.12`)** | Gradle 9.4.1 + AGP 9.0.1 需要 JDK 17+ 运行；**禁止使用 JDK 8/11**（会直接报错） |
| **Java 字节码目标** | Java 17 | Java 17 | `app/build.gradle.kts` 中 `sourceCompatibility` / `targetCompatibility` = `VERSION_17` |
| **Gradle** | `9.4.1`（Wrapper 自动拉取） | **`9.4.1`** | 由 `gradle/wrapper/gradle-wrapper.properties` 锁定，无需手动全局安装 |
| **Android Gradle Plugin** | `9.0.1` | **`9.0.1`** | 定义于根目录 `build.gradle.kts` |
| **Kotlin & Compose Plugin** | `2.2.10` | **`2.2.10`** | `org.jetbrains.kotlin.plugin.compose` `2.2.10` + Compose BOM `2025.05.00` |
| **Android SDK Platform** | **API 36 (`android-36`)** | **`platforms;android-36`** | `compileSdk = 36`、`targetSdk = 36`、`minSdk = 26` (Android 8.0+) |
| **Android Build-Tools** | `36.0.0` | **`36.0.0` / `36.1.0`** | 需与 API 36 平台配套安装 |
| **Android Platform-Tools** | 任意现代版本 | `adb` latest | 真机安装、日志调试与截屏需要 |
| **内存与磁盘** | ≥ 8 GB RAM，≥ 3 GB 可用磁盘 | ≥ 16 GB RAM | `gradle.properties` 配置 `org.gradle.jvmargs=-Xmx3072m` |
| **网络环境** | 可访问 `dl.google.com`、`repo1.maven.org`、`services.gradle.org` | 必要时配置 HTTP 代理 | 首次编译需拉取 Gradle 9.4.1 与 Maven 依赖 |

### 2. 核心三方库版本（`app/build.gradle.kts`）

- **Jetpack Compose BOM**: `2025.05.00` (`ui`, `foundation`, `material3`, `material-icons-extended`)
- **AndroidX**: `core-ktx:1.16.0`, `lifecycle-*:2.9.0`, `activity-compose:1.10.1`, `webkit:1.13.0`, `documentfile:1.1.0`, `browser:1.8.0`
- **协程与网络**: `kotlinx-coroutines-android:1.10.2`, `okhttp:4.12.0`
- **文档解析**: `pdfbox-android:2.0.27.0`, `jsoup:1.18.3`
- **单元测试**: `junit:4.13.2`, `kotlinx-coroutines-test:1.10.2`, `org.json:20240303`

### 3. 安装 Android SDK 所需组件（若尚未安装 API 36）

```bash
# 使用 Android Studio SDK Manager 或 sdkmanager 命令行安装
sdkmanager "platforms;android-36" "build-tools;36.0.0" "platform-tools"
```

### 4. 配置本机 SDK 路径

在仓库根目录新建 `local.properties`（已被 `.gitignore` 忽略，切勿提交到仓库）：

```properties
# Windows 示例（反斜杠和冒号需转义）
sdk.dir=C\:\\Users\\<YourUser>\\AppData\\Local\\Android\\Sdk

# Linux / macOS 示例
# sdk.dir=/home/<YourUser>/Android/Sdk
# sdk.dir=/Users/<YourUser>/Library/Android/sdk
```

> 也可以不建 `local.properties`，直接设置系统环境变量 `ANDROID_HOME`（或 `ANDROID_SDK_ROOT`）指向 Android SDK 目录。

### 5. 一键运行单元测试与编译 APK

#### Windows (PowerShell)

```powershell
# 1. 克隆仓库
git clone https://github.com/FDlucifer/droidNeoread.git
cd droidNeoread

# 2. 指定 JDK 21（或 JDK 17+，避免命中系统默认的 JDK 8）
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

# 3. 验证 JDK 版本
java -version

# 4. 运行全部本地单元测试 + 编译 Debug APK（带调试签名，可直接安装）
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon

# 如需通过本地 HTTP 代理拉取 Gradle/Maven 依赖，可追加：
# .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=10808 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=10808
```

#### Linux / macOS (Bash / Zsh)

```bash
git clone https://github.com/FDlucifer/droidNeoread.git
cd droidNeoread

export JAVA_HOME=/path/to/jdk-21
chmod +x ./gradlew
./gradlew testDebugUnitTest assembleDebug --no-daemon
```

编译产物路径：

- Debug APK（直接可安装）：`app/build/outputs/apk/debug/app-debug.apk`
- 单元测试报告：`app/build/reports/tests/testDebugUnitTest/index.html`

### 6. 构建正式签名 Release APK（可选）

`app/build.gradle.kts` 默认不绑定任何私有 keystore（避免密钥泄露）。如需自行打正式签名 Release 包：

```powershell
# 1. 生成自用 keystore（务必妥善本地保管，禁止提交到 Git！）
keytool -genkeypair -v -keystore my-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias neoread

# 2. 编译未签名 Release APK
.\gradlew.bat assembleRelease --no-daemon

# 3. 使用 Android SDK build-tools 中的 apksigner 签名并对齐
zipalign -v -p 4 app\build\outputs\apk\release\app-release-unsigned.apk app-release-aligned.apk
apksigner sign --ks my-release.jks --ks-key-alias neoread --out DroidNeoRead-release-signed.apk app-release-aligned.apk
```

### 7. ADB 真机安装与调试

```powershell
# 检查设备连接
adb devices -l

# 安装编译好的 APK（覆盖安装保留本地书库与配置）
adb install -r app\build\outputs\apk\debug\app-debug.apk

# 启动主界面
adb shell am start -n xyz.lucifer11.neoread.debug/xyz.lucifer11.neoread.MainActivity
```

> **直接下载体验**：不想折腾编译环境？直接前往 [GitHub Releases](https://github.com/FDlucifer/droidNeoread/releases) 下载最新预编译 APK 与 SHA-256 校验值！

---

## 源码架构总览

```text
app/src/main/java/xyz/lucifer11/neoread/
├── MainActivity.kt                  # 单 Activity 入口、外部文件 ACTION_VIEW 接收、音量键翻页
├── NeoReadApp.kt                    # 依赖容器 AppContainer、KernelSU 进程级加速初始化
├── data/
│   ├── db/NeoReadDatabase.kt        # SQLite v2 (64MB MMAP / WAL) 文档库、书签笔记、会话、译文缓存
│   ├── model/                       # DocumentModels / AnnotationModels / AiModels / NetworkModels
│   ├── prefs/SettingsStore.kt       # 本地配置与三通道 AI 凭证私有持久化
│   └── repository/                  # LibraryRepository / AiRepository / SampleDocumentGenerator
├── engine/
│   ├── BookEngine.kt                # 统一流式阅读引擎抽象与格式工厂 EngineFactory
│   ├── PdfBookEngine.kt             # 原生 PdfRenderer + PdfBox 磁盘模式文本/目录提取
│   ├── EpubBookEngine.kt            # ZipFile 随机流式 EPUB2/3 解析
│   ├── MobiBookEngine.kt            # 自研 PalmDB / LZ77 / HUFF-CDIC / EXTH 引擎
│   ├── TextBookEngine.kt            # 字节偏移分块 TXT/Markdown 引擎
│   ├── OutlineParser.kt             # README.md 动态分类大纲解析与回写
│   ├── CommandAndCitationParser.kt  # NeoVim `:` 命令面板与 `[P.N]`/`[§N]` 引用解析
│   └── TranslatedPdfExporter.kt     # 精排中文/双语译文 PDF 导出器
├── network/
│   ├── NativeAiAuthManager.kt       # ChatGPT Codex OAuth PKCE / auth.json / Gemini / DeepSeek 认证与模型发现
│   ├── AiStreamingClient.kt         # 原生三通道 SSE 流式客户端
│   ├── TranslationService.kt        # AI 精翻 + 免登录备用翻译 + SQLite v2 缓存管理
│   ├── BookCatalogClient.kt         # arXiv / Gutendex / OPDS 1.2 目录抓取
│   └── StreamingDownloader.kt       # 流式下载队列
├── system/
│   ├── HardwareTelemetryMonitor.kt  # Root su 批量探测 + 非 Root 降级硬件/传感器遥测引擎
│   └── KernelPerformanceBooster.kt  # KernelSU renice / ionice / oom_adj / cpuset / Turbo / ART AOT
└── ui/
    ├── navigation/NeoReadNavHost.kt # 底部 5 Tab 终端导航 + PixelHudTicker + Gargantua/CRT 叠层
    ├── library/                     # 双库、动态大纲与导入界面
    ├── reader/                      # 阅读器、PdfReaderCanvas、HtmlChapterWebView、抽屉与命令面板
    ├── downloader/                  # NETFETCH 网络抓书界面
    ├── ai/                          # AI_CORE 纯原生三通道对话与账号面板
    ├── telemetry/                   # HW_MON 8-bit 像素示波器与 KernelSU 调优工作台
    ├── settings/                    # SYS_CFG 主题、缓存优化器与系统设置
    └── theme/                       # 0xFD 赛博暗红设计系统、Gargantua 氛围与 CRT 扫描线
```

---

## 致谢与灵感

- 双库助读与动态大纲理念参考：[cynicalight/NeoRead](https://github.com/cynicalight/NeoRead)
- 赛博暗红视觉系统 1:1 致敬：[lucifer11.xyz](https://lucifer11.xyz) (`0xfd's blog`)
