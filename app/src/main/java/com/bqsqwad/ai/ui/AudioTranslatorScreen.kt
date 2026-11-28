package com.bqsqwad.ai.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bqsqwad.ai.core.ChatApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale

data class TranslateLanguage(
    val code: String,
    val label: String,
    val locale: Locale
)

data class TranslatedItem(
    val code: String,
    val label: String,
    val text: String,
    val locale: Locale
)

val AUDIO_TRANSLATE_LANGUAGES = listOf(
    TranslateLanguage("en", "English", Locale.US),
    TranslateLanguage("fr", "French", Locale.FRENCH),
    TranslateLanguage("es", "Spanish", Locale("es")),
    TranslateLanguage("pt", "Portuguese", Locale("pt")),
    TranslateLanguage("de", "German", Locale.GERMAN),
    TranslateLanguage("ar", "Arabic", Locale("ar")),
    TranslateLanguage("zh", "Chinese (Mandarin)", Locale.CHINESE),
    TranslateLanguage("hi", "Hindi", Locale("hi")),
    TranslateLanguage("sw", "Swahili", Locale("sw")),
    TranslateLanguage("yo", "Yoruba", Locale("yo")),
    TranslateLanguage("ig", "Igbo", Locale("ig")),
    TranslateLanguage("ha", "Hausa", Locale("ha"))
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioTranslatorScreen(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chatClient = remember { ChatApiClient() }

    var inputText by remember { mutableStateOf("") }
    var selectedCodes by remember { mutableStateOf(setOf("fr", "es")) }
    var translations by remember { mutableStateOf<List<TranslatedItem>>(emptyList()) }
    var isTranslating by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var speakingCode by remember { mutableStateOf<String?>(null) }
    var ttsReady by remember { mutableStateOf(false) }

    var ttsInstance by remember { mutableStateOf<TextToSpeech?>(null) }

    DisposableEffect(context) {
        var localTts: TextToSpeech? = null
        localTts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
            }
        }
        ttsInstance = localTts
        onDispose {
            localTts.stop()
            localTts.shutdown()
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val recognized = matches?.firstOrNull().orEmpty()
            if (recognized.isNotBlank()) {
                inputText = if (inputText.isBlank()) recognized else "$inputText $recognized"
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Audio Translator",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Transcribe voice audio, translate across 12 languages and listen to speech.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Source Speech & Text",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Speak or enter text to translate...") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 8,
                    shape = RoundedCornerShape(12.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(
                                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                )
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak into translator")
                            }
                            speechLauncher.launch(intent)
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Voice Dictation")
                    }

                    if (inputText.isNotBlank()) {
                        IconButton(onClick = { inputText = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear text")
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Target Languages (Select 1 or more)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AUDIO_TRANSLATE_LANGUAGES.forEach { lang ->
                        val selected = selectedCodes.contains(lang.code)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedCodes = if (selected) {
                                    if (selectedCodes.size > 1) selectedCodes - lang.code else selectedCodes
                                } else {
                                    selectedCodes + lang.code
                                }
                            },
                            label = { Text(lang.label) },
                            colors = FilterChipDefaults.filterChipColors()
                        )
                    }
                }
            }
        }

        Button(
            onClick = {
                val text = inputText.trim()
                if (text.isBlank()) {
                    errorMessage = "Please enter text or dictate speech to translate."
                    return@Button
                }
                if (selectedCodes.isEmpty()) {
                    errorMessage = "Please select at least one target language."
                    return@Button
                }

                errorMessage = null
                isTranslating = true
                scope.launch {
                    try {
                        val targets = AUDIO_TRANSLATE_LANGUAGES.filter { selectedCodes.contains(it.code) }
                        val targetSummary = targets.joinToString(", ") { "${it.code} (${it.label})" }
                        val prompt = """
Translate the following text into the selected languages. Return ONLY a valid JSON object where each key is the two-letter language code and the value is the translated text. Do not include markdown code fences or any other commentary.

Selected target languages: $targetSummary

TEXT TO TRANSLATE:
$text
""".trimIndent()

                        val reply = withContext(Dispatchers.IO) {
                            chatClient.sendMessage(
                                message = prompt,
                                capability = "chat",
                                system = "You are the BQ Sqwad Audio Translator. You translate text accurately while maintaining tone, meaning and cultural nuance. Always return strictly a JSON object with language code keys."
                            )
                        }

                        val replyText = reply.text.trim()
                        val startIndex = replyText.indexOf('{')
                        val endIndex = replyText.lastIndexOf('}')
                        val results = mutableListOf<TranslatedItem>()

                        if (startIndex >= 0 && endIndex > startIndex) {
                            val jsonString = replyText.substring(startIndex, endIndex + 1)
                            val json = JSONObject(jsonString)
                            targets.forEach { lang ->
                                val translated = json.optString(lang.code).trim()
                                if (translated.isNotBlank()) {
                                    results.add(TranslatedItem(lang.code, lang.label, translated, lang.locale))
                                }
                            }
                        } else if (targets.size == 1) {
                            results.add(TranslatedItem(targets[0].code, targets[0].label, replyText, targets[0].locale))
                        }

                        if (results.isEmpty()) {
                            errorMessage = "Translation could not be completed. Please try again."
                        } else {
                            translations = results
                        }
                    } catch (e: Exception) {
                        errorMessage = e.message ?: "An error occurred during translation. Please try again."
                    } finally {
                        isTranslating = false
                    }
                }
            },
            enabled = !isTranslating && inputText.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            if (isTranslating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("Translating...")
            } else {
                Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Translate")
            }
        }

        errorMessage?.let { err ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        if (translations.isNotEmpty()) {
            Text(
                text = "Translations",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            translations.forEach { item ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                IconButton(
                                    onClick = {
                                        if (speakingCode == item.code) {
                                            ttsInstance?.stop()
                                            speakingCode = null
                                        } else {
                                            ttsInstance?.language = item.locale
                                            speakingCode = item.code
                                            ttsInstance?.speak(
                                                item.text,
                                                TextToSpeech.QUEUE_FLUSH,
                                                null,
                                                "audio_translate_${item.code}"
                                            )
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (speakingCode == item.code) Icons.Default.Stop else Icons.Default.VolumeUp,
                                        contentDescription = "Speak translation"
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText(item.label, item.text))
                                        Toast.makeText(context, "${item.label} translation copied", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy translation")
                                }

                                IconButton(
                                    onClick = {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "Translation (${item.label})")
                                            putExtra(Intent.EXTRA_TEXT, item.text)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "Share translation"))
                                    }
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = "Share translation")
                                }
                            }
                        }

                        Text(
                            text = item.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}
