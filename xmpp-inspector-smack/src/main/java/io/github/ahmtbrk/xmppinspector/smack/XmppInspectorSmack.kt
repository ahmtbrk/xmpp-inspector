package io.github.ahmtbrk.xmppinspector.smack

import io.github.ahmtbrk.xmppinspector.XmppInspector
import org.jivesoftware.smack.ConnectionConfiguration
import org.jivesoftware.smack.SmackConfiguration
import org.jivesoftware.smack.debugger.SmackDebuggerFactory

/**
 * Smack (4.4+) integration.
 *
 * Nothing needs to be called: the artifact registers the inspector as Smack's default debugger at app start,
 * so every connection configuration built afterwards reports its traffic to the inspector.
 * Use [install] only for a configuration that sets its own debugger factory.
 */
object XmppInspectorSmack {

    /** Creates an inspector debugger for each connection. */
    @JvmField
    val DEBUGGER_FACTORY: SmackDebuggerFactory = SmackDebuggerFactory { connection ->
        XmppInspectorSmackDebugger(connection)
    }

    /** Makes the inspector the debugger of every connection configuration built from now on. */
    @JvmStatic
    fun installAsDefault() {
        SmackConfiguration.setDefaultSmackDebuggerFactory(DEBUGGER_FACTORY)
        // Smack attaches the default debugger to new configurations only while DEBUG is true.
        SmackConfiguration.DEBUG = true
    }

    /** Attaches the inspector to one configuration. Traffic is recorded while the inspector is turned on. */
    @JvmStatic
    fun <B : ConnectionConfiguration.Builder<B, *>> install(builder: B): B =
        if (XmppInspector.isAvailable) builder.setDebuggerFactory(DEBUGGER_FACTORY) else builder
}
