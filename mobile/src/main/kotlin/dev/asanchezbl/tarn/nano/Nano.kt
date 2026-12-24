package dev.asanchezbl.tarn.nano

import android.util.Log
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import dev.asanchezbl.tarn.Brief
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Gemini Nano, which runs on the phone. Everything here may come back empty; the app has its own words for that. */
object Nano {
    enum class State { Missing, Offered, Coming, Ready }

    private val model: GenerativeModel? by lazy { runCatching { Generation.getClient() }.getOrNull() }

    suspend fun state(): State = quietly {
        when (model?.checkStatus()) {
            FeatureStatus.AVAILABLE -> State.Ready
            FeatureStatus.DOWNLOADABLE -> State.Offered
            FeatureStatus.DOWNLOADING -> State.Coming
            else -> State.Missing
        }
    } ?: State.Missing

    /** Asks the system to fetch the model. Returns when it is there or has failed. */
    suspend fun fetch(): State {
        quietly { model?.download()?.collect { if (it is DownloadStatus.DownloadFailed) Log.i("Tarn", "Gemini Nano did not download") } }
        return state()
    }

    /** One sentence from [facts], or null when the model is busy, missing, or says something the facts do not. */
    suspend fun write(facts: String, spanish: Boolean): String? = quietly {
        val said = withTimeoutOrNull(12_000) {
            model?.generateContent(
                """
                You write the summary line of a weather app. Write one short, friendly sentence of at most 16 words in ${if (spanish) "Spanish" else "English"} about the rest of today.
                If rain or snow is coming, say when. Otherwise say how the sky and the temperature will be.
                Use only the facts. Do not use numbers that are not in the facts, advice, emojis or quotation marks.

                Facts:
                $facts
                """.trimIndent(),
            )?.candidates?.firstOrNull()?.text
        }
        Brief.trusted(said, facts)
    }

    private inline fun <T> quietly(block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.i("Tarn", "Gemini Nano is not available: ${e.message}")
        null
    }
}
