package kiwi.ashley.nicole.beatstudio.player

/** Small Moonscraper charts for the tests. */
object TestCharts {
    /** 120 BPM, two stages, four taps. */
    const val BASIC = """[Song]
{
  Name = "Test Song"
  Artist = "Test Artist"
  Offset = 0
  Resolution = 192
}
[SyncTrack]
{
  0 = TS 4
  0 = B 120000
}
[Events]
{
  768 = E "section stage1"
  1536 = E "section stage2"
}
[ExpertSingle]
{
  192 = N 0 0
  384 = N 1 0
  576 = N 2 0
  960 = N 0 0
}
"""

    /**
     * [BASIC] with all five stages (the most a chart can have), so notes after the last stage end
     * stay there in the export and the chart check reports them.
     */
    val FIVE_STAGES = BASIC.replace(
        "  768 = E \"section stage1\"\n  1536 = E \"section stage2\"\n",
        listOf(384, 768, 960, 1152, 1536).mapIndexed { i, tick -> "  $tick = E \"section stage${i + 1}\"\n" }.joinToString(""),
    )
}
