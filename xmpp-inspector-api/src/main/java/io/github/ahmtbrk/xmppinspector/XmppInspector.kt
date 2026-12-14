package io.github.ahmtbrk.xmppinspector

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Entry point of the XMPP Inspector, a Chucker-like viewer for XMPP traffic.
 *
 * The inspector itself goes into debug builds only:
 * ```
 * debugImplementation("com.github.ahmtbrk.xmpp-inspector:xmpp-inspector:<version>")
 * ```
 * Code that calls this object from shared sources also needs the API in every build:
 * ```
 * implementation("com.github.ahmtbrk.xmpp-inspector:xmpp-inspector-api:<version>")
 * ```
 * Without the inspector every call here is a no-op, so release builds carry no inspector code.
 * To keep even the API out of release builds, call it only from debug sources (`src/debug`) behind
 * your own no-op wrapper. Smack apps need neither: see `xmpp-inspector-smack` in the README.
 */
object XmppInspector {

    /** Receives the traffic. Installed by the inspector module at app start. */
    interface Backend {
        /** Whether traffic is recorded now. Kept across app restarts. */
        val isEnabled: Boolean

        fun setEnabled(enabled: Boolean)

        fun onIncoming(data: String)
        fun onOutgoing(xml: String)

        /** Raw data written to the socket; can be a part of a stanza or several stanzas. */
        fun onOutgoingData(data: String)
    }

    private object NoOpBackend : Backend {
        override val isEnabled: Boolean = false
        override fun setEnabled(enabled: Boolean) = Unit
        override fun onIncoming(data: String) = Unit
        override fun onOutgoing(xml: String) = Unit
        override fun onOutgoingData(data: String) = Unit
    }

    @Volatile
    private var backend: Backend = NoOpBackend

    private val describerList = CopyOnWriteArrayList<StanzaDescriber>()
    private val redactorList = CopyOnWriteArrayList<StanzaRedactor>()

    /** True when the inspector module is present (debug builds). Use it to show or hide an on/off switch. */
    @JvmStatic
    val isAvailable: Boolean
        get() = backend !== NoOpBackend

    /**
     * True when traffic is being recorded: the inspector is present and turned on.
     * Use it to skip building strings when nothing would be recorded.
     */
    @JvmStatic
    val isEnabled: Boolean
        get() = backend.isEnabled

    /**
     * Turns recording and the notification on or off. The choice is kept across app restarts.
     * The default comes from the `io.github.ahmtbrk.xmppinspector.ENABLED_BY_DEFAULT` manifest meta-data (true if absent).
     * Does nothing when the inspector is not present.
     */
    @JvmStatic
    fun setEnabled(enabled: Boolean) = backend.setEnabled(enabled)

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
