# XMPP Inspector

A [Chucker](https://github.com/ChuckerTeam/chucker)-like in-app viewer for XMPP traffic on Android, for debug builds.

- Records incoming and outgoing stanzas and splits the raw socket stream into stanzas
- Shows them in a screen opened from a notification: readable titles, categories,
  request/response matching with latency, search and filters
- Keeps the last 24 hours (max 5000 stanzas) in a local SQLite database, loaded page by page
- Masks SASL credentials and `password` / `token` / `digest` elements before logging or storing
- Also prints the traffic to logcat: `adb logcat -s XMPP_IN XMPP_OUT`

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

A configuration that sets its own debugger factory keeps it. To use the inspector there, call
`XmppInspectorSmack.install(builder)` (this needs the artifact in the build types that run that code).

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

// Skip building strings when the inspector is not present (release builds)
if (XmppInspector.isEnabled) XmppInspector.onOutgoing(packet.toXML().toString())
```

The inspector installs itself with androidx.startup; no initialization code is needed.
Without the `xmpp-inspector` artifact (release builds) every call is a no-op.

On Android 13+ the app must hold the `POST_NOTIFICATIONS` runtime permission for the notification to appear.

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
