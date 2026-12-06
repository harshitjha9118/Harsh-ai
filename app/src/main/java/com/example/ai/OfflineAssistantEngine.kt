package com.example.ai

import com.example.data.local.LocalMemoryEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.pow

/**
 * Honest on-device offline assistant engine.
 * Executes basic local AI commands without internet or Firebase:
 * - Hindi/Hinglish/English greetings & guidance
 * - Time, date & day queries
 * - Local math, percentage & GST calculations
 * - Unit conversions (length, weight, temperature, time, data)
 * - Local text utilities (word/char count, bullet summary, case conversion)
 * - Quick Hindi <-> English common phrase translation
 * - Local Personal Memory listing & recall
 */
class OfflineAssistantEngine {

    fun respond(
        prompt: String,
        memories: List<LocalMemoryEntity>,
        language: String
    ): String {
        val trimmed = prompt.trim()
        val lower = trimmed.lowercase(Locale.getDefault())

        // 1. Greetings & assistant identity
        if (isGreeting(lower)) {
            return when (language) {
                "Hindi" -> "नमस्ते! मैं हर्ष AI (ऑफ़लाइन इंजन) हूँ। बिना इंटरनेट के भी आप गणित, यूनिट कन्वर्ज़न, समय/तारीख, पर्सनल मेमोरी, ऐप खोलना, अलार्म/टाइमर और फ़ोटो/वीडियो/PDF स्टूडियो इस्तेमाल कर सकते हैं।"
                "English" -> "Hello! I am Harsh AI running in On-Device Offline Mode. I can handle calculations, GST, unit conversions, time/date, text tools, saved memories, device controls, and offline Photo/Video/Document Studios right now."
                else -> "Namaste! Main Harsh AI (On-Device Offline Engine) hoon. Bina internet ke bhi math/GST, unit conversion, time/date, personal memory, apps/alarm/timer, aur Photo/Video/Document Studios chal sakte hain."
            }
        }

        // 2. Time / Date queries
        if (lower.contains("time") || lower.contains("samay") || lower.contains("baje") ||
            lower.contains("date") || lower.contains("tarikh") || lower.contains("समय") || lower.contains("तारीख") ||
            lower.contains("aaj ka din") || lower.contains("what day")
        ) {
            val formatted = SimpleDateFormat("EEEE, dd MMM yyyy • hh:mm a", Locale.getDefault()).format(Date())
            return if (language == "Hindi") {
                "ऑफ़लाइन मोड: अभी का समय और तारीख है — $formatted।"
            } else {
                "Offline Mode: Abhi ka samay aur date hai — $formatted."
            }
        }

        // 3. Percentage & GST calculations (e.g., "18% of 2500", "gst 18% on 1000")
        evaluatePercentageOrGst(lower)?.let { return it }

        // 4. Unit conversion (e.g., "10 km to miles", "37 c to f", "5 kg to lb")
        evaluateUnitConversion(lower)?.let { return it }

        // 5. Local text utilities (word count, summarize, uppercase/lowercase)
        evaluateTextUtility(trimmed, lower)?.let { return it }

        // 6. Common Hindi <-> English phrase translation
        evaluateQuickTranslation(lower)?.let { return it }

        // 7. Local math expression evaluator
        val mathCandidate = extractMathExpression(trimmed)
        if (mathCandidate != null) {
            val evaluated = evaluateMath(mathCandidate)
            if (evaluated != null) {
                val formatted = formatNumber(evaluated)
                return "Offline Local Calculator:\n`$mathCandidate` = **$formatted**"
            }
        }

        // 8. List all personal memories
        if (lower.contains("show my memor") || lower.contains("list memor") ||
            lower.contains("meri memory") || lower.contains("my memories") || lower.contains("मेरी मेमोरी")
        ) {
            return if (memories.isEmpty()) {
                "Offline Memory Vault: Abhi koi memory saved nahi hai. Personal Memory tab mein ya 'Yaad rakhna ...' bol kar save karein."
            } else {
                val lines = memories.take(8).joinToString("\n") { "• **${it.title}** (${it.category}): ${it.content}" }
                "Offline Personal Memory Vault (${memories.size} saved):\n$lines"
            }
        }

        // 9. Personal memory keyword recall
        val queryTokens = lower.split(Regex("[^a-z0-9\u0900-\u097F]+"))
            .filter { it.length >= 3 }
        val matchedMemories = memories.filter { mem ->
            val haystack = "${mem.title} ${mem.content} ${mem.category}".lowercase(Locale.getDefault())
            queryTokens.any { token -> haystack.contains(token) }
        }.take(4)

        if (matchedMemories.isNotEmpty()) {
            val bullets = matchedMemories.joinToString("\n") { "• **${it.title}** (${it.category}): ${it.content}" }
            return "Offline Personal Memory Recall:\n$bullets\n\n(On-Device Offline Engine — cloud reasoning ke liye online Gemini ya OpenAI-Compatible API Settings mein select karein.)"
        }

        // 10. Transparent offline mode response with actionable local commands
        return when (language) {
            "Hindi" -> """ऑफ़लाइन असिस्टेंट सक्रिय है।
मैं बिना इंटरनेट के ये लोकल कमांड अभी चला सकता हूँ:
• गणित और GST: `245 * 18 + 120`, `18% of 2500`, `18% gst on 1000`
• यूनिट कन्वर्ज़न: `10 km to miles`, `5 kg to lb`, `37 c to f`
• टेक्स्ट टूल्स: `word count: ...`, `summarize: ...`
• पर्सनल मेमोरी: `मेरी मेमोरी दिखाओ` या `याद रखना ...`
• डिवाइस व स्टूडियो: ऐप खोलना, अलार्म/टाइमर, वॉल्यूम, फ़ोटो/पासपोर्ट, वीडियो व PDF/Word/Excel

नोट: क्लाउड LLM चैट और वेब रिसर्च के लिए इंटरनेट के साथ Settings में Gemini या OpenAI-Compatible API चुनें।"""
            "English" -> """On-Device Offline Engine is active.
I can execute these local commands right now without internet:
• Math & GST: `1250 * 18 / 100`, `18% of 2500`, `add 18% gst to 1000`
• Unit Conversion: `10 km to miles`, `5 kg to lb`, `37 c to f`, `2 gb to mb`
• Text Tools: `word count: your text`, `summarize: long paragraph`
• Personal Memory: `show my memories` or `remember my office address is ...`
• Device & Studios: open apps, alarm, timer, volume, Photo/Passport, Video & Document Studios

Note: Open-ended cloud AI generation and live web research require an internet connection with Gemini or an OpenAI-Compatible API configured in Settings."""
            else -> """On-Device Offline Engine active.
Main bina internet ke yeh real local commands abhi execute kar sakta hoon:
• Math & GST: `1250 * 18 / 100`, `18% of 2500`, `add 18% gst to 1000`
• Unit Conversion: `10 km to miles`, `5 kg to lb`, `37 c to f`, `2 gb to mb`
• Text Tools: `word count: your text`, `summarize: long paragraph`
• Personal Memory: `show my memories` or `remember my office address is ...`
• Device & Studios: open apps, alarm, timer, volume, Photo/Passport, Video & Document Studios

Note: Open-ended cloud LLM chat aur live web research require an internet connection with Gemini ya OpenAI-Compatible API configured in Settings."""
        }
    }

