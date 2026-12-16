# Chaos Party

**One Phone. Unlimited Fun.** Local multiplayer party games for Android: enter names, pick a game, pass the phone.

Kotlin · Jetpack Compose · MVVM + Clean Architecture · Hilt · Room · DataStore · Coroutines/Flow · Navigation Compose (type-safe routes) · Play Billing. Min SDK 26, target SDK 36, compile SDK 37.

## What's inside

| Area | Highlights |
|---|---|
| Games | Who's Most Likely?, Truth or Dare, Guess the Person, Fastest Finger (Reaction, Tap Race, Number, Color, Memory), Would You Rather? |
| Party | 4-step setup (players → type → mode → settings), 3‑2‑1 countdown, Random / Choose / Marathon (3, 5, 10 games) |
| Privacy | Pass-the-phone cover screens with configurable countdown; votes and clues stay hidden until the reveal |
| Scoring | Real-time animated scoreboard, gold/silver/bronze, tie-aware ranking, round-by-round history, Chaos Champion screen with confetti |
| Extras | Spin the Bottle (players seated round the bottle, then a family-safe truth or dare), Tilt Charades (phone on your forehead: nod down for correct, tilt up to pass, or tap; 7 original decks incl. Indian food and festivals, 45/60/90 s rounds), punishment wheel (custom options, 4 themes), achievements, daily challenge, shareable result cards (PNG via share sheet) |
| Content | 966 curated prompts in 8 packs (`app/src/main/assets/content/*.json`), custom questions with on-device moderation |
| Monetization | Freemium entitlement (Play Billing one-time product `chaos_party_premium`). No ads. |

The app works fully offline, needs no account, and requests no runtime permissions (Tilt Charades reads the gravity sensor, which needs no permission).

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

77 JVM/Robolectric tests cover the engines (2, 3, 10 and 20 players), turn order, tie handling, scoring idempotency, snapshot restore, achievements, moderation, content packs, bottle landing maths, tilt gestures, charades decks, the Room repository, and Compose UI flows (pass-the-phone, adding players, finishing a round, scoreboard).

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
- Fill in the Data safety form: no personal data is collected and the app shows no ads.
- Content rating: party/humor. Teen-rated prompts are off by default.
- Change `applicationId` in `app/build.gradle.kts` before the first upload if you want a different package name; it can't change afterwards.

## Customizing

- **Font:** the app uses the platform sans-serif. To use Plus Jakarta Sans or Poppins, add the TTFs to `app/src/main/res/font/` and set `Brand` in `core/design/Type.kt`.
- **Content:** edit the JSON packs and bump `ContentSeeder.SEED_VERSION`. Every entry must pass `ContentModerator` (a unit test enforces this).
- **Database migrations:** bump the version in `ChaosDatabase`, add a `Migration`, and list it in `ALL_MIGRATIONS`. Schemas are exported to `app/schemas/`.
