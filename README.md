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

## Week 7: the friend gets a name

A character with a memory, run by a Koog agent. The friend is now somebody in particular (`Persona.Juma`,
who runs a hardware shop and has an opinion about everything), he remembers the last dozen lines,
and the thing that assembles his prompt and calls the model is `ai.koog:agents-core`, the JetBrains
agent framework. Gemma 4 E2B on LiteRT-LM is still the model. The week 5 grammar, the week 5 gate
and the week 6 cleaner are all still in the path, in that order.

```
app/src/main/java/com/kuza/app
├── domain/
│   ├── Persona.kt                  Persona (validated name, life, manner), Turn, Recall, PersonaRules
│   ├── ReplyCleaner.kt             clean() takes the friend's own name: "Juma:" is a label too
│   └── ReplyShape.kt               parse() passes that name through
├── ml/
│   ├── KoogFriend.kt               OnDevice provider, GemmaClient (our LLMClient), friendAgent, KoogFriend
│   └── GemmaFriend.kt              the engine call moved into generate(system, prompt); replyTyped uses it
└── presentation/
    └── ChatViewModel.kt            one line in the factory: KoogFriend(GemmaFriend(app, fallback = ScriptedFriend()))
```

How a reply travels now: `PersonaRules.recall` cuts the memory from the transcript on the screen
(11 earlier lines at most, 2,000 characters, the line being answered never trimmed). `friendAgent`
is a Koog `AIAgent<Recall, String>` with the persona as its system prompt and a functional strategy
that lays the remembered turns out as user and assistant messages and asks once. `GemmaClient`
receives Koog's `Prompt`, flattens it into week 4's one-message shape with "Juma:" where "Friend:"
used to be, and calls `GemmaFriend.generate`, where the constrained decoder lives. The raw JSON
comes back through the agent to `ReplyShape.parse`, then `ReplyCleaner`.

The ladder when things are missing: if the model is not `Ready`, `KoogFriend` steps down to
`GemmaFriend.replyTyped` (week 6 as it was), and that steps down to the script from week 1.

What changed in the build:

- `ai.koog:agents-core:1.3.0`. Verified from the `1.3.0` tag on github.com/JetBrains/koog
  (published 23 September 2026, the newest tag on Nov 27, 2026). Maven Central was not reachable
  from the session that wrote this, so the coordinate is read from the repository's module layout
  and docs, not from the index. The Android variant declares minSdk 23 and Java 17.
- We depend on the core, not the `koog-agents` umbrella. The core still brings Ktor 3.3 (client
  and server), Koog's OpenAI client, kotlinx-io and Jackson with it, by its own `build.gradle.kts`.
  None of it runs. All of it is in the debug APK.
- A `packaging { resources { excludes } }` block for the duplicate `META-INF` files those jars
  carry. Koog's own Android demo excludes `META-INF/**` wholesale; we list names instead, because
  kotlin-reflect (which LiteRT-LM uses) keeps its service files there.
- `litertlm-android` stays at 0.19.0. A `v0.20.0` tag exists on github.com/google-ai-edge/LiteRT-LM;
  we did not move to it this week because nothing here needs it and one moving part is enough.

Why not Koog's own LiteRT client: Koog 1.3.0 has `ai.koog:prompt-executor-litert-client` (beta)
with a `LiteRTLLMClient` and a ready `LiteRTLLModels.Gemma4E2B`. Its source at the 1.3.0 tag builds
against `litertlm-android` 0.11.0, and the `ConversationConfig` it creates has a sampler, a system
instruction, tools and initial messages. It has no `responseFormat`, no output token cap and no
thinking switch. Using it would have removed the week 5 fence. `GemmaClient` is about forty lines
and keeps it.

What the agent is not, yet: it has no tools, no loop and no planner. It makes exactly one model
call per run, and Koog builds a fresh context from the agent's config on every run, so it carries
nothing from one reply to the next. The memory is what `PersonaRules.recall` hands it. Koog has a
`ChatMemory` feature (in `agents-features-memory`) that would keep history for us; we did not use
it, because it would remember what the model said, and the screen shows what the cleaner allowed.
Two records of one conversation is one too many.

