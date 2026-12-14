// Smack 4.4+ integration. Add it with debugImplementation only; it brings the inspector with it.
plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

android {
    namespace = "io.github.ahmtbrk.xmppinspector.smack"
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
    api(project(":xmpp-inspector"))
    implementation(libs.androidx.startup)

    // The app brings its own Smack version; it is not forced on it.
    compileOnly(libs.smack.core)

    testImplementation(libs.smack.core)
    testImplementation(libs.junit)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "xmpp-inspector-smack"
            afterEvaluate { from(components["release"]) }
        }
    }
}
