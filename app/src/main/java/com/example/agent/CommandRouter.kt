package com.example.agent

import com.example.ai.PlannedAgentStep
import com.example.ai.PlannedAgentWorkflow
import com.example.studio.DocumentFormatType

enum class CommandCategory {
    PHOTO_EDIT,
    PASSPORT_PHOTO,
    VIDEO_EDIT,
    DOCUMENT,
    OPEN_APP,
    ALARM,
    TIMER,
    REMINDER,
    VOLUME,
    MEDIA,
    WIFI,
    BLUETOOTH,
    CALL,
    SMS,
    MEMORY,
    NOTIFICATIONS,
    SENSITIVE_ACTION,
    MULTI_STEP_AGENT,
    CHAT
}

sealed interface RoutedCommand {
    data class PhotoStudio(
        val instruction: String,
        val isPassport: Boolean,
        val sheet8Copy: Boolean
    ) : RoutedCommand

    data class VideoStudio(
        val instruction: String
    ) : RoutedCommand

    data class DocumentAction(
        val format: DocumentFormatType,
        val instruction: String,
        val openStudioOnly: Boolean
    ) : RoutedCommand

    data class DirectAgentWorkflow(
        val command: String,
        val category: CommandCategory,
        val isSensitive: Boolean,
        val directPlan: PlannedAgentWorkflow?
    ) : RoutedCommand

    data class Chat(
        val prompt: String
    ) : RoutedCommand
}

/**
 * Deterministic Hindi (Devanagari), Hinglish, and English command router.
 * Ensures actionable commands (photo/passport, video, documents, apps, alarms, timers,
 * reminders, volume, media, Wi-Fi/Bluetooth, calls, SMS, memory) are routed to real
 * Android tools or Studio modules instead of being treated as ordinary chat,
 * while preserving informational questions as Chat.
 */
object CommandRouter {

    private val INFORMATIONAL_PREFIXES = listOf(
        "what is ", "what are ", "what's ", "who is ", "who invented ", "who made ",
        "why is ", "why does ", "why do ", "how does ", "how do ", "how to ",
        "explain ", "define ", "tell me about ", "difference between ", "meaning of ",
        "kya hota hai", "kya hai ", "kaise kaam karta", "kaise hota hai", "samjhao",
        "मतलब क्या", "क्या होता है", "कैसे काम करता", "किसे कहते हैं", "समझाओ"
    )

    private val ACTION_VERBS = listOf(
        "open ", "launch ", "start ", "run ", "set ", "create ", "make ", "generate ",
        "edit ", "remove ", "change ", "crop ", "upscale ", "trim ", "cut ", "export ",
        "call ", "dial ", "ring ", "send ", "message ", "sms ", "remind ", "remember ",
        "play ", "pause ", "stop ", "next ", "previous ", "mute", "unmute", "increase ",
        "decrease ", "raise ", "lower ", "turn on ", "turn off ", "delete ", "pay ",
        "banao", "bana do", "banado", "karo", "kar do", "kardo", "kholo", "khol do",
        "lagao", "laga do", "badhao", "badha do", "kam karo", "ghatao", "bhejo", "bhej do",
        "yaad rakh", "yaad dila", "hatado", "hatao", "hata do", "badlo", "badal do",
        "बनाओ", "बना दो", "करो", "कर दो", "खोलो", "खोल दो", "लगाओ", "लगा दो",
        "बढ़ाओ", "कम करो", "भेजो", "भेज दो", "याद रख", "याद दिला", "हटाओ", "हटा दो",
        "बदलो", "एडिट"
    )

    private val MULTI_STEP_CONNECTORS = listOf(" and ", " aur ", " और ", " then ", " phir ", " फिर ", ", ")

