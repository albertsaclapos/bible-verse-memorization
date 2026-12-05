package com.albertsaclapos.bibleversequiz

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlinx.coroutines.delay

data class VerseVariant(val translation: String, val text: String)
data class Verse(val id: Int, val reference: String, val variants: List<VerseVariant>)
data class QuizQuestion(val verse: Verse, val variant: VerseVariant)
data class VerseStats(val attempts: Int = 0, val remembered: Int = 0)
data class QuizRecord(val range: String, val total: Int, val remembered: Int, val date: Long, val durationMillis: Long = 0L)

private fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) String.format("%d:%02d:%02d", hours, minutes, seconds)
    else String.format("%02d:%02d", minutes, seconds)
}
data class UserProfile(val id: String, val name: String, val stats: Map<Int, VerseStats> = emptyMap(), val history: List<QuizRecord> = emptyList())

private fun readProfiles(context: Context): List<UserProfile> = try {
    val a = JSONArray(context.getSharedPreferences("bible_quiz", 0).getString("profiles", "[]"))
    (0 until a.length()).map { i ->
        val o = a.getJSONObject(i)
        val s = o.optJSONObject("stats") ?: JSONObject()
        val stats = mutableMapOf<Int, VerseStats>()
        s.keys().forEach { k -> val v = s.getJSONObject(k); stats[k.toInt()] = VerseStats(v.optInt("attempts"), v.optInt("remembered")) }
        val h = o.optJSONArray("history") ?: JSONArray()
        val history = (0 until h.length()).map { j ->
            val v = h.getJSONObject(j)
            QuizRecord(v.optString("range"), v.optInt("total"), v.optInt("remembered"), v.optLong("date"), v.optLong("durationMillis", 0L))
        }
        UserProfile(o.getString("id"), o.getString("name"), stats, history)
    }
} catch (_: Exception) { emptyList() }

private fun writeProfiles(context: Context, profiles: List<UserProfile>, active: String?) {
    val a = JSONArray()
    profiles.forEach { p ->
        val s = JSONObject()
        p.stats.forEach { (id, v) -> s.put(id.toString(), JSONObject().put("attempts", v.attempts).put("remembered", v.remembered)) }
        val h = JSONArray()
        p.history.forEach { v -> h.put(JSONObject().put("range", v.range).put("total", v.total).put("remembered", v.remembered).put("date", v.date).put("durationMillis", v.durationMillis)) }
        a.put(JSONObject().put("id", p.id).put("name", p.name).put("stats", s).put("history", h))
    }
    context.getSharedPreferences("bible_quiz", Context.MODE_PRIVATE).edit().putString("profiles", a.toString()).putString("active", active).apply()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val verses = try {
            val a = JSONArray(assets.open("verses.json").bufferedReader().use { it.readText() })
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val v = o.getJSONArray("variants")
                val variants = (0 until v.length()).map { j ->
                    val item = v.getJSONObject(j)
                    VerseVariant(item.optString("translation", "Ang Dating Biblia"), item.getString("text"))
                }
                Verse(o.getInt("id"), o.getString("reference"), variants)
            }.filter { it.variants.isNotEmpty() }
        } catch (_: Exception) { emptyList() }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Color.Black, surface = Color(0xFF151515), primary = Color.White,
                onPrimary = Color.Black, onBackground = Color.White, onSurface = Color.White
            )) {
                Surface(Modifier.fillMaxSize(), color = Color.Black) { MemorizationApp(verses) }
            }
        }
    }
}

