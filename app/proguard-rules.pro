# Keep Room entities
-keep class com.saveslots.data.db.** { *; }

# Keep data models (used by Room and Gson-style reflection)
-keep class com.saveslots.data.model.** { *; }

# XmlPullParser is used by EmulatorConfigLoader at runtime
-keep class org.xmlpull.** { *; }
-dontwarn org.xmlpull.**

# Coil
-dontwarn okhttp3.**
-dontwarn okio.**
