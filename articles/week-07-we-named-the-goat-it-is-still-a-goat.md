# We Named the Goat. It Is Still a Goat.

### Naming the goat does not make it a herdsman.

*AI in Mobile, a weekly learning journey across iOS and Android*

---

Last week, in "We Fenced the Goat. It Came Home Muddy.," I washed what the friend in Kuza says. This week I gave him a name, a memory, and an agent framework. Put your coffee down: after all that, he does exactly what he did before. One question in, one line out.

His name is Juma. He runs a hardware shop and has an opinion about everything. He remembers the last dozen lines. And what assembles his thoughts is Koog 1.3.0, the JetBrains agent framework, stable since May. Here is the whole agent:

```kotlin
strategy = functionalStrategy<Recall, String>("friend") { recall ->
    appendPrompt {
        recall.earlier.forEach { turn ->
            if (turn.author == Author.You) user(turn.text) else assistant(turn.text)
        }
    }
    requestLLM(recall.asking).textContent()
},
systemPrompt = PersonaRules.system(persona),
```

Read it like a contract. A persona. The remembered turns. One call. No tools, no loop, no decision. Koog starts every run from a clean slate (I read it in the source), so his memory is whatever I hand him at the door, cut from the transcript on your screen. He remembers what you saw, not what he tried to say.

Here is the turn, and there are two.

First: Koog ships its own LiteRT-LM client, with Gemma 4 E2B already listed. I did not use it. At the 1.3.0 tag it builds against LiteRT-LM 0.11.0 (Kuza is on 0.19.0), and the conversation it opens has no response format. The ready-made road meant pulling up the fence from week 5. So the adapter is mine, about forty lines, and its heart is this:

```kotlin
val raw = gemma.generate(system, PersonaRules.chat(speaker, turns))
    ?: error("There is no model on this phone to ask.")
```

Koog owns the prompt. Gemma, the grammar, the gate and the cleaner stay where they stood.

Second: the day you name a boy, he starts signing his letters. Week 6's cleaner strips "Friend:" and "Assistant:". It had never heard of "Juma:". A model told it is Juma, reading a chat with his name on half the lines, has every reason to sign. One line:

```kotlin
val ownLabel = named?.let { Regex("""^\s*$it\s*:\s*""", RegexOption.IGNORE_CASE) }
```

You thought a persona was a paragraph in a prompt. It is a name in three places (the prompt, the labels, the cleaner), and they must agree.

The tradeoffs, told straight. I could have done persona and window in twenty lines with no framework. Koog's core brings Ktor (client and server), an OpenAI client and Jackson into an app whose friend never leaves the phone. None of it runs. All of it rides in the debug APK. What I bought is a socket: next week retrieval plugs in as a tool, and tools are where a framework earns its keep. And I owe you this: nothing was compiled this week, not even the tests. Every Koog signature was read from source and the tests were traced by hand. Whether Juma really signs his letters, only logcat can say.

**The leadership lens.** When a team says "we shipped an agent," ask three things. What tools can it call? Who decides the next step, the code or the model? What does it remember, and who wrote that down? If the answers are none, the code, and whatever we pass in, you have a well-organized prompt. That is a fine thing to have. Do not budget, staff, or risk-review it as autonomy.

Naming the goat does not make it a herdsman.

*Code: github.com/AliZiwa/kuza, commit f80b6db, "Week 7: a character with a memory." Compile verification is on Ali's machine. Next week Juma gets a memory worth the name: embeddings over old messages, retrieved before he speaks, and we ask what the smallest RAG is that changes a conversation.*

---

**Medium tags:** Artificial Intelligence, Mobile App Development, Android, Kotlin, AI Agent

**LinkedIn opener (two lines before the fold):**

> I gave the model a name, a memory, and an agent framework. It does exactly what it did before: one question in, one line out.
>
> Week seven of building a chat app in public: why I skipped the framework's ready-made on-device client, and what a model does the day you name it.

#AI #MobileDevelopment #Android #Kotlin #AIAgents
