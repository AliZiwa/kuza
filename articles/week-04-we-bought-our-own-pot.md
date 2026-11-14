# We Bought Our Own Pot. It Boils Slowly.

### You can hide who is cooking. You cannot hide how long the pot takes.

*AI in Mobile, a weekly learning journey across iOS and Android*

---

Last week, in "The Landlord Owns the Bulb," the first language model in Kuza lived in a system service we did not own. This week we bought our own pot. It weighs 2.58 gigabytes, it is not in the APK and never will be, and the one line I promised in week one would change did change. Then three other things changed. Sit down.

The friend is now Gemma 4 E2B (2.3 billion effective parameters, 5.1 billion with its per-layer embeddings, Apache 2.0) through LiteRT-LM, `com.google.ai.edge.litertlm:litertlm-android:0.19.0`, the newest on Google Maven this week. The `Replier` seam did not move. The factory did:

```kotlin
replier = GemmaFriend(app, fallback = ScriptedFriend()),
```

The script stays as the fallback, so a phone without the model file still has a friend, a quieter one who says so on screen. Behind the seam: one engine per process, one thread, one short conversation per reply, prefilled with the last twelve lines:

```kotlin
val conversation = active.createConversation(
    ConversationConfig(
        systemInstruction = Contents.of(ReplyRules.SYSTEM),
        samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.8),
        maxOutputToken = ReplyRules.MAX_OUTPUT_TOKENS,
        // Gemma 4 can think before it speaks. A friend in a chat does not get to.
        thinkingConfig = ThinkingConfig(enableThinking = false),
    ),
)
```

Forty-eight tokens out, thinking off, then `ReplyRules.clean` keeps one line of at most 160 characters. A model can answer in a thousand shapes. The friend gets one.

Here is the turn. The seam held perfectly, and the clock lied. In week one the ViewModel showed a typing bubble for 900 milliseconds, then printed the script's line. That number was never a measurement. It was a costume on a friend who answered in zero time. Now the friend takes real time: on a Galaxy S26 Ultra CPU, Google's numbers are 1.8 seconds to the first token and 46.9 tokens a second after it, plus seconds to load the engine (the docs say up to ten). My beat was adding 900 milliseconds on top, rent on a house already on fire. So the beat became a floor:

```kotlin
val started = clock()
val line = replier.reply(_state.value.messages)
val remaining = typingBeatMs - (clock() - started)
if (remaining > 0) delay(remaining)
```

The second surprise was quieter. The ViewModel cancels the reply coroutine when you send again. A coroutine cancels politely. A native model does not hear politeness: you call `cancelProcess()`, close the conversation, then the engine, each exactly once, on the one thread that owns them.

The third: a `ModelStatus` with four closed states (not installed, loading, ready with the load time, failed with the reason) flows into the state and onto one quiet line under the title. The screen learned a model exists, from the state, not from the `Replier`.

The tradeoffs, told straight. You own the pot: no guest list, no quota, no landlord, and the thread never leaves the phone. You pay in gigabytes of storage, roughly 1.7 gigabytes of RAM while it answers, a warm-up at app start, and about half a second of prefill every turn, because each reply is a fresh conversation. I chose that: the model's memory is exactly the app's transcript. GPU would cut the first token to 0.3 seconds on the same phone; it also needs two manifest entries and its own article. If the friend's lines are five sentences on a card, last week's borrowed bulb is the better deal. If the friend is the product, you buy the pot.

**The leadership lens.** Interfaces are good at hiding what a thing is. They are useless at hiding how long it takes, how much it weighs, and whether it is there at all. Before a model goes behind any seam, ask where latency, memory, and absence show up in the state. If the answer is a spinner, the seam is hiding the wrong thing.

You can hide who is cooking. You cannot hide how long the pot takes.

*Code: github.com/AliZiwa/kuza, tag `week-04`, commit "Week 4: the friend becomes a model. Gemma 4 E2B on LiteRT-LM behind the Replier seam." Compile verification is on Ali's machine. Next week the friend returns typed JSON (mood and intent) and we learn how to stop a model from inventing a field.*

---

**Medium tags:** Artificial Intelligence, Mobile App Development, Android, Kotlin, On Device AI

**LinkedIn opener (two lines before the fold):**

> Week four of building a chat app in public: the friend is now a 2.58 GB language model, and the one line I promised would change did change. Then the clock lied to me.
>
> An interface can hide what a thing is. It cannot hide how long it takes. Here is what that cost, in code.

#AI #MobileDevelopment #Android #Kotlin #OnDeviceAI
