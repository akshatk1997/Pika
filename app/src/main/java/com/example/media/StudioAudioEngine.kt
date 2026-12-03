package com.example.media

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer

/**
 * Native Android audio-effects engine (session 0) for Studio Hi-Fi Audio mode.
 * Works across all WebView video/audio streams regardless of CORS or site restrictions.
 */
object StudioAudioEngine {
  private var equalizer: Equalizer? = null
  private var bassBoost: BassBoost? = null
  private var loudnessEnhancer: LoudnessEnhancer? = null
  private var isEnabled: Boolean = false

  @Synchronized
  fun setEnabled(enabled: Boolean) {
    if (isEnabled == enabled) return
    isEnabled = enabled
    if (enabled) {
      enableEffects()
    } else {
      releaseEffects()
    }
  }

  private fun enableEffects() {
    releaseEffects()
    try {
      equalizer = Equalizer(0, 0).apply {
        val bands = numberOfBands.toInt()
        val maxLevel = bandLevelRange[1].toInt()
        for (i in 0 until bands) {
          val centerFreqHz = getCenterFreq(i.toShort()) / 1000
          val boost = when {
            centerFreqHz <= 120 -> (maxLevel * 0.30f).toInt()
            centerFreqHz in 1000..4000 -> (maxLevel * 0.20f).toInt()
            centerFreqHz > 4000 -> (maxLevel * 0.35f).toInt()
            else -> 0
          }
          setBandLevel(i.toShort(), boost.coerceIn(0, maxLevel).toShort())
        }
        enabled = true
      }
    } catch (_: Throwable) {
    }

    try {
      bassBoost = BassBoost(0, 0).apply {
        if (strengthSupported) {
          setStrength(420.toShort())
        }
        enabled = true
      }
    } catch (_: Throwable) {
    }

    try {
      loudnessEnhancer = LoudnessEnhancer(0).apply {
        setTargetGain(400)
        enabled = true
      }
    } catch (_: Throwable) {
    }
  }

  private fun releaseEffects() {
    try {
      equalizer?.enabled = false
      equalizer?.release()
    } catch (_: Throwable) {
    }
    equalizer = null

    try {
      bassBoost?.enabled = false
      bassBoost?.release()
    } catch (_: Throwable) {
    }
    bassBoost = null

    try {
      loudnessEnhancer?.enabled = false
      loudnessEnhancer?.release()
    } catch (_: Throwable) {
    }
    loudnessEnhancer = null
  }
}