Device requirements: the same as week 4 (arm64-v8a or x86_64, the 2.58 GB model file in the app's
files directory, CPU backend). Koog adds no device requirement. It adds APK size in debug.

Honest notes:

- Nothing was compiled or run this week. Not the Kotlin, not the tests. Last week the pure domain
  files were compiled in the session; this week the session was not permitted to run a compiler.
  `PersonaRulesTest` (10 tests) was traced by hand against the code. Compile verification, and the
  first real run, are on Ali's machine.
- The first thing to check is the build itself: `./gradlew :app:assembleDebug`. If resource
  merging names a duplicate `META-INF` file that is not in the excludes list, add it there. If it
  reports duplicate classes, that is a dependency conflict between Koog's transitive jars and ours,
  and the fix is an `exclude` on `libs.koog.agents.core`.
- The release build (R8, `isMinifyEnabled = true`) is unverified with Koog on the classpath. Ktor
  and the logging library may want `-dontwarn` rules in `app/proguard-rules.pro`. We did not guess them.
- Every Koog signature used in `KoogFriend.kt` (`AIAgent(promptExecutor, llmModel, strategy, systemPrompt)`,
  `functionalStrategy`, `appendPrompt`, `requestLLM`, `LLMClient`, `MultiLLMPromptExecutor`,
  `Message.Assistant(content, metaInfo)`, `ResponseMetaInfo.create`) was read in the 1.3.0 sources,
  not recalled.
- Koog logs prompts at debug level through kotlin-logging (`ContextualPromptExecutor` logs
  "Starting LLM call ... prompt: ..."). Week 6 promised the reply never goes to logcat. Whether
  that debug level is ever enabled on Android by default we could not check here. Look once.
- `Recall` hands the model the friend's cleaned lines as plain text and asks for JSON back. The
  grammar forces the shape regardless, but a model that sees plain lines in its history may put less
  care into `mood` and `intent`. Only a phone can say.
- Whether Gemma 4 E2B actually signs a line "Juma:" is also a thing only logcat can say (filter
  on `KoogFriend` for "reply repaired: [Label]"). The rule is there because the old one could not
  have caught it, not because we watched it happen.

```bash
./gradlew :app:assembleDebug         # the one to run first this week
./gradlew :app:testDebugUnitTest     # PersonaRulesTest (10) and the earlier weeks
```

## Week 8: the friend keeps a book

Semantic memory, retrieval before reply. Week 7's friend remembers the last dozen lines and nothing
else. This week your lines that fall out of that window are embedded with EmbeddingGemma 2 and kept
in a small in-memory index. Before every reply, the line you just sent is embedded too, compared
with the old ones, and at most two that clear a similarity floor are handed to the agent with the
window. Gemma 4 E2B is still the one who talks. The grammar, the gate and the cleaner are untouched.

```
app/src/main/java/com/kuza/app
├── domain/
│   ├── Memory.kt                   EmbedTask (closed enum), Embedder seam, NoEmbedder, MemoryRules, SemanticMemory
│   └── Persona.kt                  Recall grows `remembered`, empty by default
├── ml/
│   ├── GemmaEmbedder.kt            LiteRT-LM EmbeddingEngine behind the Embedder seam, CPU, lazy
│   └── KoogFriend.kt               recollect before agent.run; the strategy adds one system message
└── presentation/
    └── ChatViewModel.kt            one argument in the factory: embedder = GemmaEmbedder(app)
app/src/test/java/com/kuza/app/domain/MemoryRulesTest.kt    13 tests, no model needed
```

How a reply travels now: `PersonaRules.recall` cuts the window as before. `SemanticMemory.recollect`
takes your lines older than that window (three words or more; the friend's own lines are never
indexed), embeds any it has not seen, embeds the question, scores by cosine, and keeps the top two
at or above `MemoryRules.MIN_SCORE`. `MemoryRules.note` quotes them in one sentence, which the agent's
strategy adds as a second system message; `GemmaClient` already joins system messages into the one
instruction the engine takes. If nothing clears the floor, nothing is added and the prompt is week 7's.

