package com.example.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class WebSearchResult(
    val title: String,
    val snippet: String,
    val url: String
)

class WebResearchService {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun searchWeb(query: String, maxResults: Int = 5): Result<List<WebSearchResult>> =
        withContext(Dispatchers.IO) {
            try {
                val cleanQuery = query.trim()
                if (cleanQuery.isEmpty()) return@withContext Result.success(emptyList())
                val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
                val results = mutableListOf<WebSearchResult>()

                // 1. Query DuckDuckGo Instant Answer API (free, no key needed)
                val ddgUrl = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
                val ddgReq = Request.Builder()
                    .url(ddgUrl)
                    .header("User-Agent", "HarshAI-Android/1.0")
                    .build()
                client.newCall(ddgReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        if (body.isNotBlank()) {
                            val json = JSONObject(body)
                            val abstractText = json.optString("AbstractText")
                            val heading = json.optString("Heading")
                            val abstractUrl = json.optString("AbstractURL")
                            if (abstractText.isNotBlank()) {
                                results.add(
                                    WebSearchResult(
                                        title = heading.ifBlank { cleanQuery },
                                        snippet = abstractText,
                                        url = abstractUrl
                                    )
                                )
                            }
                            val topics = json.optJSONArray("RelatedTopics")
                            if (topics != null) {
                                for (i in 0 until minOf(topics.length(), maxResults)) {
                                    val obj = topics.optJSONObject(i) ?: continue
                                    val text = obj.optString("Text")
                                    val firstUrl = obj.optString("FirstURL")
                                    if (text.isNotBlank() && results.size < maxResults) {
                                        results.add(
                                            WebSearchResult(
                                                title = text.substringBefore(" - ").take(80),
                                                snippet = text,
                                                url = firstUrl
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Supplement with Wikipedia OpenSearch / Query API for encyclopedic & Hindi/English topics
                if (results.size < maxResults) {
                    val wikiUrl =
                        "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&utf8=&format=json&srlimit=$maxResults"
                    val wikiReq = Request.Builder()
                        .url(wikiUrl)
                        .header("User-Agent", "HarshAI-Android/1.0")
                        .build()
                    client.newCall(wikiReq).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string().orEmpty()
                            val json = JSONObject(body)
                            val searchArr = json.optJSONObject("query")?.optJSONArray("search")
                            if (searchArr != null) {
                                for (i in 0 until searchArr.length()) {
                                    if (results.size >= maxResults) break
                                    val item = searchArr.optJSONObject(i) ?: continue
                                    val title = item.optString("title")
                                    val snippet = item.optString("snippet")
                                        .replace(Regex("<[^>]*>"), "")
                                        .replace("&quot;", "\"")
                                        .replace("&amp;", "&")
                                    if (title.isNotBlank() && results.none { it.title.equals(title, true) }) {
                                        val slug = URLEncoder.encode(title.replace(" ", "_"), "UTF-8")
                                        results.add(
                                            WebSearchResult(
                                                title = title,
                                                snippet = snippet,
                                                url = "https://en.wikipedia.org/wiki/$slug"
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Result.success(results)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
