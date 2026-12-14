package io.github.ahmtbrk.xmppinspector.internal

import android.util.Log
import io.github.ahmtbrk.xmppinspector.XmppInspector

/**
 * Backend installed into [XmppInspector] by the inspector module: masks secrets,
 * prints the traffic to logcat (`XMPP_IN|XMPP_OUT`) and records it in [XmppTrafficStore].
 *
 * Uses android.util.Log directly, so stanzas never reach an app's own log files or crash reporting.
 */
internal object XmppTrafficRecorder : XmppInspector.Backend {

    private const val TAG_IN = "XMPP_IN"
    private const val TAG_OUT = "XMPP_OUT"

    // Logcat truncates long lines, so big stanzas are printed in parts.
    private const val MAX_LINE_LENGTH = 3000

    // Login credentials must never be printed or stored.
    private val secretRegexes = listOf(
        Regex("(<(auth|response|challenge)\\b[^>]*urn:ietf:params:xml:ns:xmpp-sasl[^>]*>)[^<]*(</\\2>)"),
        Regex("(<(password|token|digest)\\b[^>]*>)[^<]*(</\\2>)"),
    )

    // The splitters are used by the socket threads and reset from the thread that turns the inspector off.
    private val incomingSplitter = XmppStanzaSplitter { stanza ->
        XmppTrafficStore.add(XmppTrafficStore.Direction.IN, stanza)
    }

    override val isEnabled: Boolean
        get() = XmppInspectorSettings.isEnabled

    override fun setEnabled(enabled: Boolean) {
        if (enabled == XmppInspectorSettings.isEnabled) return
        XmppInspectorSettings.setEnabled(enabled)
        if (!enabled) {
            // A stanza that was half read when recording stopped must not be glued to later traffic.
            synchronized(incomingSplitter) { incomingSplitter.reset() }
            synchronized(outgoingSplitter) { outgoingSplitter.reset() }
        }
        XmppInspectorNotifier.refresh()
    }

    override fun onIncoming(data: String) {
        if (!isEnabled || data.isBlank()) return
        val safe = redact(data)
        print(TAG_IN, safe)
        synchronized(incomingSplitter) { incomingSplitter.append(safe) }
    }

    override fun onOutgoing(xml: String) {
        if (!isEnabled || xml.isBlank()) return
        val safe = redact(xml)
        print(TAG_OUT, safe)
        XmppTrafficStore.add(XmppTrafficStore.Direction.OUT, safe)
    }

    private val outgoingSplitter = XmppStanzaSplitter { stanza ->
        XmppTrafficStore.add(XmppTrafficStore.Direction.OUT, stanza)
    }

    override fun onOutgoingData(data: String) {
        if (!isEnabled || data.isBlank()) return
        val safe = redact(data)
        print(TAG_OUT, safe)
        synchronized(outgoingSplitter) { outgoingSplitter.append(safe) }
    }

    private fun redact(data: String): String {
        val builtIn = secretRegexes.fold(data) { text, regex -> regex.replace(text) { "${it.groupValues[1]}***${it.groupValues[3]}" } }
        return XmppInspector.redactors.fold(builtIn) { text, redactor -> runCatching { redactor.redact(text) }.getOrDefault(text) }
    }

    private fun print(tag: String, data: String) {
        if (data.length <= MAX_LINE_LENGTH) {
            Log.d(tag, data)
            return
        }
        val parts = data.chunked(MAX_LINE_LENGTH)
        parts.forEachIndexed { index, part -> Log.d(tag, "[${index + 1}/${parts.size}] $part") }
    }
}
