package com.kormi.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.kormi.assistant.core.ExecutionController

class KormiAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: KormiAccessibilityService? = null
            private set

        var onRecordedEvent: ((packageName: String, eventType: String, targetText: String, viewId: String, cx: Int, cy: Int) -> Unit)? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {
        ExecutionController.stopAll()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val listener = onRecordedEvent ?: return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg == packageName) return // Ignore Kormi's own UI during Teach recording

        val eventName = when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> "TAP"
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> "TYPE"
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> "SCROLL"
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "APP_SWITCH"
            else -> return
        }

        val source = event.source
        val rect = Rect()
        source?.getBoundsInScreen(rect)
        val label = event.text?.joinToString(" ")?.trim().orEmpty()
            .ifEmpty { source?.text?.toString().orEmpty() }
            .ifEmpty { source?.contentDescription?.toString().orEmpty() }
        val viewId = source?.viewIdResourceName.orEmpty()
        source?.recycle()

        listener(pkg, eventName, label, viewId, rect.centerX(), rect.centerY())
    }

    fun tapAt(x: Float, y: Float): Boolean {
        if (ExecutionController.isCancelled()) return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 90))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun scrollDirection(direction: String): Boolean {
        if (ExecutionController.isCancelled()) return false
        val metrics = resources.displayMetrics
        val cx = metrics.widthPixels / 2f
        val h = metrics.heightPixels.toFloat()
        val path = Path()
        when (direction.lowercase()) {
            "up", "উপরে" -> {
                path.moveTo(cx, h * 0.30f)
                path.lineTo(cx, h * 0.75f)
            }
            else -> {
                path.moveTo(cx, h * 0.75f)
                path.lineTo(cx, h * 0.30f)
            }
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 320))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun tapByTextOrId(query: String, viewIdHint: String = ""): Boolean {
        if (ExecutionController.isCancelled()) return false
        val root = rootInActiveWindow ?: return false
        val target = findNode(root, query, viewIdHint) ?: return false
        if (target.isClickable) {
            return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        val rect = Rect()
        target.getBoundsInScreen(rect)
        return tapAt(rect.centerX().toFloat(), rect.centerY().toFloat())
    }

    fun typeIntoFocusedOrEditable(text: String): Boolean {
        if (ExecutionController.isCancelled()) return false
        val root = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    private fun findNode(node: AccessibilityNodeInfo, query: String, viewIdHint: String): AccessibilityNodeInfo? {
        val nodeText = node.text?.toString().orEmpty()
        val nodeDesc = node.contentDescription?.toString().orEmpty()
        val nodeId = node.viewIdResourceName.orEmpty()

        if (viewIdHint.isNotBlank() && nodeId == viewIdHint) return node
        if (query.isNotBlank() && (nodeText.contains(query, true) || nodeDesc.contains(query, true))) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val match = findNode(child, query, viewIdHint)
            if (match != null) return match
        }
        return null
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstEditable(child)
            if (found != null) return found
        }
        return null
    }
}
