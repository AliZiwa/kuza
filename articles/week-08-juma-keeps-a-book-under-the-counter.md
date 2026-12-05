# Juma Keeps a Book Under the Counter

### The shopkeeper does not remember you. He remembers where your page is.

*AI in Mobile, a weekly learning journey across iOS and Android*

---

Last week, in "We Named the Goat. It Is Still a Goat.," I gave the friend in Kuza a name and a memory twelve lines long. Here is what I did not tell you: on line thirteen, Juma forgets your sister.

Go to any hardware shop that sells on credit. The owner does not carry your debts in his head. He keeps a book under the counter, and when you walk in, he opens it to your page. That book is this week's build.

Your lines that fall out of Juma's window are now turned into vectors by EmbeddingGemma 2 (released October 6; the text-only 270M file is about 165 MB). It runs on LiteRT-LM, the runtime Gemma already uses, so the build file gained no dependency:

```kotlin
active.computeEmbedding(
    listOf(InputData.Text(task.prefix + text.trim())),
    EmbeddingOptions(normalize = true),
).embedding
```

Before each reply, your new line is embedded too, and the old ones are scored against it:

```kotlin
fun pick(scored: List<Scored>): List<Scored> =
    scored.filter { it.score >= MIN_SCORE }
        .sortedByDescending { it.score }
        .distinctBy { it.message.text.trim().lowercase() }
        .take(TOP_K)
        .sortedBy { it.message.id }
```

At most two lines. Only yours, never his: a model that retrieves its own old sentences learns to agree with itself. And the vectors are checked like any model output (right length, real numbers, not all zeros) before anything is compared.

Here is the turn. Last week I promised you retrieval would plug into the agent as a tool. I was wrong, and I will tell you why. A tool is a thing the model decides to call. Juma is a small model answering inside a JSON grammar, with no tool channel at all. A friend who must remember to remember will forget. So the code opens the book on every reply, and the agent grew by exactly one line:

```kotlin
MemoryRules.note(recall.remembered)?.let { system(it) }
```

The second surprise hides in that `MIN_SCORE`. You would guess two unrelated sentences score near zero. They do not. John O'Reilly measured this same model in his Confetti app: 0.82 for a relevant pair, 0.68 for an unrelated one. The whole decision lives in a gap of 0.14. My floor is 0.75, the midpoint, and it is borrowed, not measured. Every lookup logs its scores (numbers only, never your words) so a real phone can correct me.

The tradeoffs, told straight. The book is a HashMap and a loop. A few hundred lines is a few hundred thousand multiplications; a vector database would be a bigger dependency than the feature. The book closes with the app, because Kuza has no storage yet. The second model costs memory (Confetti reports about 460 MB on CPU and 150 ms per line), so it is not loaded until the chat outgrows the window. Without the file, Juma is last week's Juma, and the app still works. As for proof: the rules and their 13 tests compiled and passed under a bare Kotlin compiler. The Android half is unverified until Ali's machine builds it.

**The leadership lens.** When a team says "we added memory," ask three questions. What goes into the book? Who decides when it is opened, the code or the model? What is the floor, and who measured it? Retrieval is not intelligence. It is filing. Filing is cheap, auditable, and testable without a model, which is exactly why your code should own it and not the cleverest component in the room.

The shopkeeper does not remember you. He remembers where your page is.

*Code: github.com/AliZiwa/kuza, commit 3c5dd1f, "Week 8: semantic memory." Compile verification is on Ali's machine. Next week some questions get too big for the phone: a cloud Gemini fallback behind the same seam, and we ask which messages should never leave your pocket.*

---

**Medium tags:** Artificial Intelligence, Mobile App Development, Android, Kotlin, Retrieval Augmented

**LinkedIn opener (two lines before the fold):**

> I gave my on-device chat agent a twelve line memory. On line thirteen, it forgot your sister.
>
> Week eight of building a chat app in public: the smallest RAG that changes a conversation, why retrieval is not a tool, and the similarity score that surprised me.

#AI #MobileDevelopment #Android #Kotlin #RAG
