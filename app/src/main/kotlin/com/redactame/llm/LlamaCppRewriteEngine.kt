package com.redactame.llm

import android.util.Log
import com.redactame.domain.engine.TextRewriteEngine
import com.redactame.domain.model.RewriteError
import com.redactame.domain.model.RewriteRequest
import com.redactame.domain.model.RewriteResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Rewrites text with the fine-tuned model running on the phone through llama.cpp.
 *
 * The model takes about 2 GB of memory, so it is loaded on the first request and released
 * after [idleUnloadMillis] without use. Requests are served one at a time because the native
 * side has a single model context. Nothing leaves the device.
 */
class LlamaCppRewriteEngine(
    private val modelFile: File,
    private val idleUnloadMillis: Long = 2 * 60 * 1000L,
    private val requestTimeoutMillis: Long = 90 * 1000L,
) : TextRewriteEngine {

    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loaded = false
    private var idleJob: Job? = null

    override suspend fun rewrite(request: RewriteRequest): RewriteResult {
        if (request.text.isBlank()) return RewriteResult.Failure(RewriteError.EMPTY_INPUT)
        if (!modelFile.isFile) return RewriteResult.Failure(RewriteError.ENGINE_UNAVAILABLE)

        return lock.withLock {
            idleJob?.cancel()
            try {
                val result = withTimeoutOrNull(requestTimeoutMillis) {
                    withContext(Dispatchers.Default) { generate(request) }
                }
                result ?: RewriteResult.Failure(RewriteError.TIMEOUT)
            } finally {
                scheduleUnload()
            }
        }
    }

    private suspend fun generate(request: RewriteRequest): RewriteResult = coroutineScope {
        if (!ensureLoaded()) return@coroutineScope RewriteResult.Failure(RewriteError.ENGINE_UNAVAILABLE)

        // The native call cannot be interrupted from Kotlin, so while it runs a watcher waits
        // in parallel. If this coroutine is cancelled (the user closed the panel, or the
        // timeout hit) the watcher asks the native side to stop at the next word.
        val parent = coroutineContext.job
        val watcher = launch {
            try {
                awaitCancellation()
            } catch (e: CancellationException) {
                if (parent.isCancelled) LlamaNative.cancel()
                throw e
            }
        }

        val answer = LlamaNative.generate(PromptBuilder.build(request), MAX_NEW_TOKENS)
        watcher.cancel()
        Log.i(TAG, "rewrite done: ${LlamaNative.lastTimings()}")
        ensureActive()

        when {
            answer == null -> RewriteResult.Failure(RewriteError.INPUT_TOO_LONG)
            answer.isBlank() -> RewriteResult.Failure(RewriteError.UNKNOWN)
            else -> RewriteResult.Success(answer.trim())
        }
    }

    private fun ensureLoaded(): Boolean {
        if (loaded) return true
        val threads = minOf(MAX_THREADS, Runtime.getRuntime().availableProcessors())
        loaded = LlamaNative.loadModel(modelFile.absolutePath, CONTEXT_TOKENS, threads)
        Log.i(TAG, "model loaded=$loaded, banned tokens=${LlamaNative.bannedTokenCount()}")
        return loaded
    }

    private fun scheduleUnload() {
        idleJob = scope.launch {
            delay(idleUnloadMillis)
            lock.withLock {
                if (loaded) {
                    LlamaNative.unload()
                    loaded = false
                    Log.i(TAG, "model unloaded after being idle")
                }
            }
        }
    }

    /** Frees the model as soon as no request is running, for example when the keyboard closes. */
    fun release() {
        idleJob?.cancel()
        scope.launch {
            lock.withLock {
                if (loaded) {
                    LlamaNative.unload()
                    loaded = false
                    Log.i(TAG, "model released")
                }
            }
        }
    }

    private companion object {
        const val TAG = "Redactame"
        const val CONTEXT_TOKENS = 1024
        const val MAX_NEW_TOKENS = 400
        const val MAX_THREADS = 6
    }
}
