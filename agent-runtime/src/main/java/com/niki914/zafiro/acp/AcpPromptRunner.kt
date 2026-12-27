package com.niki914.zafiro.acp

import com.niki914.logging.Logger
import com.niki914.okia.message.ContentBlock
import com.niki914.zafiro.api.model.FileRef
import com.niki914.zafiro.api.model.SteeringMessage
import com.niki914.zafiro.api.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object AcpPromptRunner {
    private const val LOG_TAG = "niki914_zafiro_AcpPromptRunner"
    private const val DEFAULT_IMAGE_MIME = "image/jpeg"
    private const val DEFAULT_POLL_INTERVAL_MS = 150L
    private const val FALLBACK_CANCEL_SETTLE_MS = 200L

    suspend fun runWithSteering(
        initialQuery: String,
        initialImages: List<ContentBlock.Image>,
        initialFiles: List<FileRef>,
        sendPrompt: suspend (String, List<ContentBlock.Image>, List<FileRef>) -> Result<AcpPromptResult>,
        cancelPrompt: suspend () -> Unit,
        drainSteering: () -> SteeringMessage?,
        onSteeringCommitted: suspend (SteeringMessage) -> Unit,
        pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
    ): Result<AcpPromptResult> = coroutineScope {
        val stateMutex = Mutex()
        val steerDispatchMutex = Mutex()
        val doneSignal = Channel<Unit>(Channel.CONFLATED)
        var acceptingSteers = true
        var nextSeq = 0
        var latestSeq = 0
        val inFlight = linkedMapOf<Int, Job>()
        val results = linkedMapOf<Int, Result<AcpPromptResult>>()

        fun startPromptLocked(
            text: String,
            images: List<ContentBlock.Image>,
            files: List<FileRef>,
            steering: SteeringMessage?,
        ) {
            val seq = ++nextSeq
            latestSeq = seq
            val job = launch {
                var result: Result<AcpPromptResult>? = null
                try {
                    if (steering != null) {
                        steerDispatchMutex.withLock {
                            onSteeringCommitted(steering)
                        }
                        Logger.i(LOG_TAG, "sending mid-turn steer prompt seq=$seq textLength=${text.length}")
                        var attempt = sendPrompt(text, images, files)
                        if (attempt.isFailure && shouldRetryAfterCancel(attempt.exceptionOrNull())) {
                            Logger.w(LOG_TAG, "steer prompt rejected (${attempt.exceptionOrNull()?.message}); cancelling and retrying")
                            runCatchingCancellable { cancelPrompt() }
                            delay(FALLBACK_CANCEL_SETTLE_MS)
                            attempt = sendPrompt(text, images, files)
                        }
                        result = attempt
                    } else {
                        result = sendPrompt(text, images, files)
                    }
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    stateMutex.withLock {
                        result?.let { results[seq] = it }
                        inFlight.remove(seq)
                    }
                    doneSignal.trySend(Unit)
                }
            }
            inFlight[seq] = job
        }

        stateMutex.withLock {
            startPromptLocked(
                text = initialQuery,
                images = initialImages,
                files = initialFiles,
                steering = null,
            )
        }

        val steerWatcher = launch {
            while (isActive) {
                delay(pollIntervalMs)
                val shouldContinue = stateMutex.withLock {
                    if (!acceptingSteers) {
                        false
                    } else {
                        val msg = drainSteering()?.takeIf { it.isNotEmpty }
                        if (msg != null) {
                            val imgs = msg.images.map {
                                ContentBlock.Image(it.path, it.mimeType ?: DEFAULT_IMAGE_MIME)
                            }
                            startPromptLocked(
                                text = msg.text,
                                images = imgs,
                                files = msg.files,
                                steering = msg,
                            )
                        }
                        true
                    }
                }
                if (!shouldContinue) break
            }
        }

        try {
            while (true) {
                doneSignal.receive()
                val finished = stateMutex.withLock {
                    if (inFlight.isEmpty()) {
                        acceptingSteers = false
                        true
                    } else {
                        false
                    }
                }
                if (finished) break
            }
        } finally {
            steerWatcher.cancel()
        }

        stateMutex.withLock {
            results[latestSeq]
                ?: results.values.lastOrNull()
                ?: Result.failure(IllegalStateException("ACP prompt produced no result"))
        }
    }

    private fun shouldRetryAfterCancel(error: Throwable?): Boolean {
        if (error == null || error is CancellationException) return false
        val msg = error.message.orEmpty().lowercase()
        return "session/cancel" in msg ||
            "waiting for a permission" in msg ||
            "in progress" in msg ||
            "already running" in msg
    }
}
