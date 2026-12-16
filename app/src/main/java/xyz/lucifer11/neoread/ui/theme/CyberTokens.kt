package xyz.lucifer11.neoread.ui.theme

import androidx.compose.ui.graphics.Color
import xyz.lucifer11.neoread.data.prefs.ReaderFontFamily
import xyz.lucifer11.neoread.data.prefs.ReaderSettings
import xyz.lucifer11.neoread.data.prefs.ReaderThemeId

/**
 * Exact design tokens extracted from https://lucifer11.xyz/css/cyberpunk.css (0xfd's blog).
 */
object CyberColors {
    val Ink = Color(0xFF0A080B)             // --ink
    val Panel = Color(0xFF110E14)           // --panel
    val CardBg = Color(0xFF191219)          // --card-bg-color
    val Red = Color(0xFFFF5267)             // --red
    val RedLight = Color(0xFFFF9AA5)        // --red-light
    val Line = Color(0xFF48252C)            // --line
    val LineActive = Color(0xFFA34453)      // border-top-color
    val LineBright = Color(0xFFF4697C)      // hover border
    val Muted = Color(0xFFC5ADB5)           // --muted
    val Text = Color(0xFFEFE3E7)            // --text-color
    val Brand = Color(0xFFFFF2F4)           // --brand-color
    val Subtitle = Color(0xFFF4C3CE)        // .site-subtitle
    val MenuActiveBg = Color(0xFF28151B)    // --menu-item-bg-color
    val BtnBg = Color(0xFF221016)           // --btn-default-bg
    val BtnText = Color(0xFFFFB1BC)         // --btn-default-color
    val BtnBorder = Color(0xFF74303D)       // --btn-default-border-color
    val BtnHoverBg = Color(0xFF491A26)      // --btn-default-hover-bg
    val CodeBg = Color(0xFF150F17)          // --highlight-background
    val CodeGutter = Color(0xFF20151E)      // --highlight-gutter-background
    val QuoteBg = Color(0xFF23141D)         // blockquote background
    val SelectionBg = Color(0xFF9B3344)     // ::selection
    val HeadbandStart = Color(0xFF3E1823)
    val HeadbandMid = Color(0xFFAE394F)
    val HeadbandEnd = Color(0xFFF36A78)
    val Notch0 = Color(0xFFF86374)          // .post-block::before pixel 0
    val Notch1 = Color(0xFFB6495B)          // pixel 1
    val Notch2 = Color(0xFF6F2E3D)          // pixel 2
    val HorizonGlow = Color(0xFF63242E)
    val HorizonMid = Color(0xFF1A0D14)
    val Keyword = Color(0xFFFF8297)
    val StringLiteral = Color(0xFFE7BC9B)
    val NumberLiteral = Color(0xFFDAB3E0)
    val Success = Color(0xFF4CD98C)
    val Warning = Color(0xFFF2A65A)
    val Info = Color(0xFF56D4DD)
}

data class ReaderPalette(
    val id: ReaderThemeId,
    val bg: Color,
    val panel: Color,
    val card: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val accentSoft: Color,
    val border: Color,
    val codeBg: Color,
    val quoteBg: Color,
    val isDark: Boolean,
    // CSS hex values for WebView chapter rendering
    val cssBg: String,
    val cssPanel: String,
    val cssText: String,
    val cssMuted: String,
    val cssAccent: String,
    val cssAccentLight: String,
    val cssLine: String,
    val cssCodeBg: String,
    val cssQuoteBg: String
)

