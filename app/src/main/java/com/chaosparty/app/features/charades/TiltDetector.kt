package com.chaosparty.app.features.charades

/**
 * Turns gravity readings into "correct" and "pass" gestures for a phone held on the forehead
 * in landscape, screen facing out. Z is gravity along the screen normal (m/s²):
 * about 0 upright, negative when the screen tips towards the floor (nod down = correct),
 * positive when it tips towards the ceiling (tilt back = pass). The phone must come back
 * to upright before the next gesture counts, so one nod can't score twice.
 */
class TiltDetector(private val trigger: Float = 6.5f, private val neutral: Float = 3.5f) {
    enum class Gesture { CORRECT, PASS }

    private var armed = false

    /** Returns a gesture when one completes, otherwise null. */
    fun onGravity(z: Float): Gesture? {
        if (!armed) {
            if (kotlin.math.abs(z) < neutral) armed = true
            return null
        }
        return when {
            z <= -trigger -> { armed = false; Gesture.CORRECT }
            z >= trigger -> { armed = false; Gesture.PASS }
            else -> null
        }
    }

    fun reset() { armed = false }
}
