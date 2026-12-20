package com.example.skydrivevoice

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Reads the active window and performs taps, scrolls, typing and global
 * navigation on behalf of the voice controller.
 */
class ScreenControlService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ScreenControlService? = null
            private set

        private const val MAX_TARGETS = 120
    }

    // Element id -> on-screen bounds, rebuilt every time the screen is described.
    private val targets = mutableListOf<Rect>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    /** Text description of the visible screen, with numbered clickable elements. */
    fun describeScreen(): String {
        val root = rootInActiveWindow ?: return "(aucun écran disponible)"
        targets.clear()
        val sb = StringBuilder()
        collect(root, sb)
        return if (sb.isEmpty()) "(écran vide)" else sb.toString()
    }

    private fun collect(node: AccessibilityNodeInfo?, sb: StringBuilder) {
        if (node == null || targets.size >= MAX_TARGETS) return
        if (node.isVisibleToUser) {
            val label = (node.text?.toString()
                ?: node.contentDescription?.toString()
                ?: "").trim().take(80)
            val actionable = node.isClickable || node.isEditable
            val bounds = Rect().also { node.getBoundsInScreen(it) }
            if (actionable && bounds.width() > 0 && bounds.height() > 0) {
                targets.add(bounds)
                val kind = if (node.isEditable) "champ" else "élément"
                sb.append("[${targets.size - 1}] $kind: $label\n")
            } else if (label.isNotEmpty()) {
                sb.append("texte: $label\n")
            }
        }
        for (i in 0 until node.childCount) {
            collect(node.getChild(i), sb)
        }
    }

    /** Captures the whole screen as a bitmap (null on failure). Callback runs on the main thread. */
    fun captureScreen(done: (Bitmap?) -> Unit) {
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val bitmap = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                    ?.copy(Bitmap.Config.ARGB_8888, false)
                result.hardwareBuffer.close()
                done(bitmap)
            }

            override fun onFailure(errorCode: Int) = done(null)
        })
    }

    /** Taps the element with the given id from the last describeScreen(). */
    fun tap(id: Int, done: (Boolean) -> Unit): Boolean {
        val r = targets.getOrNull(id) ?: return false
        val path = Path().apply {
            moveTo(r.exactCenterX(), r.exactCenterY())
            lineTo(r.exactCenterX(), r.exactCenterY())
        }
        dispatch(path, 60L, done)
        return true
    }

    /** Scrolls the page. "down" reveals content below (finger moves up). */
    fun scroll(down: Boolean, done: (Boolean) -> Unit) {
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f
        val path = Path().apply {
            if (down) {
                moveTo(x, m.heightPixels * 0.7f)
                lineTo(x, m.heightPixels * 0.3f)
            } else {
                moveTo(x, m.heightPixels * 0.3f)
                lineTo(x, m.heightPixels * 0.7f)
            }
        }
        dispatch(path, 300L, done)
    }

    /** Types text into the currently focused input field, if any. */
    fun typeText(text: String): Boolean {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun back() = performGlobalAction(GLOBAL_ACTION_BACK)

    fun home() = performGlobalAction(GLOBAL_ACTION_HOME)

    private fun dispatch(path: Path, durationMs: Long, done: (Boolean) -> Unit) {
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = done(true)
            override fun onCancelled(gestureDescription: GestureDescription?) = done(false)
        }, null)
    }
}