fun paletteFor(themeId: ReaderThemeId): ReaderPalette = when (themeId) {
    ReaderThemeId.CYBER_DARK -> ReaderPalette(
        id = themeId,
        bg = CyberColors.Ink,
        panel = CyberColors.Panel,
        card = CyberColors.CardBg,
        text = CyberColors.Text,
        muted = CyberColors.Muted,
        accent = CyberColors.Red,
        accentSoft = CyberColors.RedLight,
        border = CyberColors.Line,
        codeBg = CyberColors.CodeBg,
        quoteBg = CyberColors.QuoteBg,
        isDark = true,
        cssBg = "#0a080b",
        cssPanel = "#110e14",
        cssText = "#efe3e7",
        cssMuted = "#c5adb5",
        cssAccent = "#ff5267",
        cssAccentLight = "#ff9aa5",
        cssLine = "#48252c",
        cssCodeBg = "#150f17",
        cssQuoteBg = "#23141d"
    )
    ReaderThemeId.OLED_VOID -> ReaderPalette(
        id = themeId,
        bg = Color(0xFF000000),
        panel = Color(0xFF080609),
        card = Color(0xFF100C12),
        text = Color(0xFFDCD0D5),
        muted = Color(0xFF9F8891),
        accent = CyberColors.Red,
        accentSoft = CyberColors.RedLight,
        border = Color(0xFF351A20),
        codeBg = Color(0xFF0C080E),
        quoteBg = Color(0xFF180D13),
        isDark = true,
        cssBg = "#000000",
        cssPanel = "#080609",
        cssText = "#dcd0d5",
        cssMuted = "#9f8891",
        cssAccent = "#ff5267",
        cssAccentLight = "#ff9aa5",
        cssLine = "#351a20",
        cssCodeBg = "#0c080e",
        cssQuoteBg = "#180d13"
    )
    ReaderThemeId.AMBER_TERMINAL -> ReaderPalette(
        id = themeId,
        bg = Color(0xFF0C0906),
        panel = Color(0xFF15100B),
        card = Color(0xFF1D160F),
        text = Color(0xFFF3D5A5),
        muted = Color(0xFFB59469),
        accent = Color(0xFFFF9E44),
        accentSoft = Color(0xFFFFC58A),
        border = Color(0xFF47311B),
        codeBg = Color(0xFF18120B),
        quoteBg = Color(0xFF251A10),
        isDark = true,
        cssBg = "#0c0906",
        cssPanel = "#15100b",
        cssText = "#f3d5a5",
        cssMuted = "#b59469",
        cssAccent = "#ff9e44",
        cssAccentLight = "#ffc58a",
        cssLine = "#47311b",
        cssCodeBg = "#18120b",
        cssQuoteBg = "#251a10"
    )
    ReaderThemeId.SEPIA_PAPER -> ReaderPalette(
        id = themeId,
        bg = Color(0xFFF3EBD9),
        panel = Color(0xFFEBE0C8),
        card = Color(0xFFF8F2E4),
        text = Color(0xFF281F1D),
        muted = Color(0xFF6B5955),
        accent = Color(0xFFB8293E),
        accentSoft = Color(0xFFD94C5F),
        border = Color(0xFFCBBBA2),
        codeBg = Color(0xFFE7DBC2),
        quoteBg = Color(0xFFEADDC4),
        isDark = false,
        cssBg = "#f3ebd9",
        cssPanel = "#ebe0c8",
        cssText = "#281f1d",
        cssMuted = "#6b5955",
        cssAccent = "#b8293e",
        cssAccentLight = "#d94c5f",
        cssLine = "#cbbba2",
        cssCodeBg = "#e7dbc2",
        cssQuoteBg = "#eaddc4"
    )
    ReaderThemeId.DAYLIGHT -> ReaderPalette(
        id = themeId,
        bg = Color(0xFFF8F4F5),
        panel = Color(0xFFEEE6E8),
        card = Color(0xFFFFFFFF),
        text = Color(0xFF181014),
        muted = Color(0xFF63535A),
        accent = Color(0xFFC72540),
        accentSoft = Color(0xFFE34F66),
        border = Color(0xFFD4C1C6),
        codeBg = Color(0xFFEDE4E7),
        quoteBg = Color(0xFFF2E6E9),
        isDark = false,
        cssBg = "#f8f4f5",
        cssPanel = "#eee6e8",
        cssText = "#181014",
        cssMuted = "#63535a",
        cssAccent = "#c72540",
        cssAccentLight = "#e34f66",
        cssLine = "#d4c1c6",
        cssCodeBg = "#ede4e7",
        cssQuoteBg = "#f2e6e9"
    )
}

