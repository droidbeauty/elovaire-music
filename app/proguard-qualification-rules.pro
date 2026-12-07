# A separate instrumentation APK needs APIs that production code does not call.
-dontshrink
-keep class androidx.tracing.** { *; }
# The separate instrumentation APK calls these Kotlin coroutine helpers by name.
-keepclassmembers class kotlin.coroutines.ContinuationInterceptor$DefaultImpls {
    public static void releaseInterceptedContinuation(kotlin.coroutines.ContinuationInterceptor, kotlin.coroutines.Continuation);
}
-keepclassmembers class kotlin.coroutines.jvm.internal.DebugProbesKt {
    public static void probeCoroutineSuspended(kotlin.coroutines.Continuation);
}
# Unused desktop paths remain present when shrinking is disabled for instrumentation.
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.naming.**
-dontwarn javax.swing.**
# SSHJ's optional GSSAPI authentication uses a desktop JAAS class; this build retains
# unused library code for instrumentation, while the app uses password and public keys.
-dontwarn javax.security.auth.login.LoginContext
