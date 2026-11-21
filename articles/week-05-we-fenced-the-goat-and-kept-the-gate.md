# We Fenced the Goat and Kept the Gate

### A fence does not make the goat honest. It makes the goat's choices small.

*AI in Mobile, a weekly learning journey across iOS and Android*

---

Last week, in "We Bought Our Own Pot. It Boils Slowly," the friend in Kuza became a 2.58 GB model and the clock lied to us. This week the friend answers in a shape. Put your coffee down: you cannot stop a language model from inventing a field. You can make the field impossible to spell.

The friend's line now comes back as one JSON object with three keys: `text`, `mood`, `intent`. Four moods, four intents, closed. The shape is enforced while the model samples, not checked afterwards. LiteRT-LM carries a constrained decoder (LLGuidance underneath) that masks every token to a JSON Schema, and from Kotlin it is two lines:

```kotlin
// Week 5: wake the constrained decoder for this conversation. Without this line,
// passing a responseFormat below throws IllegalArgumentException.
enableResponseFormat = true,
```

```kotlin
conversation.sendMessageAsync(
    prompt,
    responseFormat = ResponseFormat.json(ReplyShape.SCHEMA),
).collect { chunk -> raw.append(chunk.toString()) }
ReplyShape.parse(raw.toString())
```

The model cannot type a fifth mood; the token is never allowed. That is the fence. `ReplyShape.parse` is the gate: a strict kotlinx.serialization decode into closed enums, where an unknown key, an unknown value, a missing key, or a capitalised `Warm` all return null, and the friend stays quiet rather than posting a stranger's handwriting.

Here is the turn. This feature has been in our jar since October 5. `ResponseFormat` shipped in `litertlm-android` 0.18.0 and is in the 0.19.0 we already depend on. It is not in the Kotlin getting-started docs. GitHub issue #1662 on the LiteRT-LM repo is engineers asking for a thing already on their classpath. I found it by reading the `v0.19.0` sources. When the docs are quiet, read the jar.

The second surprise was mine to own. Week 4 capped output at 48 tokens, sized to a sentence. The envelope costs about 20 more, so that cap cuts the JSON mid-string, the strict gate rejects it, and the friend goes quiet for no reason. I caught it on paper, not on a phone. The cap is now 72, sized to the schema. A correct fence and a correct gate can still starve the goat.

Then the seam. I said in week one the `Replier` would never change. It grew a default method, and the script never noticed:

```kotlin
suspend fun replyTyped(transcript: List<Message>): Reply? = reply(transcript)?.let { Reply(it) }
```

A script answers with no mood and no intent, and the app treats "nobody said" as week 2 behaviour. When the model does say, the intent earns its keep: Smart Reply chips appear only when the line wants an answer, not after a farewell.

The tradeoffs, told straight. You pay one compiler plugin, one library (`kotlinx-serialization-json` 1.13.0), zero new runtime, and a few envelope tokens per turn. You do not pay the retry loop. The decoder guarantees shape, not sense; the model can still call a tired line `warm`, and only a reader will know. The schema also has edges: the fallback script and the token cap never meet the fence, which is why the gate stays strict. If your output is a sentence for a human, last week's plain text is fine. The moment code reads the output, fence it and gate it, both.

**The leadership lens.** Ask two questions of any team shipping structured model output: where is the shape enforced, and what happens when it is not. "We prompt it to return JSON" is neither. A fence at decode time removes a class of bugs from the roadmap; a strict gate at the exit removes the class your fence does not know about yet.

A fence does not make the goat honest. It makes the goat's choices small.

*Code: github.com/AliZiwa/kuza, tag `week-05`, commit "Week 5: structured output. The friend answers in typed JSON (mood, intent) held to a closed schema." Compile verification is on Ali's machine. Next week the friend's lines pass through a `ReplyCleaner` with the lessons from Banter, and we learn what small models get wrong on the way out, every time.*

---

**Medium tags:** Artificial Intelligence, Mobile App Development, Android, Kotlin, On Device AI

**LinkedIn opener (two lines before the fold):**

> You cannot stop a language model from inventing a field. You can make the field impossible to spell.
>
> Week five of building a chat app in public: constrained decoding from Kotlin, a feature that sat undocumented in our jar for seven weeks, and the cap that starved the goat.

#AI #MobileDevelopment #Android #Kotlin #OnDeviceAI