    fun route(rawInput: String): RoutedCommand {
        val command = rawInput.trim()
        if (command.isEmpty()) return RoutedCommand.Chat("")

        val lower = command.lowercase()

        // Guard: keep purely informational questions in Chat unless an imperative action verb is clearly present
        if (isInformationalQuestion(lower)) {
            return RoutedCommand.Chat(command)
        }

        // Sensitive actions (calls, SMS, deletions, payments) ALWAYS route through Agent with confirmation gate
        val hasCall = containsAny(lower, "call ", "dial ", "phone lagao", "call lagao", "कॉल ", "कॉल करो", "फोन लगा")
        val hasSms = containsAny(lower, "send sms", "sms ", "text message", "message bhej", "sms bhej", "मैसेज भेज", "एसएमएस")
        val hasSensitiveDeleteOrPay = containsAny(
            lower, "delete file", "delete all", "remove file", "pay ", "send money", "upi payment", "transfer money",
            "फाइल डिलीट", "पैसे भेज", "पेमेंट कर"
        )

        // Check multi-step commands combining multiple distinct tool domains -> route to full Agent planner
        val matchedDomains = countMatchedToolDomains(lower)
        if (matchedDomains >= 2 && MULTI_STEP_CONNECTORS.any { lower.contains(it) }) {
            val isSensitive = hasCall || hasSms || hasSensitiveDeleteOrPay
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.MULTI_STEP_AGENT,
                isSensitive = isSensitive,
                directPlan = null // Let Gemini/Agent multi-step planner decompose cleanly
            )
        }

        // 1. Passport Photo & Photo Editing -> Photo Studio
        val hasPassport = containsAny(lower, "passport", "पासपोर्ट", "id photo", "35x45", "35×45")
        val hasPhotoEdit = containsAny(
            lower,
            "photo edit", "edit photo", "edit my photo", "photo studio",
            "remove background", "background remove", "bg remove", "change background",
            "background badlo", "background hata", "crop photo", "upscale photo",
            "portrait enhance", "change outfit", "change hairstyle", "photo filter",
            "photo banao", "photo banado", "photo enhance",
            "फोटो एडिट", "फोटो स्टूडियो", "बैकग्राउंड हटा", "बैकग्राउंड बदल", "फोटो बना"
        )
        if (hasPassport) {
            val wantSheet = containsAny(lower, "8", "eight", "sheet", "4x6", "4×6", "copies", "print", "शीट", "कॉपी")
            return RoutedCommand.PhotoStudio(
                instruction = command,
                isPassport = true,
                sheet8Copy = wantSheet
            )
        }
        if (hasPhotoEdit) {
            return RoutedCommand.PhotoStudio(
                instruction = command,
                isPassport = false,
                sheet8Copy = false
            )
        }

        // 2. Video Editing / Reels / Subtitles / Audio Extract -> Video Studio
        val hasVideoEdit = containsAny(
            lower,
            "video edit", "edit video", "video studio", "reel bana", "make reel", "create reel",
            "30 second", "9:16", "slow motion", "slow-mo", "slow mo", "fast forward",
            "trim video", "cut video", "merge video", "cinematic video", "video ko cinematic",
            "hindi subtitle", "english subtitle", "subtitles laga", "add subtitle", "add caption",
            "extract audio", "audio nikal", "video se audio",
            "वीडियो एडिट", "वीडियो स्टूडियो", "रील बना", "स्लो मोशन", "सबटाइटल लगा"
        )
        if (hasVideoEdit) {
            return RoutedCommand.VideoStudio(instruction = command)
        }

        // 3. Documents & Creative Files -> Document Studio / Agent Document Generation
        val docFormat = detectDocumentFormat(lower)
        if (docFormat != null) {
            val openOnly = containsAny(lower, "open document studio", "document studio kholo", "डॉक्यूमेंट स्टूडियो खोलो")
            return RoutedCommand.DocumentAction(
                format = docFormat,
                instruction = command,
                openStudioOnly = openOnly
            )
        }

