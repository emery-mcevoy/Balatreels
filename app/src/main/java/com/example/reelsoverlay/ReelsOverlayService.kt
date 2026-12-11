package com.example.reelsoverlay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlin.math.abs

class ReelsOverlayService : AccessibilityService() {

    private lateinit var windowManager: WindowManager
    private var webView: WebView? = null
    private lateinit var layoutParams: WindowManager.LayoutParams

    private val game = RogueliteGameEngine()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentCreator = ""
    private var currentCaption = ""
    private var currentLikes = 0L
    private var currentComments = 0L
    private var currentIsAd = false
    private var currentCommentsDrawer = false
    private var visibleCommentLines = mutableListOf<String>()
    private var allScreenText = ""
    private var reelStartMs = System.currentTimeMillis()
    private var reelIndex = 0
    private var lastReelSignature = ""
    private var lastScrollCommitMs = 0L
    private var hudExpanded = false

    private val ticker = object : Runnable {
        override fun run() {
            val tel = buildCurrentTelemetry()
            game.evaluateActiveReel(tel)
            pushStateToHud(tel)
            mainHandler.postDelayed(this, 200L)
        }
    }

    private val busListener: () -> Unit = {
        mainHandler.post {
            val tel = buildCurrentTelemetry()
            game.evaluateActiveReel(tel)
            pushStateToHud(tel)
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        webView = WebView(this).apply {
            setBackgroundColor(0x00000000)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            addJavascriptInterface(HudBridge(), "AndroidGame")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    pushStateToHud(buildCurrentTelemetry())
                }
            }
            loadUrl("file:///android_asset/game_hud.html")
        }

        val dm = resources.displayMetrics
        layoutParams = WindowManager.LayoutParams(
            dm.widthPixels,
            (dm.heightPixels * 0.34).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
        }

