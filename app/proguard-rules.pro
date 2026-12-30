# CineTrail TV uses no reflection-based serialization; the default AndroidX rules are enough.

# libtorrent4j (JNI / SWIG)
-keep class org.libtorrent4j.** { *; }
-keep class org.libtorrent4j.swig.** { *; }
-dontwarn org.libtorrent4j.**

