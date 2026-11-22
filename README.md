# Kuza

A chat app that learns one AI trick a week. Companion code for the **AI in Mobile** series by
[Ali Ziwa](https://aliziwa.com). The plan is in [ROADMAP.md](ROADMAP.md); the articles are in
[`articles/`](articles/); each week is a git tag.

## Week 1: the seam

```
app/src/main/java/com/kuza/app
├── MainActivity.kt                 builds the ViewModel with a Replier. The only line that changes in week 4.
├── domain/
│   ├── Models.kt                   Author, Message, and the Replier seam
│   └── ScriptedFriend.kt           a Replier with five lines and no brain
└── presentation/
    ├── ChatViewModel.kt            ChatState + ChatIntent, one StateFlow
    ├── ChatScreen.kt               bubbles, typing indicator, composer
    └── Theme.kt
```

```bash
./gradlew :app:installDebug
./gradlew :app:testDebugUnitTest
```

Minimum Android 8.0 (API 26). No network permission, no model, no accounts. That is the point of
week 1.

## Week 2: the chips

The phone suggests your side of the chat. After the friend speaks, up to three short replies
appear above the keyboard; tap one and it is sent. Classic on-device ML, no language model.

```
app/src/main/java/com/kuza/app
├── MainActivity.kt                 now also hands the ViewModel a Suggester
├── domain/
│   ├── Suggester.kt                the second seam, NoSuggestions, and SuggestionRules (the two gates)
├── ml/
│   └── SmartReplySuggester.kt      ML Kit Smart Reply behind the seam
└── presentation/
    ├── ChatViewModel.kt            suggestions in ChatState, PickSuggestion intent
    └── ChatScreen.kt               a SuggestionChip row between the thread and the composer
```

What changed in the build: `com.google.mlkit:smart-reply:17.0.4` (bundled model, about 5.7 MB
added to the APK) and `kotlinx-coroutines-play-services` so the Play Services `Task` can be
awaited. Nothing else.

Device requirements: any Android 8.0+ device or emulator. The model ships inside the APK, so no
Google Play Services download and no network. Smart Reply only answers in English, only considers
the last 10 messages, returns at most three suggestions, and stays silent on topics from its
sensitive list or when it is not confident. Silence is rendered as no chips.

Honest note: this week's code was written and reviewed without an Android toolchain on the
machine that wrote it. The unit tests in `app/src/test` cover the two gates and the ViewModel
plumbing; compile verification is on Ali's machine before the tag.

```bash
./gradlew :app:testDebugUnitTest     # SuggestionRulesTest, ChatViewModelTest, ScriptedFriendTest
```

## Week 3: the borrowed model

One tap in the top bar and the thread gets summarized into up to three bullets by Gemini Nano,
the first language model in the app. It is also the first model the app does not own: it lives in
AICore, an Android system service, and every app on the phone shares the same copy.

```
app/src/main/java/com/kuza/app
├── MainActivity.kt                 now also hands the ViewModel a Summarizer
├── domain/
│   └── Summarizer.kt               the third seam, Summary (a closed set of five outcomes),
│                                   SummaryLength, and SummaryRules (the two gates)
├── ml/
│   └── GeminiNanoSummarizer.kt     ML Kit GenAI Summarization behind the seam
└── presentation/
    ├── ChatViewModel.kt            summary and summarizing in ChatState, Summarize and DismissSummary intents
    └── ChatScreen.kt               a Summarize action in the top bar and a SummaryCard above the chips
```

What changed in the build: `com.google.mlkit:genai-summarization:1.0.0-beta1` (beta, no SLA, no
deprecation policy, unchanged since its first release and still at beta1 in the Oct 26, 2026 ML Kit
release notes) and `kotlinx-coroutines-guava`, because the GenAI APIs return Guava
`ListenableFuture` and we want `await()`. The model itself adds nothing to the APK.

Device requirements: Android 8.0+ is the floor, but the feature only runs on phones Google lists
for the ML Kit GenAI text APIs: Pixel 9 and 10 series, Pixel 11 series, Galaxy S25 and S26 series,
Galaxy Z Fold7, Fold8 and Flip8, plus a list of Honor, OnePlus, OPPO, POCO, realme, vivo, Xiaomi,
Motorola, Sony and Sharp devices, and the Googlebook laptops. No Pixel 8, no Galaxy S24, no
emulator, and no device with an unlocked bootloader. Elsewhere `checkFeatureStatus()` returns
`UNAVAILABLE` and the card says so. The first use on a supported phone may download the feature
through AICore; the docs do not publish the size, so the app shows the byte count AICore reports.
English, Japanese and Korean only; the app asks for English.

House rules that are not ours: inference only while the app is in the foreground
(`BACKGROUND_USE_BLOCKED` otherwise), a per-app inference quota (`BUSY`), and a per-app daily
battery quota (`PER_APP_BATTERY_USE_QUOTA_EXCEEDED`). Input is capped at 4000 tokens; the SDK's
auto truncation keeps the prefix, so `SummaryRules.conversation` trims from the head itself and
keeps the newest 12000 characters.

Honest note: this week's code was written and reviewed without an Android toolchain or a Gemini
Nano phone on the machine that wrote it. `SummaryRulesTest` and `ChatViewModelTest` cover the two
gates and the plumbing; compile verification and the first real summary are on Ali's Pixel before
the tag. The one thing to check first: `GenAiException.errorCode` and the `DownloadCallback`
signatures in `GeminiNanoSummarizer`, which were written from the reference docs, not a compiler.

```bash
./gradlew :app:testDebugUnitTest     # SummaryRulesTest, SuggestionRulesTest, ChatViewModelTest, ScriptedFriendTest
```

## Week 4: the friend becomes a model

The scripted friend is replaced by Gemma 4 E2B (2.3B effective parameters, 5.1B with its per-layer
embeddings, Apache 2.0) running on the phone through LiteRT-LM, behind the same `Replier` seam from
week 1. One line changed in `ChatViewModel.Factory`. The script stays as the fallback when the model
file is not on the phone, so the app still works everywhere; it just stops thinking.

```
app/src/main/java/com/kuza/app
├── domain/
│   └── ReplyRules.kt               ModelStatus (a closed set of four), ModelBacked, and ReplyRules (the two gates)
├── ml/
│   └── GemmaFriend.kt              LiteRT-LM behind the Replier seam, one engine, one thread, fallback to the script
└── presentation/
    ├── ChatViewModel.kt            Factory wires GemmaFriend; model status in ChatState; warm-up at start;
    │                               the typing beat is now a floor, not a surcharge
    └── ChatScreen.kt               a one-line ModelLine under the top bar
```

What changed in the build: `com.google.ai.edge.litertlm:litertlm-android:0.19.0` (the newest on Google
Maven as of Nov 14, 2026) and an `abiFilters` line for `arm64-v8a` and `x86_64`, the two ABIs the
runtime ships. The model is not a dependency and is not in the APK. It never will be.

Device requirements: a 64-bit Android 8.0+ phone with about 3 GB free storage for the file and
enough RAM to hold it. The published numbers are for a Galaxy S26 Ultra on CPU: 557 tokens per second
prefill, 46.9 tokens per second decode, 1.8 s to the first token, about 1.7 GB of CPU memory while
answering. Older or smaller phones will be slower; 8 GB of RAM is comfortable, 6 GB is a gamble, and
the emulator works only on an x86_64 image with plenty of RAM. The engine load itself takes seconds
(the docs say up to 10) and happens once per process, at app start.

Installing the model (debug builds only; `run-as` needs a debuggable app):

```bash
# 2.58 GB, from huggingface.co/litert-community/gemma-4-E2B-it-litert-lm
adb push gemma-4-E2B-it.litertlm /data/local/tmp/gemma-4-E2B-it.litertlm
adb shell run-as com.kuza.app cp /data/local/tmp/gemma-4-E2B-it.litertlm files/
adb shell rm /data/local/tmp/gemma-4-E2B-it.litertlm
```

The app looks for exactly `files/gemma-4-E2B-it.litertlm`. Without it, the status line says the
friend is reading from a script. With it, the line reports the load time once the engine is up.

Honest notes: CPU backend only this week; `Backend.GPU()` needs two `uses-native-library` entries in
the manifest and gets its own treatment later. Thinking is turned off in `ConversationConfig`, output
is capped at 48 tokens, and `ReplyRules.clean` keeps one line of at most 160 characters. Every reply
is its own short conversation prefilled with the last 12 messages, which costs about half a second of
prefill per turn on the S26 and makes the model's memory exactly the app's transcript, no more. This
week's code was written without an Android toolchain on the machine that wrote it; `ReplyRulesTest`
was compiled and run against Kotlin 2.0.21 here, the rest is on Ali's machine before the tag.

```bash
./gradlew :app:testDebugUnitTest     # ReplyRulesTest, ChatViewModelTest, and the earlier weeks
```

## Week 5: the friend answers in a shape

The friend's line comes back as one JSON object with three keys, `text`, `mood` and `intent`, and
the last two are closed enums: four moods (`warm`, `teasing`, `curious`, `tired`) and four intents
(`answer`, `question`, `suggestion`, `farewell`). The shape is enforced while the model samples, not
checked afterwards: LiteRT-LM's constrained decoder (LLGuidance underneath) masks every token to a
JSON Schema. Then the app checks it anyway, strictly, at the exit.

```
app/src/main/java/com/kuza/app
├── domain/
│   ├── Models.kt                   Message carries mood and intent; Replier gains replyTyped with a default
│   └── ReplyShape.kt               Mood, Intent, Reply, the JSON Schema, and the strict parser (the gate)
├── ml/
│   └── GemmaFriend.kt              enableResponseFormat on the conversation, ResponseFormat.json on the message
└── presentation/
    ├── ChatViewModel.kt            calls replyTyped; chips only when the intent wants an answer
    └── ChatScreen.kt               one small mood word under the friend's bubble
```

What changed in the build: the `org.jetbrains.kotlin.plugin.serialization` compiler plugin (same
version as Kotlin, 2.4.20) and `org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0` (released
Nov 10, 2026). No new runtime: `ResponseFormat` and `ConversationConfig.enableResponseFormat` have
been in `litertlm-android` since 0.18.0 (Oct 5, 2026) and are in the 0.19.0 we already depend on.
They are not in the Kotlin getting-started docs as of their Oct 6 update; we read them in the
`v0.19.0` sources (`kotlin/java/com/google/ai/edge/litertlm/ResponseFormat.kt`, `Conversation.kt`),
and the JNI confirms it maps to LLGuidance's JSON Schema constraint. GitHub issue #1662 on the
LiteRT-LM repo is people asking for the feature that is already in the jar.

Device requirements: the same as week 4. The constraint runs on the CPU alongside sampling; we did
not measure its cost per token and will not claim a number we have not seen. The output cap moved
from 48 to 72 tokens because the envelope around the line costs about 20 tokens; a cap sized to the
sentence cuts the JSON mid-string and the gate throws the whole reply away.

Two things the schema cannot do, which is why the parser is strict: the fallback script does not go
through the grammar (it answers with no mood and no intent, and the app treats "nobody said" as
week 2 behaviour: chips as before), and a reply cut off at the token cap is not JSON at all. Unknown
keys, unknown enum values, missing keys and wrong case all return null, and the friend stays quiet.

Honest notes: the week's code was written without an Android toolchain on the machine that wrote it.
`Models.kt`, `ReplyRules.kt` and `ReplyShape.kt` were type-checked here with kotlinc 2.4.20 against
stub annotations; `ReplyShapeTest` needs the real serialization runtime and runs on Ali's machine,
along with the constrained decoder itself, which can only be seen on a phone. If Gradle complains
about the serialization plugin under AGP 9's built-in Kotlin, the plugin version must match the
Kotlin version in `libs.versions.toml`, which it does.

```bash
./gradlew :app:testDebugUnitTest     # ReplyShapeTest, ChatViewModelTest, and the earlier weeks
```

## Week 6: the friend washes before he speaks

Reply hygiene. Week 5 held the model to a JSON shape while it sampled. The shape says
`"text": { "type": "string" }`, and a string can hold anything: a role label, a stage direction, an
emoji, your own sentence handed back, one word forty times. `ReplyCleaner` is the one place that
names each of those and deals with it, in a fixed order, before a line reaches the screen.

```
app/src/main/java/com/kuza/app
├── domain/
│   ├── ReplyCleaner.kt             nine repairs (Fix) and two refusals (Rejection), both closed enums
│   ├── ReplyRules.kt               clean() is now a door onto ReplyCleaner; the regex that lived here is gone
│   └── ReplyShape.kt               parse() takes the transcript and an optional report callback
└── ml/
    └── GemmaFriend.kt              passes the transcript in; logs which rules fired, never the reply
```

What it repairs (the line is still shown): `Thought` (a `<|channel>thought ... <channel|>` block),
`ControlToken` (`<turn|>`, `<|turn>`, and the Gemma 3 spellings `<end_of_turn>` / `<start_of_turn>`),
`Label` ("Friend:"), `Preamble` ("Sure, here is a reply:"), `SecondSpeaker` (the model writes your
next line too), `StageDirection` (`*laughs*` at either end), `Emoji`, `Loop` (the same one to three
words four times running, or a single token over 30 characters), `Length` (160 characters, cut at
a sentence end). What it refuses (the friend stays quiet): `Empty`, and `Echo` (your last line or
the friend's own last line handed back, compared on letters and digits, 12 or more of them).

What changed in the build: nothing. No new dependency, no version bump. The Gemma 4 marker
spellings were checked against Google's "Gemma 4 Prompt Formatting" page on Nov 22, 2026 (that page
now carries a deprecation banner pointing to gemma.ai; the tokens are a property of the model file
and do not change under us). The newest `litertlm-android` we could confirm is still 0.19.0.

Device requirements: the same as week 4. The cleaner itself needs no device and no model.

Two bugs this week found in our own code, both on paper:

- The week 4 gate took the first non-empty line. For "Here is Friend's next line:" followed by the
  line, that is the announcement, so it would have posted the announcement and thrown the reply
  away. Announcements are now stripped from every line before one is chosen.
- The first draft of the cleaner trimmed asterisks off the ends of the line before the rule that
  reads `*laughs*` could see them, and posted "laughs You are not serious. shakes head". Order is
  the feature. `ReplyCleanerTest` caught it.

One week 4 test changed: the run-on test fed `"word "` a hundred times, which is now, correctly, a
loop. It feeds a hundred different words instead.

What the cleaner does not do, on purpose: it does not touch `(laughs)` in parentheses, because
people write in parentheses; it does not rewrite a dull line into a good one; and it does not
judge sense. A clean line can still be wrong.

Honest notes: written without an Android toolchain. `Models.kt`, `ReplyRules.kt`,
`ReplyCleaner.kt`, `ReplyCleanerTest` and `ReplyRulesTest` were compiled here with kotlinc 2.4.20
and all 27 tests were run against a stub of JUnit's `Test` and `Assert` (Maven Central was not
reachable for the real jar). `ReplyShape.kt`, `ReplyShapeTest` and `GemmaFriend.kt` were not
compiled here; they need the serialization runtime and the Android SDK, and are verified on Ali's
machine. The rules are the failure classes small models are known for; they were not copied from
banter-android's `ReplyCleaner`, which this session could not read, so reconcile the two by hand.
Which of the nine rules actually fire on Gemma 4 E2B under the week 5 grammar is a thing only
logcat on a phone can say: filter on `GemmaFriend` for "reply repaired" and "reply refused".

```bash
./gradlew :app:testDebugUnitTest     # ReplyCleanerTest (19), ReplyRulesTest, ReplyShapeTest, and the earlier weeks
```
