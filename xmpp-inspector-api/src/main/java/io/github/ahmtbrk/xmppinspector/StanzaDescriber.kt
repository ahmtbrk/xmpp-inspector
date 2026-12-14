package io.github.ahmtbrk.xmppinspector

enum class StanzaDirection { IN, OUT }

enum class StanzaCategory { CONNECTION, AUTH, ROSTER, PRESENCE, MESSAGE, RECEIPT, PING, IQ, ERROR, OTHER }

/** A stanza as seen by a [StanzaDescriber]. */
class Stanza(
    val direction: StanzaDirection,
    val xml: String,
    /** Name of the root element, e.g. "iq", "message", "presence". */
    val rootTag: String?,
    /** Attributes of the root element (from, to, type, id, ...). */
    val attributes: Map<String, String>,
    /** Namespace of the first child element that declares one, e.g. "jabber:iq:roster". */
    val childNamespace: String?,
)

/** Human readable title and extra fields shown in the inspector. */
data class StanzaDescription(
    val category: StanzaCategory,
    val title: String,
    val details: List<Pair<String, String>> = emptyList(),
)

/** Returns a description for stanzas it knows, null for the rest (the built-in rules are used then). */
fun interface StanzaDescriber {
    fun describe(stanza: Stanza): StanzaDescription?
}

/** Masks secrets in a stanza before it is logged or stored. */
fun interface StanzaRedactor {
    fun redact(xml: String): String
}
