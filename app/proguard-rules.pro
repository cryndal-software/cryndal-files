# Copyright (c) 2026 Cryndal Software
# 
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
# Keep Cryndal Files entry points and kotlinx.serialization navigation routes
-keepattributes *Annotation*, InnerClasses
-dontwarn kotlinx.serialization.**
-keepclassmembers class com.cryndal.files.ui.navigation.AppRoute** {
    *;
}
-keep class com.cryndal.files.share.ShareQueuedItem** { *; }
-keep class com.cryndal.files.share.ShareItemKind** { *; }

# Pure-Java archive dependencies (optional desktop/compressor backends not bundled)
-dontwarn org.apache.commons.compress.**
-dontwarn org.apache.commons.io.**
-dontwarn org.apache.commons.codec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.**
-dontwarn org.tukaani.xz.**
-dontwarn com.github.junrar.**
-dontwarn org.slf4j.**
-dontwarn org.osgi.**
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn javax.naming.**
-dontwarn javax.crypto.**

# Shizuku UserService (loaded in remote privileged process via reflection)
-keep class com.cryndal.files.shizuku.** { *; }
-dontwarn rikka.shizuku.**

# Media3 & NextLib FFmpeg software decoders (JNI loaded reflectively)
-keep class io.github.anilbeesetti.nextlib.** { *; }
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-dontwarn androidx.media3.**
-dontwarn io.github.anilbeesetti.nextlib.**
