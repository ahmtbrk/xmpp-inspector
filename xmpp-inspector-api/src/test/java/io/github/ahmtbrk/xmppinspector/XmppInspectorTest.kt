package io.github.ahmtbrk.xmppinspector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XmppInspectorTest {

    private class FakeBackend(enabled: Boolean) : XmppInspector.Backend {
        // A `var isEnabled` would generate a setEnabled(Boolean) setter that clashes with the interface method.
        private var state = enabled
        override val isEnabled: Boolean get() = state
        val received = mutableListOf<String>()
        override fun setEnabled(enabled: Boolean) { state = enabled }
        override fun onIncoming(data: String) { received += "in:$data" }
        override fun onOutgoing(xml: String) { received += "out:$xml" }
        override fun onOutgoingData(data: String) { received += "outData:$data" }
    }

    @Test
    fun reportsAvailabilityAndOnOffStateOfTheInstalledBackend() {
        val backend = FakeBackend(enabled = false)
        XmppInspector.install(backend)

        assertTrue(XmppInspector.isAvailable)
        assertFalse(XmppInspector.isEnabled)

        XmppInspector.setEnabled(true)
        assertTrue(backend.isEnabled)
        assertTrue(XmppInspector.isEnabled)
    }

    @Test
    fun forwardsTrafficToTheBackend() {
        val backend = FakeBackend(enabled = true)
        XmppInspector.install(backend)

        XmppInspector.onIncoming("<a/>")
        XmppInspector.onOutgoing("<b/>")
        XmppInspector.onOutgoingData("<c/>")

        assertEquals(listOf("in:<a/>", "out:<b/>", "outData:<c/>"), backend.received)
    }
}
