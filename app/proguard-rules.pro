# dAlarm R8 / ProGuard rules

# Keep annotation and signature metadata used by Firebase serialization.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,RuntimeVisibleAnnotations,AnnotationDefault

# Firestore maps Kotlin/Java model fields through reflection.
-keep class com.venomcoeg.dalarm.model.** { *; }
-keepclassmembers class com.venomcoeg.dalarm.model.** {
    <fields>;
    <init>(...);
}

# Firebase / Play Services provide their own consumer rules; silence optional
# classes that are not needed at runtime in this app.
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
