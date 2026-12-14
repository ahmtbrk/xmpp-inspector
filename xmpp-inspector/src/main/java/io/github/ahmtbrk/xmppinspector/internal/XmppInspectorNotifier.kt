package io.github.ahmtbrk.xmppinspector.internal

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.startup.Initializer
import io.github.ahmtbrk.xmppinspector.R
import io.github.ahmtbrk.xmppinspector.XmppInspector
import io.github.ahmtbrk.xmppinspector.internal.XmppTrafficStore.Direction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Debug-only: saves XMPP stanzas to a local database and shows a silent notification
 * with the latest ones, like Chucker does for HTTP.
 * Tapping it opens XmppInspectorActivity in its own task.
 * Started by androidx.startup (see the module's AndroidManifest.xml).
 */
class XmppInspectorInitializer : Initializer<Unit> {

    override fun create(context: Context) {
        // Never runs in a release (non-debuggable) app, even if the artifact was added to it by mistake.
        if (!context.isDebuggableApp()) return
        XmppInspectorSettings.init(context.applicationContext)
        // From now on XmppInspector.onIncoming/onOutgoing record the traffic while the inspector is turned on.
        XmppInspector.install(XmppTrafficRecorder)
        XmppInspectorNotifier.start(context.applicationContext)
    }

    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}

internal fun Context.isDebuggableApp(): Boolean =
    applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

internal object XmppInspectorNotifier {

    private const val CHANNEL_ID = "xmpp_inspector"
    private const val NOTIFICATION_ID = 0x7A3E
    private const val UPDATE_INTERVAL_MS = 1000L
    private const val INBOX_LINES = 5
    // Only the latest page is restored at start; older ones are loaded while scrolling.
    private const val HISTORY_TO_RESTORE = 100

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Volatile
    private var started = false

    @Volatile
    private var appContext: Context? = null

    /** Used by the inspector screen to load older pages. */
    @Volatile
    var database: XmppTrafficDatabase? = null
        private set

    @OptIn(FlowPreview::class)
    fun start(context: Context) {
        if (started) return
        started = true
        appContext = context

        // Save stanzas to SQLite and bring back the history of earlier app runs.
        val database = XmppTrafficDatabase(context)
        this.database = database
        XmppTrafficStore.persistence = database
        database.loadRecent(limit = HISTORY_TO_RESTORE) { history -> XmppTrafficStore.restore(history) }

        createChannel(context)
        XmppTrafficStore.records
            .sample(UPDATE_INTERVAL_MS)
            .onEach { records -> show(context, records) }
            .launchIn(scope)
    }

    /** Shows or hides the notification right away after the inspector is turned on or off. */
    fun refresh() {
        val context = appContext ?: return
        scope.launch { show(context, XmppTrafficStore.records.value) }
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, "XMPP Inspector (debug)", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Latest XMPP stanzas, debug builds only"
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission") // checked in canNotify()
    private fun show(context: Context, records: List<XmppTrafficStore.Record>) {
        val manager = NotificationManagerCompat.from(context)
        if (records.isEmpty() || !XmppInspectorSettings.isEnabled) {
            manager.cancel(NOTIFICATION_ID)
            return
        }
        if (!canNotify(context)) return

        val inbox = NotificationCompat.InboxStyle()
        records.takeLast(INBOX_LINES).asReversed().forEach { inbox.addLine(it.summary()) }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_xmpp_inspector_notification)
            .setContentTitle("XMPP Inspector · ${records.size} stanzas")
            .setContentText(records.last().summary())
            .setStyle(inbox)
            .setContentIntent(openInspectorIntent(context))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun openInspectorIntent(context: Context): PendingIntent {
        val intent = Intent(context, XmppInspectorActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun XmppTrafficStore.Record.summary(): String {
        val arrow = if (direction == Direction.IN) "↓" else "↑"
        val time = synchronized(timeFormat) { timeFormat.format(Date(timeMillis)) }
        return "$time $arrow ${describe(this).title}"
    }
}
