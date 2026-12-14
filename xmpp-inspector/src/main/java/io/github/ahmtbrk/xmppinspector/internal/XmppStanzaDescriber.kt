package io.github.ahmtbrk.xmppinspector.internal

import androidx.compose.ui.graphics.Color
import io.github.ahmtbrk.xmppinspector.Stanza
import io.github.ahmtbrk.xmppinspector.StanzaCategory
import io.github.ahmtbrk.xmppinspector.StanzaDirection
import io.github.ahmtbrk.xmppinspector.XmppInspector
import io.github.ahmtbrk.xmppinspector.internal.XmppTrafficStore.Direction
import io.github.ahmtbrk.xmppinspector.internal.XmppTrafficStore.Record

internal val StanzaCategory.label: String
    get() = when (this) {
        StanzaCategory.CONNECTION -> "Connection"
        StanzaCategory.AUTH -> "Auth"
        StanzaCategory.ROSTER -> "Roster"
        StanzaCategory.PRESENCE -> "Presence"
        StanzaCategory.MESSAGE -> "Message"
        StanzaCategory.RECEIPT -> "Receipt"
        StanzaCategory.PING -> "Ping"
        StanzaCategory.IQ -> "IQ"
        StanzaCategory.ERROR -> "Error"
        StanzaCategory.OTHER -> "Other"
    }

internal val StanzaCategory.color: Color
    get() = when (this) {
        StanzaCategory.CONNECTION -> Color(0xFF6E7781)
        StanzaCategory.AUTH -> Color(0xFF8250DF)
        StanzaCategory.ROSTER -> Color(0xFF0969DA)
        StanzaCategory.PRESENCE -> Color(0xFF1A7F37)
        StanzaCategory.MESSAGE -> Color(0xFFBF3989)
        StanzaCategory.RECEIPT -> Color(0xFF9A6700)
        StanzaCategory.PING -> Color(0xFF57606A)
        StanzaCategory.IQ -> Color(0xFF0550AE)
        StanzaCategory.ERROR -> Color(0xFFCF222E)
        StanzaCategory.OTHER -> Color(0xFF6E7781)
    }

/** Human readable view of one stanza. */
internal data class StanzaInfo(
    val category: StanzaCategory,
    val title: String,
    val details: List<Pair<String, String>>,
    val rootTag: String?,
    val id: String?,
    val type: String?,
)

private val rootRegex = Regex("^\\s*<([A-Za-z_][\\w:.-]*)([^>]*)>")
private val attrRegex = Regex("([A-Za-z_][\\w:.-]*)=['\"]([^'\"]*)['\"]")
private val childXmlnsRegex = Regex("<([A-Za-z_][\\w:.-]*)[^>]*?\\sxmlns=['\"]([^'\"]+)['\"]")
private val errorConditionRegex = Regex("<error[^>]*>\\s*<([A-Za-z_][\\w-]*)")
private val streamErrorRegex = Regex("<stream:error[^>]*>\\s*<([A-Za-z_][\\w-]*)")
private val bindJidRegex = Regex("<jid>([^<]+)</jid>")
private val bodyRegex = Regex("<body[^>]*>([\\s\\S]*?)</body>")
private val mechanismRegex = Regex("<mechanism>([^<]+)</mechanism>")

/** Readable names for standard XMPP namespaces used in IQ requests. */
private val knownIqNamespaces = mapOf(
    "http://jabber.org/protocol/offline" to "Fetch offline messages",
    "http://jabber.org/protocol/disco#info" to "Service discovery (info)",
    "http://jabber.org/protocol/disco#items" to "Service discovery (items)",
    "jabber:iq:last" to "Last seen",
    "jabber:iq:privacy" to "Privacy list",
    "jabber:iq:private" to "Private storage",
    "jabber:iq:version" to "Client version",
    "vcard-temp" to "vCard",
    "urn:xmpp:time" to "Server time",
    "urn:xmpp:carbons:2" to "Message carbons",
    "urn:xmpp:mam:2" to "Message archive",
    "urn:xmpp:blocking" to "Block list",
    "http://jabber.org/protocol/muc#owner" to "Group settings",
    "http://jabber.org/protocol/muc#admin" to "Group members",
    "http://jabber.org/protocol/disco#muc" to "Group list",
    "http://jabber.org/protocol/disco#broadcast" to "Broadcast lists",
)