    private fun isGreeting(lower: String): Boolean {
        val exact = setOf(
            "hi", "hello", "hey", "namaste", "namaskar", "hii", "hlo",
            "नमस्ते", "हेलो", "हाय", "kaise ho", "how are you", "who are you",
            "tum kaun ho", "aap kaun ho", "what can you do", "help", "madad"
        )
        return lower in exact ||
            lower.startsWith("hi harsh") ||
            lower.startsWith("hello harsh") ||
            lower.startsWith("hey harsh") ||
            lower.startsWith("namaste harsh")
    }

    private fun evaluatePercentageOrGst(lower: String): String? {
        val gstMatch = Regex("(?:add\\s+)?(\\d+(?:\\.\\d+)?)\\s*%?\\s*gst\\s*(?:on|to|for|of)\\s*(\\d+(?:\\.\\d+)?)").find(lower)
            ?: Regex("gst\\s*(\\d+(?:\\.\\d+)?)\\s*%?\\s*(?:on|of|for)\\s*(\\d+(?:\\.\\d+)?)").find(lower)
        if (gstMatch != null) {
            val rate = gstMatch.groupValues[1].toDoubleOrNull() ?: return null
            val base = gstMatch.groupValues[2].toDoubleOrNull() ?: return null
            val gstAmt = base * rate / 100.0
            val total = base + gstAmt
            return "Offline GST Calculator:\nBase Amount: **${formatNumber(base)}**\nGST (${formatNumber(rate)}%): **${formatNumber(gstAmt)}**\nTotal with GST: **${formatNumber(total)}**"
        }

        val pctMatch = Regex("(\\d+(?:\\.\\d+)?)\\s*%\\s*(?:of|ka)\\s*(\\d+(?:\\.\\d+)?)").find(lower)
        if (pctMatch != null) {
            val pct = pctMatch.groupValues[1].toDoubleOrNull() ?: return null
            val value = pctMatch.groupValues[2].toDoubleOrNull() ?: return null
            val ans = value * pct / 100.0
            return "Offline Percentage Calculator:\n`${formatNumber(pct)}% of ${formatNumber(value)}` = **${formatNumber(ans)}**"
        }
        return null
    }

