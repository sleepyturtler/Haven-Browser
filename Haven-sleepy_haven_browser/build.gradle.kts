plugins {
    id("com.android.application") version "9.5.3" apply false
    // GeckoView 161 is built with Kotlin 2.4, whose standard library the 2.2 compiler cannot read.
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
