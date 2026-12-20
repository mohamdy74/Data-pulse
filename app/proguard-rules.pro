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

# Room / WorkManager database: Room instantiates the generated *_Impl
# (androidx.work.impl.WorkDatabase_Impl) via reflection with a no-arg
# constructor. R8 full mode strips that constructor -> launch crash
# NoSuchMethodException: WorkDatabase_Impl.<init> []. Keep name + ctor.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
    *;
}
-keep class androidx.work.impl.WorkDatabase { *; }
-keep class androidx.work.impl.WorkDatabase_Impl {
    <init>();
    *;
}
-keep class **_Impl {
    <init>();
}
-keep @androidx.room.Database class * { *; }
-keep class androidx.work.impl.** { *; }
-dontwarn androidx.room.**

# App Startup initializers are instantiated via reflection
-keep class androidx.startup.** { *; }
-keep class * implements androidx.startup.Initializer {
    <init>();
}

# AppWidget BroadcastReceiver
-keep class com.datapulse.app.widget.** { *; }

# Router data models
-keep class com.datapulse.app.router.** { *; }

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# In-app updater
-keep class com.datapulse.app.update.** { *; }
