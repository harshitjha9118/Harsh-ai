package com.example

import com.example.agent.CommandCategory
import com.example.agent.CommandRouter
import com.example.agent.RoutedCommand
import com.example.studio.DocumentFormatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandRouterTest {

    @Test
    fun passportPhotoCommands_hindiHinglishEnglish_routeToPhotoStudio() {
        val hinglish = CommandRouter.route("Meri passport photo bana do 8 copies sheet")
        assertTrue(hinglish is RoutedCommand.PhotoStudio)
        val p1 = hinglish as RoutedCommand.PhotoStudio
        assertTrue(p1.isPassport)
        assertTrue(p1.sheet8Copy)

        val hindi = CommandRouter.route("पासपोर्ट फोटो बनाओ")
        assertTrue(hindi is RoutedCommand.PhotoStudio)
        assertTrue((hindi as RoutedCommand.PhotoStudio).isPassport)

        val edit = CommandRouter.route("Photo ka background remove kar do")
        assertTrue(edit is RoutedCommand.PhotoStudio)
        assertFalse((edit as RoutedCommand.PhotoStudio).isPassport)
    }

    @Test
    fun videoEditingCommands_routeToVideoStudio() {
        val reel = CommandRouter.route("Is video ko 30 second ki cinematic reel bana do")
        assertTrue(reel is RoutedCommand.VideoStudio)

        val hindiSub = CommandRouter.route("वीडियो में स्लो मोशन और सबटाइटल लगा दो")
        assertTrue(hindiSub is RoutedCommand.VideoStudio)
    }

    @Test
    fun documentCommands_routeToCorrectDocumentFormat() {
        val wedding = CommandRouter.route("शादी का कार्ड बनाओ राहुल और प्रिया के लिए")
        assertTrue(wedding is RoutedCommand.DocumentAction)
        assertEquals(DocumentFormatType.WEDDING_CARD, (wedding as RoutedCommand.DocumentAction).format)

        val invoice = CommandRouter.route("Create a GST invoice for Web Design 15000")
        assertTrue(invoice is RoutedCommand.DocumentAction)
        assertEquals(DocumentFormatType.INVOICE, (invoice as RoutedCommand.DocumentAction).format)

        val excel = CommandRouter.route("Create an Excel budget sheet for home expenses")
        assertTrue(excel is RoutedCommand.DocumentAction)
        assertEquals(DocumentFormatType.EXCEL_XLSX, (excel as RoutedCommand.DocumentAction).format)

        val pdf = CommandRouter.route("Export a PDF summary of my notes")
        assertTrue(pdf is RoutedCommand.DocumentAction)
        assertEquals(DocumentFormatType.PDF, (pdf as RoutedCommand.DocumentAction).format)
    }

    @Test
    fun deviceControls_openAppAlarmTimerVolumeWifiBluetooth_routeToAgentTools() {
        val openApp = CommandRouter.route("व्हाट्सएप खोलो")
        assertTrue(openApp is RoutedCommand.DirectAgentWorkflow)
        val openWf = openApp as RoutedCommand.DirectAgentWorkflow
        assertEquals(CommandCategory.OPEN_APP, openWf.category)
        assertEquals("OPEN_APP", openWf.directPlan?.steps?.firstOrNull()?.tool)

        val alarm = CommandRouter.route("Subah 6:30 am ka alarm laga do")
        assertTrue(alarm is RoutedCommand.DirectAgentWorkflow)
        val alarmWf = alarm as RoutedCommand.DirectAgentWorkflow
        assertEquals(CommandCategory.ALARM, alarmWf.category)
        assertTrue(alarmWf.directPlan?.steps?.firstOrNull()?.input?.startsWith("06:30|") == true)

        val timer = CommandRouter.route("5 minute ka timer lagao")
        assertTrue(timer is RoutedCommand.DirectAgentWorkflow)
        val timerWf = timer as RoutedCommand.DirectAgentWorkflow
        assertEquals(CommandCategory.TIMER, timerWf.category)
        assertTrue(timerWf.directPlan?.steps?.firstOrNull()?.input?.startsWith("300|") == true)

        val vol = CommandRouter.route("Awaz kam karo")
        assertTrue(vol is RoutedCommand.DirectAgentWorkflow)
        assertEquals("DOWN", (vol as RoutedCommand.DirectAgentWorkflow).directPlan?.steps?.firstOrNull()?.input)

        val wifi = CommandRouter.route("Wi-Fi settings kholo")
        assertTrue(wifi is RoutedCommand.DirectAgentWorkflow)
        assertEquals("OPEN_WIFI_SETTINGS", (wifi as RoutedCommand.DirectAgentWorkflow).directPlan?.steps?.firstOrNull()?.tool)

        val bt = CommandRouter.route("Bluetooth open karo")
        assertTrue(bt is RoutedCommand.DirectAgentWorkflow)
        assertEquals("OPEN_BLUETOOTH_SETTINGS", (bt as RoutedCommand.DirectAgentWorkflow).directPlan?.steps?.firstOrNull()?.tool)
    }

    @Test
    fun sensitiveActions_callAndSms_alwaysRequireConfirmation() {
        val call = CommandRouter.route("Call Rahul Sharma")
        assertTrue(call is RoutedCommand.DirectAgentWorkflow)
        val callWf = call as RoutedCommand.DirectAgentWorkflow
        assertTrue(callWf.isSensitive)
        assertEquals("MAKE_CALL", callWf.directPlan?.steps?.firstOrNull()?.tool)
        assertTrue(callWf.directPlan?.steps?.firstOrNull()?.requiresConfirmation == true)

        val sms = CommandRouter.route("Send SMS to 9876543210 I am on my way")
        assertTrue(sms is RoutedCommand.DirectAgentWorkflow)
        val smsWf = sms as RoutedCommand.DirectAgentWorkflow
        assertTrue(smsWf.isSensitive)
        assertEquals("COMPOSE_SMS", smsWf.directPlan?.steps?.firstOrNull()?.tool)
        assertTrue(smsWf.directPlan?.steps?.firstOrNull()?.requiresConfirmation == true)
    }

    @Test
    fun multiStepCommand_routesToMultiStepAgentPlanner() {
        val cmd = CommandRouter.route("Set a 5 minute timer and create a GST invoice for App Design 25000")
        assertTrue(cmd is RoutedCommand.DirectAgentWorkflow)
        assertEquals(CommandCategory.MULTI_STEP_AGENT, (cmd as RoutedCommand.DirectAgentWorkflow).category)
    }

    @Test
    fun ordinaryQuestions_stayInChat() {
        assertTrue(CommandRouter.route("What is the standard passport photo size in India?") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("How does video editing work on Android?") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("PDF kya hota hai?") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("Hinglish mein Kotlin Coroutines samjhao") is RoutedCommand.Chat)
        assertNotNull(CommandRouter.route("Explain quantum computing simply"))
    }
}
