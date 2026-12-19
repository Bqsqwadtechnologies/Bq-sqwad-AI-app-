package com.bqsqwad.ai.seasonal

import com.bqsqwad.ai.R

/** App-specific look for the seasonal decorations and greetings. */
object SeasonalConfig {
    const val APP_NAME = "BQ Sqwad AI"
    val SMALL_ICON: Int = R.drawable.bq_notification_mark
    val ACCENT_ARGB: Int = 0xFFD32F2F.toInt()
    val CHRISTMAS_PARTICLES: List<ParticleKind> = listOf(ParticleKind.SNOW, ParticleKind.STAR)
    const val PARTICLE_COUNT = 34
}
