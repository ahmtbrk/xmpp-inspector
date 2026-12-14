# XMPP Inspector

A [Chucker](https://github.com/ChuckerTeam/chucker)-like in-app viewer for XMPP traffic on Android, for debug builds.

- Records incoming and outgoing stanzas and splits the raw socket stream into stanzas
- Shows them in a screen opened from a notification: readable titles, categories,
  request/response matching with latency, search and filters
- Keeps the last 24 hours (max 5000 stanzas) in a local SQLite database, loaded page by page
- Masks SASL credentials and `password` / `token` / `digest` elements before logging or storing
- Also prints the traffic to logcat: `adb logcat -s XMPP_IN XMPP_OUT`

## Screenshots

<p>
  <img src="docs/screenshots/01-list.png" width="240" alt="Traffic list" />
  <img src="docs/screenshots/02-detail.png" width="240" alt="Stanza detail" />
  <img src="docs/screenshots/03-category-filter.png" width="240" alt="Category filter" />
</p>
<p>
  <img src="docs/screenshots/04-notification.png" width="480" alt="Notification" />
</p>

Phone numbers, server names and app details are masked.

## Setup

The library is published on [JitPack](https://jitpack.io/#ahmtbrk/xmpp-inspector). Add the repository once:

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```


### Smack (4.4+)

```kotlin
dependencies {
    debugImplementation("com.github.ahmtbrk.xmpp-inspector:xmpp-inspector-smack:<version>")
}
```

That's all. At app start the artifact registers the inspector as Smack's default debugger, so every
`XMPPTCPConnectionConfiguration` (or other connection configuration) built afterwards reports its full stream:
stream header, features, TLS and SASL negotiation, stanzas and stream management.

A configuration that sets its own debugger factory with `setDebuggerFactory(...)` keeps it and is not inspected.
To inspect it too, call `XmppInspectorSmack.install(builder)` from code in `src/debug`, so release builds stay free
of the inspector.

### Any other XMPP client

```kotlin
dependencies {
    implementation("com.github.ahmtbrk.xmpp-inspector:xmpp-inspector-api:<version>")      // every build: API + no-op
    debugImplementation("com.github.ahmtbrk.xmpp-inspector:xmpp-inspector:<version>")    // debug builds only
}
```

Report the traffic from your XMPP client:

```kotlin
XmppInspector.onIncoming(data)       // raw data read from the socket (part of a stanza or several stanzas)
XmppInspector.onOutgoing(xml)        // one stanza written to the socket
XmppInspector.onOutgoingData(data)   // or: raw data written to the socket, split by the inspector

// Skip building strings when nothing is recorded (release builds, or the inspector is turned off)
if (XmppInspector.isEnabled) XmppInspector.onOutgoing(packet.toXML().toString())
```

The inspector installs itself with androidx.startup; no initialization code is needed.
Without the `xmpp-inspector` artifact (release builds) every call is a no-op.

On Android 13+ the app must hold the `POST_NOTIFICATIONS` runtime permission for the notification to appear.

## Turning it on and off

The inspector is on by default. An app can let developers switch it, for example from a debug settings screen:

```kotlin
switch.isVisible = XmppInspector.isAvailable          // false in release builds
switch.isChecked = XmppInspector.isEnabled
switch.setOnCheckedChangeListener { _, checked -> XmppInspector.setEnabled(checked) }
```

While it is off nothing is recorded or logged and the notification is hidden. The choice is kept across app restarts.

To start with the inspector off until someone turns it on, add this to the debug manifest
(`src/debug/AndroidManifest.xml`):

```xml
<application>
    <meta-data
        android:name="io.github.ahmtbrk.xmppinspector.ENABLED_BY_DEFAULT"
        android:value="false" />
</application>
```

`XmppInspector.isEnabled` is false while the inspector is off, so code guarded by it does no work then.

## Release builds

Nothing of the inspector runs in a release build:

- **Smack:** your code has no reference to the library, so `debugImplementation` alone is enough.
  Release builds contain nothing from it, and Smack's settings stay untouched.
- **Other XMPP clients:** your code calls `XmppInspector.onIncoming(...)` and friends in every build type,
  so release builds need those classes. `xmpp-inspector-api` is that part: a few classes with no dependencies
  whose calls do nothing unless the inspector is installed. Guard expensive string building with
  `XmppInspector.isEnabled`.
- **Keeping even the API out of release:** add only `xmpp-inspector` as `debugImplementation`, call
  `XmppInspector` from `src/debug` only, and let shared code go through a small wrapper of your own with a no-op
  copy in `src/release` (the same pattern many apps use for LeakCanary).

### Why there is no `-no-op` artifact like Chucker's

Chucker users write `addInterceptor(ChuckerInterceptor(context))` in shared code, so the release build needs a class
with that name; Chucker ships `library-no-op` for `releaseImplementation`. Here:

| | Chucker | XMPP Inspector |
|---|---|---|
| Code in your app | `ChuckerInterceptor(...)` | Smack: none. Other clients: `XmppInspector.onIncoming(...)` |
| Debug | `debugImplementation(library)` | `debugImplementation(xmpp-inspector-smack)` or `debugImplementation(xmpp-inspector)` |
| Release | `releaseImplementation(library-no-op)` | Smack: nothing. Other clients: `implementation(xmpp-inspector-api)` |

Smack has a global default debugger setting, so the Smack artifact needs no code in your app and therefore no
release counterpart. For other clients `xmpp-inspector-api` plays the role of Chucker's no-op artifact.

### Safety net

Even if the inspector ends up in a release build by mistake (for example `implementation` instead of
`debugImplementation`), it checks that the app is debuggable before doing anything: no recording, no notification,
the screen does not open, and Smack's settings are not changed.

## Project specific stanzas

```kotlin
XmppInspector.addDescriber { stanza ->
    if (stanza.childNamespace == "my:custom:ns") StanzaDescription(StanzaCategory.IQ, "My request") else null
}
XmppInspector.addRedactor { xml -> xml.replace(Regex("<secret>[^<]*</secret>"), "<secret>***</secret>") }
```

Describers are asked first; when they return null the built-in XMPP rules are used.

## Artifacts

| Artifact | Content |
|---|---|
| `xmpp-inspector-smack` | Smack 4.4+ debugger, registered automatically. Brings `xmpp-inspector` with it. Uses the app's own Smack version. |
| `xmpp-inspector-api` | `XmppInspector`, `StanzaDescriber`, `StanzaRedactor` and description types. No dependencies, no-op by default. |
| `xmpp-inspector` | Recorder, stanza splitter, SQLite storage, notification, Compose screen. AndroidX + Compose + coroutines. |

## License

Apache License 2.0, see [LICENSE](LICENSE).

## Local development

```bash
./gradlew publishToMavenLocal
```
publishes `0.1.0-SNAPSHOT` to `~/.m2` so another project with `mavenLocal()` can use it.
