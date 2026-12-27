package app.freesheet

import androidx.compose.ui.graphics.Color

/** Whether the phone is in dark mode. Set before each screen is drawn; Android starts the screen again when it changes. */
var dark = false

private fun tone(day: Long, night: Long) = Color(if (dark) night else day)

val Paper get() = tone(0xFFF1F4F3, 0xFF101615)
val Card get() = tone(0xFFFFFFFF, 0xFF1B2422)
val Ink get() = tone(0xFF14191A, 0xFFEDF2F0)
val Soft get() = tone(0xFF38423F, 0xFFC3CDC9)
val Quiet get() = tone(0xFF4C5759, 0xFF9DAAA5)
val Rule get() = tone(0xFFC5CFCB, 0xFF2F3A37)
val Tint get() = tone(0xFFDFE6E3, 0xFF24302C)
val Green get() = tone(0xFF0B6B4F, 0xFF5CC79F)
val OnGreen get() = tone(0xFFFFFFFF, 0xFF0C1F18)
val SwitchOff get() = tone(0xFF6F7D79, 0xFF7C8A86)

/** The same day and night. Yellow panels keep dark print, and what sits on them must not change either. */
val Yellow = Color(0xFFFFD83D)
val Print = Color(0xFF14191A)
val PrintGreen = Color(0xFF0B6B4F)
val PrintOff = Color(0xFF6F7D79)
