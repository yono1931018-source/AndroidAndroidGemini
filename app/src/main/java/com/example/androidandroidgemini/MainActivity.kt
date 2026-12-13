package com.example.androidandroidgemini

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class ChatNode(
    val id: String,
    val parentId: String?,
    val branchId: String,
    val role: String, // "user" or "model"
    val text: String,
    val isEdited: Boolean = false,
    val isMerged: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class AppSettings(
    val apiKey: String = "",
    val modelPreset: String = "gemini-3.5-flash-lite",
    val systemInstruction: String = "",
    val temperature: Float = 0.3f,
    val maxOutputTokens: Int = 512
)

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("gemini_settings", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val savedModel = prefs.getString("model_preset", null)
        val modelPreset = when (savedModel) {
            null, "gemini-2.5-flash" -> "gemini-3.5-flash-lite"
            else -> savedModel
        }
        return AppSettings(
            apiKey = prefs.getString("api_key", "") ?: "",
            modelPreset = modelPreset,
            systemInstruction = prefs.getString("system_instruction", "") ?: "",
            temperature = prefs.getFloat("temperature", 0.3f),
            maxOutputTokens = prefs.getInt("max_output_tokens", 512)
        )
    }

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString("api_key", settings.apiKey.trim())
            .putString("model_preset", settings.modelPreset)
            .putString("system_instruction", settings.systemInstruction)
            .putFloat("temperature", settings.temperature)
            .putInt("max_output_tokens", settings.maxOutputTokens)
            .apply()
    }
}

class GeminiApiClient {
    // エンドポイントURLは公式REST仕様に合わせて検証してください
    suspend fun generateOnce(
        apiKey: String,
        model: String,
        systemInstruction: String,
        temperature: Float,
        maxOutputTokens: Int,
        prompt: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "APIキーが未設定です" }
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
            }

            val body = JSONObject().apply {
                if (systemInstruction.isNotBlank()) {
                    put(
                        "system_instruction",
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", systemInstruction))
                        )
                    )
                }
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                    )
                )
                put(
                    "generationConfig",
                    JSONObject()
                        .put("temperature", temperature.toDouble())
                        .put("maxOutputTokens", maxOutputTokens)
                )
            }

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body.toString())
                writer.flush()
            }

            val stream = if (connection.responseCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val rawResponse = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            connection.disconnect()

            check(connection.responseCode in 200..299) {
                "HTTP ${connection.responseCode}: $rawResponse"
            }

            val json = JSONObject(rawResponse)
            val candidates = json.optJSONArray("candidates")
            val content = candidates?.optJSONObject(0)?.optJSONObject("content")
            val parts = content?.optJSONArray("parts")
            val text = parts?.optJSONObject(0)?.optString("text")
            text?.takeIf { it.isNotBlank() } ?: rawResponse
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settingsRepo = SettingsRepository(applicationContext)
        val apiClient = GeminiApiClient()

        setContent {
            Step2SettingsAndPingScreen(
                settingsRepo = settingsRepo,
                apiClient = apiClient
            )
        }
    }
}

@Composable
private fun Step2SettingsAndPingScreen(
    settingsRepo: SettingsRepository,
    apiClient: GeminiApiClient
) {
    val initial = remember { settingsRepo.load() }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var modelPreset by remember { mutableStateOf(initial.modelPreset) }
    var systemInstruction by remember { mutableStateOf(initial.systemInstruction) }
    var maxOutputTokens by remember { mutableStateOf(initial.maxOutputTokens.toString()) }
    var testPrompt by remember { mutableStateOf("ping") }
    var statusText by remember { mutableStateOf("未実行") }

    val presets = listOf("gemini-3.5-flash-lite", "gemini-2.5-pro")
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(text = "AndroidAndroidGemini - 設定・疎通確認")

        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text("Gemini API Key") },
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { preset ->
                Button(onClick = { modelPreset = preset }) {
                    Text(if (modelPreset == preset) "[$preset]" else preset)
                }
            }
        }

        OutlinedTextField(
            value = systemInstruction,
            onValueChange = { systemInstruction = it },
            label = { Text("システム指示") },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = maxOutputTokens,
            onValueChange = { maxOutputTokens = it.filter { ch -> ch.isDigit() } },
            label = { Text("maxOutputTokens（低め推奨）") },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = testPrompt,
            onValueChange = { testPrompt = it },
            label = { Text("単発テストプロンプト") },
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val parsedTokens = maxOutputTokens.toIntOrNull()?.coerceIn(1, 8192) ?: 512
                settingsRepo.save(
                    AppSettings(
                        apiKey = apiKey,
                        modelPreset = modelPreset,
                        systemInstruction = systemInstruction,
                        temperature = 0.3f,
                        maxOutputTokens = parsedTokens
                    )
                )
                statusText = "設定を保存しました"
            }) {
                Text("保存")
            }

            Button(onClick = {
                val parsedTokens = maxOutputTokens.toIntOrNull()?.coerceIn(1, 8192) ?: 512
                val current = AppSettings(
                    apiKey = apiKey,
                    modelPreset = modelPreset,
                    systemInstruction = systemInstruction,
                    temperature = 0.3f,
                    maxOutputTokens = parsedTokens
                )
                settingsRepo.save(current)
                statusText = "通信中..."
                scope.launch {
                    val result = apiClient.generateOnce(
                        apiKey = current.apiKey,
                        model = current.modelPreset,
                        systemInstruction = current.systemInstruction,
                        temperature = current.temperature,
                        maxOutputTokens = current.maxOutputTokens,
                        prompt = testPrompt
                    )
                    statusText = result.fold(
                        onSuccess = { "成功: $it" },
                        onFailure = { "失敗: ${it.message}" }
                    )
                }
            }) {
                Text("接続テスト")
            }
        }

        Text(text = statusText)
    }
}
