package io.github.ahmtbrk.xmppinspector.smack

import io.github.ahmtbrk.xmppinspector.XmppInspector
import org.jivesoftware.smack.XMPPConnection
import org.jivesoftware.smack.debugger.SmackDebugger
import org.jivesoftware.smack.packet.TopLevelStreamElement
import org.jxmpp.jid.EntityFullJid

/**
 * Forwards a Smack connection's raw XML stream to [XmppInspector].
 *
 * The stream sinks are used rather than the stanza callbacks because only they also carry the stream header,
 * stream features, TLS and SASL negotiation. Smack pretty prints the stream before handing it to the sinks;
 * [PrettyPrintRemover] takes that whitespace out again.
 */
internal class XmppInspectorSmackDebugger(connection: XMPPConnection?) : SmackDebugger(connection) {

    // Smack calls each sink from a single thread (reader or writer), so one remover per direction is enough.
    private val incoming = PrettyPrintRemover()
    private val outgoing = PrettyPrintRemover()

    override fun incomingStreamSink(incomingCharSequence: CharSequence) {
        if (!XmppInspector.isEnabled) return
        XmppInspector.onIncoming(incoming.remove(incomingCharSequence))
    }

    override fun outgoingStreamSink(outgoingCharSequence: CharSequence) {
        if (!XmppInspector.isEnabled) return
        XmppInspector.onOutgoingData(outgoing.remove(outgoingCharSequence))
    }

    override fun userHasLogged(user: EntityFullJid?) = Unit

    override fun onIncomingStreamElement(streamElement: TopLevelStreamElement?) = Unit

    override fun onOutgoingStreamElement(streamElement: TopLevelStreamElement?) = Unit
}