@Composable
fun MemorizationApp(verses: List<Verse>) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var profiles by remember { mutableStateOf(readProfiles(context)) }
    var activeId by remember { mutableStateOf(context.getSharedPreferences("bible_quiz", 0).getString("active", null)) }
    val profile = profiles.firstOrNull { it.id == activeId }
    var page by remember { mutableStateOf(if (profile == null) "profiles" else "home") }
    var name by remember { mutableStateOf("") }
    var createDialog by remember { mutableStateOf(false) }
    var exitDialog by remember { mutableStateOf(false) }
    var switchProfileDialog by remember { mutableStateOf(false) }
    var deleteProfileDialog by remember { mutableStateOf(false) }
    var size by remember { mutableIntStateOf(25) }
    var questions by remember { mutableStateOf(emptyList<QuizQuestion>()) }
    var range by remember { mutableStateOf("") }
    var index by remember { mutableIntStateOf(0) }
    var remembered by remember { mutableIntStateOf(0) }
    var forgotten by remember { mutableIntStateOf(0) }
    var missed by remember { mutableStateOf(emptyList<QuizQuestion>()) }
    var revealed by remember { mutableStateOf(false) }
    var elapsedMillis by remember { mutableLongStateOf(0L) }
    var timerStartedAt by remember { mutableLongStateOf(0L) }
    var timerTick by remember { mutableIntStateOf(0) }

    fun save(list: List<UserProfile>, active: String? = activeId) {
        profiles = list
        writeProfiles(context, list, active)
    }
    fun changeProfile(block: (UserProfile) -> UserProfile) {
        val p = profile ?: return
        save(profiles.map { if (it.id == p.id) block(it) else it })
    }
    fun start(start: Int, count: Int) {
        questions = verses.filter { it.id in start..(start + count - 1) }.sortedBy { it.id }.shuffled()
            .map { QuizQuestion(it, it.variants.first()) }
        range = start.toString() + "–" + (start + count - 1)
        index = 0; remembered = 0; forgotten = 0; missed = emptyList(); revealed = false; elapsedMillis = 0L; timerStartedAt = System.currentTimeMillis(); page = "quiz"
    }
    fun answer(ok: Boolean) {
        val q = questions.getOrNull(index) ?: return
        val p = profile ?: return
        val old = p.stats[q.verse.id] ?: VerseStats()
        val stats = p.stats + (q.verse.id to VerseStats(old.attempts + 1, old.remembered + if (ok) 1 else 0))
        if (ok) remembered++ else { forgotten++; missed = missed + q }
        val next = index + 1
        changeProfile { it.copy(stats = stats) }
        index = next; revealed = false
        if (next >= questions.size) {
            val finalDuration = elapsedMillis + (System.currentTimeMillis() - timerStartedAt).coerceAtLeast(0L)
            elapsedMillis = finalDuration; timerStartedAt = 0L
            changeProfile { it.copy(history = it.history + QuizRecord(range, questions.size, remembered, System.currentTimeMillis(), finalDuration)) }
            page = "results"
        }
    }

    LaunchedEffect(page, timerStartedAt) {
        while (page == "quiz" && timerStartedAt > 0L) {
            delay(1000L)
            timerTick++
        }
    }

    BackHandler(enabled = page == "quiz") { exitDialog = true }
    if (createDialog) AlertDialog(
        onDismissRequest = { createDialog = false },
        title = { Text("Create profile") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Profile name") }, singleLine = true) },
        confirmButton = { TextButton(onClick = {
            if (name.isNotBlank()) {
                val p = UserProfile(UUID.randomUUID().toString(), name.trim())
                save(profiles + p, p.id); activeId = p.id; name = ""; createDialog = false; page = "home"
            }
        }) { Text("Create") } },
        dismissButton = { TextButton(onClick = { createDialog = false }) { Text("Cancel") } }
    )
    if (deleteProfileDialog) AlertDialog(
        onDismissRequest = { deleteProfileDialog = false },
        title = { Text("Delete profile?") },
        text = { Text("This will permanently delete " + (profile?.name ?: "this profile") + " and its quiz statistics on this device.") },
        confirmButton = { TextButton(onClick = {
            val remaining = profiles.filterNot { it.id == activeId }
            save(remaining, null); activeId = null; questions = emptyList(); index = 0; remembered = 0; forgotten = 0; missed = emptyList(); revealed = false; deleteProfileDialog = false; page = "profiles"
        }) { Text("Delete profile", color = Color.Red) } },
        dismissButton = { TextButton(onClick = { deleteProfileDialog = false }) { Text("Cancel") } }
    )
    if (switchProfileDialog) AlertDialog(
        onDismissRequest = { switchProfileDialog = false },
        title = { Text("Switch profile?") },
        text = { Text("You have a paused quiz. Switching profiles will discard that unfinished quiz so its answers cannot be saved to the wrong profile.") },
        confirmButton = { TextButton(onClick = { switchProfileDialog = false; questions = emptyList(); index = 0; remembered = 0; forgotten = 0; missed = emptyList(); revealed = false; page = "profiles" }) { Text("Discard and switch") } },
        dismissButton = { TextButton(onClick = { switchProfileDialog = false }) { Text("Keep quiz") } }
    )
    if (exitDialog) AlertDialog(
        onDismissRequest = { exitDialog = false },
        title = { Text("Pause quiz?") },
        text = { Text("Your quiz will remain available on the home screen while the app stays open.") },
        confirmButton = { TextButton(onClick = {
            if (timerStartedAt > 0L) elapsedMillis += (System.currentTimeMillis() - timerStartedAt).coerceAtLeast(0L)
            timerStartedAt = 0L; exitDialog = false; page = "home"
        }) { Text("Pause quiz") } },
        dismissButton = { TextButton(onClick = { exitDialog = false }) { Text("Continue") } }
    )

    when (page) {
        "profiles" -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("User profiles", style = MaterialTheme.typography.headlineMedium)
            Text("Profiles and scores are stored locally on this device.")
            profiles.forEach { p ->
                OutlinedButton(onClick = { activeId = p.id; writeProfiles(context, profiles, p.id); page = "home" }, modifier = Modifier.fillMaxWidth()) {
                    Text((if (p.id == activeId) "✓  " else "") + p.name)
                }
            }
            Button(onClick = { createDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("Create profile") }
        }
        "home" -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Bible Verse Memorization", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            Text("Profile: " + (profile?.name ?: ""))
            Spacer(Modifier.height(24.dp))
            Button(onClick = { page = "sizes" }, modifier = Modifier.fillMaxWidth()) { Text("Start new quiz") }
            if (questions.isNotEmpty() && index < questions.size) OutlinedButton(onClick = { timerStartedAt = System.currentTimeMillis(); page = "quiz" }, modifier = Modifier.fillMaxWidth()) { Text("Resume quiz (" + (index + 1) + "/" + questions.size + ")") }
            OutlinedButton(onClick = { page = "stats" }, modifier = Modifier.fillMaxWidth()) { Text("Memory statistics") }
            OutlinedButton(onClick = { if (questions.isNotEmpty() && index < questions.size) switchProfileDialog = true else page = "profiles" }, modifier = Modifier.fillMaxWidth()) { Text("Switch profile") }
            TextButton(onClick = { deleteProfileDialog = true }) { Text("Delete this profile", color = Color.Red) }
        }
        "sizes" -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = { page = "home" }) { Text("← Back") }
            Text("Choose quiz size", style = MaterialTheme.typography.headlineSmall)
            listOf(25, 50, 100, 500).forEach { n ->
                Button(onClick = { size = n; page = "ranges" }, enabled = verses.size >= n, modifier = Modifier.fillMaxWidth()) {
                    Text(if (n == 500) "500 verses (all)" else n.toString() + " verses")
                }
            }
        }
        "ranges" -> {
            val starts = if (size == 500) listOf(1) else (1..500 step size).toList()
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = { page = "sizes" }) { Text("← Back") }
                Text("Choose numbered range", style = MaterialTheme.typography.headlineSmall)
                starts.forEach { first ->
                    Button(onClick = { start(first, size) }, modifier = Modifier.fillMaxWidth()) {
                        Text(first.toString() + "–" + (first + size - 1))
                    }
                }
            }
        }
        "quiz" -> {
            val current = questions.getOrNull(index)
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { exitDialog = true }) { Text("← Back") }
                    Text((index + 1).toString() + " / " + questions.size)
                    Text("Time: " + formatDuration(elapsedMillis + if (timerStartedAt > 0L) (System.currentTimeMillis() - timerStartedAt).coerceAtLeast(0L) else 0L) + timerTick.toLong().let { if (it == Long.MIN_VALUE) "" else "" })
                }
                Text("Remember the Bible reference", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                if (current != null) {
                    Card(Modifier.fillMaxWidth().heightIn(max = 380.dp), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Text(current.variant.text, Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), color = Color.Black, style = MaterialTheme.typography.bodyLarge)
                    }
                    if (revealed) {
                        Spacer(Modifier.height(12.dp))
                        Text("Correct Bible reference", color = Color.LightGray)
                        Text(current.verse.reference, style = MaterialTheme.typography.headlineSmall)
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("Remembered: " + remembered + "     Forgot: " + forgotten, color = Color.LightGray)
                Spacer(Modifier.height(10.dp))
                if (!revealed) Button(onClick = { revealed = true }, Modifier.fillMaxWidth().height(54.dp)) { Text("Reveal Answer") }
                else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { answer(true) }, Modifier.weight(1f).height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32), contentColor = Color.White)) { Text("Remembered") }
                    Button(onClick = { answer(false) }, Modifier.weight(1f).height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828), contentColor = Color.White)) { Text("Forgot") }
                }
            }
        }
        "results" -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Quiz completed!", style = MaterialTheme.typography.headlineMedium)
            Text("Range: " + range)
            Text("Remembered: " + remembered)
            Text("Forgot: " + forgotten)
            Text("Accuracy: " + (if (questions.isEmpty()) 0 else remembered * 100 / questions.size) + "%")
            Text("Time taken: " + formatDuration(elapsedMillis))
            Text("Verses to review", style = MaterialTheme.typography.titleMedium)
            missed.forEach { q ->
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(q.verse.reference, color = Color.Black, style = MaterialTheme.typography.titleMedium)
                        Text(q.variant.translation, color = Color.DarkGray)
                        Text(q.variant.text, color = Color.Black)
                    }
                }
            }
            Button(onClick = { page = "home"; questions = emptyList() }, Modifier.fillMaxWidth()) { Text("Back to home") }
            OutlinedButton(onClick = { page = "sizes" }, Modifier.fillMaxWidth()) { Text("Start another quiz") }
        }
        "stats" -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = { page = "home" }) { Text("← Back") }
            Text("Memory statistics", style = MaterialTheme.typography.headlineSmall)
            Text("Profile: " + (profile?.name ?: ""))
            val attempts = profile?.stats?.values?.sumOf { it.attempts } ?: 0
            val good = profile?.stats?.values?.sumOf { it.remembered } ?: 0
            Text("Overall accuracy: " + (if (attempts == 0) 0 else good * 100 / attempts) + "%")
            Text("Total answers: " + attempts)
            Text("Accuracy by numbered range", style = MaterialTheme.typography.titleMedium)
            listOf(25, 50, 100, 500).forEach { n ->
                val starts = if (n == 500) listOf(1) else (1..500 step n).toList()
                starts.forEach { first ->
                    val range = first.toString() + "–" + (first + n - 1)
                    val subset = profile?.stats?.filterKeys { it in first..(first + n - 1) }?.values ?: emptyList()
                    val attempted = subset.sumOf { it.attempts }
                    val correct = subset.sumOf { it.remembered }.coerceAtMost(n)
                    val fastest = profile?.history
                        ?.filter { it.range == range && it.durationMillis > 0L }
                        ?.minOfOrNull { it.durationMillis }
                    if (attempted > 0) {
                        val accuracy = correct * 100 / n
                        val fastestText = fastest?.let { " • Fastest: " + formatDuration(it) } ?: " • Fastest: —"
                        Text(range + ": " + accuracy + "% (" + correct + "/" + n + ")" + fastestText)
                    }
                }
            }
        }
    }
}
