package io.github.stream29.server.ai

import ai.koog.agents.core.agent.AIAgent
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.llms.all.simpleOpenAIExecutor
import java.io.Closeable

/**
 * Thin wrapper that optionally calls Koog for short narrative flavor text.
 * Falls back to null (no extra line) when no API key is provided or Koog fails.
 */
class NarrativeService private constructor(
    private val agent: AIAgent<String, String>?,
    private val executorCloser: AutoCloseable?
) : Closeable {
    suspend fun flavor(prompt: String): String? {
        val current = agent ?: return null
        return runCatching { current.run(prompt).trim() }
            .getOrNull()
            ?.ifBlank { null }
    }

    override fun close() {
        runCatching {
            when (executorCloser) {
                is Closeable -> executorCloser.close()
                else -> executorCloser?.close()
            }
        }
    }

    companion object {
        fun fromEnv(): NarrativeService {
            val apiKey = System.getenv("OPENAI_API_KEY")
            if (apiKey.isNullOrBlank()) return NarrativeService(null, null)
            val executor = simpleOpenAIExecutor(apiKey)
            val agent = AIAgent(
                promptExecutor = executor,
                llmModel = OpenAIModels.Chat.GPT4o,
                systemPrompt = "你是科幻殖民地的旁白，用中文简短描述事件，风格克制，每次一句话。",
                maxIterations = 4
            )
            return NarrativeService(agent, executor)
        }
    }
}
