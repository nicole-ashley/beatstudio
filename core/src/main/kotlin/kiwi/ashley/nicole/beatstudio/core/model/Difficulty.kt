package kiwi.ashley.nicole.beatstudio.core.model

/** Beatstar difficulties with their info.json ids and the converter's default stage tables. */
enum class Difficulty(
    val id: Int,
    val defaultSpeeds: List<Double>,
    val defaultPerfectSizes: List<Double>,
) {
    Extreme(1, listOf(0.6, 0.55, 0.5, 0.5, 0.45), listOf(0.9, 0.8, 0.7, 0.6, 0.6)),
    Hard(3, listOf(0.7, 0.6, 0.55, 0.5, 0.45), listOf(0.9, 0.8, 0.7, 0.6, 0.6)),
    Normal(4, listOf(0.8, 0.7, 0.6, 0.55, 0.5), listOf(1.0, 0.9, 0.8, 0.7, 0.6));

    /** How many streak multiplier levels the game has at this difficulty (one config.json StreakConfig entry each). */
    val multiplierLevels: Int get() = when (this) { Normal -> 3; Hard -> 4; Extreme -> 5 }

    companion object {
        fun fromId(id: Int): Difficulty? = entries.firstOrNull { it.id == id }
    }
}
