# We Fenced the Goat. It Came Home Muddy.

### A fence decides where the goat walks. It does not decide what the goat brings home.

*AI in Mobile, a weekly learning journey across iOS and Android*

---

Last week, in "We Fenced the Goat and Kept the Gate," I held the friend in Kuza to a JSON shape, token by token. Put your coffee down: the fence stops at the quote mark. The schema says `"text"` is a string, and a string is a field with no fence at all.

Inside that string a small model may still write `Friend:` before its line. It may announce itself ("Sure, here is a reply:"). It may act (`*laughs*`), add emoji it was told not to, write your next line for you, hand your own sentence back, or say one word forty times. Every one of those is valid JSON. The decoder will sign for all of them.

So this week Kuza gets a `ReplyCleaner`: nine named repairs and two named refusals, both closed enums. It stands directly behind last week's gate:

```kotlin
// Week 6: the grammar vouched for the envelope. Nobody has vouched for what is inside the string.
val cleaned = ReplyCleaner.clean(envelope.text, transcript).also(report)
val line = cleaned as? ReplyCleaner.Cleaned.Line ?: return null
```

A repair still shows the line. A refusal (nothing left, or an echo of the last thing either of you said) keeps the friend quiet. And some rules need a number with a reason:

```kotlin
/** Four in a row is a loop. Three is a person being emphatic. */
const val LOOP_REPEATS = 4
```

Here is the turn, and it is two confessions. First: week 4's little cleaner took the first non-empty line. Give it "Here is Friend's next line:" with the real line underneath, and it would post the announcement and throw the reply away.

Second: my first draft this week trimmed asterisks off the ends of the line, then ran the rule that looks for `*laughs*`. The asterisks were already gone. The friend would have said "laughs You are not serious. shakes head". A unit test caught it, not a phone. You have been thinking of cleaning as a list of rules. It is a list of rules in an order, and the order is the feature. Markers before lines. Labels before choosing a line. Echo after cleaning. Length last.

Because the rules have names, the log can say what happened without saying what was said:

```kotlin
is ReplyCleaner.Cleaned.Rejected -> Log.i(TAG, "reply refused: ${cleaned.reason} after ${cleaned.fixes}")
is ReplyCleaner.Cleaned.Line -> if (cleaned.fixes.isNotEmpty()) Log.i(TAG, "reply repaired: ${cleaned.fixes}")
```

The tradeoffs, told straight. This costs zero dependencies and about 200 lines. It is regex: fast, and blind. It cannot tell a dull line from a good one, and a clean line can still be wrong. I left `(laughs)` in parentheses alone, because people write in parentheses, and a cleaner that eats honest sentences is worse than no cleaner. Every refusal is a silent friend, so the echo rule only fires at 12 letters or more; below that it is two people saying "okay." And I will not tell you which of the nine rules Gemma 4 E2B actually trips under last week's grammar. I have not seen it on a phone. The tests prove the soap works. Only logcat proves the goat was dirty.

**The leadership lens.** When a team says "we use structured output," ask what type the important field is. If the answer is "string," the guarantee ended where the value began. Then ask for the count: how many replies were repaired last week, how many refused, by which rule. A team that can answer has a cleaner with names. A team that cannot has a regex somebody is afraid to touch.

A fence decides where the goat walks. It does not decide what the goat brings home.

*Code: github.com/AliZiwa/kuza, commit fc32306, "Week 6: reply hygiene." Compile verification is on Ali's machine. Next week the friend gets a persona and a short memory through a Koog agent, and we ask whether a prompt with a name has earned the word "agent."*

---

**Medium tags:** Artificial Intelligence, Mobile App Development, Android, Kotlin, On Device AI

**LinkedIn opener (two lines before the fold):**

> The fence stops at the quote mark. Your schema says the field is a string, and a string is a field with no fence at all.
>
> Week six of building a chat app in public: nine things a small model does inside valid JSON, and the two bugs I found in my own cleaner before a phone ever did.

#AI #MobileDevelopment #Android #Kotlin #OnDeviceAI
