# Keep Cryndal Files entry points and kotlinx.serialization navigation routes
-keepattributes *Annotation*, InnerClasses
-dontwarn kotlinx.serialization.**
-keepclassmembers class com.cryndal.files.ui.navigation.AppRoute** {
    *;
}
