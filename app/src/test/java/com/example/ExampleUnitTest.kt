package com.example

import com.example.ai.OfflineAssistantEngine
import com.example.data.local.AiProviderOption
import com.example.data.local.LocalMemoryEntity
import com.example.data.remote.AgentTaskStatus
import com.example.data.remote.MemoryCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    private val offlineEngine = OfflineAssistantEngine()

    @Test
    fun offlineMathEvaluator_respectsOperatorPrecedence() {
        val result = offlineEngine.evaluateMath("245 * 18 + 120")
        assertEquals(4530.0, result ?: 0.0, 0.0001)
    }

    @Test
    fun offlineAssistant_handlesHinglishCalculationPrompt() {
        val reply = offlineEngine.respond(
            prompt = "1250 * 18 / 100 kitna hota hai",
            memories = emptyList(),
            language = "Hinglish"
        )
        assertTrue("Expected calculated value 225 in reply: $reply", reply.contains("225"))
    }

    @Test
    fun offlineAssistant_recallsMatchingPersonalMemory() {
        val memories = listOf(
            LocalMemoryEntity(
                id = "mem_1",
                title = "Jaipur Wedding Venue",
                content = "Royal Heritage Courtyard Jaipur on 18 December",
                category = MemoryCategory.FACT.name,
                pinned = true
            )
        )
        val reply = offlineEngine.respond(
            prompt = "Jaipur wedding venue kya tha?",
            memories = memories,
            language = "Hinglish"
        )
        assertTrue(reply.contains("Royal Heritage Courtyard Jaipur"))
    }

    @Test
    fun offlineAssistant_doesNotFalselyClaimCloudIntelligence() {
        val reply = offlineEngine.respond(
            prompt = "Write a complex distributed compiler in Rust",
            memories = emptyList(),
            language = "English"
        )
        assertTrue(reply.contains("require an internet connection"))
    }

    @Test
    fun agentTaskStatus_terminalStateProtectionMatchesRules() {
        assertTrue(AgentTaskStatus.COMPLETED.isTerminal)
        assertTrue(AgentTaskStatus.CANCELLED.isTerminal)
        assertFalse(AgentTaskStatus.RUNNING.isTerminal)
        assertFalse(AgentTaskStatus.PAUSED.isTerminal)
        assertFalse(AgentTaskStatus.AWAITING_CONFIRMATION.isTerminal)
    }

    @Test
    fun providerOption_defaultsToGeminiHydrogen() {
        assertEquals(AiProviderOption.GEMINI_HYDROGEN, AiProviderOption.fromId("unknown_id"))
        assertEquals("gemini-4-hydrogen", AiProviderOption.GEMINI_HYDROGEN.modelId)
    }
}