internal fun describe(record: Record, request: Record? = null): StanzaInfo {
    val xml = record.xml.trim()
    val incoming = record.direction == Direction.IN
    val root = rootRegex.find(xml)
    val tag = root?.groupValues?.get(1)
    val attrs = root?.groupValues?.get(2)?.let { raw -> attrRegex.findAll(raw).associate { it.groupValues[1] to it.groupValues[2] } }.orEmpty()
    val id = attrs["id"]
    val type = attrs["type"]
    val peer = (if (incoming) attrs["from"] else attrs["to"])?.let(::shortJid)
    val details = buildList {
        attrs["from"]?.let { add("from" to it) }
        attrs["to"]?.let { add("to" to it) }
        type?.let { add("type" to it) }
        id?.let { add("id" to it) }
    }

    fun info(category: StanzaCategory, title: String, extra: List<Pair<String, String>> = emptyList()) =
        StanzaInfo(category, title, extra + details, tag, id, type)

    if (xml == "</stream:stream>") return info(StanzaCategory.CONNECTION, "Stream closed")

    // Project specific describers (registered with XmppInspector.addDescriber) come first.
    if (XmppInspector.describers.isNotEmpty()) {
        val stanza = Stanza(
            direction = if (incoming) StanzaDirection.IN else StanzaDirection.OUT,
            xml = xml,
            rootTag = tag,
            attributes = attrs,
            childNamespace = childXmlnsRegex.find(xml)?.groupValues?.get(2),
        )
        val custom = XmppInspector.describers.firstNotNullOfOrNull { describer -> runCatching { describer.describe(stanza) }.getOrNull() }
        if (custom != null) return info(custom.category, custom.title, custom.details)
    }

    return when (tag) {
        "stream:stream" -> if (incoming) info(StanzaCategory.CONNECTION, "Stream opened by server")
        else info(StanzaCategory.CONNECTION, "Open stream → ${attrs["to"].orEmpty()}")

        "stream:features" -> {
            val mechanisms = mechanismRegex.findAll(xml).map { it.groupValues[1] }.toList()
            val extra = if (mechanisms.isEmpty()) emptyList() else listOf("auth" to mechanisms.joinToString())
            info(StanzaCategory.CONNECTION, "Server features", extra)
        }
        "stream:error" -> info(StanzaCategory.ERROR, "Stream error: ${streamErrorRegex.find(xml)?.groupValues?.get(1) ?: "unknown"}")
        "starttls", "proceed" -> info(StanzaCategory.CONNECTION, "TLS ${if (tag == "proceed") "accepted" else "requested"}")
        "compress" -> info(StanzaCategory.CONNECTION, "Compression requested")
        "compressed" -> info(StanzaCategory.CONNECTION, "Compression enabled")
        "auth" -> info(StanzaCategory.AUTH, "Login (${attrs["mechanism"] ?: "?"})")
        "challenge" -> info(StanzaCategory.AUTH, "Auth challenge")
        "response" -> info(StanzaCategory.AUTH, "Auth response")
        "success" -> info(StanzaCategory.AUTH, "Login successful")
        "failure" -> info(StanzaCategory.ERROR, "Login failed: ${Regex("<failure[^>]*>\\s*<([\\w-]+)").find(xml)?.groupValues?.get(1) ?: "unknown"}")
        "enable" -> info(StanzaCategory.CONNECTION, "Enable stream management")
        "enabled" -> info(StanzaCategory.CONNECTION, "Stream management enabled")
        "r" -> info(StanzaCategory.PING, "Ack request")
        "a" -> info(StanzaCategory.PING, "Ack (h=${attrs["h"].orEmpty()})")
        "iq" -> describeIq(xml, incoming, type, request, ::info)
        "presence" -> describePresence(xml, incoming, type, peer, ::info)
        "message" -> describeMessage(xml, incoming, type, peer, ::info)
        null -> info(StanzaCategory.OTHER, "Partial data")
        else -> info(StanzaCategory.OTHER, "<$tag>")
    }
}