        var dragStartX = 0
        var dragStartY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        webView?.setOnTouchListener { _, event ->
            if (!hudExpanded) {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        dragStartX = layoutParams.x
                        dragStartY = layoutParams.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - initialTouchX).toInt()
                        val dy = (event.rawY - initialTouchY).toInt()
                        if (abs(dx) > 12 || abs(dy) > 12) {
                            layoutParams.x = dragStartX + dx
                            layoutParams.y = dragStartY + dy
                            windowManager.updateViewLayout(webView, layoutParams)
                        }
                    }
                }
            }
            false
        }

        windowManager.addView(webView, layoutParams)
        SharedMediaPipeBus.addListener(busListener)
        mainHandler.post(ticker)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val root = rootInActiveWindow ?: return
        parseAccessibilityTree(root)

        val sig = "$currentCreator|${currentCaption.take(48)}"
        val now = System.currentTimeMillis()
        if (sig.isNotBlank() && sig != "|" && sig != lastReelSignature && now - lastScrollCommitMs > 650L) {
            if (lastReelSignature.isNotEmpty()) {
                val finishedTel = buildCurrentTelemetry()
                val shouldAutoSwipe = game.commitReelScrolled(finishedTel)
                if (shouldAutoSwipe) {
                    scheduleAutoSwipeNext(autoLike = game.lifeReviewAutoRemaining > 0)
                }
            }
            lastReelSignature = sig
            lastScrollCommitMs = now
            reelIndex++
            reelStartMs = now
            SharedMediaPipeBus.resetPerReel()
        }

        val tel = buildCurrentTelemetry()
        game.evaluateActiveReel(tel)
        pushStateToHud(tel)
    }

    private fun parseAccessibilityTree(root: AccessibilityNodeInfo) {
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels
        val bounds = Rect()

        var foundCreator = ""
        var foundCaption = ""
        var foundLikes = currentLikes
        var foundComments = currentComments
        var foundAd = false
        var drawerOpen = false
        val commentsList = mutableListOf<String>()
        val textBlob = StringBuilder()

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null) return
            node.getBoundsInScreen(bounds)
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()

            if (txt.isNotEmpty()) {
                textBlob.append(txt).append(' ')
            }
            if (desc.isNotEmpty()) {
                textBlob.append(desc).append(' ')
            }

            if (txt.equals("Sponsored", ignoreCase = true) || desc.contains("Sponsored", ignoreCase = true)) {
                foundAd = true
            }
            if (txt.equals("Comments", ignoreCase = true) && bounds.top < screenH * 0.45) {
                drawerOpen = true
            }

            if (bounds.left > screenW * 0.72 && bounds.top in (screenH * 0.35).toInt()..(screenH * 0.88).toInt()) {
                val combined = "$desc $txt"
                if (combined.contains("like", ignoreCase = true)) {
                    extractCompactMetric(combined)?.let { foundLikes = it }
                } else if (combined.contains("comment", ignoreCase = true)) {
                    extractCompactMetric(combined)?.let { foundComments = it }
                }
            }

            if (bounds.left < screenW * 0.65 && bounds.top in (screenH * 0.68).toInt()..(screenH * 0.86).toInt()) {
                if (txt.startsWith("@") || (txt.length in 3..30 && !txt.contains(" ") && txt.all { it.isLetterOrDigit() || it == '_' || it == '.' })) {
                    if (foundCreator.isEmpty()) foundCreator = if (txt.startsWith("@")) txt else "@$txt"
                }
            }

            if (bounds.top in (screenH * 0.76).toInt()..(screenH * 0.94).toInt() && txt.length > 10) {
                if (foundCaption.isEmpty()) foundCaption = txt
            }

            if (drawerOpen && bounds.top in (screenH * 0.25).toInt()..(screenH * 0.85).toInt() && txt.length > 4) {
                commentsList.add(txt)
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
            }
        }

        traverse(root)

        if (foundCreator.isNotEmpty()) currentCreator = foundCreator
        if (foundCaption.isNotEmpty()) currentCaption = foundCaption
        currentLikes = foundLikes
        currentComments = foundComments
        currentIsAd = foundAd
        currentCommentsDrawer = drawerOpen
        visibleCommentLines = commentsList
        allScreenText = textBlob.toString().trim()
    }

    private fun extractCompactMetric(raw: String): Long? {
        val m = Regex("(\\d+(?:\\.\\d+)?)\\s*([KkMmBb])?").find(raw) ?: return null
        val num = m.groupValues[1].toDoubleOrNull() ?: return null
        val mult = when (m.groupValues[2].uppercase()) {
            "K" -> 1_000.0
            "M" -> 1_000_000.0
            "B" -> 1_000_000_000.0
            else -> 1.0
        }
        return (num * mult).toLong()
    }

    private fun buildCurrentTelemetry(): ReelTelemetry {
        val now = System.currentTimeMillis()
        val watchSec = (now - reelStartMs) / 1000.0
        val aiHeuristic = currentCreator.contains("ai", ignoreCase = true) ||
            currentCreator.contains("bot", ignoreCase = true) ||
            currentCreator.contains("gen", ignoreCase = true)

        return ReelTelemetry(
            reelIndex = reelIndex,
            creator = currentCreator,
            isAd = currentIsAd,
            likesCount = currentLikes,
            commentsCount = currentComments,
            captionText = currentCaption,
            ocrAndUiText = allScreenText,
            visibleComments = visibleCommentLines,
            commentsDrawerOpen = currentCommentsDrawer,
            watchSeconds = watchSec,
            exactDurationSec = watchSec,
            detectedObjects = SharedMediaPipeBus.latestObjects,
            personCount = SharedMediaPipeBus.latestPersonCount,
            catCount = SharedMediaPipeBus.latestCatCount,
            animalCount = SharedMediaPipeBus.latestAnimalCount,
            hasSportsBall = SharedMediaPipeBus.latestHasSportsBall,
            greenRatio = SharedMediaPipeBus.latestGreenRatio,
            pinkPurpleRatio = SharedMediaPipeBus.latestPinkPurpleRatio,
            yamnetLabels = SharedMediaPipeBus.latestYamnetLabels,
            spokenTranscript = SharedMediaPipeBus.latestTranscript,
            isAiCreatorHeuristic = aiHeuristic
        )
    }

    private fun scheduleAutoSwipeNext(autoLike: Boolean = false) {
        if (autoLike) {
            mainHandler.postDelayed({ performDoubleTapLike() }, 120L)
            mainHandler.postDelayed({ performSwipeUpGesture() }, 480L)
        } else {
            mainHandler.postDelayed({ performSwipeUpGesture() }, 420L)
        }
    }

    private fun performDoubleTapLike() {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels * 0.5f
        val cy = dm.heightPixels * 0.52f
        val p1 = Path().apply { moveTo(cx, cy) }
        val p2 = Path().apply { moveTo(cx, cy) }
        val s1 = GestureDescription.StrokeDescription(p1, 0L, 40L)
        val s2 = GestureDescription.StrokeDescription(p2, 110L, 40L)
        val gesture = GestureDescription.Builder().addStroke(s1).addStroke(s2).build()
        dispatchGesture(gesture, null, null)
    }

    private fun performSwipeUpGesture() {
        val dm = resources.displayMetrics
        val x = dm.widthPixels * 0.5f
        val startY = dm.heightPixels * 0.78f
        val endY = dm.heightPixels * 0.24f

        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 140L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    private fun pushStateToHud(tel: ReelTelemetry) {
        val json = game.toJsonState(tel)
        val escaped = json.replace("\\", "\\\\").replace("'", "\\'")
        webView?.evaluateJavascript("window.renderGameState && window.renderGameState('$escaped');", null)
    }

    private fun setOverlayExpanded(expanded: Boolean) {
        mainHandler.post {
            hudExpanded = expanded
            val dm = resources.displayMetrics
            if (expanded) {
                layoutParams.x = 0
                layoutParams.y = 0
                layoutParams.width = dm.widthPixels
                layoutParams.height = dm.heightPixels
                layoutParams.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            } else {
                layoutParams.x = 0
                layoutParams.y = 0
                layoutParams.width = dm.widthPixels
                layoutParams.height = (dm.heightPixels * 0.34).toInt()
                layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            }
            windowManager.updateViewLayout(webView, layoutParams)
        }
    }

    inner class HudBridge {
        @JavascriptInterface
        fun setExpanded(expanded: Boolean) {
            setOverlayExpanded(expanded)
        }

        @JavascriptInterface
        fun resolveAlly(recruit: Boolean) {
            mainHandler.post {
                game.resolveAllyOffer(recruit)
                pushStateToHud(buildCurrentTelemetry())
            }
        }

        @JavascriptInterface
        fun buyOffer(offerId: String, customWord: String) {
            mainHandler.post {
                game.buyShopOffer(offerId, customWord)
                pushStateToHud(buildCurrentTelemetry())
            }
        }

        @JavascriptInterface
        fun nextRound() {
            mainHandler.post {
                game.startNextRound()
                setOverlayExpanded(false)
                if (game.lifeReviewAutoRemaining > 0) {
                    scheduleAutoSwipeNext(autoLike = true)
                }
                pushStateToHud(buildCurrentTelemetry())
            }
        }

        @JavascriptInterface
        fun activateItem(itemUid: String) {
            mainHandler.post {
                val startBurst = game.activateItem(itemUid)
                if (startBurst) {
                    setOverlayExpanded(false)
                    scheduleAutoSwipeNext(autoLike = false)
                }
                pushStateToHud(buildCurrentTelemetry())
            }
        }

        @JavascriptInterface
        fun selectTarget(targetUid: String) {
            mainHandler.post {
                game.resolveItemTarget(targetUid)
                pushStateToHud(buildCurrentTelemetry())
            }
        }

        @JavascriptInterface
        fun cancelTarget() {
            mainHandler.post {
                game.cancelItemTarget()
                pushStateToHud(buildCurrentTelemetry())
            }
        }

        @JavascriptInterface
        fun toggleMetaverse() {
            mainHandler.post {
                game.toggleMetaversePower()
                pushStateToHud(buildCurrentTelemetry())
            }
        }

        @JavascriptInterface
        fun respondMultidimensional(accept: Boolean) {
            mainHandler.post {
                game.acceptMultidimensionalSwap(accept)
                pushStateToHud(buildCurrentTelemetry())
            }
        }

        @JavascriptInterface
        fun restartRun() {
            mainHandler.post {
                game.startNewRun()
                setOverlayExpanded(false)
                pushStateToHud(buildCurrentTelemetry())
            }
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        mainHandler.removeCallbacks(ticker)
        SharedMediaPipeBus.removeListener(busListener)
        webView?.let { windowManager.removeView(it) }
        super.onDestroy()
    }
}
