package com.varietytech.tradejournal

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val Green = Color(0xFF26A69A)
private val Red = Color(0xFFEF5350)
private val Amber = Color(0xFFFFB74D)
private val Muted = Color(0xFF8A939E)
private val Scheme = darkColorScheme(
    primary = Color(0xFF64B5F6),
    background = Color(0xFF0F1216),
    surface = Color(0xFF0F1216),
    surfaceContainer = Color(0xFF181C22),
    surfaceContainerHighest = Color(0xFF1E232A),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = Store(this).also { it.cleanPhotos() }
        setContent { MaterialTheme(colorScheme = Scheme) { Surface { App(store) } } }
    }
}

private fun resultColor(r: String) = when (r) { "Win" -> Green; "Loss" -> Red; "BE" -> Amber; else -> Muted }

private fun prettyDate(d: String) =
    runCatching { LocalDate.parse(d).format(DateTimeFormatter.ofPattern("EEE d MMM yyyy")) }.getOrDefault(d)

private fun fmt(v: Double, unit: String): String {
    val n = if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(v)
    return (if (v > 0) "+" else "") + "$n $unit"
}

@Composable
private fun App(store: Store) {
    var trades by remember { mutableStateOf(store.all()) }
    var editing by remember { mutableStateOf<Trade?>(null) }
    val e = editing
    if (e == null) {
        ListScreen(store, trades, onOpen = { editing = it }, onNew = { editing = Trade() }, reload = { trades = store.all() })
    } else key(e.id) {
        EditScreen(store, e, trades.map { it.pair }.distinct()) { editing = null; trades = store.all() }
    }
}

@Composable
private fun Chips(options: List<String>, selected: String, color: (String) -> Color = { Color.Unspecified }, onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val c = color(o)
            FilterChip(
                selected = o == selected, onClick = { onSelect(o) }, label = { Text(o) },
                colors = if (c == Color.Unspecified) FilterChipDefaults.filterChipColors()
                else FilterChipDefaults.filterChipColors(selectedContainerColor = c.copy(alpha = .25f), selectedLabelColor = c),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListScreen(store: Store, trades: List<Trade>, onOpen: (Trade) -> Unit, onNew: () -> Unit, reload: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("All") }
    var menu by remember { mutableStateOf(false) }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { store.exportTo(uri) }.isSuccess }
            toast(if (ok) "Backup saved" else "Backup failed")
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val n = withContext(Dispatchers.IO) { runCatching { store.importFrom(uri) }.getOrNull() }
            reload()
            toast(if (n != null) "Restored $n trades" else "Could not read that backup")
        }
    }

    val q = query.trim()
    val shown = trades.filter {
        (filter == "All" || it.result == filter) && (q.isEmpty() || it.pair.contains(q, true) || it.date.contains(q))
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Trade Journal", fontWeight = FontWeight.Bold) }, actions = {
                Box {
                    TextButton({ menu = true }) { Text("Backup") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Export backup (.zip)") }, {
                            menu = false; export.launch("trade-journal-${LocalDate.now()}.zip")
                        })
                        DropdownMenuItem({ Text("Restore from backup") }, {
                            menu = false; restore.launch(arrayOf("application/zip", "application/octet-stream"))
                        })
                    }
                }
            })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onNew, text = { Text("New trade") }, icon = { Text("+", fontSize = 22.sp) })
        },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Stats(shown) }
            item {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Search pair or date (2026-12)") })
            }
            item { Chips(listOf("All") + RESULTS, filter, ::resultColor) { filter = it } }
            if (shown.isEmpty()) item {
                Text(
                    if (trades.isEmpty()) "No trades yet. Tap New trade to log your first one." else "No trades match.",
                    color = Muted, modifier = Modifier.padding(vertical = 32.dp),
                )
            }
            items(shown, key = { it.id }) { TradeCard(it) { onOpen(it) } }
        }
    }
}

@Composable
private fun Stats(list: List<Trade>) {
    val closed = list.filter { it.result != "Open" }
    val wins = closed.count { it.result == "Win" }
    val rate = if (closed.isEmpty()) "–" else "${wins * 100 / closed.size}%"
    val net = closed.groupBy { it.unit }
        .mapNotNull { (u, l) -> l.mapNotNull { it.signedPnl }.takeIf { it.isNotEmpty() }?.sum()?.let { fmt(it, u) } }
        .joinToString("\n").ifEmpty { "–" }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Stat("Trades", "${list.size}", Modifier.weight(1f))
        Stat("Win rate", rate, Modifier.weight(1f))
        Stat("Net", net, Modifier.weight(1.5f))
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Surface(modifier.fillMaxHeight(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Muted)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TradeCard(t: Trade, onClick: () -> Unit) {
    Card(onClick, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t.pair, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(t.direction.uppercase(), style = MaterialTheme.typography.labelSmall,
                        color = if (t.direction == "Buy") Green else Red)
                }
                Text(prettyDate(t.date), style = MaterialTheme.typography.bodySmall, color = Muted)
                if (t.improvement.isNotBlank()) Text("Improve: ${t.improvement}", style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                val c = resultColor(t.result)
                Text(t.result, color = c, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(c.copy(alpha = .18f), RoundedCornerShape(6.dp)).padding(8.dp, 2.dp))
                t.signedPnl?.let { Text(fmt(it, t.unit), style = MaterialTheme.typography.bodySmall, color = c) }
            }
        }
    }
}

