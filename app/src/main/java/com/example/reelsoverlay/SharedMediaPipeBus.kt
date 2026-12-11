package com.example.reelsoverlay

import java.util.concurrent.CopyOnWriteArrayList

data class ReelTelemetry(
    val reelIndex: Int = 0,
    val creator: String = "",
    val isAd: Boolean = false,
    val likesCount: Long = 0L,
    val commentsCount: Long = 0L,
    val captionText: String = "",
    val ocrAndUiText: String = "",
    val visibleComments: List<String> = emptyList(),
    val commentsDrawerOpen: Boolean = false,
    val watchSeconds: Double = 0.0,
    val exactDurationSec: Double = 0.0,
    val detectedObjects: Set<String> = emptySet(),
    val personCount: Int = 0,
    val catCount: Int = 0,
    val animalCount: Int = 0,
    val hasSportsBall: Boolean = false,
    val greenRatio: Float = 0f,
    val pinkPurpleRatio: Float = 0f,
    val yamnetLabels: Set<String> = emptySet(),
    val spokenTranscript: String = "",
    val isAiCreatorHeuristic: Boolean = false
)

object SharedMediaPipeBus {
    @Volatile
    var latestObjects: Set<String> = emptySet()

    @Volatile
    var latestPersonCount: Int = 0

    @Volatile
    var latestCatCount: Int = 0

    @Volatile
    var latestAnimalCount: Int = 0

    @Volatile
    var latestHasSportsBall: Boolean = false

    @Volatile
    var latestGreenRatio: Float = 0f

    @Volatile
    var latestPinkPurpleRatio: Float = 0f

    @Volatile
    var latestYamnetLabels: Set<String> = emptySet()

    @Volatile
    var latestTranscript: String = ""

    @Volatile
    var captureActive: Boolean = false

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun notifyUpdated() {
        for (l in listeners) {
            try {
                l()
            } catch (_: Exception) {
            }
        }
    }

    fun resetPerReel() {
        latestTranscript = ""
    }
}
