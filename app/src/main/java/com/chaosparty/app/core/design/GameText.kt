package com.chaosparty.app.core.design

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.chaosparty.app.R
import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.domain.model.GameId
import com.chaosparty.app.domain.model.GameInfo

@StringRes fun GameId.titleRes(): Int = when (this) {
    GameId.MOST_LIKELY -> R.string.game_most_likely
    GameId.TRUTH_OR_DARE -> R.string.game_truth_or_dare
    GameId.GUESS_PERSON -> R.string.game_guess_person
    GameId.FASTEST_FINGER -> R.string.game_fastest_finger
    GameId.WOULD_YOU_RATHER -> R.string.game_would_you_rather
    GameId.BLUFF_TRIVIA -> R.string.game_bluff_trivia
}

@StringRes fun GameId.taglineRes(): Int = when (this) {
    GameId.MOST_LIKELY -> R.string.game_most_likely_tagline
    GameId.TRUTH_OR_DARE -> R.string.game_truth_or_dare_tagline
    GameId.GUESS_PERSON -> R.string.game_guess_person_tagline
    GameId.FASTEST_FINGER -> R.string.game_fastest_finger_tagline
    GameId.WOULD_YOU_RATHER -> R.string.game_would_you_rather_tagline
    GameId.BLUFF_TRIVIA -> R.string.game_bluff_trivia_tagline
}

/** Localized game name. */
@Composable fun GameInfo.title(): String = stringResource(id.titleRes())
@Composable fun GameInfo.localTagline(): String = stringResource(id.taglineRes())

@Composable fun AgeTier.label(): String = stringResource(
    when (this) { AgeTier.KIDS -> R.string.tier_kids; AgeTier.TEENS -> R.string.tier_teens; AgeTier.ADULTS -> R.string.tier_adults }
)

@Composable fun AgeTier.description(): String = stringResource(
    when (this) { AgeTier.KIDS -> R.string.tier_kids_body; AgeTier.TEENS -> R.string.tier_teens_body; AgeTier.ADULTS -> R.string.tier_adults_body }
)
