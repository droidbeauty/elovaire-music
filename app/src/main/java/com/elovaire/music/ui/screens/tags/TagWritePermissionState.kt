package elovaire.music.droidbeauty.app.ui.screens.tags

import elovaire.music.droidbeauty.app.core.OperationIdGenerator

internal data class PendingTagWrite<T>(
    val operationId: String,
    val request: T,
)

internal class TagWritePermissionState<T>(
    private val operationIdGenerator: OperationIdGenerator,
) {
    private var pending: PendingTagWrite<T>? = null

    fun begin(request: T): PendingTagWrite<T>? {
        if (pending != null) return null
        return PendingTagWrite(operationIdGenerator.nextId(), request).also { pending = it }
    }

    fun pending(operationId: String): PendingTagWrite<T>? {
        return pending?.takeIf { it.operationId == operationId }
    }

    fun consume(operationId: String): PendingTagWrite<T>? = pending(operationId)?.also { pending = null }
}
