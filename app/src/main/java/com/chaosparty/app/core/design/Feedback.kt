package com.chaosparty.app.core.design

import androidx.compose.runtime.staticCompositionLocalOf
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx

/** Sound + haptics, respecting the user's toggles. Provided once by MainActivity. */
interface Feedback {
    fun sfx(sfx: Sfx)
    fun haptic(kind: HapticKind)
    fun click() { sfx(Sfx.CLICK); haptic(HapticKind.TAP) }
}

object NoFeedback : Feedback {
    override fun sfx(sfx: Sfx) {}
    override fun haptic(kind: HapticKind) {}
}

val LocalFeedback = staticCompositionLocalOf<Feedback> { NoFeedback }
