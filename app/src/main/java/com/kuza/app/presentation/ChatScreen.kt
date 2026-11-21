package com.kuza.app.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kuza.app.domain.Author
import com.kuza.app.domain.Message
import com.kuza.app.domain.ModelStatus
import com.kuza.app.domain.Summary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(viewModel: ChatViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size, state.friendTyping) {
        val last = state.messages.size + if (state.friendTyping) 1 else 0
        if (last > 0) listState.animateScrollToItem(last - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kuza") },
                actions = {
                    // Week 3: one tap asks a language model what the thread was about.
                    TextButton(
                        onClick = { viewModel.onIntent(ChatIntent.Summarize) },
                        enabled = !state.summarizing,
                    ) { Text(if (state.summarizing) "Reading..." else "Summarize") }
                },
            )
        },
        modifier = Modifier.imePadding(),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Week 4: one quiet line about the friend's brain. It is the only part of the screen that
            // learned a model exists, and it learned it from the state, not from the Replier.
            state.model?.let { ModelLine(it) }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(state.messages, key = { it.id }) { Bubble(it) }
                if (state.friendTyping) item(key = "typing") { TypingBubble() }
            }
            // Week 3: the summary card sits above the chips. Every outcome has words; none is a spinner.
            state.summary?.let { summary ->
                SummaryCard(summary, onDismiss = { viewModel.onIntent(ChatIntent.DismissSummary) })
            }
            // Week 2: chips sit between the thread and the keyboard, where a thumb already is.
            if (state.suggestions.isNotEmpty()) {
                SuggestionRow(
                    suggestions = state.suggestions,
                    onPick = { viewModel.onIntent(ChatIntent.PickSuggestion(it)) },
                )
            }
            Composer(
                draft = state.draft,
                onDraft = { viewModel.onIntent(ChatIntent.DraftChanged(it)) },
                onSend = { viewModel.onIntent(ChatIntent.Send) },
            )
        }
    }
}

@Composable
private fun Bubble(message: Message) {
    val mine = message.author == Author.You
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
    ) {
        Box(
            Modifier
                .widthIn(max = 280.dp)
                .background(
                    if (mine) colors.primary else colors.surfaceVariant,
                    RoundedCornerShape(18.dp),
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Column {
                Text(
                    message.text,
                    color = if (mine) colors.onPrimary else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                )
                // Week 5: how the friend meant it, in one small word, only when the friend said.
                message.mood?.let { mood ->
                    Text(
                        mood.name.lowercase(),
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelLine(status: ModelStatus) {
    val text = when (status) {
        ModelStatus.NotInstalled -> "No model on this phone. The friend is reading from a script."
        ModelStatus.Loading -> "Waking up Gemma 4 E2B. The first reply waits for this."
        is ModelStatus.Ready -> "${status.modelName} on CPU, loaded in ${status.loadMs / 1000.0} s."
        is ModelStatus.Failed -> "The model would not load: ${status.reason}. The script is answering."
    }
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun TypingBubble() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Box(
            Modifier
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) { Text("...", style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun SummaryCard(summary: Summary, onDismiss: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.padding(14.dp)) {
            when (summary) {
                is Summary.Bullets -> summary.lines.forEach { line ->
                    Text("\u2022 $line", style = MaterialTheme.typography.bodyMedium)
                }
                Summary.TooShort -> Text("Say a few more things first.")
                Summary.NotOnThisPhone -> Text("Gemini Nano is not available on this phone.")
                is Summary.Downloading -> Text(
                    if (summary.bytes > 0) "Fetching the model (${summary.bytes / 1_000_000} MB). Tap again when it lands."
                    else "The model is still downloading. Tap again in a moment.",
                )
                is Summary.Failed -> Text("The model declined: ${summary.reason}.")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

@Composable
private fun SuggestionRow(suggestions: List<String>, onPick: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        suggestions.forEach { text ->
            SuggestionChip(onClick = { onPick(text) }, label = { Text(text) })
        }
    }
}

@Composable
private fun Composer(draft: String, onDraft: (String) -> Unit, onSend: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = onDraft,
            modifier = Modifier.weight(1f),
            placeholder = { Text("Say something") },
            singleLine = true,
        )
        TextButton(onClick = onSend, enabled = draft.isNotBlank()) { Text("Send") }
    }
}
