package com.example.ai

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

data class VoiceOption(
  val name: String,
  val localeTag: String,
)

class AiVoiceManager(context: Context) {

  private var tts: TextToSpeech? = null
  private val _isReady = MutableStateFlow(false)
  val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

  private val _isSpeaking = MutableStateFlow(false)
  val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

  private val _availableVoices = MutableStateFlow<List<VoiceOption>>(emptyList())
  val availableVoices: StateFlow<List<VoiceOption>> = _availableVoices.asStateFlow()

  init {
    runCatching {
      tts =
        TextToSpeech(context.applicationContext) { status ->
          if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.US
            val voices =
              runCatching {
                tts?.voices
                  ?.filter { !it.isNetworkConnectionRequired }
                  ?.take(20)
                  ?.map { VoiceOption(name = it.name, localeTag = it.locale.toLanguageTag()) }
                  .orEmpty()
              }.getOrDefault(emptyList())
            _availableVoices.value = voices
            tts?.setOnUtteranceProgressListener(
              object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                  _isSpeaking.value = true
                }

                override fun onDone(utteranceId: String?) {
                  _isSpeaking.value = false
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                  _isSpeaking.value = false
                }
              },
            )
            _isReady.value = true
          }
        }
    }
  }

  fun speak(
    text: String,
    voiceName: String = "",
    speed: Float = 1.0f,
    volume: Float = 1.0f,
  ) {
    val engine = tts ?: return
    if (!_isReady.value || text.isBlank()) return
    runCatching {
      if (voiceName.isNotBlank()) {
        engine.voices?.firstOrNull { it.name == voiceName }?.let { engine.voice = it }
      }
      engine.setSpeechRate(speed.coerceIn(0.5f, 2.0f))
      val params = Bundle().apply {
        putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0.1f, 1.0f))
      }
      val cleanText = text.replace(Regex("[`*_#]"), " ").take(1200)
      engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, UUID.randomUUID().toString())
      _isSpeaking.value = true
    }
  }

  fun stop() {
    runCatching {
      tts?.stop()
      _isSpeaking.value = false
    }
  }

  fun shutdown() {
    runCatching {
      tts?.stop()
      tts?.shutdown()
      tts = null
      _isSpeaking.value = false
      _isReady.value = false
    }
  }
}
