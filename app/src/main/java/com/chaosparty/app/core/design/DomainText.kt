package com.chaosparty.app.core.design

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.chaosparty.app.R
import com.chaosparty.app.domain.engine.games.FingerMode
import com.chaosparty.app.domain.model.Difficulty
import com.chaosparty.app.domain.model.GameId
import com.chaosparty.app.domain.model.GameInfo
import com.chaosparty.app.domain.model.GameMode
import com.chaosparty.app.domain.model.PartyType
import com.chaosparty.app.domain.model.QuestionPack
import com.chaosparty.app.domain.model.VotingMode
import com.chaosparty.app.domain.rules.AchievementDef
import com.chaosparty.app.domain.rules.Achievements
import com.chaosparty.app.domain.rules.ContentModerator
import com.chaosparty.app.domain.rules.FunAward
import com.chaosparty.app.domain.rules.PlayerRules

/*
 * Localized labels for domain objects. The domain layer stays Android-free (and unit-tested in English);
 * the UI calls these helpers instead of reading English .label / .name / .description / .title fields.
 * Strings live in res/values/strings_domain.xml. Explicit `when` mappings — no getIdentifier.
 */

// ---------------------------------------------------------------- party setup enums

@StringRes fun PartyType.labelRes(): Int = when (this) {
    PartyType.FRIENDS -> R.string.party_type_friends
    PartyType.COUPLES -> R.string.party_type_couples
    PartyType.FAMILY -> R.string.party_type_family
    PartyType.COLLEGE -> R.string.party_type_college
    PartyType.OFFICE -> R.string.party_type_office
    PartyType.CUSTOM -> R.string.party_type_custom
}

@Composable fun PartyType.localLabel(): String = stringResource(labelRes())

@StringRes fun GameMode.labelRes(): Int = when (this) {
    GameMode.RANDOM -> R.string.mode_random
    GameMode.CHOOSE -> R.string.mode_choose
    GameMode.MARATHON -> R.string.mode_marathon
}

@StringRes fun GameMode.descriptionRes(): Int = when (this) {
    GameMode.RANDOM -> R.string.mode_random_desc
    GameMode.CHOOSE -> R.string.mode_choose_desc
    GameMode.MARATHON -> R.string.mode_marathon_desc
}

@Composable fun GameMode.localLabel(): String = stringResource(labelRes())
@Composable fun GameMode.localDescription(): String = stringResource(descriptionRes())

@StringRes fun Difficulty.labelRes(): Int = when (this) {
    Difficulty.EASY -> R.string.diff_easy
    Difficulty.MEDIUM -> R.string.diff_medium
    Difficulty.HARD -> R.string.diff_hard
}

@Composable fun Difficulty.localLabel(): String = stringResource(labelRes())

@StringRes fun VotingMode.labelRes(): Int = when (this) {
    VotingMode.PASS_PHONE -> R.string.vote_mode_pass_phone
    VotingMode.GROUP -> R.string.vote_mode_group
}

@StringRes fun VotingMode.descriptionRes(): Int = when (this) {
    VotingMode.PASS_PHONE -> R.string.vote_mode_pass_phone_desc
    VotingMode.GROUP -> R.string.vote_mode_group_desc
}

@Composable fun VotingMode.localLabel(): String = stringResource(labelRes())
@Composable fun VotingMode.localDescription(): String = stringResource(descriptionRes())

// ---------------------------------------------------------------- question packs

@StringRes fun packNameRes(id: String): Int? = when (id) {
    "friendship" -> R.string.pack_friendship
    "funny" -> R.string.pack_funny
    "crazy" -> R.string.pack_crazy
    "couples" -> R.string.pack_couples
    "family" -> R.string.pack_family
    "college" -> R.string.pack_college
    "office" -> R.string.pack_office
    "ultimate" -> R.string.pack_ultimate
    "custom" -> R.string.pack_custom
    "cricket" -> R.string.pack_cricket
    "bollywood" -> R.string.pack_bollywood
    "desi_food" -> R.string.pack_desi_food
    "school" -> R.string.pack_school
    "wedding" -> R.string.pack_wedding
    "road_trip" -> R.string.pack_road_trip
    "festivals" -> R.string.pack_festivals
    else -> null
}

/** Localized pack name; unknown packs fall back to their English [QuestionPack.name]. */
@Composable fun QuestionPack.localName(): String = packNameRes(id)?.let { stringResource(it) } ?: name

