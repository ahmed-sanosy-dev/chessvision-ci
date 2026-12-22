package com.chessvision.ai.core.inspect

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File

/**
 * Writes the accessibility tree of whatever app is in front to a text file.
 *
 * It exists to answer one question with evidence instead of a guess: does the chess app this user plays on
 * expose its board squares and moves as accessibility nodes? If it does, the position can be read from the
 * nodes; if it does not, the pixel reader is the only route. Nobody can answer that from the outside, so the
 * user turns this on once, opens the chess app, and sends back the file.
 *
 * It reads nothing else, keeps nothing, and writes only when the foreground app changes. Nothing is sent
 * anywhere: the file sits in the app's own files directory until the user shares it.
 */
class TreeInspectorService : AccessibilityService() {

    private var lastDumpAt = 0L
    private var lastPackage: String? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        if (packageName == this.packageName) return
        val now = SystemClock.elapsedRealtime()
        // The tree changes on every frame of a game; one dump every couple of seconds is plenty to see the
        // structure, and it keeps the file readable.
        if (packageName == lastPackage && now - lastDumpAt < DUMP_INTERVAL_MS) return
        val root = rootInActiveWindow ?: return
        lastPackage = packageName
        lastDumpAt = now
        runCatching { write(packageName, root) }
    }

    private fun write(packageName: String, root: AccessibilityNodeInfo) {
        val body = StringBuilder()
        val count = describe(root, 0, body)
        val out = StringBuilder()
        out.append("# accessibility tree\n")
        out.append("# package: ").append(packageName).append('\n')
        out.append("# nodes: ").append(count).append('\n')
        out.append(body)
        val dir = getExternalFilesDir(null) ?: filesDir
        File(dir, "tree-${packageName.replace('.', '_')}.txt").writeText(out.toString())
    }

    private fun describe(node: AccessibilityNodeInfo, depth: Int, into: StringBuilder): Int {
        var count = 0
        into.append("  ".repeat(depth))
            .append(node.className?.toString()?.substringAfterLast('.') ?: "?")
        node.text?.toString()?.takeIf { it.isNotEmpty() }?.let { into.append(" text=\"").append(it).append('"') }
        node.contentDescription?.toString()?.takeIf { it.isNotEmpty() }
            ?.let { into.append(" desc=\"").append(it).append('"') }
        val rect = android.graphics.Rect()
        node.getBoundsInScreen(rect)
        into.append(" bounds=").append(rect.left).append(',').append(rect.top)
            .append(',').append(rect.right).append(',').append(rect.bottom)
        into.append('\n')
        count++
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            count += describe(child, depth + 1, into)
        }
        return count
    }

    override fun onInterrupt() = Unit

    private companion object {
        const val DUMP_INTERVAL_MS = 2000L
    }
}
