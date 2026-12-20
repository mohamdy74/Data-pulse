# DataPulse ProGuard / R8 optimization rules
# AndroidX and Compose ship their own consumer keep rules.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class com.datapulse.app.router.** { *; }