fun QuestionPack.localName(context: Context): String = packNameRes(id)?.let { context.getString(it) } ?: name

// ---------------------------------------------------------------- achievements

@StringRes fun achievementTitleRes(id: String): Int? = when (id) {
    "first_party" -> R.string.ach_first_party_title
    "first_victory" -> R.string.ach_first_victory_title
    "chaos_starter" -> R.string.ach_chaos_starter_title
    "truth_master" -> R.string.ach_truth_master_title
    "dare_champion" -> R.string.ach_dare_champion_title
    "speed_demon" -> R.string.ach_speed_demon_title
    "question_master" -> R.string.ach_question_master_title
    "party_legend" -> R.string.ach_party_legend_title
    "games_100" -> R.string.ach_games_100_title
    "ultimate_champion" -> R.string.ach_ultimate_champion_title
    else -> null
}

@StringRes fun achievementDescriptionRes(id: String): Int? = when (id) {
    "first_party" -> R.string.ach_first_party_desc
    "first_victory" -> R.string.ach_first_victory_desc
    "chaos_starter" -> R.string.ach_chaos_starter_desc
    "truth_master" -> R.string.ach_truth_master_desc
    "dare_champion" -> R.string.ach_dare_champion_desc
    "speed_demon" -> R.string.ach_speed_demon_desc
    "question_master" -> R.string.ach_question_master_desc
    "party_legend" -> R.string.ach_party_legend_desc
    "games_100" -> R.string.ach_games_100_desc
    "ultimate_champion" -> R.string.ach_ultimate_champion_desc
    else -> null
}

/** Localized achievement title for rows that only carry an id. Unknown ids fall back to the English title, then the id. */
@Composable fun achievementTitle(id: String): String =
    achievementTitleRes(id)?.let { stringResource(it) } ?: Achievements.byId(id)?.title ?: id

@Composable fun achievementDescription(id: String): String =
    achievementDescriptionRes(id)?.let { stringResource(it) } ?: Achievements.byId(id)?.description.orEmpty()

fun achievementTitle(context: Context, id: String): String =
    achievementTitleRes(id)?.let { context.getString(it) } ?: Achievements.byId(id)?.title ?: id

fun achievementDescription(context: Context, id: String): String =
    achievementDescriptionRes(id)?.let { context.getString(it) } ?: Achievements.byId(id)?.description.orEmpty()

@Composable fun AchievementDef.localTitle(): String = achievementTitleRes(id)?.let { stringResource(it) } ?: title
@Composable fun AchievementDef.localDescription(): String = achievementDescriptionRes(id)?.let { stringResource(it) } ?: description

// ---------------------------------------------------------------- fun awards

@StringRes private fun awardTitleRes(kind: String): Int? = when (kind) {
    FunAward.KIND_FAMOUS -> R.string.award_famous_title
    FunAward.KIND_DRAMA -> R.string.award_drama_title
    FunAward.KIND_TRUTH -> R.string.award_truth_title
    FunAward.KIND_FASTEST -> R.string.award_fastest_title
    FunAward.KIND_DETECTIVE -> R.string.award_detective_title
    FunAward.KIND_HIVE_MIND -> R.string.award_hive_mind_title
    else -> null
}

@PluralsRes private fun awardDetailPlural(kind: String): Int? = when (kind) {
    FunAward.KIND_FAMOUS -> R.plurals.award_famous_detail
    FunAward.KIND_DRAMA -> R.plurals.award_drama_detail
    FunAward.KIND_TRUTH -> R.plurals.award_truth_detail
    FunAward.KIND_DETECTIVE -> R.plurals.award_detective_detail
    FunAward.KIND_HIVE_MIND -> R.plurals.award_hive_mind_detail
    else -> null
}

@Composable fun FunAward.localTitle(): String = awardTitleRes(kind)?.let { stringResource(it) } ?: title

@Composable fun FunAward.localDetail(): String {
    if (kind == FunAward.KIND_FASTEST) return stringResource(R.string.award_fastest_detail, count)
    val plural = awardDetailPlural(kind) ?: return detail
    val n = count.toInt()
    return pluralStringResource(plural, n, n)
}

/** For share cards and other non-composable code. */
fun FunAward.localTitle(context: Context): String = awardTitleRes(kind)?.let { context.getString(it) } ?: title

