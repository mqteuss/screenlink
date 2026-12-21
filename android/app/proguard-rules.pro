# Keep WebRTC native JNI bindings
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# Only prune unreferenced Compose icon definitions. Preserve application code,
# JNI, serializers, reflective lookups and the remaining dependency graph.
-dontobfuscate
-dontoptimize
-keep class !androidx.compose.material.icons.**,** { *; }
