package io.github.ahmtbrk.xmppinspector.smack

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.startup.Initializer

/** Registers the inspector as Smack's default debugger at app start. Declared in the manifest. */
class XmppInspectorSmackInitializer : Initializer<Unit> {

    override fun create(context: Context) {
        // Smack's settings are left untouched in a release (non-debuggable) app.
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        XmppInspectorSmack.installAsDefault()
    }

    // The inspector backend is checked when a connection is created, so no ordering is needed here.
    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
