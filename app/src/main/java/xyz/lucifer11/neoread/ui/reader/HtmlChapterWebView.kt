package xyz.lucifer11.neoread.ui.reader

import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import xyz.lucifer11.neoread.data.model.HighlightNote
import xyz.lucifer11.neoread.data.model.ReadingViewMode
import xyz.lucifer11.neoread.data.prefs.ReaderSettings
import xyz.lucifer11.neoread.engine.ChapterContent
import xyz.lucifer11.neoread.engine.ResourcePayload
import xyz.lucifer11.neoread.ui.theme.buildReaderChapterCss
import kotlin.math.abs

/**
 * Reflowable & Layout-Preserving Translated Reader for EPUB / MOBI / TXT / Markdown / PDF Reflow.
 *  - Supports crisp Left-Swipe (next chapter/page) & Right-Swipe (prev chapter/page) via native GestureDetector
 *  - Supports left/right edge tap paging & center HUD toggle
 *  - Renders layout-preserving beautified translations (restoring H1/H2/H3/Quote/Code/Caption hierarchy in TRANSLATION mode!)
 *  - Streams embedded ZIP/MOBI images on demand via shouldInterceptRequest
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun HtmlChapterWebView(
    chapter: ChapterContent,
    settings: ReaderSettings,
    viewMode: ReadingViewMode,
    translations: Map<String, String>,
    highlights: List<HighlightNote>,
    initialScrollFraction: Float,
    flashParagraphIndex: Int?,
    onOpenResource: (String) -> ResourcePayload?,
    onSelectionChanged: (String) -> Unit,
    onScrollFractionChanged: (Float) -> Unit,
    onPrevUnit: () -> Unit,
    onNextUnit: () -> Unit,
    onTapCenter: () -> Unit,
    modifier: Modifier = Modifier
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedKey by remember { mutableStateOf("") }
    var hasActiveSelection by remember { mutableStateOf(false) }

    val latestPrev by rememberUpdatedState(onPrevUnit)
    val latestNext by rememberUpdatedState(onNextUnit)
    val latestTapCenter by rememberUpdatedState(onTapCenter)
    val latestSelChanged by rememberUpdatedState(onSelectionChanged)
    val latestScrollChanged by rememberUpdatedState(onScrollFractionChanged)

    val htmlDoc = remember(
        chapter.unitIndex,
        chapter.htmlBody,
        settings.themeId,
        settings.fontSizeSp,
        settings.fontWeight,
        settings.lineHeightMultiplier,
        settings.letterSpacingEm,
        settings.marginHorizontalDp,
        settings.fontFamily
    ) {
        val css = buildReaderChapterCss(settings)
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta charset="utf-8"/>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=3.0"/>
          <style>$css</style>
        </head>
        <body>
          ${chapter.htmlBody}
          <script>
            (function(){
              var scrollTimer = null;
              window.addEventListener('scroll', function() {
                clearTimeout(scrollTimer);
                scrollTimer = setTimeout(function() {
                  var maxScroll = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
                  var frac = Math.min(1, Math.max(0, window.scrollY / maxScroll));
                  if (window.NeoReadBridge) window.NeoReadBridge.onScroll(frac);
                }, 200);
              }, { passive: true });

              document.addEventListener('selectionchange', function() {
                var sel = window.getSelection ? window.getSelection().toString().trim() : '';
                if (window.NeoReadBridge) window.NeoReadBridge.onSelection(sel);
              });

              document.addEventListener('click', function(ev) {
                var sel = window.getSelection ? window.getSelection().toString().trim() : '';
                if (sel.length > 0) return;
                if (ev.target && (ev.target.tagName === 'A' || ev.target.closest('a'))) return;
                var rx = ev.clientX / Math.max(1, window.innerWidth);
                var ry = ev.clientY / Math.max(1, window.innerHeight);
                if (window.NeoReadBridge) {
                  if (rx < 0.16 && ry > 0.15 && ry < 0.85) {
                    window.NeoReadBridge.onEdgePrev();
                  } else if (rx > 0.84 && ry > 0.15 && ry < 0.85) {
                    window.NeoReadBridge.onEdgeNext();
                  } else if (ry > 0.22 && ry < 0.78) {
                    window.NeoReadBridge.onTapCenter();
                  }
                }
              });

              function escHtml(s) {
                return s.replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/\n/g,'<br/>');
              }

              window.nrApplyTranslations = function(mapJson, mode) {
                var map = JSON.parse(mapJson || '{}');
                document.querySelectorAll('.nr-trans-block, .nr-trans-clean').forEach(function(n){ n.remove(); });
                document.querySelectorAll('[data-phash]').forEach(function(el){
                  el.classList.remove('nr-orig-hidden');
                  if (mode === 'ORIGINAL') return;
                  var h = el.getAttribute('data-phash');
                  var idx = el.getAttribute('data-pidx');
                  var btype = el.getAttribute('data-btype') || 'BODY';
                  var tr = map[h];
                  if (!tr) return;
                  if (btype === 'CODE') {
                    // Keep code verbatim in its original code frame without duplicating!
                    return;
                  }
                  var node = document.createElement('div');
                  if (mode === 'TRANSLATION') {
                    // Preserve original publication layout hierarchy (H1/H2/H3/Quote/Caption/List/Body)
                    node.className = 'nr-trans-clean nr-tr-' + btype;
                    node.innerHTML = (btype === 'LIST_ITEM' ? '• ' : '') + escHtml(tr);
                    el.insertAdjacentElement('afterend', node);
                    el.classList.add('nr-orig-hidden');
                  } else {
                    // Bilingual paired card right beneath original block
                    node.className = 'nr-trans-block';
                    node.innerHTML = '<span class="nr-trans-badge">§' + idx + ' // ' + btype + ' · TRANSLATED</span>' + escHtml(tr);
                    el.insertAdjacentElement('afterend', node);
                  }
                });
              };

              window.nrFlashParagraph = function(pidx) {
                var el = document.querySelector('[data-pidx="' + pidx + '"]');
                if (!el) return;
                el.scrollIntoView({ behavior: 'smooth', block: 'center' });
                el.classList.add('nr-cite-flash');
                setTimeout(function(){ el.classList.remove('nr-cite-flash'); }, 2400);
              };

              window.nrScrollToFraction = function(frac) {
                var maxScroll = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
                window.scrollTo(0, Math.round(maxScroll * frac));
              };
            })();
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    val loadKey = "${chapter.unitIndex}_${chapter.htmlBody.hashCode()}_${settings.themeId}_${settings.fontSizeSp}_${settings.fontWeight}_${settings.lineHeightMultiplier}_${settings.letterSpacingEm}_${settings.marginHorizontalDp}_${settings.fontFamily}"

    LaunchedEffect(loadKey, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (lastLoadedKey != loadKey) {
            lastLoadedKey = loadKey
            wv.loadDataWithBaseURL("https://neoread.local/", htmlDoc, "text/html", "UTF-8", null)
        }
    }

    LaunchedEffect(translations, viewMode, webViewRef, loadKey) {
        val wv = webViewRef ?: return@LaunchedEffect
        val mapJson = JSONObject(translations).toString()
        val js = "if(window.nrApplyTranslations){window.nrApplyTranslations(${JSONObject.quote(mapJson)}, '${viewMode.name}');}"
        wv.postDelayed({ wv.evaluateJavascript(js, null) }, 140)
    }

    LaunchedEffect(flashParagraphIndex, webViewRef) {
        val idx = flashParagraphIndex ?: return@LaunchedEffect
        webViewRef?.evaluateJavascript("if(window.nrFlashParagraph){window.nrFlashParagraph($idx);}", null)
    }

    AndroidView(
        modifier = modifier.clipToBounds(),
        factory = { ctx ->
            val container = FrameLayout(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                clipChildren = true
                clipToPadding = true
            }

            val swipeDetector = GestureDetector(
                ctx,
                object : GestureDetector.SimpleOnGestureListener() {
                    override fun onFling(
                        e1: MotionEvent?,
                        e2: MotionEvent,
                        velocityX: Float,
                        velocityY: Float
                    ): Boolean {
                        if (hasActiveSelection || e1 == null) return false
                        val dx = e2.x - e1.x
                        val dy = e2.y - e1.y
                        if (abs(dx) > 105f && abs(dx) > abs(dy) * 1.45f && abs(velocityX) > 260f) {
                            if (dx < 0f) latestNext() else latestPrev()
                            return true
                        }
                        return false
                    }
                }
            )

            val wv = WebView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                this.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    builtInZoomControls = true
                    displayZoomControls = false
                }

                // Track horizontal swipes cleanly while keeping vertical scrolling & text selection smooth
                var downX = 0f
                var downY = 0f
                setOnTouchListener { _, ev ->
                    val handledByFling = swipeDetector.onTouchEvent(ev)
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downX = ev.x
                            downY = ev.y
                        }
                        MotionEvent.ACTION_UP -> {
                            if (!handledByFling && !hasActiveSelection) {
                                val dx = ev.x - downX
                                val dy = ev.y - downY
                                if (abs(dx) > 180f && abs(dx) > abs(dy) * 1.8f) {
                                    if (dx < 0f) latestNext() else latestPrev()
                                    return@setOnTouchListener true
                                }
                            }
                        }
                    }
                    false
                }

                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onSelection(text: String) {
                            post {
                                hasActiveSelection = text.isNotBlank()
                                latestSelChanged(text)
                            }
                        }

                        @JavascriptInterface
                        fun onScroll(fraction: Float) {
                            post { latestScrollChanged(fraction) }
                        }

                        @JavascriptInterface
                        fun onTapCenter() {
                            post { latestTapCenter() }
                        }

                        @JavascriptInterface
                        fun onEdgePrev() {
                            post { latestPrev() }
                        }

                        @JavascriptInterface
                        fun onEdgeNext() {
                            post { latestNext() }
                        }
                    },
                    "NeoReadBridge"
                )
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        val url = request?.url?.toString().orEmpty()
                        if (url.startsWith("https://neoread.local/res/")) {
                            val rel = url.removePrefix("https://neoread.local/res/")
                            val payload = onOpenResource(rel)
                            if (payload != null) {
                                return WebResourceResponse(payload.mimeType, null, payload.stream)
                            }
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (initialScrollFraction > 0.01f) {
                            view?.evaluateJavascript("if(window.nrScrollToFraction){window.nrScrollToFraction($initialScrollFraction);}", null)
                        }
                        val mapJson = JSONObject(translations).toString()
                        view?.evaluateJavascript(
                            "if(window.nrApplyTranslations){window.nrApplyTranslations(${JSONObject.quote(mapJson)}, '${viewMode.name}');}",
                            null
                        )
                    }
                }
            }
            webViewRef = wv
            container.addView(wv)
            container
        }
    )
}
