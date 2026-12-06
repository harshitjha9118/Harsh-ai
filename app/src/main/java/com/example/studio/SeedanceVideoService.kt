package com.example.studio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class SeedanceRequest(
    val prompt: String,
    val durationSeconds: Int = 5,
    val ratio: String = "16:9",
    val generateAudio: Boolean = true
)

data class SeedanceResult(val taskId: String, val videoFile: File, val videoUrl: String)

class SeedanceVideoService(private val filesDir: File) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(2, TimeUnit.MINUTES)
        .build()

    suspend fun generate(apiKey: String, input: SeedanceRequest, onStatus: (String) -> Unit): Result<SeedanceResult> =
        withContext(Dispatchers.IO) {
            try {
                require(apiKey.isNotBlank()) { "BytePlus API key is missing. Add it in Seedance settings." }
                require(input.prompt.isNotBlank()) { "Enter a video prompt first." }
                require(input.durationSeconds in 4..30) { "Seedance 2.5 duration must be between 4 and 30 seconds." }

                val body = JSONObject().apply {
                    put("model", "dreamina-seedance-2-5-260628")
                    put("content", JSONArray().put(JSONObject().apply {
                        put("type", "text")
                        put("text", input.prompt.trim())
                    }))
                    put("ratio", input.ratio)
                    put("duration", input.durationSeconds)
                    put("generate_audio", input.generateAudio)
                    put("watermark", true)
                    put("output_format", "mp4")
                }.toString()

                onStatus("Submitting Seedance 2.5 task…")
                val createRequest = Request.Builder()
                    .url("$BASE_URL/contents/generations/tasks")
                    .header("Authorization", "Bearer $apiKey")
                    .header("Content-Type", "application/json")
                    .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                val taskId = client.newCall(createRequest).execute().use { response ->
                    val responseText = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw IllegalStateException(apiError(response.code, responseText))
                    JSONObject(responseText).optString("id").takeIf { it.isNotBlank() }
                        ?: throw IllegalStateException("Seedance API did not return a task ID.")
                }

                var videoUrl: String? = null
                for (attempt in 1..90) {
                    delay(5000)
                    onStatus("Generating video… status check $attempt/90")
                    val pollRequest = Request.Builder()
                        .url("$BASE_URL/contents/generations/tasks/$taskId")
                        .header("Authorization", "Bearer $apiKey")
                        .get()
                        .build()
                    val task = client.newCall(pollRequest).execute().use { response ->
                        val responseText = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw IllegalStateException(apiError(response.code, responseText))
                        JSONObject(responseText)
                    }
                    when (task.optString("status").lowercase()) {
                        "succeeded", "success", "completed" -> {
                            val content = task.optJSONObject("content")
                            videoUrl = content?.optString("video_url")?.takeIf { it.isNotBlank() && it != "null" }
                                ?: task.optString("video_url").takeIf { it.isNotBlank() && it != "null" }
                            break
                        }
                        "failed", "cancelled", "canceled" -> {
                            val message = task.optJSONObject("error")?.optString("message") ?: task.optString("error")
                            throw IllegalStateException(message.ifBlank { "Seedance generation failed." })
                        }
                    }
                }
                val finalUrl = videoUrl ?: throw IllegalStateException("Generation timed out. Task ID: $taskId. Check status later.")
                onStatus("Downloading generated MP4…")
                val downloadRequest = Request.Builder().url(finalUrl).get().build()
                val output = File(filesDir, "exports").apply { mkdirs() }
                    .resolve("HarshAI_Seedance_$taskId.mp4")
                client.newCall(downloadRequest).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("Video download failed (HTTP ${response.code}).")
                    val stream = response.body?.byteStream() ?: throw IllegalStateException("Empty video response.")
                    output.outputStream().use { target -> stream.copyTo(target) }
                }
                onStatus("Seedance video ready: ${output.name}")
                Result.success(SeedanceResult(taskId, output, finalUrl))
            } catch (error: Exception) {
                Result.failure(error)
            }
        }

    private fun apiError(code: Int, response: String): String {
        val detail = runCatching {
            val json = JSONObject(response)
            json.optJSONObject("error")?.optString("message")
                ?: json.optString("message").takeIf { it.isNotBlank() }
        }.getOrNull()
        return detail?.let { "BytePlus API error ($code): $it" }
            ?: "BytePlus API error ($code). Check API key, model activation, region and quota."
    }

    companion object {
        private const val BASE_URL = "https://ark.ap-southeast.bytepluses.com/api/v3"
    }
}
