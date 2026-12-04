package com.albertsaclapos.bibleversequiz

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray

data class VerseVariant(
    val translation: String,
    val text: String
)

data class Verse(
    val id: Int,
    val reference: String,
    val variants: List<VerseVariant>
)

data class QuizQuestion(
    val verse: Verse,
    val variant: VerseVariant
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val verses = try {
            val json = JSONArray(assets.open("verses.json").bufferedReader().use { it.readText() })
            (0 until json.length()).map { i ->
                val item = json.getJSONObject(i)
                val variantsJson = item.getJSONArray("variants")
                val variants = (0 until variantsJson.length()).map { j ->
                    val variant = variantsJson.getJSONObject(j)
                    VerseVariant(
                        variant.optString("translation", "Ang Dating Biblia"),
                        variant.getString("text")
                    )
                }
                Verse(item.getInt("id"), item.getString("reference"), variants)
            }.filter { it.variants.isNotEmpty() }
        } catch (_: Exception) {
            emptyList()
        }

        setContent {
            MaterialTheme {
                QuizScreen(verses)
            }
        }
    }
}

@Composable
fun QuizScreen(verses: List<Verse>) {
    var selectedCount by remember { mutableIntStateOf(25) }
    var questions by remember { mutableStateOf(emptyList<QuizQuestion>()) }
    var index by remember { mutableIntStateOf(0) }
    var remembered by remember { mutableIntStateOf(0) }
    var forgotten by remember { mutableIntStateOf(0) }
    var forgottenQuestions by remember { mutableStateOf(emptyList<QuizQuestion>()) }
    var revealed by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    val current = questions.getOrNull(index)
    val questionOptions = listOf(25, 50, 100, -1)

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Bible Verse Memorization", style = MaterialTheme.typography.headlineMedium)
        Text("Read the verse, try to remember its Bible reference, then reveal the answer.")

        if (!started) {
            Text("Choose the number of verses", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                questionOptions.forEach { count ->
                    val label = if (count == -1) "All" else count.toString()
                    FilterChip(
                        selected = selectedCount == count,
                        onClick = { selectedCount = count },
                        enabled = if (count == -1) verses.isNotEmpty() else verses.size >= count,
                        label = { Text(label) }
                    )
                }
            }
            Text("${verses.size} verses available.")
            Button(
                onClick = {
                    val amount = if (selectedCount == -1) verses.size else selectedCount
                    questions = verses.shuffled().take(amount).map { verse ->
                        QuizQuestion(verse, verse.variants.first())
                    }
                    index = 0
                    remembered = 0
                    forgotten = 0
                    forgottenQuestions = emptyList()
                    revealed = false
                    finished = false
                    started = true
                },
                enabled = verses.isNotEmpty() && (selectedCount == -1 || verses.size >= selectedCount)
            ) {
                Text("Start quiz")
            }
        } else if (finished) {
            Text("Quiz completed!", style = MaterialTheme.typography.headlineSmall)
            Text("Score: $remembered / ${questions.size}", style = MaterialTheme.typography.titleLarge)
            Text("Remembered: $remembered")
            Text("Forgot: $forgotten")

            if (forgottenQuestions.isNotEmpty()) {
                Text("Verses to review", style = MaterialTheme.typography.titleMedium)
                forgottenQuestions.forEach { item ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.verse.reference, style = MaterialTheme.typography.titleMedium)
                            Text(item.variant.translation, style = MaterialTheme.typography.labelMedium)
                            Text(item.variant.text)
                        }
                    }
                }
            } else {
                Text("Great work! You remembered every verse.")
            }
            Button(onClick = { started = false }) {
                Text("Back to menu")
            }
        } else if (current != null) {
            Text("Question ${index + 1} of ${questions.size}")
            Text("Remembered: $remembered    Forgot: $forgotten")
            Text(current.variant.translation, style = MaterialTheme.typography.labelMedium)
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    current.variant.text,
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            if (revealed) {
                Text("Correct Bible reference:", style = MaterialTheme.typography.labelLarge)
                Text(current.verse.reference, style = MaterialTheme.typography.headlineSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            remembered++
                            index++
                            revealed = false
                            if (index >= questions.size) finished = true
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Remembered")
                    }
                    OutlinedButton(
                        onClick = {
                            forgotten++
                            forgottenQuestions = forgottenQuestions + current
                            index++
                            revealed = false
                            if (index >= questions.size) finished = true
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Forgot")
                    }
                }
            } else {
                Button(onClick = { revealed = true }) {
                    Text("Reveal Answer")
                }
            }
        }
    }
}
