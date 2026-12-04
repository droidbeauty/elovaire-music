# The isolated instrumentation test checks that blocked startup never creates the container.
-keepclassmembers class elovaire.music.droidbeauty.app.ElovaireApp {
    kotlin.Lazy containerDelegate;
    kotlin.Lazy integrityCoordinator$delegate;
    kotlin.Pair pendingPlaybackSession;
}
# The separately optimized test APK calls Kotlin continuation default methods.
-keep class kotlin.coroutines.** { *; }
