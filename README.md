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
| Online | **Play online with friends far away**: rooms with a 6-letter code, share link and QR code, 2–12 players each on their own phone, every phone in its own language (see below) |
| Extras | Spin the Bottle (players seated round the bottle, then a family-safe truth or dare), Tilt Charades (phone on your forehead: nod down for correct, tilt up to pass, or tap; 11 original decks incl. Indian food, festivals, cricket, school days, road trips and weddings, 45/60/90 s rounds, optional **round video recording**), punishment wheel (custom options, 4 themes), achievements, daily challenge, shareable result cards (PNG via share sheet) |
| Content | 1,004 curated prompts in 8 core packs, 745 more in 7 opt-in themed decks (see below), plus 254 general Bluff Trivia questions (`app/src/main/assets/content/*.json`), custom questions with on-device moderation |
| Age tiers | Kids / Teens / Adults (Settings, and per party in setup). Kids by default. Every prompt is tagged and the tier filters every pack and mode |
| Languages | 12: English, Tamil, Hindi, Telugu, Kannada, Malayalam, Bengali, Marathi, Spanish, Portuguese (Brazil), Indonesian, French. Every screen, prompt pack, trivia question and charades deck (see below). Non-English text is machine-written and needs native review. |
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
- Translated into all 18 languages like every other pack (Indian references are kept on purpose).

### Play online (friends far away)

Home → **Play online**. One player creates a room and shares the 6-letter code (share sheet text with a `chaosparty://join/CODE` link, or a QR code of that link); 2–12 friends join with a nickname and an avatar. Everyone plays on their own phone, usually while on a voice or video call together.

- **Games online:** Who's Most Likely (vote for a player), Would You Rather (A or B), Bluff Trivia (everyone types a fake, then picks the truth) and Truth or Dare (the player in the hot seat picks truth or dare on their phone, everyone sees the prompt and a 60 s timer, and they answer out loud on the call; the host taps Done or Skip). Each round has a deadline; votes stay hidden on the screen until the reveal, which everyone sees together with the scores. The host picks the game, rounds (1–15), audience tier and party type, and moves to the next round.
- **Local only:** Tilt Charades and Spin the Bottle (physical, one phone in the room), Guess the Person (one secret player chooses clues about themselves in person) and Fastest Finger (reaction times on one shared screen; network lag would pick the winner).
- **Languages:** the room stores only prompt ids (`ml-0042`, `tv-0101`…); each phone shows the prompt from its own language pack, so a Tamil and a Spanish player see the same question in their languages. Bluff Trivia fakes are shown as written; the truth is shown in each player's language, and a fake that matches the real answer in the writer's language or English is refused.
- **Safety:** nicknames are 2–16 letters/digits with a block list (English and Indian-language insults, leetspeak folded), also checked by the rules. No free-text chat: only 8 fixed reactions. Prompts follow the room's age tier, and every phone re-checks the tier before showing a prompt. Custom questions are never used online.
- **Reconnects:** polling stops when the app goes to the background; coming back reads the room and sends a heartbeat at once, so the player keeps their seat (same anonymous user, kept on the phone; the room code is remembered for *Rejoin*). If the host is silent for 40 s, the longest-seated present player's phone becomes host; a host who leaves hands over first. Rooms expire 3 hours after the last game started (phones ignore expired rooms and delete them).

