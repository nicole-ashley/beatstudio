package kiwi.ashley.nicole.beatstudio.core.model

/** Names of the visual effect ids, as used in Moonscraper global events. */
object Effects {
    private val names: List<String> = listOf(
        "LargeDrop", "BlackCirclePump", "WhiteCirclePump", "ThinRingBurst", "ShockwaveDark",
        "ThinRingBurstWider", "RippleMid", "LineBurst", "LeftLineBurst", "RightLineBurst",
        "Absorb", "AbsorbDarkRings", "StrobeLight", "Clap", "ClapDarkRings",
        "CornersFlash", "LeftCornerFlash", "RightCornerFlash", "45Wipe", "PopClaps",
        "RightPopClap", "LeftPopClap", "TikTikBooms", "RightBigPulse", "LeftBigPulse",
        "LeftClap", "RightClap", "MegaDrop", "WipeDown", "WipeUp",
        "LongRippleLeft", "LongRippleRight", "QuickSwitchLeft", "QuickSwitchRight", "ChainReactionLeft",
        "ChainReactionRight", "VerticalWipe", "StrobeLongFade", "LargeTickPump", "LightBeamRightUp",
        "LightBeamLeftUp", "TikTikBoomLeft", "TikTikBoomRight", "DoublePopLeft", "DoublePopRight",
        "MegaAbsorb", "Waterfall", "WaterfallCascade", "ScatterPop", "ScatterPopPulse",
    )

    /** Name for an effect id (1-based), or null if unknown. */
    fun name(id: Int): String? = names.getOrNull(id - 1)

    /** Effect id for a name (case-sensitive, as in Moonscraper), or null if unknown. */
    fun id(name: String): Int? = names.indexOf(name).takeIf { it >= 0 }?.plus(1)
}