What it is not: it is not a tool. Week 7's article said retrieval would plug in as a Koog tool. A
tool is called when the model decides to call it, and `GemmaClient` offers the model no tools (it
answers under a JSON grammar). So retrieval is a step the code takes on every reply. It is also not
persistent: Kuza has no database yet, so the index lives as long as the ViewModel and is rebuilt
from nothing on the next launch. And it is not a vector database: it is a `HashMap` and a loop.

Install the embedding model (optional; without it the app behaves exactly as in week 7):

```bash
# about 165 MB, from huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm
adb push embeddinggemma-2-text-270m.litertlm /data/local/tmp/
adb shell run-as com.kuza.app cp /data/local/tmp/embeddinggemma-2-text-270m.litertlm files/
```

To see it work: chat past a dozen lines, having said something specific early ("My sister Amina
arrives on Friday"), then ask about it. `adb logcat -s KoogFriend GemmaEmbedder` shows the model
load time and one line of scores per reply (numbers only, never the chat).

What changed in the build: nothing. No new dependency and no version change. `EmbeddingEngine`,
`EmbeddingEngineConfig`, `EmbeddingOptions` and `InputData.Text` are in
`com.google.ai.edge.litertlm:litertlm-android`, the artifact week 4 added.

Device requirements: week 4's (arm64-v8a or x86_64, the Gemma file, CPU backend), plus the 165 MB
embedding file and the memory for a second model. We have no measurement of our own. The Confetti
write-up (johnoreilly.dev, 13 Oct 2026) reports about 150 ms per embedding and about 460 MB of
native memory on CPU for this same model, and about 42 ms and 70 MB on a Tensor G5 NPU with the
chip-specific file. The engine is created on first use, so a chat shorter than the window never
loads it.

Honest notes:

- Compile verification is on Ali's machine. In the session, a standalone `kotlinc` 2.2.20 compiled
  `Memory.kt`, `Persona.kt`, `Models.kt`, `ReplyRules.kt`, `ReplyCleaner.kt` and `MemoryRulesTest.kt`
  against small stand-ins for JUnit, `runTest` and the `ReplyShape` types, and all 13 tests passed.
  That is not Gradle and not Android. `GemmaEmbedder.kt`, `KoogFriend.kt` and `ChatViewModel.kt`
  were not compiled at all.
- The first thing to check: `./gradlew :app:testDebugUnitTest`, then `:app:assembleDebug`. The
  most likely compile complaint is in `KoogFriend.kt`, the line `MemoryRules.note(...)?.let { system(it) }`
  inside `appendPrompt`: `PromptBuilder.system(content: String)` was read in the Koog 1.3.0 sources,
  but that it resolves inside this lambda was not compiled.
- The LiteRT-LM embedding API was read in the v0.19.0 sources, and the same calls are used on 0.18.0
  by the Confetti app. Whether the published 0.19.0 AAR on Google Maven carries the native side of
  `EmbeddingEngine` could not be checked: Google Maven and Maven Central were not reachable here.
- The two task prefixes (`task: search result | query: ` and `title: none | text: `) are taken from
  Confetti's working code, which cites the model's sentence-transformers config. The model card on
  Hugging Face could not be opened from the session, and a summary of Google's LiteRT-LM embedding
  page reads as if it lists different wording. Check the card once; they live in `EmbedTask`.
- `MIN_SCORE = 0.75` is borrowed, not measured. It is the midpoint of Confetti's relevant (0.82) and
  unrelated (0.68) scores, which were for conference session descriptions, not chat lines. Read the
  score line in logcat for a few real chats and move it.
- A remembered line is the user's text placed in the system instruction. It is quoted, flattened to
  one line, stripped of double quotes and capped at 160 characters, and it is your own line on your
  own phone. If a later week indexes anything that is not the user's own words, this needs a second look.
- Two remembered lines add up to about 440 characters to a prompt whose context is 1,024 tokens. By
  the four-characters-a-token estimate there is room; nobody counted real tokens.
- Newer tags exist and were not taken: LiteRT-LM v0.20.1 and Koog 1.4.0.

```bash
./gradlew :app:testDebugUnitTest     # MemoryRulesTest (13) and the earlier weeks
./gradlew :app:assembleDebug
```
