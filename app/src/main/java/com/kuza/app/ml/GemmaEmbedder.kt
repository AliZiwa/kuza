package com.kuza.app.ml

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import com.kuza.app.domain.EmbedTask
import com.kuza.app.domain.Embedder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Week 8: the second model on the phone. EmbeddingGemma 2 (the text-only 270M variant) turns a line
 * into a vector, through the same runtime that runs the friend: LiteRT-LM's `EmbeddingEngine`, which
 * is in com.google.ai.edge.litertlm:litertlm-android alongside `Engine`. No new dependency.
 *
 * Every name used here (`EmbeddingEngine`, `EmbeddingEngineConfig(modelPath, backend, cacheDir)`,
 * `initialize()`, `computeEmbedding(List<InputData>, EmbeddingOptions)`, `EmbeddingOptions(normalize)`,
 * `EmbeddingResponse.embedding: FloatArray`) was read in the v0.19.0 sources of
 * github.com/google-ai-edge/LiteRT-LM (kotlin/java/com/google/ai/edge/litertlm/EmbeddingEngine.kt and
 * EmbeddingConfig.kt), not recalled.
 *
 * Model: embeddinggemma-2-text-270m.litertlm from
 * huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm, about 165 MB, installed by
 * hand into the app's files directory like the Gemma file (see README). If it is not there, [embed]
 * returns null and the friend has a window and no book, as in week 7.
 *
 * The engine is created on the first call, not at start. A chat that never outgrows the window never
 * calls this class, so it never pays the load or the memory.
 */
class GemmaEmbedder(
    context: Context,
    private val modelFile: File = File(context.filesDir, MODEL_FILE),
    private val cacheDir: File = context.cacheDir,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : Embedder, AutoCloseable {

    private val lock = Mutex()

    @Volatile
    private var engine: EmbeddingEngine? = null

    @Volatile
    private var failed = false

    override suspend fun embed(task: EmbedTask, text: String): FloatArray? {
        if (!modelFile.isFile || failed) return null
        return withContext(dispatcher) {
            lock.withLock {
                val active = engine ?: load() ?: return@withLock null
                // computeEmbedding blocks, and the engine serializes its own native calls.
                active.computeEmbedding(
                    listOf(InputData.Text(task.prefix + text.trim())),
                    EmbeddingOptions(normalize = true),
                ).embedding
            }
        }
    }

    /** Runs on [dispatcher] under [lock]. One honest failure is enough, as with the friend's engine. */
    private fun load(): EmbeddingEngine? {
        val started = System.currentTimeMillis()
        val created = EmbeddingEngine(
            EmbeddingEngineConfig(
                modelPath = modelFile.absolutePath,
                // CPU, like the friend. The NPU build of this model is compiled per chip.
                backend = Backend.CPU(),
                cacheDir = cacheDir.absolutePath,
            ),
        )
        return try {
            created.initialize()
            engine = created
            Log.i(TAG, "${modelFile.name} loaded in ${System.currentTimeMillis() - started} ms")
            created
        } catch (e: Exception) {
            Log.e(TAG, "Loading ${modelFile.name} failed", e)
            failed = true
            null
        }
    }

    /** Releases the model. EmbeddingEngine.close() throws when it was never initialized, so only a live one is closed. */
    override fun close() {
        val current = engine ?: return
        engine = null
        runCatching { current.close() }.onFailure { Log.w(TAG, "Closing the embedding engine failed", it) }
    }

    companion object {
        private const val TAG = "GemmaEmbedder"

        /** The file name LiteRT Community publishes. Put it in filesDir and the friend gets his book. */
        const val MODEL_FILE = "embeddinggemma-2-text-270m.litertlm"
    }
}
