# --- FFmpeg-Kit: wird über JNI angesprochen, darf nicht umbenannt werden ---
-keep class com.antonkarpenko.ffmpegkit.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
-dontwarn com.antonkarpenko.ffmpegkit.**

# --- Enums werden über valueOf() aus den Einstellungen rekonstruiert ---
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# --- Eigene Klassen, die das System per Name instanziiert ---
-keep class app.vidconvert.VidconvertApp
-keep class app.vidconvert.MainActivity
-keep class app.vidconvert.queue.ConvertService

# --- Callback-Schnittstellen, die FFmpeg aus nativem Code aufruft ---
-keep interface com.antonkarpenko.ffmpegkit.LogCallback { *; }
-keep interface com.antonkarpenko.ffmpegkit.StatisticsCallback { *; }
-keep interface com.antonkarpenko.ffmpegkit.FFmpegSessionCompleteCallback { *; }

# --- Weder umbenennen noch umbauen: Protokoll und Stacktraces sollen exakt
#     auf den Quellcode zeigen. Ungenutzter Code wird weiterhin entfernt. ---
-dontobfuscate
-dontoptimize
-keepattributes SourceFile,LineNumberTable,Signature,*Annotation*

# --- Modell-Enums werden namentlich in den Einstellungen abgelegt ---
-keep enum app.vidconvert.model.** { *; }