fun FunAward.localDetail(context: Context): String {
    if (kind == FunAward.KIND_FASTEST) return context.getString(R.string.award_fastest_detail, count)
    val plural = awardDetailPlural(kind) ?: return detail
    val n = count.toInt()
    return context.resources.getQuantityString(plural, n, n)
}

// ---------------------------------------------------------------- prompt categories

/**
 * Prompt category ids from assets/content/\*.json (plus "custom" for user-written prompts). Lookup is
 * case-insensitive, so the capitalised home-screen tags ("Funny", "Icebreakers") work too.
 */
@StringRes fun categoryLabelRes(category: String): Int? = when (category.trim().lowercase()) {
    "acting" -> R.string.cat_name_acting
    "animals" -> R.string.cat_name_animals
    "bollywood" -> R.string.cat_name_bollywood
    "challenge" -> R.string.cat_name_challenge
    "college" -> R.string.cat_name_college
    "couples" -> R.string.cat_name_couples
    "crazy" -> R.string.cat_name_crazy
    "cricket" -> R.string.cat_name_cricket
    "custom" -> R.string.cat_name_custom
    "dancing" -> R.string.cat_name_dancing
    "deep" -> R.string.cat_name_deep
    "desi_food" -> R.string.cat_name_desi_food
    "embarrassing" -> R.string.cat_name_embarrassing
    "entertainment" -> R.string.cat_name_entertainment
    "family" -> R.string.cat_name_family
    "festivals" -> R.string.cat_name_festivals
    "food" -> R.string.cat_name_food
    "friendship" -> R.string.cat_name_friendship
    "funny" -> R.string.cat_name_funny
    "geography" -> R.string.cat_name_geography
    "habits" -> R.string.cat_name_habits
    "history" -> R.string.cat_name_history
    "hobbies" -> R.string.cat_name_hobbies
    "icebreakers" -> R.string.cat_name_icebreakers
    "india" -> R.string.cat_name_india
    "inventions" -> R.string.cat_name_inventions
    "lifestyle" -> R.string.cat_name_lifestyle
    "office" -> R.string.cat_name_office
    "personal" -> R.string.cat_name_personal
    "personality" -> R.string.cat_name_personality
    "preferences" -> R.string.cat_name_preferences
    "quirks" -> R.string.cat_name_quirks
    "random" -> R.string.cat_name_random
    "relationship" -> R.string.cat_name_relationship
    "road_trip" -> R.string.cat_name_road_trip
    "school" -> R.string.cat_name_school
    "science" -> R.string.cat_name_science
    "singing" -> R.string.cat_name_singing
    "social" -> R.string.cat_name_social
    "space" -> R.string.cat_name_space
    "sports" -> R.string.cat_name_sports
    "superpowers" -> R.string.cat_name_superpowers
    "tamil_nadu" -> R.string.cat_name_tamil_nadu
    "travel" -> R.string.cat_name_travel
    "wedding" -> R.string.cat_name_wedding
    "words" -> R.string.cat_name_words
    "work" -> R.string.cat_name_work
    else -> null
}

private fun fallbackCategory(category: String): String =
    category.trim().replace('_', ' ').replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

/** Localized category label; unknown ids fall back to the capitalised id. */
@Composable fun categoryLabel(category: String): String =
    categoryLabelRes(category)?.let { stringResource(it) } ?: fallbackCategory(category)

fun categoryLabel(context: Context, category: String): String =
    categoryLabelRes(category)?.let { context.getString(it) } ?: fallbackCategory(category)

// ---------------------------------------------------------------- games

@StringRes fun GameId.descriptionRes(): Int = when (this) {
    GameId.MOST_LIKELY -> R.string.game_desc_most_likely
    GameId.TRUTH_OR_DARE -> R.string.game_desc_truth_or_dare
    GameId.GUESS_PERSON -> R.string.game_desc_guess_person
    GameId.FASTEST_FINGER -> R.string.game_desc_fastest_finger
    GameId.WOULD_YOU_RATHER -> R.string.game_desc_would_you_rather
    GameId.BLUFF_TRIVIA -> R.string.game_desc_bluff_trivia
}

@Composable fun GameInfo.localDescription(): String = stringResource(id.descriptionRes())

// ---------------------------------------------------------------- Fastest Finger

