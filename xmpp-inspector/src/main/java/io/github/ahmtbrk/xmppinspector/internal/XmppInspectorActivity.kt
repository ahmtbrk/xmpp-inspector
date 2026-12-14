package io.github.ahmtbrk.xmppinspector.internal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmtbrk.xmppinspector.R
import io.github.ahmtbrk.xmppinspector.StanzaCategory
import io.github.ahmtbrk.xmppinspector.internal.XmppTrafficStore.Direction
import io.github.ahmtbrk.xmppinspector.internal.XmppTrafficStore.Record
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.SortedMap
import java.util.TreeMap

/**
 * Debug-only screen that lists the XMPP stanzas recorded by XmppTrafficStore, similar to Chucker for HTTP.
 * Opened from the "XMPP Inspector" notification (see XmppInspectorNotifier).
 */
class XmppInspectorActivity : ComponentActivity() {

    // Incremented when the screen is opened again from the notification, to jump back to the newest stanza.
    private var openCount by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openCount++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The toolbar behind the status bar is dark, so the status bar icons and text must be white.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        // The screen is never shown in a release (non-debuggable) app.
        if (!isDebuggableApp()) {
            finish()
            return
        }
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    XmppInspectorScreen(openCount = openCount, onShare = ::share, onCopy = ::copy, onClear = XmppTrafficStore::clear)
                }
            }
        }
    }

    private fun share(text: String) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(intent, "Share XMPP log"))
    }

    private fun copy(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("xmpp", text))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }
}

private enum class DirectionFilter { ALL, IN, OUT }

/**
 * A record with its readable description and, for IQ responses, the time since the request.
 * Display strings are built once here, so scrolling doesn't format dates or search text.
 */
private class StanzaItem(val record: Record, val info: StanzaInfo, val latencyMillis: Long?) {
    val incoming = record.direction == Direction.IN
    val isError = info.category == StanzaCategory.ERROR
    val subtitle: String = listOfNotNull(
        info.details.firstOrNull { it.first == if (incoming) "from" else "to" }?.second?.let(::shortJid),
        info.details.firstOrNull { it.first == "xmlns" }?.second,
    ).joinToString("  ·  ").ifEmpty { "<${info.rootTag ?: "?"}>" }
    val meta: String = buildList {
        add(record.timeText())
        latencyMillis?.let { add("$it ms") }
        add(formatSize(record.xml.length))
    }.joinToString("    ")
}

/** Describes records once and keeps the result; matches IQ responses to their requests by id. */
private class StanzaItemCache {
    private companion object {
        const val MAX_PENDING_REQUESTS = 500
    }

    private val items = HashMap<Long, StanzaItem>()
    private val pendingRequests = HashMap<String, Record>()

    fun build(records: List<Record>): List<StanzaItem> {
        if (records.isEmpty()) {
            items.clear()
            pendingRequests.clear()
            return emptyList()
        }
        if (items.size > records.size) {
            val ids = records.mapTo(HashSet(records.size)) { it.id }
            items.keys.retainAll(ids)
        }
        return records.map { record -> items.getOrPut(record.id) { create(record) } }
    }

    private fun create(record: Record): StanzaItem {
        val isIq = record.xml.trimStart().startsWith("<iq")
        var request: Record? = null
        if (isIq) {
            val plain = describe(record)
            val id = plain.id
            if (id != null) {
                if (record.direction == Direction.OUT && (plain.type == "get" || plain.type == "set")) {
                    // Requests that never get a response would otherwise pile up
                    if (pendingRequests.size > MAX_PENDING_REQUESTS) pendingRequests.clear()
                    pendingRequests[id] = record
                } else if (record.direction == Direction.IN && (plain.type == "result" || plain.type == "error")) {
                    request = pendingRequests.remove(id)
                }
            }
        }
        val info = describe(record, request)
        return StanzaItem(record, info, request?.let { record.timeMillis - it.timeMillis })
    }
}

private data class ConnectionStatus(val text: String, val color: Color)

