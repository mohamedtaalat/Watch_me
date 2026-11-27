package com.example.watchme.agent.llm

import com.example.watchme.api.RetrofitClient
import com.example.watchme.data.AiConfigRepository
import com.example.watchme.data.LlmProviderType
import okhttp3.OkHttpClient

/**
 * Resolves the active [LlmService] implementation from runtime configuration.
 * Allows seamless provider swapping (Backend Proxy, Gemini, OpenAI-compatible) without modifying the agent.
 */
class LlmServiceFactory(
    private val aiConfigRepository: AiConfigRepository,
    private val httpClient: OkHttpClient = RetrofitClient.llmOkHttpClient
) {
    fun create(): LlmService? {
        val cfg = aiConfigRepository.currentConfig()
        if (!cfg.isLlmConfigured) return null

        return when (cfg.providerType) {
            LlmProviderType.BACKEND_PROXY -> BackendProxyLlmClient(
                proxyBaseUrl = cfg.proxyBaseUrl,
                model = cfg.modelName,
                httpClient = httpClient
            )
            LlmProviderType.GEMINI_DIRECT -> GeminiLlmClient(
                apiKey = cfg.directApiKey,
                model = cfg.modelName,
                httpClient = httpClient
            )
            LlmProviderType.OPENAI_COMPATIBLE -> OpenAiCompatibleLlmClient(
                baseUrl = cfg.openAiBaseUrl,
                apiKey = cfg.directApiKey,
                model = cfg.modelName,
                httpClient = httpClient
            )
        }
    }
}
