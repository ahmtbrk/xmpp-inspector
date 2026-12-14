package io.github.ahmtbrk.xmppinspector.smack

import io.github.ahmtbrk.xmppinspector.XmppInspector
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.StringReader
import java.io.StringWriter

/**
 * Runs the traffic through Smack's real debugger pipeline (ObservableReader/Writer, XmppXmlSplitter and
 * XmlPrettyPrinter) and checks that the inspector receives the XML exactly as it was on the wire.
 */
class XmppInspectorSmackDebuggerTest {

    private class RecordingBackend : XmppInspector.Backend {
        override val isEnabled: Boolean = true
        override fun setEnabled(enabled: Boolean) = Unit
        val incoming = StringBuilder()
        val outgoing = StringBuilder()
        override fun onIncoming(data: String) { incoming.append(data) }
        override fun onOutgoing(xml: String) { outgoing.append(xml) }
        override fun onOutgoingData(data: String) { outgoing.append(data) }
    }

    private val backend = RecordingBackend()

    @Before
    fun setUp() {
        XmppInspector.install(backend)
    }

    private val serverStream = "<stream:stream xmlns='jabber:client' xmlns:stream='http://etherx.jabber.org/streams' " +
        "from='example.com' id='abc123' version='1.0' xml:lang='en'>" +
        "<stream:features><mechanisms xmlns='urn:ietf:params:xml:ns:xmpp-sasl'><mechanism>PLAIN</mechanism>" +
        "<mechanism>SCRAM-SHA-1</mechanism></mechanisms></stream:features>" +
        "<success xmlns='urn:ietf:params:xml:ns:xmpp-sasl'/>" +
        "<iq type='result' id='bind_1'><bind xmlns='urn:ietf:params:xml:ns:xmpp-bind'>" +
        "<jid>alice@example.com/phone</jid></bind></iq>" +
        "<message from='bob@example.com/pc' to='alice@example.com/phone' id='m1' type='chat'>" +
        "<body>Hello Alice, how are you?</body><request xmlns='urn:xmpp:receipts'/></message>" +
        "<presence from='bob@example.com/pc'><show>away</show><status>In a meeting</status></presence>" +
        "</stream:stream>"

    private val clientStream = "<stream:stream xmlns='jabber:client' to='example.com' " +
        "xmlns:stream='http://etherx.jabber.org/streams' version='1.0' xml:lang='en'>" +
        "<auth xmlns='urn:ietf:params:xml:ns:xmpp-sasl' mechanism='PLAIN'>AGFsaWNlAHNlY3JldA==</auth>" +
        "<iq id='bind_1' type='set'><bind xmlns='urn:ietf:params:xml:ns:xmpp-bind'><resource>phone</resource></bind></iq>" +
        "<message to='bob@example.com' id='m2' type='chat'><body>Fine, thanks!</body></message>" +
        "<r xmlns='urn:xmpp:sm:3'/>"

    @Test
    fun incomingStreamReachesInspectorUnchanged() {
        val debugger = XmppInspectorSmackDebugger(null)
        val reader = debugger.newConnectionReader(StringReader(serverStream))
        // Small reads, like a socket delivering the stream in pieces.
        val buffer = CharArray(37)
        do {
            val count = reader.read(buffer, 0, buffer.size)
        } while (count >= 0)

        assertEquals(serverStream, backend.incoming.toString())
    }

    @Test
    fun outgoingStreamReachesInspectorUnchanged() {
        val debugger = XmppInspectorSmackDebugger(null)
        val wire = StringWriter()
        val writer = debugger.newConnectionWriter(wire)
        clientStream.chunked(53).forEach { writer.write(it) }
        writer.flush()

        assertEquals(clientStream, wire.toString())
        assertEquals(clientStream, backend.outgoing.toString())
    }
}
