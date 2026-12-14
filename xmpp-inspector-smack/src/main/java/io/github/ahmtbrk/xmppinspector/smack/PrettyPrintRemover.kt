package io.github.ahmtbrk.xmppinspector.smack

/**
 * Undoes the pretty printing Smack applies to the debugger stream.
 *
 * Smack's printer only inserts a line break plus indentation right before a tag or right after one
 * (around text content). Those sequences are dropped; everything else is kept as it is.
 * The previous chunk's last character is remembered because a chunk can start right after a `>`.
 *
 * Limitation: a real line break written right before a tag or right after one inside text content is also
 * removed. XMPP clients and servers rarely send such whitespace.
 */
internal class PrettyPrintRemover {

    private var lastChar: Char = NONE

    fun remove(chunk: CharSequence): String {
        val out = StringBuilder(chunk.length)
        var index = 0
        while (index < chunk.length) {
            val char = chunk[index]
            if (char == '\n') {
                var next = index + 1
                while (next < chunk.length && (chunk[next] == ' ' || chunk[next] == '\t')) next++
                val previous = if (out.isNotEmpty()) out[out.length - 1] else lastChar
                val beforeTag = next < chunk.length && chunk[next] == '<'
                if (beforeTag || previous == '>') {
                    index = next
                    continue
                }
            }
            out.append(char)
            index++
        }
        if (out.isNotEmpty()) lastChar = out[out.length - 1]
        return out.toString()
    }

    private companion object {
        const val NONE = '\u0000'
    }
}
