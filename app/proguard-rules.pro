# NewPipeExtractor & dependencies
-keep class org.schabi.newpipe.extractor.** { *; }
-keep interface org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.jsoup.** { *; }
-keep class com.grack.nanojson.** { *; }

-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn org.mozilla.javascript.**
-dontwarn org.jsoup.**
-dontwarn com.grack.nanojson.**

# kotlinx.serialization
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}
-keepclassmembers class *$$serializer {
    *** INSTANCE;
}
-keepclassmembers class * {
    *** Companion;
}
-keepclassmembers class * {
    *** serializer(...);
}

# Room Entities & DAOs
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }

# Hilt & Dagger
-keep class * extends javax.inject.Provider { *; }
-keep class dagger.hilt.** { *; }
-keep class com.mbox.stream.**_HiltModules* { *; }

# Media3 AudioProcessor subclasses
-keep class com.mbox.stream.loudness.LoudnessAudioProcessor { *; }
-keep class com.mbox.stream.loudness.LevelGainAudioProcessor { *; }
-keep class com.mediaplayer.service.BiquadEqAudioProcessor { *; }
-keep class com.mediaplayer.util.PcmAnalysisAudioProcessor { *; }
-keep class **.*AudioProcessor { *; }

# GL / Visualizer Shader Assets & Visualizer rendering
-keep class com.mbox.stream.ui.visualizer.** { *; }