**How it works.** No Firebase SDK and no `google-services.json`: the app talks REST to the shared Firebase project `gopinath-apps` (Realtime Database instance `gopinath-apps-default-rtdb`) with its public web API key (`chaos.firebaseApiKey` in `gradle.properties`, exposed as `BuildConfig.FIREBASE_API_KEY`).
- *Auth:* anonymous sign-in through the Identity Toolkit REST API (`accounts:signUp`), ID token refreshed via `securetoken.googleapis.com`; the session is kept in private SharedPreferences (`online/net/AnonAuth.kt`).
- *Transport:* Realtime Database REST (`online/net/Rtdb.kt`). While the app is in the foreground each phone keeps one REST event stream (Server-Sent Events) open on its room and mirrors it locally, so only changes travel; if the stream can't be opened it polls every 5 s for a minute and tries the stream again. Writes are single multi-path `PATCH` updates with `{".sv":"timestamp"}` server times. Leaving the app closes the stream.
- *Room logic:* `online/room/RoomMachine.kt` is a pure state machine (LOBBY → (WRITE →) VOTE → REVEAL → … → FINAL) that every phone runs on the same data; only the host's phone writes phase changes and scores. Before scoring, the host sets `round/closed` (the rules then refuse late votes), reads the room once and scores from that read, so a last-second vote is never lost. Round numbers never restart, so an old game's votes can't count again.
- *Layout of `cp_rooms/{CODE}`:* `meta` (`host`, `game`, `tier`, `packs`, `rounds`, `base`, `created`, `expires`), `seats/0–11` (uid; caps the room at 12), `players/{uid}` (`seat`, `name`, `avatar`, `lang`, `joined`, `seen`), `round` (`n`, `phase`, `prompt`, `alt`, `target`, `deadline`, `closed`, `opts/{option}/{author}`, `order`, `result`), `scores/{uid}`, `last/{uid}`, `votes/{uid}` / `answers/{uid}` (`r`, `c`/`text`, `t`), `reactions/{uid}` (`e`, `t`), `used`, `kicked/{uid}`. Times are server milliseconds.
- *Rules:* `firebase/chaos-party.rules.jsonc` holds only the CHAOS PARTY block (`cp_rooms`) for the shared RTDB rules: members-only reads until `meta/expires`, no listing; joining claims one free seat with your own entry (valid nickname/avatar/language, never after a kick or at the final); one vote/answer per player per round, only your own, in the right phase, before `round/deadline` (`now`), not after the host closed the round, with valid choices (a player, a/b, an option that isn't yours, truth/dare only for the hot seat); only the host writes `meta`, `round`, `scores`, `last`, `used`, `kicked` (round number +0/+1, deadline within 5 minutes); host take-over only after a 30 s silent heartbeat; a host can't leave without handing over; reactions 0–7, one per 2 s; unknown paths refused; anyone may delete an expired room. There is no TTL: phones ignore expired rooms and delete those they find.

**Bandwidth (no per-read charges on RTDB).** A 12-player, 15-round, ~15-minute game is roughly 1.5–2 MB of downloads in total across all phones: the first room snapshot (~5 KB per phone), each change pushed to 12 phones (a vote ≈ 0.15 KB per phone, a heartbeat every 15 s per player ≈ 0.1 KB per phone, a host round update ≈ 0.4 KB per phone), plus one ~5–10 KB read per round by the host for scoring. Each phone in a room holds one connection while the app is open (the free Spark plan allows 100 simultaneous connections for the whole shared database).

**Tests.** `./gradlew :app:testDebugUnitTest` covers the state machine and scoring (`RoomMachineTest`), the REST/stream/auth clients with fake HTTP and a fake event stream (`RestClientTest`), nicknames and per-language prompts (`OnlineContentTest`) and 360 dp screenshots in English, Tamil and Spanish (`OnlineScreensTest` → `app/build/screens/online-*.png`). `scripts/test-online.sh` builds the stand-in shared rules plus our block (`firebase/standin.rules.jsonc` → `firebase/.build/database.rules.json`), runs the splicer tests (`node --test`), starts the local Database emulator (Java 11+, `~/.cache/firebase/emulators`) and runs `EmulatorRoomTest`: the real rules and the app's REST client end to end, including the event stream and a full 12-player round. Nothing touches the live project.

**Deploying the rules** (shared database: never set this repo's file on its own). `node scripts/rules/merge-rules.mjs` (needs the signed-in Firebase CLI; it writes a temporary `.firebaserc` and removes it) reads the live RTDB rules, swaps in only the CHAOS PARTY block, checks no other app's rules changed and writes the git-ignored `firebase/.build/database.rules.merged.json`; run the tests, re-read live to confirm nothing changed, then `npx -y firebase-tools@15 database:set /.settings/rules firebase/.build/database.rules.merged.json --project gopinath-apps --instance gopinath-apps-default-rtdb`.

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

**18 languages:** English, தமிழ் Tamil, हिन्दी Hindi, తెలుగు Telugu, ಕನ್ನಡ Kannada, മലയാളം Malayalam, বাংলা Bengali, मराठी Marathi, Español (Latin American), Português (Brasil), Bahasa Indonesia, Français, Deutsch, Русский Russian, العربية Arabic, 中文 Chinese, 日本語 Japanese, 한국어 Korean.

> **Machine-written translations — needs native review.** Every non-English string and prompt was written by an AI model, not by native speakers. They are adapted rather than literal (local songs, foods, festivals, coins and word games; trivia that relied on English words, acronyms or spellings was replaced with equivalent questions about the target language), but each language should be reviewed by a native speaker before a store release.

- **Picker:** Settings → Language: *Phone language* (default) or any of the 12, each shown in its own script. The phone's language is used when it is one of the 12, otherwise English. On Android 13+ the choice is the system **per-app language** (`LocaleManager`, `res/xml/locales_config.xml` via `android:localeConfig`), so Settings → Apps → Chaos Party → Language shows the same list and either place changes it. Android 8–12 keep the choice in SharedPreferences and apply it in `attachBaseContext` (activity and application). Code: `core/locale/AppLocale.kt`. App Bundle language splits are off so every language is always installed.
- **UI strings:** `res/values*/strings*.xml` (`strings.xml` plus `strings_domain.xml`, `strings_main.xml`, `strings_play.xml`, `strings_extras.xml`): 675 strings, 35 plurals and 7 string arrays per language. Portuguese is in `values-pt`, Indonesian in the legacy `values-in` folder. Domain labels (party types, packs, achievements, awards, categories, moderation messages) are mapped in `core/design/DomainText.kt`.
- **Content:** every item in the English packs has a stable `id` (`ml-0001`, `td-…`, `wyr-…`, `gc-…`, `tv-…`). Translations live in `assets/content/i18n/<lang>/<file>.json` keyed by that id, plus `charades.json` per language (deck name + the same number of words, in order). `data/content/PromptI18n.kt` loads one language lazily and `ContentRepository` serves it; custom questions stay as written. Per language: 436 Who's Most Likely, 554 Truth or Dare, 468 Would You Rather, 243 Guess the Person clues, 302 Bluff Trivia questions (2,003 prompts) and 11 charades decks (337 words).
- **Bluff Trivia:** the translated answer is shown and accepted; the English answer and spellings stay accepted too, so nobody can "bluff" with the truth typed in English. Answer matching ignores Latin accents and Spanish/Portuguese/French articles, and keeps Indic vowel signs.
- **Tests:** `TranslationsTest` fails if any UI string, plural, array item, pack item, trivia answer or charades deck is missing in any language, if placeholders differ, if Indic text lacks its script, if Spanish/Portuguese/Indonesian/French text contains English function words or is a copy of the English (proper nouns aside), or if `locales_config`, the picker and the resource folders disagree. `LocaleScreensTest` renders key screens in Tamil, Malayalam, Spanish and English at 360 dp, fails on any cut-off text and writes screenshots to `app/build/screens/locale-*.png`.
- **Still English by design:** round-history summaries already saved in the database (written by the game engines), player names, the "Chaos Party" brand and the share-card header.

The app works fully offline and needs no account; only the optional *Play online* rooms use the network (anonymous, no sign-up). The only runtime permissions are camera and microphone, asked only when a player turns on *Record this round* in Tilt Charades (camera hardware is optional in the manifest, so phones without one can still install). Tilt Charades reads the gravity sensor, which needs no permission.

## Project layout

```
app/src/main/java/com/chaosparty/app/
  core/        design system (theme, components, effects), audio + haptics, share cards
  data/        Room (entities, DAOs, database), DataStore settings, content seeder, repositories
  domain/      models, game catalog, game engine + 5 game engines, rules (achievements, awards, moderation)
  features/    onboarding, home, games, party (+setup), play (game UIs), results, wheel, profile, settings, shell, online (room screens)
  monetization/ BillingManager, EntitlementRepository
  online/      online rooms: net (HTTP, Realtime Database REST + event stream, anonymous auth), room (model, state machine, prompts, nicknames), OnlineRooms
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
- translations: all 18 languages complete, plus 360 dp screenshots in Tamil, Malayalam and Spanish;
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
- Fill in the Data safety form: the app shows no ads and round videos stay on the device unless the player shares them. *Play online* sends the nickname, avatar, app language, votes, Bluff Trivia answers and reactions to Firebase Realtime Database (Google) under an anonymous user id; rooms expire after 3 h and are deleted by the next phone that finds them. Declare that as app activity / user content, not shared, deletable. Camera and microphone are used only for the optional round recording.
- Content rating: party/humor. The age tier defaults to Kids; Teens and Adults are opt-in (Adults is grown-up themes, never explicit).
- Change `applicationId` in `app/build.gradle.kts` before the first upload if you want a different package name; it can't change afterwards.

## Customizing

- **Font:** the app uses the platform sans-serif. To use Plus Jakarta Sans or Poppins, add the TTFs to `app/src/main/res/font/` and set `Brand` in `core/design/Type.kt`.
- **Content:** edit the JSON packs and bump `ContentSeeder.SEED_VERSION`. Every entry must pass `ContentModerator` and carry a `rating` that `AgeTierTest` accepts. Reseeding updates tags and translations of existing rows and retires rows removed from the packs.
- **Database migrations:** bump the version in `ChaosDatabase`, add a `Migration`, and list it in `ALL_MIGRATIONS`. Schemas are exported to `app/schemas/`.
