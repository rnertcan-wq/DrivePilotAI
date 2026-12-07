# Keep rules for libraries will be added here as integrations are introduced.

# JNI names must remain stable for the llama.cpp bridge.
-keep class com.mertcan.pilot.ai.NativeLlm { *; }
-keepclasseswithmembernames class * { native <methods>; }

# Vosk loads its native recognizer through JNA.
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
