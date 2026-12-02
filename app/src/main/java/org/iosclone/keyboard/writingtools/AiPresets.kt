package org.iosclone.keyboard.writingtools

/**
 * Ready-made AI services for Writing Tools. All of them speak the OpenAI chat API, so
 * picking one only fills in the server address and a sensible model; the user then
 * pastes a key (cloud) or their computer's address (local).
 */
data class AiPreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val model: String,
    val keyPage: String? = null,
    /** Runs on the user's computer; the address is theirs, on this port. */
    val localPort: Int? = null,
)

object AiPresets {
    val all = listOf(
        AiPreset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini", "https://platform.openai.com/api-keys"),
        AiPreset("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "https://console.groq.com/keys"),
        AiPreset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini", "https://openrouter.ai/keys"),
        AiPreset("mistral", "Mistral", "https://api.mistral.ai/v1", "mistral-small-latest", "https://console.mistral.ai/api-keys"),
        AiPreset("ollama", "Ollama (on your computer)", "", "llama3.2", localPort = 11434),
        AiPreset("lmstudio", "LM Studio (on your computer)", "", "", localPort = 1234),
        AiPreset("other", "Other (OpenAI-compatible)", "", ""),
    )

    fun byId(id: String?): AiPreset = all.firstOrNull { it.id == id } ?: all.last()

    /**
     * Turns what people actually type into a working address: "192.168.1.20" with Ollama
     * becomes "http://192.168.1.20:11434/v1"; "api.example.com/v1" gets https://.
     */
    fun normalizeUrl(input: String, preset: AiPreset): String {
        var u = input.trim().trimEnd('/')
        if (u.isEmpty()) return u
        val local = preset.localPort != null
        if (!u.contains("://")) {
            val host = u.substringBefore('/').substringBefore(':')
            val lan = local || host == "localhost" || host.matches(Regex("""\d{1,3}(\.\d{1,3}){3}"""))
            u = (if (lan) "http://" else "https://") + u
        }
        if (local) {
            val afterScheme = u.substringAfter("://")
            val hostPort = afterScheme.substringBefore('/')
            if (!hostPort.contains(':')) u = u.substringBefore("://") + "://" + hostPort + ":" + preset.localPort +
                afterScheme.removePrefix(hostPort)
            if (!u.substringAfter("://").contains('/')) u += "/v1"
        }
        return u
    }
}
