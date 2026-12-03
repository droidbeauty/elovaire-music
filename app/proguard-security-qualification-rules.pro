# The isolated instrumentation test checks that blocked startup never creates the container.
-keepclassmembers class elovaire.music.droidbeauty.app.ElovaireApp {
    kotlin.Lazy containerDelegate;
}
