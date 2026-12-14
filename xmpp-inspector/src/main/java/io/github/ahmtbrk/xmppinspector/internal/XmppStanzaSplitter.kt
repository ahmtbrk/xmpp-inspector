package io.github.ahmtbrk.xmppinspector.internal

/**
 * Splits the incoming XMPP character stream into top-level stanzas.
 * The socket is read in blocks, so one block can hold several stanzas or only a part of one.
 */
internal class XmppStanzaSplitter(private val onStanza: (String) -> Unit) {

    private companion object {
        const val STREAM_OPEN = "<stream:stream"
        const val STREAM_CLOSE = "</stream:stream>"

        // If a stanza never completes (unexpected format), flush it instead of growing forever.
        const val MAX_BUFFER_CHARS = 1_000_000
    }

    private val buffer = StringBuilder()

    fun append(chunk: String) {
        if (chunk.contains(STREAM_OPEN) || chunk.startsWith("<?xml")) {
            // New stream (reconnect): anything left from the old stream is incomplete.
            flushRemainder()
        }
        buffer.append(chunk)
        extract()
        if (buffer.length > MAX_BUFFER_CHARS) flushRemainder()
    }

    /** Drops a partly received stanza. */
    fun reset() {
        buffer.setLength(0)
    }

    private fun flushRemainder() {
        val rest = buffer.toString().trim()
        if (rest.isNotEmpty()) onStanza(rest)
        buffer.setLength(0)
    }

    private fun extract() {
        var depth = 0
        var stanzaStart = -1
        var index = 0
        var consumed = 0
        while (index < buffer.length) {
            val tagStart = buffer.indexOf("<", index)
            if (tagStart < 0) break
            val tagEnd = buffer.indexOf(">", tagStart)
            if (tagEnd < 0) break // tag not complete yet
            val tag = buffer.substring(tagStart, tagEnd + 1)
            index = tagEnd + 1

            when {
                tag.startsWith("<?") || tag.startsWith("<!") -> {
                    if (depth == 0) consumed = index
                }
                depth == 0 && tag.startsWith(STREAM_OPEN) -> {
                    // The stream header is never closed until disconnect: emit it on its own.
                    onStanza(tag)
                    consumed = index
                }
                depth == 0 && tag == STREAM_CLOSE -> {
                    onStanza(tag)
                    consumed = index
                }
                tag.startsWith("</") -> {
                    depth--
                    if (depth == 0 && stanzaStart >= 0) {
                        onStanza(buffer.substring(stanzaStart, index))
                        stanzaStart = -1
                        consumed = index
                    }
                    if (depth < 0) depth = 0
                }
                tag.endsWith("/>") -> {
                    if (depth == 0) {
                        onStanza(tag)
                        consumed = index
                    }
                }
                else -> {
                    if (depth == 0) stanzaStart = tagStart
                    depth++
                }
            }
        }
        if (consumed > 0) buffer.delete(0, consumed)
        // Whitespace keep-alives between stanzas
        if (buffer.isNotEmpty() && buffer.isBlank()) buffer.setLength(0)
    }
}
