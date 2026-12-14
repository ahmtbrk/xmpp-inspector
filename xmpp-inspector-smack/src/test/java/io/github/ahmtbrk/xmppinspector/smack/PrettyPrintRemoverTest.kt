package io.github.ahmtbrk.xmppinspector.smack

import org.junit.Assert.assertEquals
import org.junit.Test

class PrettyPrintRemoverTest {

    @Test
    fun removesIndentationAroundTagsAndText() {
        val pretty = "<message to='a@b'>\n  <body>\n    hi there\n  </body>\n  <x xmlns='u:x'/>\n</message>"
        assertEquals("<message to='a@b'><body>hi there</body><x xmlns='u:x'/></message>", PrettyPrintRemover().remove(pretty))
    }

    @Test
    fun remembersLastCharacterAcrossChunks() {
        val remover = PrettyPrintRemover()
        val result = remover.remove("<message><body>") + remover.remove("\n    hi") + remover.remove("\n  </body>") +
            remover.remove("\n</message>")
        assertEquals("<message><body>hi</body></message>", result)
    }

    @Test
    fun keepsLineBreaksInsideText() {
        assertEquals("<body>line 1\nline 2</body>", PrettyPrintRemover().remove("<body>line 1\nline 2</body>"))
    }
}
