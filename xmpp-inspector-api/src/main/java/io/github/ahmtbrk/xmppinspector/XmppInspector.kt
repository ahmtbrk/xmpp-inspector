package io.github.ahmtbrk.xmppinspector

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Entry point of the XMPP Inspector, a Chucker-like viewer for XMPP traffic.
 *
 * Add this API module to every build and the inspector module only to debug builds:
 * ```
 * implementation(project(":Libraries:xmppinspector-api"))
 * debugImplementation(project(":Libraries:xmppinspector"))
 * ```
 * Without the inspector module every call here is a no-op, so release builds carry no inspector code.
 */
object XmppInspector {

    /** Receives the traffic. Installed by the inspector module at app start. */
    interface Backend {
        fun onIncoming(data: String)
        fun onOutgoing(xml: String)

        /** Raw data written to the socket; can be a part of a stanza or several stanzas. */
        fun onOutgoingData(data: String)
    }

    private object NoOpBackend : Backend {
        override fun onIncoming(data: String) = Unit
        override fun onOutgoing(xml: String) = Unit
        override fun onOutgoingData(data: String) = Unit
    }

    @Volatile
    private var backend: Backend = NoOpBackend

    private val describerList = CopyOnWriteArrayList<StanzaDescriber>()
    private val redactorList = CopyOnWriteArrayList<StanzaRedactor>()

    /** True when the inspector module is present (debug builds). Use it to skip building strings in release. */
    @JvmStatic
    val isEnabled: Boolean
        get() = backend !== NoOpBackend

    /** Raw data read from the socket. Can be part of a stanza or several stanzas; the inspector splits it. */
    @JvmStatic
    fun onIncoming(data: String) = backend.onIncoming(data)

    /** One stanza written to the socket. */
    @JvmStatic
    fun onOutgoing(xml: String) = backend.onOutgoing(xml)

    /**
     * Raw data written to the socket. Can be part of a stanza or several stanzas; the inspector splits it.
     * Use it instead of [onOutgoing] when the client does not write one stanza at a time.
     */
    @JvmStatic
    fun onOutgoingData(data: String) = backend.onOutgoingData(data)

    /** Adds project specific titles. Describers are asked in order before the built-in XMPP rules. */
    @JvmStatic
    fun addDescriber(describer: StanzaDescriber) {
        describerList += describer
    }

    /** Adds project specific masking. SASL credentials and password/token/digest elements are masked by default. */
    @JvmStatic
    fun addRedactor(redactor: StanzaRedactor) {
        redactorList += redactor
    }

    val describers: List<StanzaDescriber> get() = describerList

    val redactors: List<StanzaRedactor> get() = redactorList

    /** Called by the inspector module only. */
    fun install(backend: Backend) {
        this.backend = backend
    }
}