    private fun evaluateUnitConversion(lower: String): String? {
        val match = Regex("(-?\\d+(?:\\.\\d+)?)\\s*(km|kilometer|kilometers|mi|mile|miles|m|meter|meters|ft|feet|foot|cm|inch|inches|kg|kilogram|lb|lbs|pound|pounds|g|gram|grams|c|celsius|f|fahrenheit|hr|hrs|hour|hours|min|mins|minute|minutes|gb|mb|kb)\\s*(?:to|in|into|=)\\s*(km|kilometer|kilometers|mi|mile|miles|m|meter|meters|ft|feet|foot|cm|inch|inches|kg|kilogram|lb|lbs|pound|pounds|g|gram|grams|c|celsius|f|fahrenheit|hr|hrs|hour|hours|min|mins|minute|minutes|gb|mb|kb)").find(lower)
            ?: return null

        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val from = canonicalUnit(match.groupValues[2])
        val to = canonicalUnit(match.groupValues[3])
        if (from == to) return "Offline Unit Converter:\n`${formatNumber(value)} $from` = **${formatNumber(value)} $to**"

        val converted: Double? = when (from to to) {
            "km" to "mi" -> value * 0.621371
            "mi" to "km" -> value / 0.621371
            "km" to "m" -> value * 1000.0
            "m" to "km" -> value / 1000.0
            "m" to "ft" -> value * 3.28084
            "ft" to "m" -> value / 3.28084
            "cm" to "in" -> value / 2.54
            "in" to "cm" -> value * 2.54
            "m" to "cm" -> value * 100.0
            "cm" to "m" -> value / 100.0
            "kg" to "lb" -> value * 2.20462
            "lb" to "kg" -> value / 2.20462
            "kg" to "g" -> value * 1000.0
            "g" to "kg" -> value / 1000.0
            "c" to "f" -> (value * 9.0 / 5.0) + 32.0
            "f" to "c" -> (value - 32.0) * 5.0 / 9.0
            "hr" to "min" -> value * 60.0
            "min" to "hr" -> value / 60.0
            "gb" to "mb" -> value * 1024.0
            "mb" to "gb" -> value / 1024.0
            "mb" to "kb" -> value * 1024.0
            "kb" to "mb" -> value / 1024.0
            else -> null
        }

        return converted?.let {
            "Offline Unit Converter:\n`${formatNumber(value)} $from` = **${formatNumber(it)} $to**"
        }
    }

    private fun canonicalUnit(u: String): String = when (u) {
        "kilometer", "kilometers" -> "km"
        "mile", "miles" -> "mi"
        "meter", "meters" -> "m"
        "feet", "foot" -> "ft"
        "inch", "inches" -> "in"
        "kilogram" -> "kg"
        "lbs", "pound", "pounds" -> "lb"
        "gram", "grams" -> "g"
        "celsius" -> "c"
        "fahrenheit" -> "f"
        "hrs", "hour", "hours" -> "hr"
        "mins", "minute", "minutes" -> "min"
        else -> u
    }

    private fun evaluateTextUtility(original: String, lower: String): String? {
        if (lower.startsWith("word count:") || lower.startsWith("count words:")) {
            val body = original.substringAfter(":").trim()
            val words = if (body.isBlank()) 0 else body.split(Regex("\\s+")).size
            val chars = body.length
            val sentences = body.split(Regex("[.!?।]+")).count { it.isNotBlank() }
            return "Offline Text Stats:\n• Words: **$words**\n• Characters: **$chars**\n• Sentences: **$sentences**"
        }
        if (lower.startsWith("summarize:") || lower.startsWith("summary:")) {
            val body = original.substringAfter(":").trim()
            if (body.isBlank()) return "Offline Summarizer: Provide text after `summarize:` to extract key points locally."
            val sentences = body.split(Regex("(?<=[.!?।])\\s+")).map { it.trim() }.filter { it.isNotBlank() }
            val top = sentences.take(3)
            val bullets = top.joinToString("\n") { "• $it" }
            return "Offline Key-Point Summary (${sentences.size} sentences → ${top.size} highlights):\n$bullets"
        }
        if (lower.startsWith("uppercase:")) {
            val body = original.substringAfter(":").trim()
            return "Offline Uppercase:\n${body.uppercase(Locale.getDefault())}"
        }
        if (lower.startsWith("lowercase:")) {
            val body = original.substringAfter(":").trim()
            return "Offline Lowercase:\n${body.lowercase(Locale.getDefault())}"
        }
        return null
    }

    private fun evaluateQuickTranslation(lower: String): String? {
        if (!lower.contains("translate") && !lower.contains("in hindi") && !lower.contains("hindi mein")) return null
        val dict = mapOf(
            "thank you" to "धन्यवाद (Dhanyavaad)",
            "good morning" to "सुप्रभात (Suprabhat)",
            "good night" to "शुभ रात्रि (Shubh Ratri)",
            "how are you" to "आप कैसे हैं? (Aap kaise hain?)",
            "sorry" to "माफ़ कीजिए (Maaf kijiye)",
            "welcome" to "स्वागत है (Swagat hai)",
            "please" to "कृपया (Kripya)",
            "my name is" to "मेरा नाम ... है (Mera naam ... hai)",
            "water" to "पानी / जल (Paani)",
            "friend" to "दोस्त / मित्र (Dost)"
        )
        val matched = dict.entries.firstOrNull { lower.contains(it.key) } ?: return null
        return "Offline Quick Translation:\n`${matched.key}` → **${matched.value}**"
    }

    private fun formatNumber(value: Double): String {
        return if (value % 1.0 == 0.0) value.toLong().toString()
        else "%.4f".format(Locale.US, value).trimEnd('0').trimEnd('.')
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
