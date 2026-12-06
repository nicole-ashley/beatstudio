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
}
