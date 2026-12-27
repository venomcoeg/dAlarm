# dAlarm R8 / ProGuard rules

# ---------------------------------------------------------------------------
# Metadata
# ---------------------------------------------------------------------------
# Keep generic signatures, inner/enclosing class metadata, and annotations
# used by Firebase/ML Kit/AndroidX serialization and reflection.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,RuntimeVisibleAnnotations,AnnotationDefault

# ---------------------------------------------------------------------------
# ML Kit offline (bundled Face Detection & Image Labeling)
# ---------------------------------------------------------------------------
# Bundled ML Kit loads internal model/vision classes and Play Services Tasks
# reflectively; keep them so release minification cannot strip them.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.vision.** { *; }
-keep class com.google.android.gms.tasks.** { *; }
-dontwarn com.google.mlkit.**

# ---------------------------------------------------------------------------
# CameraX
# ---------------------------------------------------------------------------
# CameraX discovers camera providers/use cases via reflection and lifecycle
# services; keep the library classes intact.
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# ---------------------------------------------------------------------------
# Firebase (Auth, Firestore, FCM) & app data models
# ---------------------------------------------------------------------------
# Firestore maps model/data classes through reflection.
-keep class com.venomcoeg.dalarm.model.** { *; }
-keepclassmembers class com.venomcoeg.dalarm.model.** {
    <fields>;
    <init>(...);
}
-keepclassmembers class com.venomcoeg.dalarm.** {
    @com.google.firebase.firestore.PropertyName *;
}

# Firebase / Play Services provide their own consumer rules; silence optional
# classes that are not needed at runtime in this app.
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# ---------------------------------------------------------------------------
# Security / local storage core (manifest + reflection-sensitive helpers)
# ---------------------------------------------------------------------------
# Android manifest components are kept by AGP automatically; keep the core
# security, lock, token, session, and repository classes explicitly as well.
-keep class com.venomcoeg.dalarm.util.SecurityGuard { *; }
-keep class com.venomcoeg.dalarm.util.AppLockManager { *; }
-keep class com.venomcoeg.dalarm.util.RegistrationTokenGuard { *; }
-keep class com.venomcoeg.dalarm.data.SecurityManager { *; }
-keep class com.venomcoeg.dalarm.data.UserSessionManager { *; }
-keep class com.venomcoeg.dalarm.data.AuthRepository { *; }
-keep class com.venomcoeg.dalarm.data.ReportRepository { *; }
-keep class com.venomcoeg.dalarm.data.WargaCrosscheckParser { *; }
-keep class com.venomcoeg.dalarm.data.WargaCrosscheckRepository { *; }
-keep class com.venomcoeg.dalarm.SecurityGateViewModel { *; }