@Composable
private fun Section(title: String) =
    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditScreen(store: Store, original: Trade, pairs: List<String>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var t by remember { mutableStateOf(original) }
    val isNew = original.updated == 0L
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var pickFor by remember { mutableStateOf<String?>(null) }
    var viewing by remember { mutableStateOf<String?>(null) }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val slot = pickFor
        if (uri != null && slot != null) scope.launch {
            val name = withContext(Dispatchers.IO) { runCatching { store.importPhoto(uri) }.getOrNull() }
            if (name != null) t = t.copy(photos = t.photos + (slot to name)) else toast("Could not read that image")
        }
    }
    fun pick(slot: String) {
        pickFor = slot
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    fun back() { if (t != original) confirmDiscard = true else onClose() }
    fun save() {
        if (t.pair.isBlank()) return toast("Add the pair first")
        store.save(t.copy(pair = t.pair.trim()))
        toast("Saved")
        onClose()
    }
    BackHandler { back() }

    @Composable
    fun Photo(slot: String) {
        val name = t.photos[slot]
        if (name == null) OutlinedButton({ pick(slot) }, Modifier.fillMaxWidth()) { Text("Attach chart photo") }
        else Column {
            val bmp = rememberBitmap(File(store.photosDir, name), 1200)
            Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black)
                .clickable { viewing = name }) {
                bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ pick(slot) }) { Text("Replace") }
                TextButton({ t = t.copy(photos = t.photos - slot) }) { Text("Remove", color = Red) }
                Spacer(Modifier.weight(1f))
                Text("Tap photo to zoom", style = MaterialTheme.typography.labelSmall, color = Muted)
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { TextButton(::back) { Text("←", fontSize = 22.sp) } },
            title = { Text(if (isNew) "New trade" else t.pair.ifBlank { "Trade" }) },
            actions = { TextButton(::save) { Text("Save", fontWeight = FontWeight.Bold) } },
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("Trade")
            OutlinedTextField(t.pair, { t = t.copy(pair = it.uppercase()) }, Modifier.fillMaxWidth(),
                label = { Text("Pair") }, placeholder = { Text("EURUSD, XAUUSD, BTCUSDT…") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
            val suggestions = pairs.filter { it != t.pair && it.contains(t.pair, true) }.take(12)
            if (suggestions.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.forEach { p -> AssistChip({ t = t.copy(pair = p) }, { Text(p) }) }
            }
            OutlinedCard(onClick = { pickDate = true }, Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Date", style = MaterialTheme.typography.labelMedium, color = Muted)
                        Text(prettyDate(t.date), style = MaterialTheme.typography.bodyLarge)
                    }
                    Text("Change", color = MaterialTheme.colorScheme.primary)
                }
            }
            Chips(listOf("Buy", "Sell"), t.direction, { if (it == "Buy") Green else Red }) { t = t.copy(direction = it) }

            Section("Analysis")
            TIMEFRAMES.forEach { tf ->
                Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tf, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        OutlinedTextField(t.analysis[tf].orEmpty(), { t = t.copy(analysis = t.analysis + (tf to it)) },
                            Modifier.fillMaxWidth(), minLines = 2, placeholder = { Text("Trend, structure, key levels…") })
                        Photo(tf)
                    }
                }
            }

            Section("How it turned out")
            Chips(RESULTS, t.result, ::resultColor) { t = t.copy(result = it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(t.pnl, { v -> if (v.matches(Regex("\\d*\\.?\\d*"))) t = t.copy(pnl = v) },
                    Modifier.width(140.dp), label = { Text("Profit / loss") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Chips(UNITS, t.unit) { t = t.copy(unit = it) }
            }
            Text("Type the amount only. A Loss is counted as negative.", style = MaterialTheme.typography.labelSmall, color = Muted)
            OutlinedTextField(t.outcome, { t = t.copy(outcome = it) }, Modifier.fillMaxWidth(), minLines = 3,
                label = { Text("What happened") })
            Photo(OUTCOME)

            Section("Improvement")
            OutlinedTextField(t.improvement, { t = t.copy(improvement = it) }, Modifier.fillMaxWidth(), minLines = 3,
                label = { Text("What to do better next time") })

            Spacer(Modifier.height(8.dp))
            Button(::save, Modifier.fillMaxWidth().height(52.dp)) { Text("Save trade") }
            if (!isNew) OutlinedButton({ confirmDelete = true }, Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Red)) { Text("Delete trade") }
        }
    }

    if (pickDate) {
        val st = rememberDatePickerState(runCatching { LocalDate.parse(t.date).toEpochDay() * 86_400_000L }.getOrNull())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton({
                    st.selectedDateMillis?.let { t = t.copy(date = LocalDate.ofEpochDay(it / 86_400_000L).toString()) }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(st) }
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("Discard changes?") },
        confirmButton = { TextButton(onClose) { Text("Discard", color = Red) } },
        dismissButton = { TextButton({ confirmDiscard = false }) { Text("Keep editing") } },
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this trade?") },
        text = { Text("Its notes and photos are removed from the phone.") },
        confirmButton = { TextButton({ store.delete(original); onClose() }) { Text("Delete", color = Red) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
    viewing?.let { PhotoViewer(File(store.photosDir, it)) { viewing = null } }
}

@Composable
private fun rememberBitmap(file: File, max: Int): ImageBitmap? =
    produceState<ImageBitmap?>(null, file, max) {
        value = withContext(Dispatchers.IO) { runCatching { loadBitmap(file, max)?.asImageBitmap() }.getOrNull() }
    }.value

@Composable
private fun PhotoViewer(file: File, onClose: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        val bmp = rememberBitmap(file, 4096)
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = 1f; offset = Offset.Zero }) }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 8f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                },
        ) {
            bmp?.let {
                Image(it, null, Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale,
                    translationX = offset.x, translationY = offset.y), contentScale = ContentScale.Fit)
            }
            TextButton(onClose, Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(8.dp)) {
                Text("Close", color = Color.White)
            }
        }
    }
}
