# ML Kit creates its component registrars by name through reflection. Without the constructor,
# R8 strips it and recognition fails in the release build only.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
