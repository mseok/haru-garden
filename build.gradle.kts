// Pinned as one tested set: Gradle stays at 8.14.3, so AGP stays at 8.13.2,
// and these are the newest AndroidX releases that still accept compileSdk 36.
plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.21" apply false
    id("com.google.devtools.ksp") version "2.3.16" apply false
}
