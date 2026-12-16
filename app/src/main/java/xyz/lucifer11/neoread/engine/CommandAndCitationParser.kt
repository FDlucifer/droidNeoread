package xyz.lucifer11.neoread.engine

import xyz.lucifer11.neoread.data.model.AiChannel
import xyz.lucifer11.neoread.data.model.ReadingViewMode
import xyz.lucifer11.neoread.data.prefs.ReaderThemeId

/**
 * Hacker / NeoVim-inspired Command Palette parser (`:` commands inside Reader).
 */
sealed class ReaderCommand {
    data class GotoUnit(val unit1Based: Int) : ReaderCommand()
    data class Search(val query: String) : ReaderCommand()
    data class AddBookmark(val label: String) : ReaderCommand()
    data class SwitchViewMode(val mode: ReadingViewMode) : ReaderCommand()
    data class SwitchTheme(val theme: ReaderThemeId) : ReaderCommand()
    data class AskAi(val prompt: String) : ReaderCommand()
    data class SwitchAiChannel(val channel: AiChannel) : ReaderCommand()
    data object TranslateFullDocument : ReaderCommand()
    data object ExportTranslatedPdf : ReaderCommand()
    data object ExportNotes : ReaderCommand()
    data object OpenToc : ReaderCommand()
    data object ShowHelp : ReaderCommand()
    data class Unknown(val raw: String) : ReaderCommand()
}

data class CitationTarget(
    val rawToken: String,
    val isPage: Boolean, // true = [P.12], false = [§3]
    val number: Int
)

object CommandAndCitationParser {
    private val citationRegex = Regex("""\[([Pp]\.|§)\s*(\d+)]""")

    fun parseCommand(rawInput: String): ReaderCommand {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ReaderCommand.ShowHelp

        if (trimmed.startsWith("/")) {
            val q = trimmed.removePrefix("/").trim()
            return if (q.isNotEmpty()) ReaderCommand.Search(q) else ReaderCommand.ShowHelp
        }

        val clean = trimmed.removePrefix(":").trim()
        clean.toIntOrNull()?.let { return ReaderCommand.GotoUnit(it) }

        val parts = clean.split(Regex("\\s+"), limit = 2)
        val cmd = parts[0].lowercase()
        val arg = parts.getOrNull(1)?.trim().orEmpty()

        return when (cmd) {
            "g", "goto", "page", "ch", "p" -> {
                val n = arg.toIntOrNull()
                if (n != null && n > 0) ReaderCommand.GotoUnit(n) else ReaderCommand.Unknown(rawInput)
            }
            "f", "find", "search", "grep" -> {
                if (arg.isNotEmpty()) ReaderCommand.Search(arg) else ReaderCommand.Unknown(rawInput)
            }
            "bm", "bookmark", "mark" -> ReaderCommand.AddBookmark(arg)
            "tr", "bilingual", "bi" -> ReaderCommand.SwitchViewMode(ReadingViewMode.BILINGUAL)
            "trans", "translation" -> ReaderCommand.SwitchViewMode(ReadingViewMode.TRANSLATION)
            "orig", "original" -> ReaderCommand.SwitchViewMode(ReadingViewMode.ORIGINAL)
            "trall", "fulltr", "translate-all" -> ReaderCommand.TranslateFullDocument
            "pdf", "export-pdf", "topdf" -> ReaderCommand.ExportTranslatedPdf
            "theme", "night", "mode" -> {
                val t = when (arg.lowercase()) {
                    "cyber", "0xfd", "dark", "red" -> ReaderThemeId.CYBER_DARK
                    "oled", "void", "black" -> ReaderThemeId.OLED_VOID
                    "amber", "term", "terminal" -> ReaderThemeId.AMBER_TERMINAL
                    "sepia", "paper" -> ReaderThemeId.SEPIA_PAPER
                    "day", "light" -> ReaderThemeId.DAYLIGHT
                    else -> ReaderThemeId.OLED_VOID
                }
                ReaderCommand.SwitchTheme(t)
            }
            "ai", "ask" -> ReaderCommand.AskAi(arg)
            "gpt", "chatgpt" -> ReaderCommand.SwitchAiChannel(AiChannel.CHATGPT)
            "gem", "gemini" -> ReaderCommand.SwitchAiChannel(AiChannel.GEMINI)
            "dsk", "deepseek" -> ReaderCommand.SwitchAiChannel(AiChannel.DEEPSEEK)
            "export", "md" -> ReaderCommand.ExportNotes
            "toc", "outline" -> ReaderCommand.OpenToc
            "help", "h", "?" -> ReaderCommand.ShowHelp
            else -> ReaderCommand.Unknown(rawInput)
        }
    }

    fun extractCitations(markdownText: String): List<CitationTarget> {
        return citationRegex.findAll(markdownText).mapNotNull { m ->
            val kind = m.groupValues[1]
            val num = m.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            CitationTarget(
                rawToken = m.value,
                isPage = kind.startsWith("p", ignoreCase = true),
                number = num
            )
        }.distinctBy { it.rawToken }.toList()
    }
}