        // 4. Sensitive Call / SMS / Delete / Payment -> Agent with mandatory confirmation gate
        if (hasCall) {
            val target = extractAfterKeywords(command, listOf("call ", "dial ", "phone lagao ", "call lagao ", "कॉल ", "फोन लगाओ "))
                .ifBlank { command }
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.CALL,
                isSensitive = true,
                directPlan = directPlan(
                    summary = "Place phone call (requires confirmation)",
                    step = PlannedAgentStep("Place Phone Call", "MAKE_CALL", target, requiresConfirmation = true)
                )
            )
        }
        if (hasSms) {
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.SMS,
                isSensitive = true,
                directPlan = directPlan(
                    summary = "Compose SMS message (requires confirmation)",
                    step = PlannedAgentStep("Compose & Send SMS", "COMPOSE_SMS", command, requiresConfirmation = true)
                )
            )
        }
        if (hasSensitiveDeleteOrPay) {
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.SENSITIVE_ACTION,
                isSensitive = true,
                directPlan = null
            )
        }

        // 5. Alarm
        if (containsAny(lower, "alarm", "अलार्म", "baje jaga", "बजे जगा")) {
            val parsed = parseAlarmInput(command)
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.ALARM,
                isSensitive = false,
                directPlan = directPlan(
                    summary = "Set Android Clock alarm",
                    step = PlannedAgentStep("Set Alarm", "SET_ALARM", parsed, requiresConfirmation = false)
                )
            )
        }

        // 6. Timer
        if (containsAny(lower, "timer", "टाइमर", "countdown")) {
            val parsed = parseTimerInput(command)
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.TIMER,
                isSensitive = false,
                directPlan = directPlan(
                    summary = "Set Android Clock countdown timer",
                    step = PlannedAgentStep("Set Countdown Timer", "SET_TIMER", parsed, requiresConfirmation = false)
                )
            )
        }

        // 7. Reminder
        if (containsAny(lower, "reminder", "remind me", "yaad dila", "रिमाइंडर", "याद दिला")) {
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.REMINDER,
                isSensitive = false,
                directPlan = directPlan(
                    summary = "Create Calendar reminder",
                    step = PlannedAgentStep("Create Calendar Reminder", "SET_REMINDER", command, requiresConfirmation = false)
                )
            )
        }

        // 8. Volume control
        if (containsAny(lower, "volume", "awaz", "आवाज", "mute", "unmute", "sound badha", "sound kam")) {
            val action = parseVolumeAction(lower)
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.VOLUME,
                isSensitive = false,
                directPlan = directPlan(
                    summary = "Adjust device media volume ($action)",
                    step = PlannedAgentStep("Adjust Device Volume", "VOLUME_CONTROL", action, requiresConfirmation = false)
                )
            )
        }

        // 9. Media playback control
        if (containsAny(
                lower,
                "play music", "pause music", "stop music", "next song", "previous song", "next track",
                "previous track", "gaana chalao", "gaana band", "agla gaana", "pichla gaana",
                "गाना चलाओ", "गाना बंद", "अगला गाना", "पिछला गाना"
            )
        ) {
            val mediaCmd = when {
                containsAny(lower, "next", "agla", "अगला") -> "NEXT"
                containsAny(lower, "prev", "pichla", "पिछला") -> "PREVIOUS"
                containsAny(lower, "stop", "band", "बंद") -> "STOP"
                else -> "PLAY_PAUSE"
            }
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.MEDIA,
                isSensitive = false,
                directPlan = directPlan(
                    summary = "Control media playback ($mediaCmd)",
                    step = PlannedAgentStep("Control Media Playback", "MEDIA_CONTROL", mediaCmd, requiresConfirmation = false)
                )
            )
        }

        // 10. Wi-Fi & Bluetooth settings
        if (containsAny(lower, "wifi", "wi-fi", "वाईफाई", "internet settings")) {
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.WIFI,
                isSensitive = false,
                directPlan = directPlan(
                    summary = "Open Android Wi-Fi / Internet settings",
                    step = PlannedAgentStep("Open Wi-Fi Controls", "OPEN_WIFI_SETTINGS", command, requiresConfirmation = false)
                )
            )
        }
        if (containsAny(lower, "bluetooth", "ब्लूटूथ")) {
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.BLUETOOTH,
                isSensitive = false,
                directPlan = directPlan(
                    summary = "Open Android Bluetooth settings",
                    step = PlannedAgentStep("Open Bluetooth Settings", "OPEN_BLUETOOTH_SETTINGS", command, requiresConfirmation = false)
                )
            )
        }

        // 11. Open Installed App
        if (containsAny(lower, "open ", "launch ", "start ", "kholo", "khol do", "chalao", "खोलो", "खोल दो", "चलाओ")) {
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.OPEN_APP,
                isSensitive = false,
                directPlan = directPlan(
                    summary = "Launch installed Android app",
                    step = PlannedAgentStep("Launch Installed App", "OPEN_APP", command, requiresConfirmation = false)
                )
            )
        }

        // 12. Personal Memory save
        if (containsAny(lower, "remember that", "remember my", "save memory", "yaad rakhna", "yaad rakh", "याद रखना", "याद रख")) {
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.MEMORY,
                isSensitive = false,
                directPlan = directPlan(
                    summary = "Save note to Personal Memory",
                    step = PlannedAgentStep("Save to Personal Memory", "SAVE_MEMORY", command, requiresConfirmation = false)
                )
            )
        }

        // 13. Read Notifications
        if (containsAny(lower, "read notification", "my notification", "notifications padho", "नोटिफिकेशन पढ़ो")) {
            return RoutedCommand.DirectAgentWorkflow(
                command = command,
                category = CommandCategory.NOTIFICATIONS,
                isSensitive = false,
                directPlan = directPlan(
                    summary = "Read active Android notifications",
                    step = PlannedAgentStep("Read Notifications", "READ_NOTIFICATIONS", command, requiresConfirmation = false)
                )
            )
        }

        return RoutedCommand.Chat(command)
    }

    private fun isInformationalQuestion(lower: String): Boolean {
        val startsInfo = INFORMATIONAL_PREFIXES.any { lower.startsWith(it) || lower.contains(it) }
        if (!startsInfo) return false
        // If it starts with an explicit informational phrase ("what is...", "how does...", "explain...", "kya hota hai"),
        // treat it as chat unless it's clearly asking to open/set/create something right now
        val startsDirectlyWithInfo = listOf(
            "what is ", "what are ", "what's ", "who is ", "who invented ", "who made ",
            "why is ", "why does ", "why do ", "how does ", "how do ", "explain ", "define ",
            "tell me about ", "difference between ", "meaning of "
        ).any { lower.startsWith(it) }
        if (startsDirectlyWithInfo) return true

        val hasDirectImperative = ACTION_VERBS.any { lower.contains(it) }
        return !hasDirectImperative
    }

    private fun detectDocumentFormat(lower: String): DocumentFormatType? {
        val hasCreateIntent = containsAny(
            lower,
            "create", "make", "generate", "draft", "export", "design", "write", "open document studio",
            "banao", "bana do", "banado", "likho", "taiyar", "बनाओ", "बना दो", "लिखो", "डॉक्यूमेंट स्टूडियो"
        )
        return when {
            containsAny(lower, "wedding card", "wedding invite", "wedding invitation", "shaadi card", "shaadi ka card", "vivah", "शादी का कार्ड", "शादी कार्ड", "विवाह") ->
                DocumentFormatType.WEDDING_CARD
            containsAny(lower, "invoice", "gst bill", "receipt", "bill bana", "इनवॉइस", "बिल बना") ->
                DocumentFormatType.INVOICE
            containsAny(lower, "youtube thumbnail", "thumbnail bana", "create thumbnail", "make thumbnail", "थंबनेल") ->
                DocumentFormatType.YOUTUBE_THUMBNAIL
            containsAny(lower, "brand logo", "logo bana", "create logo", "make logo", "design logo", "लोगो बना") ->
                DocumentFormatType.LOGO_PNG
            containsAny(lower, "poster bana", "create poster", "make poster", "design poster", "social post", "पोस्टर बना") ->
                DocumentFormatType.POSTER_PNG
            containsAny(lower, "word doc", "docx", "word file", "resume doc", "letter doc") && hasCreateIntent ->
                DocumentFormatType.WORD_DOCX
            containsAny(lower, "excel", "spreadsheet", "xlsx", "csv sheet", "budget sheet") && hasCreateIntent ->
                DocumentFormatType.EXCEL_XLSX
            containsAny(lower, "powerpoint", "pptx", "ppt ", "presentation", "slides") && hasCreateIntent ->
                DocumentFormatType.PPT_PPTX
            containsAny(lower, "pdf", "पीडीएफ", "document studio", "डॉक्यूमेंट स्टूडियो") && hasCreateIntent ->
                DocumentFormatType.PDF
            else -> null
        }
    }

    private fun countMatchedToolDomains(lower: String): Int {
        var count = 0
        if (containsAny(lower, "alarm", "अलार्म")) count++
        if (containsAny(lower, "timer", "टाइमर")) count++
        if (containsAny(lower, "volume", "awaz", "आवाज", "mute")) count++
        if (containsAny(lower, "open ", "launch ", "kholo", "खोलो")) count++
        if (containsAny(lower, "wedding", "shaadi", "invoice", "pdf", "word", "excel", "ppt", "poster", "logo", "thumbnail")) count++
        if (containsAny(lower, "remember", "yaad rakh", "save memory")) count++
        if (containsAny(lower, "share", "शेयर")) count++
        if (containsAny(lower, "research", "search web", "google")) count++
        if (containsAny(lower, "call ", "sms", "message bhej")) count++
        return count
    }

    private fun parseAlarmInput(command: String): String {
        val lower = command.lowercase()
        val hhmm = Regex("(\\d{1,2})[:.](\\d{2})").find(lower)
        val hourOnly = Regex("(\\d{1,2})\\s*(am|pm|baje|बजे)").find(lower)
        var hour = hhmm?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: hourOnly?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: 7
        val min = hhmm?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
        val isPm = containsAny(lower, "pm", "shaam", "raat", "शाम", "रात")
        val isAm = containsAny(lower, "am", "subah", "morning", "सुबह")
        if (isPm && hour in 1..11) hour += 12
        if (isAm && hour == 12) hour = 0
        val formatted = "%02d:%02d".format(hour.coerceIn(0, 23), min.coerceIn(0, 59))
        return "$formatted|$command"
    }

    private fun parseTimerInput(command: String): String {
        val lower = command.lowercase()
        val num = Regex("(\\d+)").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 60
        val seconds = when {
            containsAny(lower, "hour", "hr", "ghanta", "घंटा") -> num * 3600
            containsAny(lower, "min", "minute", "मिनट") -> num * 60
            else -> num
        }
        return "$seconds|$command"
    }

    private fun parseVolumeAction(lower: String): String {
        val pct = Regex("(\\d{1,3})\\s*%").find(lower)?.groupValues?.getOrNull(1)
        return when {
            pct != null -> pct
            containsAny(lower, "mute", "silent", "band", "बंद", "म्यूट") -> "MUTE"
            containsAny(lower, "max", "full", "100", "फुल") -> "MAX"
            containsAny(lower, "down", "low", "lower", "decrease", "kam", "ghatao", "कम", "घटा") -> "DOWN"
            else -> "UP"
        }
    }

    private fun extractAfterKeywords(text: String, keywords: List<String>): String {
        val lower = text.lowercase()
        for (kw in keywords) {
            val idx = lower.indexOf(kw)
            if (idx >= 0) {
                return text.substring(idx + kw.length).trim()
            }
        }
        return text.trim()
    }

    private fun directPlan(summary: String, step: PlannedAgentStep): PlannedAgentWorkflow =
        PlannedAgentWorkflow(
            intentSummary = summary,
            missingInputQuestion = "",
            steps = listOf(step),
            plannerSource = "Direct Android Command Router",
            isOfflinePlan = false
        )

    private fun containsAny(text: String, vararg needles: String): Boolean =
        needles.any { text.contains(it) }
}