private fun describeIq(
    xml: String,
    incoming: Boolean,
    type: String?,
    request: Record?,
    info: (StanzaCategory, String, List<Pair<String, String>>) -> StanzaInfo,
): StanzaInfo {
    val child = childXmlnsRegex.find(xml)
    val xmlns = child?.groupValues?.get(2)
    val extra = xmlns?.let { listOf("xmlns" to it) }.orEmpty()

    if (type == "error") {
        val condition = errorConditionRegex.find(xml)?.groupValues?.get(1) ?: "unknown"
        val about = request?.let { " (${describe(it).title})" }.orEmpty()
        return info(StanzaCategory.ERROR, "IQ error: $condition$about", extra)
    }

    return when {
        xmlns == "jabber:iq:roster" -> when {
            type == "result" -> info(StanzaCategory.ROSTER, "Roster received (${Regex("<item[\\s>]").findAll(xml).count()} contacts)", extra)
            type == "set" -> info(StanzaCategory.ROSTER, if (incoming) "Roster update from server" else "Roster change", extra)
            else -> info(StanzaCategory.ROSTER, "Roster request", extra)
        }
        xmlns == "urn:ietf:params:xml:ns:xmpp-bind" -> {
            val jid = bindJidRegex.find(xml)?.groupValues?.get(1)
            if (type == "result" && jid != null) info(StanzaCategory.AUTH, "Bound as ${shortJid(jid)}", listOf("jid" to jid) + extra)
            else info(StanzaCategory.AUTH, "Bind resource", extra)
        }
        xmlns == "urn:ietf:params:xml:ns:xmpp-session" -> info(StanzaCategory.AUTH, "Start session", extra)
        xmlns == "urn:xmpp:ping" -> info(StanzaCategory.PING, if (incoming) "Ping from server" else "Ping", extra)
        type == "result" && request != null -> {
            val requestTitle = describe(request).title
            val category = if (requestTitle.startsWith("Ping")) StanzaCategory.PING else describe(request).category
            info(category, if (requestTitle.startsWith("Ping")) "Pong" else "Result: $requestTitle", extra)
        }
        type == "result" -> info(StanzaCategory.IQ, "Result", extra)
        xmlns != null && xmlns in knownIqNamespaces ->
            info(StanzaCategory.IQ, "${knownIqNamespaces.getValue(xmlns)}${if (type == "set") " (set)" else ""}", extra)
        else -> info(StanzaCategory.IQ, "IQ ${type.orEmpty()} · ${shortNamespace(xmlns ?: child?.groupValues?.get(1) ?: "?")}", extra)
    }
}

private fun describePresence(
    xml: String,
    incoming: Boolean,
    type: String?,
    peer: String?,
    info: (StanzaCategory, String, List<Pair<String, String>>) -> StanzaInfo,
): StanzaInfo {
    if (type == "error") {
        return info(StanzaCategory.ERROR, "Presence error: ${errorConditionRegex.find(xml)?.groupValues?.get(1) ?: "unknown"}", emptyList())
    }
    val state = when (type) {
        null, "" -> "available"
        "unavailable" -> "offline"
        else -> type
    }
    val title = when {
        incoming && peer != null -> "$peer is $state"
        !incoming && peer == null -> "Me: $state"
        else -> "Presence $state → ${peer.orEmpty()}"
    }
    return info(StanzaCategory.PRESENCE, title, emptyList())
}

private fun describeMessage(
    xml: String,
    incoming: Boolean,
    type: String?,
    peer: String?,
    info: (StanzaCategory, String, List<Pair<String, String>>) -> StanzaInfo,
): StanzaInfo {
    val direction = if (incoming) "from" else "to"
    val who = peer ?: "?"
    val body = bodyRegex.find(xml)?.groupValues?.get(1)
    val extra = body?.let { listOf("body" to it.take(200)) }.orEmpty()
    return when {
        type == "error" -> info(StanzaCategory.ERROR, "Message error: ${errorConditionRegex.find(xml)?.groupValues?.get(1) ?: "unknown"}", extra)
        xml.contains("<received") -> info(StanzaCategory.RECEIPT, "Delivered receipt $direction $who", extra)
        xml.contains("<displayed") || xml.contains("<read ") || xml.contains("<read>") -> info(StanzaCategory.RECEIPT, "Read receipt $direction $who", extra)
        xml.contains("<composing") -> info(StanzaCategory.MESSAGE, "Typing… $direction $who", extra)
        xml.contains("<paused") || xml.contains("<active") || xml.contains("<inactive") -> info(StanzaCategory.MESSAGE, "Chat state $direction $who", extra)
        body != null && xml.contains("protocol/offline") -> info(StanzaCategory.MESSAGE, "Offline message $direction $who", extra)
        body != null -> info(StanzaCategory.MESSAGE, "Message $direction $who", extra)
        else -> {
            val child = childXmlnsRegex.find(xml)
            val what = child?.let { "${it.groupValues[1]} · ${shortNamespace(it.groupValues[2])}" } ?: "no body"
            info(StanzaCategory.MESSAGE, "Message $direction $who ($what)", extra)
        }
    }
}

/** alice@example.com/phone → alice, room@conference.example.com → room@conference */
internal fun shortJid(jid: String): String {
    val bare = jid.substringBefore('/')
    val local = bare.substringBefore('@', missingDelimiterValue = "")
    if (local.isEmpty()) return bare
    val domain = bare.substringAfter('@')
    return if (domain.startsWith("conference") || domain.startsWith("muc") || domain.startsWith("group")) "$local@${domain.substringBefore('.')}" else local
}

private fun shortNamespace(namespace: String): String =
    namespace.substringAfterLast(':').substringAfterLast('/').ifEmpty { namespace }
