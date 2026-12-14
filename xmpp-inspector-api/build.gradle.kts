// API + no-op implementation. Safe to ship in every build: it has no dependencies and does nothing
// until the `xmpp-inspector` artifact (debug builds) installs a backend.
plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

android {
    namespace = "io.github.ahmtbrk.xmppinspector.api"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

dependencies {
    testImplementation(libs.junit)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "xmpp-inspector-api"
            afterEvaluate { from(components["release"]) }
        }
    }
}
