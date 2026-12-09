package com.chaosparty.app

import com.chaosparty.app.domain.engine.Prompt
import com.chaosparty.app.domain.model.Player

object TestData {
    fun players(n: Int) = (1..n).map { Player(it.toLong(), "P$it") }
    fun prompts(n: Int, type: String = "") = (1..n).map { Prompt(it.toLong(), "Question $it", alt = "Alt $it", type = type) }
    fun truthDare(n: Int) = (1..n).map { Prompt(it.toLong(), "Prompt $it", type = if (it % 2 == 0) "dare" else "truth") }
}
