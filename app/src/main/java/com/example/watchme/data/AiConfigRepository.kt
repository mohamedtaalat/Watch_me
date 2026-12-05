package com.example.watchme.data

import android.content.Context
import android.content.SharedPreferences
import com.example.watchme.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LlmProviderType(val displayName: String, val defaultModel: String) {
    BACKEND_PROXY("Backend Proxy (Recommended)", "gemini-2.5-flash"),
    GEMINI_DIRECT("Google Gemini (Direct BYOK)", "gemini-2.5-flash"),
    OPENAI_COMPATIBLE("OpenAI-Compatible (Direct BYOK)", "gpt-4o-mini")
}

data class AiRuntimeConfig(
    val providerType: LlmProviderType,
    val proxyBaseUrl: String,
    val modelName: String,
    val openAiBaseUrl: String,
    val directApiKey: String,
    val tmdbApiKey: String
) {
    val isLlmConfigured: Boolean
        get() = when (providerType) {
            LlmProviderType.BACKEND_PROXY -> proxyBaseUrl.isNotBlank()
            LlmProviderType.GEMINI_DIRECT -> directApiKey.isNotBlank()
            LlmProviderType.OPENAI_COMPATIBLE -> directApiKey.isNotBlank() && openAiBaseUrl.isNotBlank()
        }

    val isTmdbDirectConfigured: Boolean
        get() = tmdbApiKey.isNotBlank()

    val isBackendProxyAvailable: Boolean
        get() = proxyBaseUrl.isNotBlank()
}

interface AiConfigSource {
    fun currentConfig(): AiRuntimeConfig
}

/**
 * Stores runtime AI & movie API configuration separately from source code.
 * Private LLM keys are never hardcoded; production setups should use [LlmProviderType.BACKEND_PROXY].
 */
class AiConfigRepository(context: Context) : AiConfigSource {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<AiRuntimeConfig> = _config.asStateFlow()

    override fun currentConfig(): AiRuntimeConfig = _config.value

    fun updateConfig(
        providerType: LlmProviderType,
        proxyBaseUrl: String,
        modelName: String,
        openAiBaseUrl: String,
        directApiKey: String,
        tmdbApiKey: String
    ) {
        prefs.edit()
            .putString(KEY_PROVIDER, providerType.name)
            .putString(KEY_PROXY_URL, proxyBaseUrl.trim().trimEnd('/'))
            .putString(KEY_MODEL_NAME, modelName.trim())
            .putString(KEY_OPENAI_BASE_URL, openAiBaseUrl.trim().trimEnd('/'))
            .putString(KEY_DIRECT_API_KEY, directApiKey.trim())
            .putString(KEY_TMDB_API_KEY, tmdbApiKey.trim())
            .apply()
        _config.value = loadConfig()
    }

    private fun loadConfig(): AiRuntimeConfig {
        val defaultProxy = BuildConfig.AI_PROXY_URL.trim().trimEnd('/')
        val defaultTmdb = BuildConfig.TMDB_API_KEY.trim()

        val storedProviderName = prefs.getString(KEY_PROVIDER, null)
        val storedKey = prefs.getString(KEY_DIRECT_API_KEY, "")?.trim().orEmpty()
        val storedProxy = prefs.getString(KEY_PROXY_URL, null)?.trim()?.trimEnd('/')
        val effectiveProxy = if (!storedProxy.isNullOrBlank()) storedProxy else defaultProxy

        val provider = storedProviderName
            ?.let { runCatching { LlmProviderType.valueOf(it) }.getOrNull() }
            ?: when {
                effectiveProxy.isNotBlank() -> LlmProviderType.BACKEND_PROXY
                storedKey.isNotBlank() -> LlmProviderType.GEMINI_DIRECT
                else -> LlmProviderType.BACKEND_PROXY
            }

        val model = prefs.getString(KEY_MODEL_NAME, null)?.trim()
            ?.takeIf { it.isNotEmpty() } ?: provider.defaultModel

        val openAiUrl = prefs.getString(KEY_OPENAI_BASE_URL, null)?.trim()?.trimEnd('/')
            ?.takeIf { it.isNotEmpty() } ?: DEFAULT_OPENAI_BASE_URL

        val effectiveTmdb = prefs.getString(KEY_TMDB_API_KEY, null)?.trim()
            ?.takeIf { it.isNotEmpty() } ?: defaultTmdb

        return AiRuntimeConfig(
            providerType = provider,
            proxyBaseUrl = effectiveProxy,
            modelName = model,
            openAiBaseUrl = openAiUrl,
            directApiKey = storedKey,
            tmdbApiKey = effectiveTmdb
        )
    }

    private companion object {
        const val PREFS_NAME = "watchme_ai_config"
        const val KEY_PROVIDER = "provider_type"
        const val KEY_PROXY_URL = "proxy_base_url"
        const val KEY_MODEL_NAME = "model_name"
        const val KEY_OPENAI_BASE_URL = "openai_base_url"
        const val KEY_DIRECT_API_KEY = "direct_api_key"
        const val KEY_TMDB_API_KEY = "tmdb_api_key"
        const val DEFAULT_OPENAI_BASE_URL = "https://api.openai.com/v1"
    }
}
