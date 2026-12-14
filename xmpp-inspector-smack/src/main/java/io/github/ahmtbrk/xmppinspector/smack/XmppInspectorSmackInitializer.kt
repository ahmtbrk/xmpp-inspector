package io.github.ahmtbrk.xmppinspector.smack

import android.content.Context
import androidx.startup.Initializer

/** Registers the inspector as Smack's default debugger at app start. Declared in the manifest. */
class XmppInspectorSmackInitializer : Initializer<Unit> {

    override fun create(context: Context) {
        XmppInspectorSmack.installAsDefault()
    }

    // The inspector backend is checked when a connection is created, so no ordering is needed here.
    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
