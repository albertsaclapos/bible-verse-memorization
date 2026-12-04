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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val verses = try {
            val json = JSONArray(assets.open("verses.json").bufferedReader().readText())
            (0 until json.length()).map { i ->
                val item = json.getJSONObject(i)
                val variantsJson = item.optJSONArray("variants")
                val variants = if (variantsJson != null) {
                    (0 until variantsJson.length()).map { j ->
                        val variant = variantsJson.getJSONObject(j)
                        VerseVariant(
                            variant.optString("translation", "Ang Dating Biblia"),
                            variant.getString("text")
                        )
                    }
                } else {
                    listOf(
                        VerseVariant(
                            item.optString("translation", "Ang Dating Biblia"),
                            item.getString("text")
                        )
                    )
                }
                Verse(
                    item.getInt("id"),
                    item.getString("reference"),
                    variants
                )
            }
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
    var selectedCount by remember { mutableIntStateOf(10) }
    var questions by remember { mutableStateOf(emptyList<Verse>()) }
    var index by remember { mutableIntStateOf(0) }
    var answer by remember { mutableStateOf("") }
    var score by remember { mutableIntStateOf(0) }
    var checked by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }

    val current = questions.getOrNull(index)
    fun normalize(value: String) = value.trim().replace(Regex("\\s+"), " ")
    val correct = current?.variants?.any {
        normalize(it.text).equals(normalize(answer), ignoreCase = true)
    } == true

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Bible Verse Memorization", style = MaterialTheme.typography.headlineMedium)
        Text("Practice remembering Bible verses.")

        if (!started) {
            Text("Choose the number of verses", style = MaterialTheme.typography.titleMedium)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(10, 25, 50).forEach { count ->
                    FilterChip(
                        selected = selectedCount == count,
                        onClick = { selectedCount = count },
                        label = { Text("$count") }
                    )
                }
            }

            Text("${verses.size} verses currently in your database.")

            Button(
                onClick = {
                    questions = verses.shuffled().take(selectedCount)
                    index = 0
                    score = 0
                    answer = ""
                    checked = false
                    finished = false
                    started = true
                },
                enabled = verses.size >= selectedCount
            ) {
                Text("Start quiz")
            }

            if (verses.size < selectedCount) {
                Text("Your database needs at least $selectedCount verses to start this quiz.")
            }
        } else if (finished) {
            Text("Quiz completed!", style = MaterialTheme.typography.headlineSmall)
            Text("Your score: $score / ${questions.size}")
            Button(onClick = { started = false }) {
                Text("Back to menu")
            }
        } else if (current != null) {
            Text("Question ${index + 1} of ${questions.size}")
            Text("Score: $score")
            Text(current.reference, style = MaterialTheme.typography.headlineSmall)
            Text(
                current.variants.map { it.translation }.distinct().joinToString(" / "),
                style = MaterialTheme.typography.bodySmall
            )

            OutlinedTextField(
                value = answer,
                onValueChange = { if (!checked) answer = it },
                label = { Text("Type the verse here") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
                enabled = !checked
            )

            if (checked) {
                Text(if (correct) "Correct!" else "Not quite. Here are the accepted verse versions:")
                if (!correct) {
                    current.variants.forEach { variant ->
                        Text(variant.translation, style = MaterialTheme.typography.labelMedium)
                        Text(variant.text)
                    }
                }
            }

            Button(
                onClick = {
                    if (!checked) {
                        if (correct) score++
                        checked = true
                    } else {
                        index++
                        answer = ""
                        checked = false
                        if (index >= questions.size) finished = true
                    }
                },
                enabled = checked || answer.isNotBlank()
            ) {
                Text(if (checked) "Next" else "Check answer")
            }
        }
    }
}