fun buildReaderChapterCss(settings: ReaderSettings): String {
    val p = paletteFor(settings.themeId)
    val bodyFont = when (settings.fontFamily) {
        ReaderFontFamily.SERIF -> "'Noto Serif CJK SC', 'Songti SC', Georgia, serif"
        ReaderFontFamily.MONO -> "'JetBrains Mono', 'SFMono-Regular', Consolas, 'Noto Sans CJK SC', monospace"
        ReaderFontFamily.SANS -> "'Noto Sans CJK SC', 'PingFang SC', 'Roboto', system-ui, sans-serif"
    }
    return """
        :root {
            color-scheme: ${if (p.isDark) "dark" else "light"};
            --bg: ${p.cssBg};
            --panel: ${p.cssPanel};
            --text: ${p.cssText};
            --muted: ${p.cssMuted};
            --red: ${p.cssAccent};
            --red-light: ${p.cssAccentLight};
            --line: ${p.cssLine};
            --code-bg: ${p.cssCodeBg};
            --quote-bg: ${p.cssQuoteBg};
            --mono: "JetBrains Mono", "SFMono-Regular", Consolas, "Liberation Mono", monospace;
        }
        * { box-sizing: border-box; }
        html, body {
            margin: 0;
            padding: 0;
            background: var(--bg) !important;
            color: var(--text) !important;
            font-family: $bodyFont;
            font-size: ${settings.fontSizeSp}px;
            font-weight: ${settings.fontWeight};
            line-height: ${settings.lineHeightMultiplier};
            letter-spacing: ${settings.letterSpacingEm}em;
            overflow-x: hidden;
            overflow-wrap: anywhere;
            text-rendering: optimizeLegibility;
            -webkit-font-smoothing: antialiased;
            font-kerning: normal;
        }
        body {
            padding: 20px ${settings.marginHorizontalDp}px 108px ${settings.marginHorizontalDp}px;
        }
        ::selection {
            background: #9b3344;
            color: #ffffff;
        }
        h1, h2, h3, h4, h5, h6 {
            font-family: var(--mono), $bodyFont;
            color: ${if (p.isDark) "#fff2f4" else "#120a0e"} !important;
            font-weight: 700;
            line-height: 1.38;
            letter-spacing: -0.01em;
            margin: 1.45em 0 0.65em 0;
        }
        h1, .nr-tr-H1 {
            font-size: 1.42em;
            font-weight: 700;
            color: ${if (p.isDark) "#fff2f4" else "#120a0e"} !important;
            border-left: 3px solid var(--red);
            padding-left: 11px;
            margin: 1.3em 0 0.7em 0;
            line-height: 1.35;
        }
        h2, .nr-tr-H2 {
            font-size: 1.22em;
            font-weight: 700;
            color: ${if (p.isDark) "#ffecef" else "#1a0e13"} !important;
            border-bottom: 1px solid var(--line);
            padding-bottom: 0.32em;
            margin: 1.25em 0 0.6em 0;
        }
        h3, .nr-tr-H3 {
            font-size: 1.08em;
            font-weight: 600;
            color: var(--red-light) !important;
            margin: 1.1em 0 0.45em 0;
        }
        a { color: var(--red-light) !important; text-decoration: none; border-bottom: 1px dotted var(--line); }
        p { margin: 0 0 1.12em 0; text-align: start; hyphens: auto; -webkit-hyphens: auto; }
        .nr-caption, .nr-tr-CAPTION {
            font-size: 0.88em;
            color: var(--muted) !important;
            padding: 6px 10px;
            border-left: 2px solid var(--line);
            margin: 0.8em 0 1.1em 0;
        }
        img, svg {
            max-width: 100% !important;
            height: auto !important;
            display: block;
            margin: 16px auto;
            border: 1px solid var(--line);
        }
        blockquote, .nr-tr-QUOTE {
            margin: 1.15em 0;
            padding: 11px 14px;
            border-left: 3px solid var(--red);
            background: var(--quote-bg);
            color: var(--text);
        }
        li, .nr-tr-LIST_ITEM {
            margin: 0.35em 0 0.55em 0;
            padding-left: 4px;
        }
        pre, code {
            font-family: var(--mono);
            letter-spacing: 0;
        }
        code {
            background: var(--code-bg);
            color: var(--red-light);
            padding: 1px 5px;
            border: 1px solid var(--line);
            font-size: 0.87em;
        }
        .code-frame {
            margin: 1.2em 0;
            border: 1px solid var(--line);
            border-left: 2px solid var(--red);
            background: var(--code-bg);
        }
        .code-tools {
            padding: 5px 10px;
            border-bottom: 1px solid var(--line);
            background: var(--panel);
            font-family: var(--mono);
            font-size: 11px;
            color: var(--muted);
        }
        pre {
            margin: 1.05em 0;
            padding: 12px;
            overflow-x: auto;
            background: var(--code-bg) !important;
            border: 1px solid var(--line);
            border-left: 2px solid var(--red);
            font-size: 0.84em;
            line-height: 1.62;
        }
        .code-frame pre { margin: 0; border: 0; }
        pre code { background: transparent; border: 0; padding: 0; color: var(--text); }
        table {
            width: 100%;
            border-collapse: collapse;
            margin: 1em 0;
            font-size: 0.88em;
            display: block;
            overflow-x: auto;
        }
        th, td {
            border: 1px solid var(--line);
            padding: 6px 8px;
        }
        hr.nr-break {
            border: 0;
            border-top: 1px dashed var(--line);
            margin: 24px 0;
        }
        /* Bilingual paired translation card beneath original paragraph */
        .nr-trans-block {
            margin: -0.45em 0 1.25em 0;
            padding: 9px 13px;
            border-left: 2px solid var(--red);
            border-top: 1px dashed var(--line);
            background: var(--quote-bg);
            color: ${if (p.isDark) "#f8e6eb" else "#1f1217"};
            font-size: 0.97em;
            line-height: 1.75;
        }
        .nr-trans-badge {
            font-family: var(--mono);
            font-size: 9.5px;
            color: var(--red-light);
            letter-spacing: 0.08em;
            display: block;
            margin-bottom: 4px;
            opacity: 0.85;
        }
        /* Pure Translated beautified publication mode: restores crisp editorial layout */
        .nr-trans-clean {
            margin: 0 0 1.12em 0;
            color: var(--text);
            text-align: start;
        }
        .nr-orig-hidden {
            display: none !important;
        }
        .nr-cite-flash {
            outline: 2px solid var(--red) !important;
            background: rgba(255, 82, 103, 0.24) !important;
            transition: background 0.4s ease;
        }
        mark.nr-hl {
            padding: 1px 2px;
            color: inherit;
            border-bottom: 2px solid var(--red);
        }
    """.trimIndent()
}