@StringRes fun FingerMode.labelRes(): Int = when (this) {
    FingerMode.REACTION -> R.string.ff_reaction
    FingerMode.TAP_RACE -> R.string.ff_tap_race
    FingerMode.NUMBER -> R.string.ff_number
    FingerMode.COLOR -> R.string.ff_color
    FingerMode.MEMORY -> R.string.ff_memory
}

@StringRes fun FingerMode.instructionsRes(): Int = when (this) {
    FingerMode.REACTION -> R.string.ff_reaction_instructions
    FingerMode.TAP_RACE -> R.string.ff_tap_race_instructions
    FingerMode.NUMBER -> R.string.ff_number_instructions
    FingerMode.COLOR -> R.string.ff_color_instructions
    FingerMode.MEMORY -> R.string.ff_memory_instructions
}

@Composable fun FingerMode.localLabel(): String = stringResource(labelRes())
@Composable fun FingerMode.localInstructions(): String = stringResource(instructionsRes())

// ---------------------------------------------------------------- moderation & player names

fun ContentModerator.Result.Rejected.localReason(context: Context): String = when (kind) {
    ContentModerator.Kind.TOO_SHORT -> context.resources.getQuantityString(
        R.plurals.mod_too_short, ContentModerator.MIN_LENGTH, ContentModerator.MIN_LENGTH)
    ContentModerator.Kind.TOO_LONG -> context.resources.getQuantityString(
        R.plurals.mod_too_long, ContentModerator.MAX_LENGTH, ContentModerator.MAX_LENGTH)
    ContentModerator.Kind.NO_LETTERS -> context.getString(R.string.mod_no_letters)
    ContentModerator.Kind.BLOCKED_WORD -> word?.let { context.getString(R.string.mod_blocked_word, it) } ?: reason
}

@Composable fun ContentModerator.Result.Rejected.localReason(): String {
    LocalConfiguration.current // recompose on locale change
    return localReason(LocalContext.current)
}

/**
 * Localizes an English moderation reason when only the String survived (e.g. a repository result that
 * copied [ContentModerator.Result.Rejected.reason]). Unrecognised text is returned unchanged.
 */
fun localModerationReason(context: Context, englishReason: String): String {
    val probe = when {
        englishReason == ContentModerator.check("").let { (it as ContentModerator.Result.Rejected).reason } ->
            ContentModerator.Result.Rejected(englishReason, ContentModerator.Kind.TOO_SHORT)
        englishReason == ContentModerator.check("a".repeat(ContentModerator.MAX_LENGTH + 1)).let { (it as ContentModerator.Result.Rejected).reason } ->
            ContentModerator.Result.Rejected(englishReason, ContentModerator.Kind.TOO_LONG)
        englishReason == ContentModerator.check("!!!!").let { (it as ContentModerator.Result.Rejected).reason } ->
            ContentModerator.Result.Rejected(englishReason, ContentModerator.Kind.NO_LETTERS)
        else -> Regex("\"(.+)\"").find(englishReason)?.groupValues?.get(1)
            ?.let { ContentModerator.Result.Rejected(englishReason, ContentModerator.Kind.BLOCKED_WORD, it) }
    }
    return probe?.localReason(context) ?: englishReason
}

@Composable fun localModerationReason(englishReason: String): String {
    LocalConfiguration.current
    return localModerationReason(LocalContext.current, englishReason)
}

fun PlayerRules.NameError.localMessage(context: Context): String = when (this) {
    PlayerRules.NameError.EMPTY -> context.getString(R.string.domain_name_empty)
    PlayerRules.NameError.TOO_LONG -> context.resources.getQuantityString(
        R.plurals.domain_name_too_long, PlayerRules.MAX_NAME, PlayerRules.MAX_NAME)
    PlayerRules.NameError.DUPLICATE -> context.getString(R.string.domain_name_duplicate)
}

@Composable fun PlayerRules.NameError.localMessage(): String = when (this) {
    PlayerRules.NameError.EMPTY -> stringResource(R.string.domain_name_empty)
    PlayerRules.NameError.TOO_LONG -> pluralStringResource(R.plurals.domain_name_too_long, PlayerRules.MAX_NAME, PlayerRules.MAX_NAME)
    PlayerRules.NameError.DUPLICATE -> stringResource(R.string.domain_name_duplicate)
}
