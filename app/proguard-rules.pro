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
