package com.example.ai

import com.example.data.local.LocalMemoryEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.pow

/**
 * Honest on-device offline assistant engine.
 * Handles local math/unit calculations, local memory recall, Hindi/Hinglish/English command
 * routing, and transparent offline capability boundaries without falsely claiming cloud-scale LLM reasoning.
 */
class OfflineAssistantEngine {

    fun respond(
        prompt: String,
        memories: List<LocalMemoryEntity>,
        language: String
    ): String {
        val lower = prompt.lowercase(Locale.getDefault()).trim()

        // 1. Time / Date queries
        if (lower.contains("time") || lower.contains("samay") || lower.contains("baje") || lower.contains("date") || lower.contains("tarikh")) {
            val formatted = SimpleDateFormat("EEEE, dd MMM yyyy • hh:mm a", Locale.getDefault()).format(Date())
            return if (language == "Hindi") {
                "ऑफ़लाइन मोड: अभी का समय और तारीख है — $formatted।"
            } else {
                "Offline Mode: Abhi ka samay aur date hai — $formatted."
            }
        }

        // 2. Local math evaluator
        val mathCandidate = extractMathExpression(prompt)
        if (mathCandidate != null) {
            val evaluated = evaluateMath(mathCandidate)
            if (evaluated != null) {
                val formatted = if (evaluated % 1.0 == 0.0) evaluated.toLong().toString() else "%.4f".format(evaluated).trimEnd('0').trimEnd('.')
                return "Offline Local Calculator:\n`$mathCandidate` = **$formatted**"
            }
        }

        // 3. Personal memory search
        val queryTokens = lower.split(Regex("[^a-z0-9\u0900-\u097F]+"))
            .filter { it.length >= 3 }
        val matchedMemories = memories.filter { mem ->
            val haystack = "${mem.title} ${mem.content} ${mem.category}".lowercase(Locale.getDefault())
            queryTokens.any { token -> haystack.contains(token) }
        }.take(4)

        if (matchedMemories.isNotEmpty()) {
            val bullets = matchedMemories.joinToString("\n") { "• **${it.title}** (${it.category}): ${it.content}" }
            return "Offline Personal Memory Recall:\n$bullets\n\n(Device offline hai — full cloud Gemini reasoning internet reconnect hone par automatically resume hogi.)"
        }

        // 4. Transparent offline mode response with actionable local capabilities
        return if (language == "Hindi") {
            """ऑफ़लाइन असिस्टेंट सक्रिय है।
मैं बिना इंटरनेट के ये कार्य तुरंत कर सकता हूँ:
• स्थानीय गणित और यूनिट गणना (जैसे `245 * 18 + 120`)
• सेव की गई पर्सनल मेमोरी और पिछली चैट खोजना
• लोकल फ़ोटो एडिटिंग, वीडियो ट्रिमिंग/एक्सपोर्ट और PDF/Word/Excel दस्तावेज़ बनाना
• अलार्म, टाइमर, वॉल्यूम, ऐप लॉन्च और डिवाइस कंट्रोल

नोट: गहन कोडिंग, लाइव वेब रिसर्च और AI जनरेटिव फ़ोटो एडिटिंग के लिए इंटरनेट कनेक्शन आवश्यक है।"""
        } else {
            """Offline On-Device Engine active.
Internet bina main yeh real local tasks abhi execute kar sakta hoon:
• Local math & quick calculations (try: `1250 * 18 / 100`)
• Search your local Personal Memory & saved chat history
• Offline Photo Studio (filters, crop, passport photo, enhance) & Video Studio (Media3 trim/speed/export)
• Offline Document Studio (PDF, Wedding Card, Invoice, Word/Excel/PPTX export)
• Local Device Control (open apps, alarm, timer, volume, media)

Note: Full cloud-level reasoning, live web research, and generative AI image editing require an internet connection (or switch back to Gemini once online)."""
        }
    }

    private fun extractMathExpression(input: String): String? {
        val cleaned = input
            .replace("×", "*")
            .replace("÷", "/")
            .replace(Regex("(?i)(calculate|what is|kitna hota hai|kitna hoga|solve|equals|=)"), " ")
            .trim()
        val match = Regex("[0-9]+(\\.[0-9]+)?(\\s*[+\\-*/^%]\\s*\\(?[0-9]+(\\.[0-9]+)?\\)?)+").find(cleaned)
        return match?.value?.trim()
    }

    fun evaluateMath(expr: String): Double? {
        return try {
            val clean = expr.replace(" ", "")
            object {
                var pos = -1
                var ch = 0

                fun nextChar() {
                    ch = if (++pos < clean.length) clean[pos].code else -1
                }

                fun eat(charToEat: Int): Boolean {
                    while (ch == ' '.code) nextChar()
                    if (ch == charToEat) {
                        nextChar()
                        return true
                    }
                    return false
                }

                fun parse(): Double {
                    nextChar()
                    val x = parseExpression()
                    if (pos < clean.length) throw IllegalArgumentException("Unexpected char")
                    return x
                }

                fun parseExpression(): Double {
                    var x = parseTerm()
                    while (true) {
                        x = when {
                            eat('+'.code) -> x + parseTerm()
                            eat('-'.code) -> x - parseTerm()
                            else -> return x
                        }
                    }
                }

                fun parseTerm(): Double {
                    var x = parseFactor()
                    while (true) {
                        x = when {
                            eat('*'.code) -> x * parseFactor()
                            eat('/'.code) -> x / parseFactor()
                            eat('%'.code) -> x % parseFactor()
                            else -> return x
                        }
                    }
                }

                fun parseFactor(): Double {
                    if (eat('+'.code)) return parseFactor()
                    if (eat('-'.code)) return -parseFactor()
                    var x: Double
                    val startPos = pos
                    if (eat('('.code)) {
                        x = parseExpression()
                        if (!eat(')'.code)) throw IllegalArgumentException("Missing ')'")
                    } else if ((ch in '0'.code..'9'.code) || ch == '.'.code) {
                        while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
                        x = clean.substring(startPos, pos).toDouble()
                    } else {
                        throw IllegalArgumentException("Unexpected char")
                    }
                    if (eat('^'.code)) x = x.pow(parseFactor())
                    return x
                }
            }.parse()
        } catch (_: Exception) {
            null
        }
    }
}
