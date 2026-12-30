# Chaos Party

**One Phone. Unlimited Fun.** Local multiplayer party games for Android: enter names, pick a game, pass the phone.

Kotlin · Jetpack Compose · MVVM + Clean Architecture · Hilt · Room · DataStore · Coroutines/Flow · Navigation Compose (type-safe routes) · Play Billing. Min SDK 26, target SDK 36, compile SDK 37.

## What's inside

| Area | Highlights |
|---|---|
| Games | Who's Most Likely?, Truth or Dare, Guess the Person, Fastest Finger (Reaction, Tap Race, Number, Color, Memory), Would You Rather?, Bluff Trivia |
| Party | 4-step setup (players → type → mode → settings), 3‑2‑1 countdown, Random / Choose / Marathon (3, 5, 10 games) |
| Privacy | Pass-the-phone cover screens with configurable countdown; votes and clues stay hidden until the reveal |
| Scoring | Real-time animated scoreboard, gold/silver/bronze, tie-aware ranking, round-by-round history, Chaos Champion screen with confetti |
| Extras | Spin the Bottle (players seated round the bottle, then a family-safe truth or dare), Tilt Charades (phone on your forehead: nod down for correct, tilt up to pass, or tap; 11 original decks incl. Indian food, festivals, cricket, school days, road trips and weddings, 45/60/90 s rounds, optional **round video recording**), punishment wheel (custom options, 4 themes), achievements, daily challenge, shareable result cards (PNG via share sheet) |
| Content | 1,004 curated prompts in 8 core packs, 745 more in 7 opt-in themed decks (see below), plus 254 general Bluff Trivia questions (`app/src/main/assets/content/*.json`), custom questions with on-device moderation |
| Age tiers | Kids / Teens / Adults (Settings, and per party in setup). Kids by default. Every prompt is tagged and the tier filters every pack and mode |
| Languages | English, Tamil (தமிழ்), Hindi (हिन्दी): UI strings plus translated prompt packs (see below) |
| Monetization | Freemium entitlement (Play Billing one-time product `chaos_party_premium`). No ads. |

### Bluff Trivia

A pass-the-phone bluffing game for 3–8 players on one phone. Each round shows a real trivia question. Everyone privately types a fake answer that sounds true, then all fakes and the real answer are shuffled and everyone privately votes for the one they think is real.

- **Scoring:** picking the truth scores 2; every player your fake fools scores you 1.
- **Fake checks:** a fake that matches the real answer or an accepted alternate is rejected, ignoring case, accents, spacing, punctuation and a leading "the/a/an" ("Shah-Jahan!" = "shahjahan"). Blocked words are rejected too.
- **Duplicates:** identical fakes are merged into one option credited to every author, so a duplicate doesn't give itself away and both authors score when it fools someone. You can't vote for your own answer.
- The first writer rotates each round. One group skip per skip limit, allowed only before anyone has written.
- **Questions:** 254 original, fact-checked questions across 11 categories: Tamil Nadu (55), India (43), and inventions, science, history, sports, geography, animals, space, food and words. They use stable facts only (no "current" records or populations) and are all rated Kids. Engine: `domain/engine/games/BluffTriviaEngine.kt` (`BluffRules` holds the matching and scoring).

### Record and share a round (Tilt Charades)

Turn on **Record this round** before a round (Tilt Charades start screen, or *Record next round* on the results screen). The front camera faces the room while the phone is on the guesser's forehead, so it films the friends acting it out, with sound.