private fun connectionStatus(items: List<StanzaItem>): ConnectionStatus {
    for (item in items.asReversed()) {
        val title = item.info.title
        when {
            title.startsWith("Bound as") -> return ConnectionStatus("Connected · ${title.removePrefix("Bound as ")}", Color(0xFF1A7F37))
            title == "Login successful" -> return ConnectionStatus("Logged in", Color(0xFF1A7F37))
            title == "Stream closed" -> return ConnectionStatus("Disconnected", Color(0xFF6E7781))
            title.startsWith("Login failed") || title.startsWith("Stream error") -> return ConnectionStatus(title, Color(0xFFCF222E))
            title.startsWith("Open stream") -> return ConnectionStatus("Connecting…", Color(0xFF9A6700))
        }
    }
    return ConnectionStatus("No connection event yet", Color(0xFF6E7781))
}

private val ToolbarColor = Color(0xFF37474F)
private val InColor = Color(0xFF2E7D32)
private val OutColor = Color(0xFF1565C0)

private const val LIST_UPDATE_INTERVAL_MS = 500L
private const val PAGE_SIZE = 100
private const val LOAD_MORE_THRESHOLD = 10

// Upper bound while the screen is open (same as the database limit).
private const val MAX_LOADED = 5000

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
private fun XmppInspectorScreen(
    openCount: Int,
    onShare: (String) -> Unit,
    onCopy: (String) -> Unit,
    onClear: () -> Unit,
) {
    val throttledRecords = remember { XmppTrafficStore.records.sample(LIST_UPDATE_INTERVAL_MS) }
    val liveRecords by throttledRecords.collectAsState(initial = XmppTrafficStore.records.value)

    // Everything shown while the screen is open: live records (newest) + pages loaded from the database (older).
    // Starts with the live records, so the first frame already shows the newest stanzas.
    var loaded by remember { mutableStateOf<SortedMap<Long, Record>>(TreeMap<Long, Record>().merged(XmppTrafficStore.records.value)) }
    var isLoadingPage by remember { mutableStateOf(false) }
    var hasOlderPages by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    LaunchedEffect(liveRecords) {
        if (liveRecords.isNotEmpty()) loaded = loaded.merged(liveRecords)
    }

    fun loadOlderPage() {
        val database = XmppInspectorNotifier.database
        if (isLoadingPage || !hasOlderPages || database == null) return
        isLoadingPage = true
        val beforeId = if (loaded.isEmpty()) Long.MAX_VALUE else loaded.firstKey()
        scope.launch {
            val page = database.loadPage(beforeId, PAGE_SIZE)
            loaded = loaded.merged(page)
            hasOlderPages = page.size == PAGE_SIZE
            isLoadingPage = false
        }
    }

    val clearAll = {
        onClear()
        loaded = TreeMap()
        hasOlderPages = true
    }

    val records = remember(loaded) { loaded.values.toList() }
    val cache = remember { StanzaItemCache() }
    val allItems = remember(records) { cache.build(records) }

    var query by rememberSaveable { mutableStateOf("") }
    var directionFilter by rememberSaveable { mutableStateOf(DirectionFilter.ALL) }
    var categoryFilter by rememberSaveable { mutableStateOf<StanzaCategory?>(null) }
    // Ping/pong runs every 7 s and fills the list; hidden unless asked for.
    var hidePings by rememberSaveable { mutableStateOf(true) }
    var expandedId by rememberSaveable { mutableStateOf<Long?>(null) }

    val visible = remember(allItems, query, directionFilter, categoryFilter, hidePings) {
        allItems.asReversed().filter { item ->
            val directionOk = when (directionFilter) {
                DirectionFilter.ALL -> true
                DirectionFilter.IN -> item.record.direction == Direction.IN
                DirectionFilter.OUT -> item.record.direction == Direction.OUT
            }
            directionOk &&
                (categoryFilter == null || item.info.category == categoryFilter) &&
                (!hidePings || categoryFilter == StanzaCategory.PING || item.info.category != StanzaCategory.PING) &&
                (query.isBlank() || item.info.title.contains(query, true) || item.record.xml.contains(query, true))
        }
    }
    // Load the next older page when the user scrolls near the end of the list.
    val nearEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount == 0 || lastVisible >= info.totalItemsCount - LOAD_MORE_THRESHOLD
        }
    }
    LaunchedEffect(nearEnd, hasOlderPages, loaded.size) {
        if (nearEnd && hasOlderPages) loadOlderPage()
    }

    // Stay on the newest stanza while the user is at the top; stop following once they scroll down.
    var followNewest by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.firstVisibleItemIndex }
            .collect { (scrolling, firstIndex) -> if (scrolling) followNewest = firstIndex == 0 }
    }
    val newestId = visible.firstOrNull()?.record?.id
    LaunchedEffect(newestId) {
        if (followNewest && newestId != null) listState.scrollToItem(0)
    }
    LaunchedEffect(openCount) {
        if (openCount > 0) {
            followNewest = true
            listState.scrollToItem(0)
        }
    }

    val currentItems = remember(allItems) { allItems.filter { it.record.sessionId == XmppTrafficStore.currentSessionId } }
    val status = remember(currentItems) { connectionStatus(currentItems) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Toolbar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ToolbarColor)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "XMPP Inspector",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onShare(visible.asReversed().joinToString("\n\n") { it.toShareText() }) }) {
                    Icon(painterResource(R.drawable.ic_xmpp_inspector_share), contentDescription = "Share", tint = Color.White)
                }
                IconButton(onClick = clearAll) {
                    Icon(painterResource(R.drawable.ic_xmpp_inspector_clear), contentDescription = "Clear", tint = Color.White)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
                Box(modifier = Modifier.size(8.dp).background(status.color, CircleShape))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    status.text,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("${visible.size} shown · ${records.size} loaded", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search title, id, jid, xml…", fontSize = 14.sp) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        )

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DirectionFilter.entries.forEach { filter ->
                FilterChip(selected = directionFilter == filter, onClick = { directionFilter = filter }, label = { Text(filter.name, fontSize = 12.sp) })
            }
            FilterChip(selected = hidePings, onClick = { hidePings = !hidePings }, label = { Text("Hide ping", fontSize = 12.sp) })
            Spacer(modifier = Modifier.width(4.dp))
            StanzaCategory.entries.forEach { category ->
                FilterChip(
                    selected = categoryFilter == category,
                    onClick = { categoryFilter = if (categoryFilter == category) null else category },
                    label = { Text(category.label, fontSize = 12.sp) },
                )
            }
        }

        HorizontalDivider()

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues(),
        ) {
            visible.forEachIndexed { index, item ->
                val previous = visible.getOrNull(index - 1)
                if (previous == null || previous.record.sessionId != item.record.sessionId) {
                    item(key = "session-${item.record.sessionId}-${item.record.id}", contentType = "session") { SessionHeader(item.record.sessionId) }
                }
                item(key = item.record.id, contentType = "stanza") {
                    StanzaRow(
                        item = item,
                        expanded = expandedId == item.record.id,
                        onClick = { expandedId = if (expandedId == item.record.id) null else item.record.id },
                        onCopy = onCopy,
                        onShare = onShare,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            item(key = "footer", contentType = "footer") {
                Text(
                    text = when {
                        isLoadingPage || hasOlderPages -> "Loading older stanzas…"
                        records.isEmpty() -> "No stanzas yet"
                        else -> "Beginning of saved history (last 24 h)"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }
    }
}

/** Adds [records] to a copy of this map, keeping at most MAX_LOADED of the newest. */
private fun SortedMap<Long, Record>.merged(records: List<Record>): SortedMap<Long, Record> {
    val result = TreeMap(this)
    records.forEach { result[it.id] = it }
    while (result.size > MAX_LOADED) result.remove(result.firstKey())
    return result
}

@Composable
private fun SessionHeader(sessionId: Long) {
    val current = sessionId == XmppTrafficStore.currentSessionId
    val started = synchronized(sessionFormat) { sessionFormat.format(Date(sessionId)) }
    Text(
        text = if (current) "CURRENT SESSION  ·  app started $started" else "PREVIOUS SESSION  ·  app started $started",
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp,
        color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

@Composable
private fun StanzaRow(
    item: StanzaItem,
    expanded: Boolean,
    onClick: () -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
) {
    val record = item.record
    val info = item.info
    val incoming = item.incoming
    val directionColor = if (incoming) InColor else OutColor
    val isError = item.isError

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isError) Color(0x14CF222E) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
    ) {
        Row {
            // Left column, like Chucker's status code
            Column(
                modifier = Modifier.width(56.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(if (incoming) "↓" else "↑", color = directionColor, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(if (incoming) "IN" else "OUT", color = directionColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                Text(
                    text = info.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isError) Color(0xFFCF222E) else MaterialTheme.colorScheme.onSurface,
                    maxLines = if (expanded) 4 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.subtitle,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    CategoryLabel(info.category)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = item.meta,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                    )
                }
            }
        }

        if (expanded) {
            Column(modifier = Modifier.padding(start = 56.dp, end = 16.dp, top = 10.dp)) {
                // Key column as wide as the longest key (within limits), so names stay on one line.
                val keyWidth = ((info.details.maxOfOrNull { it.first.length } ?: 4) * 8 + 12).coerceIn(56, 160).dp
                info.details.forEach { (key, value) ->
                    Row(modifier = Modifier.padding(vertical = 2.dp)) {
                        Text(
                            text = key,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(keyWidth),
                        )
                        SelectionContainer(modifier = Modifier.weight(1f)) {
                            Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                SelectionContainer {
                    Text(
                        text = prettyXml(record.xml),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp))
                            .padding(10.dp),
                    )
                }
                Row {
                    TextButton(onClick = { onCopy(record.xml) }) { Text("COPY XML", fontSize = 13.sp) }
                    TextButton(onClick = { onShare(item.toShareText()) }) { Text("SHARE", fontSize = 13.sp) }
                }
            }
        }
    }
}

@Composable
private fun CategoryLabel(category: StanzaCategory) {
    Text(
        text = category.label.uppercase(Locale.US),
        color = Color.White,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .background(category.color, RoundedCornerShape(3.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

private fun formatSize(chars: Int): String = if (chars < 1024) "$chars B" else "%.1f kB".format(Locale.US, chars / 1024f)

private val tokenRegex = Regex("<[^>]+>|[^<]+")
private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
private val sessionFormat = SimpleDateFormat("dd.MM HH:mm:ss", Locale.US)

private fun Record.timeText(): String = synchronized(timeFormat) { timeFormat.format(Date(timeMillis)) }

private fun StanzaItem.toShareText(): String =
    "[${record.timeText()}] ${record.direction.name} ${info.category.label}: ${info.title}" +
        (latencyMillis?.let { " ($it ms)" } ?: "") + "\n" + record.xml

/** Puts each tag on its own line with indentation; `<a>text</a>` stays on one line. */
private fun prettyXml(xml: String): String {
    val tokens = tokenRegex.findAll(xml).map { it.value }.filter { it.isNotBlank() }.toList()
    val result = StringBuilder()
    var depth = 0
    var index = 0
    fun line(text: String) {
        repeat(depth) { result.append("  ") }
        result.append(text.trim()).append('\n')
    }
    while (index < tokens.size) {
        val token = tokens[index]
        val isOpening = token.startsWith("<") && !token.startsWith("</") && !token.endsWith("/>") &&
            !token.startsWith("<?") && !token.startsWith("<!")
        when {
            isOpening && index + 2 < tokens.size && !tokens[index + 1].startsWith("<") && tokens[index + 2].startsWith("</") -> {
                line(token + tokens[index + 1].trim() + tokens[index + 2])
                index += 3
                continue
            }
            token.startsWith("</") -> {
                depth = maxOf(0, depth - 1)
                line(token)
            }
            isOpening -> {
                line(token)
                depth++
            }
            else -> line(token)
        }
        index++
    }
    return result.toString().trimEnd()
}
