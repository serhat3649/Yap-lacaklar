package com.kutlu.yapilacaklar

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Okuma programında seçili kelimeyi okur; balona dokununca kopyalamaya gerek kalmaz.
 * Sadece balonun göründüğü programlardaki seçimle ilgilenir.
 */
class LugatAccessibility : AccessibilityService() {

    companion object {
        @Volatile private var instance: LugatAccessibility? = null
        @Volatile private var lastSel: String? = null
        @Volatile private var lastAt = 0L

        fun enabled(ctx: Context): Boolean {
            val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val full = "${ctx.packageName}/${LugatAccessibility::class.java.name}"
            val short = "${ctx.packageName}/.LugatAccessibility"
            return s.split(':').any { it.equals(full, true) || it.equals(short, true) }
        }

        /** Şu an seçili metin; ekranda bulunamazsa son 2 dakikadaki seçim. */
        fun selection(): String? {
            instance?.findSelection()?.let { return it }
            return lastSel?.takeIf { System.currentTimeMillis() - lastAt < 120_000 }
        }

        /** Seçimi okuyamazsak seçili düğüme "kopyala" komutu gönderir; pano sonra okunur. */
        fun copySelection(): Boolean = instance?.copyNode() ?: false
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg !in BubbleSettings.pkgs(this)) return
        val text = e.source?.text ?: e.text?.joinToString(" ") ?: return
        val a = minOf(e.fromIndex, e.toIndex)
        val b = maxOf(e.fromIndex, e.toIndex)
        if (a >= 0 && b > a && b <= text.length) {
            lastSel = text.subSequence(a, b).toString()
            lastAt = System.currentTimeMillis()
        }
    }

    private fun roots(): List<AccessibilityNodeInfo> {
        val list = ArrayList<AccessibilityNodeInfo>()
        rootInActiveWindow?.let { list.add(it) }
        runCatching { windows.mapNotNullTo(list) { it.root } }
        return list
    }

    /** Ekrandaki düğümlerde metin seçimi arar (en fazla 3000 düğüm). */
    private fun findSelection(): String? = walk { n ->
        val t = n.text ?: return@walk null
        val a = n.textSelectionStart
        val b = n.textSelectionEnd
        if (a >= 0 && b > a && b <= t.length) t.subSequence(a, b).toString() else null
    }

    private fun copyNode(): Boolean = walk { n ->
        val canCopy = n.actionList.any { it.id == AccessibilityNodeInfo.ACTION_COPY }
        if (canCopy && (n.textSelectionEnd > n.textSelectionStart || n.isFocused || n.isAccessibilityFocused)) {
            if (n.performAction(AccessibilityNodeInfo.ACTION_COPY)) true else null
        } else null
    } ?: false

    private fun <T> walk(check: (AccessibilityNodeInfo) -> T?): T? {
        var seen = 0
        for (root in roots()) {
            val stack = ArrayDeque<AccessibilityNodeInfo>()
            stack.addLast(root)
            while (stack.isNotEmpty() && seen < 3000) {
                val n = stack.removeLast()
                seen++
                check(n)?.let { return it }
                for (i in n.childCount - 1 downTo 0) n.getChild(i)?.let { stack.addLast(it) }
            }
        }
        return null
    }
}
