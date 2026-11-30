package elovaire.music.droidbeauty.app.core

/** Keeps exception messages, paths, endpoint details, and nested causes out of app logs. */
internal fun safePrivacyFailureMessage(message: String, failure: Throwable): String {
    val type = failure.javaClass.simpleName
        .filter { it.isLetterOrDigit() || it == '_' }
        .take(MAX_FAILURE_TYPE_LENGTH)
        .ifEmpty { "Exception" }
    return "$message (error_type=$type)"
}

private const val MAX_FAILURE_TYPE_LENGTH = 64
