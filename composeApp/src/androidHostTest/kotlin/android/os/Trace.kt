package android.os

/** Compose traces composition even on the host, where the Android SDK methods throw. */
object Trace {
    @JvmStatic fun beginSection(name: String) {}
    @JvmStatic fun endSection() {}
}