- **The clip explains itself:** the deck, the 3-2-1 countdown, the current word, the timer, the score and the green/orange correct/pass flashes are drawn into every video frame (CameraX `OverlayEffect`, `features/charades/record/ClipOverlay.kt`). The word sits in the lower third so faces stay clear.
- **After the round:** replay it in place, **Save** (Android 10+: Movies/Chaos Party, no storage permission; Android 8–9: the system "Save as" screen), **Share** (system share sheet, `video/mp4`) or **Delete** (asks first).
- **Format:** MP4, H.264 video + AAC audio, 720p (lower if the camera can't), about 2.5 Mbit/s: a 60 s round is roughly 20 MB. Plays on Android, iOS and in messaging apps. Hard limits: 3 minutes / 80 MB.
- **Privacy:** opt-in for one round at a time, so each player decides. Camera and microphone permissions are asked only when someone turns recording on. Clips are written to the app's private cache, excluded from backups and never uploaded. An unsaved clip is deleted when the next round starts or when you leave Tilt Charades. A red **REC** badge shows while recording; tapping it stops and throws the footage away.
- **Never blocks the game:** no front camera, a denied camera permission or a camera error just means no clip (with a short note). A denied microphone records without sound.
- Code: `RoundRecorder` is the per-round state machine (unit-tested with a fake camera), `CameraXClipBackend` the CameraX implementation, `RecordUi.kt` the switch, REC badge and clip panel.

### Themed decks

Party setup → Settings step → **Themed decks**. Pick one or more and the party plays only those prompts in Who's Most Likely, Truth or Dare, Would You Rather and Guess the Person (and Bluff Trivia, for decks that have trivia). Leave it on *Party type mix* to use the party type's packs as before. Themes are opt-in: no party type includes them by default, except Custom.

| Deck | ML | ToD (truth / dare) | WYR | Clues | Trivia | Total | Teen / Adult |
|---|---|---|---|---|---|---|---|
| 🏏 Cricket | 28 | 15 / 15 | 24 | 16 | 16 | 114 | 0 / 0 |
| 🎬 Bollywood | 29 | 16 / 15 | 24 | 16 | – | 100 | 4 / 0 |
| 🍛 Desi Food | 28 | 15 / 15 | 24 | 16 | 16 | 114 | 0 / 0 |
| 🎒 School Days | 29 | 15 / 15 | 24 | 16 | – | 99 | 2 / 0 |
| 💐 Shaadi Season (weddings) | 31 | 16 / 15 | 24 | 16 | – | 102 | 7 / 8 |
| 🚗 Road Trips | 30 | 16 / 15 | 24 | 16 | – | 101 | 2 / 2 |
| 🪔 Festivals | 28 | 16 / 15 | 24 | 16 | 16 | 115 | 1 / 1 |

- Every deck has enough Kids prompts at every difficulty to play each game on its own; `ThemedPacksTest` checks this, the exact counts and the tier tags. Wedding prompts that mention marriage or in-laws are Teens or Adults only.
- The 48 themed trivia questions (cricket, Indian food, festivals) use stable facts only and are all Kids. When a picked deck has too little content for a game (for example Bollywood in Bluff Trivia), the game falls back to the full pool.
- **English only** for now: in Tamil or Hindi, themed decks play in English.

### Age tiers

Every prompt carries `"rating": "kids" | "teen" | "adult"`. A tier shows its own rating and everything below it. An unknown rating counts as adult, so a mistagged prompt can never leak down.

| Tier | Includes | Prompts (ML / ToD / WYR) |
|---|---|---|
| Kids (default) | Family-safe. No dating, romance or morbid themes. The whole Couples pack is Teens and up. | 394 / 484 / 405, all Guess the Person clues, all trivia, all charades decks |
| Teens | Adds crushes, dating and relationship prompts | +26 / +49 / +51 |
| Adults | Adds grown-up life: in-laws, salaries, exes, dating apps. Still passes the same moderation, so no explicit content. | +16 / +21 / +12 |

The tier is a hard filter. When a pool is too small, `ContentRepository.filter` relaxes the pack, difficulty and category filters, but never the tier. Spin the Bottle, the daily challenge (always Kids), Tilt Charades decks and custom questions (tagged with the tier they were written under) follow the tier too. The v1 "Teen-rated prompts" toggle becomes the initial tier (on → Teens), and the v1 `everyone` tag is migrated to `kids`.

`AgeTierRules` lists the wording that needs at least Teens (romance, dating, "how you will die"…) or Adults (in-laws, dating apps, honeymoon, divorce…). `AgeTierTest` fails if any bundled prompt is tagged below the tier its wording needs, if any prompt lacks a tag, or if the filter returns an older tier at any relaxation step.

### Languages

Settings → Language: Phone language (default), English, தமிழ், हिन्दी. The choice is applied with `attachBaseContext` (`core/locale/AppLocale.kt`) and the activity restarts.

| Translated into Tamil and Hindi | Still English |
|---|---|
| Navigation, Settings, the 4-step party setup, play-screen chrome (leave dialog, scores, pause, skips), pass-the-phone cover, game names and taglines, all Bluff Trivia screens, age tiers | Home, Games library, Party, Results, Profile and onboarding (apart from game names), the in-game screens of the other five games, achievements |
| **Prompt packs:** Friendship + Funny packs of Who's Most Likely (76), Would You Rather (68) and Truth or Dare (91): 235 prompts in each language, in spoken style | All other packs, Guess the Person clues, the 254 trivia questions, charades decks |

In Tamil or Hindi, a game plays only translated prompts when there are enough for it (15, or 5 truths + 5 dares). Otherwise it mixes in English so it can still start. Translations live next to the English text in the pack JSON (`ta`, `hi`, and `ta_b`/`hi_b` for option B). `TranslationsTest` checks that every UI string exists in both languages with matching placeholders.

The app works fully offline and needs no account. The only runtime permissions are camera and microphone, asked only when a player turns on *Record this round* in Tilt Charades (camera hardware is optional in the manifest, so phones without one can still install). Tilt Charades reads the gravity sensor, which needs no permission.

## Project layout

```
app/src/main/java/com/chaosparty/app/
  core/        design system (theme, components, effects), audio + haptics, share cards
  data/        Room (entities, DAOs, database), DataStore settings, content seeder, repositories
  domain/      models, game catalog, game engine + 5 game engines, rules (achievements, awards, moderation)
  features/    onboarding, home, games, party (+setup), play (game UIs), results, wheel, profile, settings, shell
  monetization/ BillingManager, EntitlementRepository
  navigation/  routes + NavHost
```

### Game engine

Every game implements `GameEngine` (`initializeGame`, `startGame`, `getCurrentPlayer`, `getCurrentRound`, `submitAnswer`, `calculateScore`, `skipTurn`, `nextRound`, `pauseGame`, `resumeGame`, `endGame`, `resetGame`) through `BaseGameEngine`, which provides:

- a state machine (`IDLE → SETUP → READY → PLAYING / WAITING_FOR_INPUT → REVEAL / ROUND_COMPLETED → GAME_COMPLETED`);
- `awardOnce`, which scores each round/turn exactly once (no double scoring from double taps);
- per-player or group skip limits;
- JSON snapshots, saved to `SavedStateHandle` on every change, so a game survives process death and backgrounding (the game pauses when the app goes to the background).

Rounds are persisted to Room with unique indexes (`playId + roundNumber`, `roundId + playerId`), so retries after a restore can't count twice.

## Setup

1. Open the folder in Android Studio (Narwhal or newer), or use the command line.
2. JDK 17+ is required. Android Studio's bundled JBR works:
   ```bash
   export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
   ```
3. `local.properties` must point at your SDK (`sdk.dir=...`). Android Studio creates it automatically.

### Run

```bash
./gradlew :app:installDebug
```

Debug builds have a **Debug: force Premium** toggle on the Premium screen lets you test gating without a purchase.

### Tests

```bash
./gradlew :app:testDebugUnitTest
```

JVM/Robolectric tests (`./gradlew :app:testDebugUnitTest`). They cover:

- the engines with 2, 3, 10 and 20 players: turn order, tie handling, scoring idempotency, snapshot restore;
- Bluff Trivia: answer matching, duplicate merging, scoring, vote counting, no self-votes, writer rotation, skips;
- age-tier tagging and filtering;
- translations;
- the Room v1→v2 migration;
- achievements, moderation, content packs, bottle landing maths, tilt gestures, charades decks and the Room repository;
- round recording: the recorder state machine with a fake camera (opt-in, permission denied, no mic, cancel, camera errors, clean-up), the clip overlay (including rotated sensor buffers) and the record → replay/share/delete flow; UI screenshots are written to `app/build/screens/`;
- Compose UI flows: pass-the-phone, adding players, finishing a round, the scoreboard.

The migration test reads `app/schemas`, which is added to the debug variant's assets only.

## Release build (APK / AAB)

Add these to `~/.gradle/gradle.properties` (never commit them):

```properties
chaos.release.storeFile=/absolute/path/to/chaos-party.jks
chaos.release.storePassword=...
chaos.release.keyAlias=chaos
chaos.release.keyPassword=...
chaos.privacyPolicyUrl=https://your-site/privacy
chaos.termsUrl=https://your-site/terms
```

Create a keystore once:

```bash
keytool -genkey -v -keystore chaos-party.jks -keyalg RSA -keysize 2048 -validity 10000 -alias chaos
```

Then build:

```bash
./gradlew :app:bundleRelease
```

```bash
./gradlew :app:assembleRelease
```

Outputs: `app/build/outputs/bundle/release/app-release.aab` and `app/build/outputs/apk/release/app-release.apk`. Release builds are minified and resource-shrunk.

### Play Console checklist

- Create the in-app product **`chaos_party_premium`** (one-time, non-consumable).
- Fill in the Data safety form: no personal data is collected or shared (round videos stay on the device unless the player shares them) and the app shows no ads. Camera and microphone are used only for the optional round recording.
- Content rating: party/humor. The age tier defaults to Kids; Teens and Adults are opt-in (Adults is grown-up themes, never explicit).
- Change `applicationId` in `app/build.gradle.kts` before the first upload if you want a different package name; it can't change afterwards.

## Customizing

- **Font:** the app uses the platform sans-serif. To use Plus Jakarta Sans or Poppins, add the TTFs to `app/src/main/res/font/` and set `Brand` in `core/design/Type.kt`.
- **Content:** edit the JSON packs and bump `ContentSeeder.SEED_VERSION`. Every entry must pass `ContentModerator` and carry a `rating` that `AgeTierTest` accepts. Reseeding updates tags and translations of existing rows and retires rows removed from the packs.
- **Database migrations:** bump the version in `ChaosDatabase`, add a `Migration`, and list it in `ALL_MIGRATIONS`. Schemas are exported to `app/schemas/`.
