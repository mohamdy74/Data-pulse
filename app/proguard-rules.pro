# DataPulse ProGuard / R8 optimization rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Critical: ViewModelProvider instantiates AndroidViewModel subclasses via reflection!
-keep class * extends androidx.lifecycle.ViewModel {
    public <init>(...);
}
-keep class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
-keep class com.datapulse.app.MainViewModel {
    public <init>(android.app.Application);
}

# WorkManager instantiates Workers via reflection
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# AppWidget BroadcastReceiver
-keep class com.datapulse.app.widget.** { *; }

# Router data models
-keep class com.datapulse.app.router.** { *; }

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase
