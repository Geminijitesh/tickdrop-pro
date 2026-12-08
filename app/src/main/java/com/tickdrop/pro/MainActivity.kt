package com.tickdrop.pro

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Calendar
import java.util.UUID

data class TaskItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val done: Boolean = false
)

data class CheckListBoard(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val colorIndex: Int = 0,
    val pinned: Boolean = false,
    val quickGrid: Boolean = false,
    val dailyReset: Boolean = false,
    val lastResetDate: String = LocalDate.now().toString(),
    val items: List<TaskItem> = emptyList()
)

val TickColors = listOf(
    Color(0xFFFBF39B),
    Color(0xFFBAE6FD),
    Color(0xFFFBCFE8),
    Color(0xFFBBF7D0),
    Color(0xFFDDD6FE),
    Color(0xFFFED7AA),
    Color(0xFFE2E8F0)
)

class TickStore(context: Context) {
    private val prefs = context.getSharedPreferences("tickdrop_pro_prefs", Context.MODE_PRIVATE)

    var isDarkMode: Boolean
        get() = prefs.getBoolean("dark_mode", false)
        set(v) = prefs.edit().putBoolean("dark_mode", v).apply()

    fun loadBoards(): List<CheckListBoard> {
        val raw = prefs.getString("boards", null)
        val today = LocalDate.now().toString()
        if (raw == null) {
            val sample = listOf(
                CheckListBoard(
                    title = "Today",
                    colorIndex = 0,
                    pinned = true,
                    items = listOf(
                        TaskItem(text = "PNC"),
                        TaskItem(text = "Rotation"),
                        TaskItem(text = "Mains mock"),
                        TaskItem(text = "Kinetics"),
                        TaskItem(text = "Solutions", done = true)
                    )
                )
            )
            saveBoards(sample)
            return sample
        }
        val arr = JSONArray(raw)
        val list = mutableListOf<CheckListBoard>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val dailyReset = o.optBoolean("dailyReset", false)
            val lastDate = o.optString("lastResetDate", today)
            val shouldReset = dailyReset && lastDate != today
            val itemsArr = o.optJSONArray("items") ?: JSONArray()
            val items = mutableListOf<TaskItem>()
            for (j in 0 until itemsArr.length()) {
                val io = itemsArr.getJSONObject(j)
                items.add(
                    TaskItem(
                        id = io.getString("id"),
                        text = io.getString("text"),
                        done = if (shouldReset) false else io.optBoolean("done", false)
                    )
                )
            }
            list.add(
                CheckListBoard(
                    id = o.getString("id"),
                    title = o.getString("title"),
                    colorIndex = o.optInt("colorIndex", 0),
                    pinned = o.optBoolean("pinned", false),
                    quickGrid = o.optBoolean("quickGrid", false),
                    dailyReset = dailyReset,
                    lastResetDate = today,
                    items = items
                )
            )
        }
        return list
    }

    fun saveBoards(boards: List<CheckListBoard>) {
        val arr = JSONArray()
        for (b in boards) {
            val itemsArr = JSONArray()
            for (it in b.items) {
                itemsArr.put(JSONObject().apply {
                    put("id", it.id)
                    put("text", it.text)
                    put("done", it.done)
                })
            }
            arr.put(JSONObject().apply {
                put("id", b.id)
                put("title", b.title)
                put("colorIndex", b.colorIndex)
                put("pinned", b.pinned)
                put("quickGrid", b.quickGrid)
                put("dailyReset", b.dailyReset)
                put("lastResetDate", b.lastResetDate)
                put("items", itemsArr)
            })
        }
        prefs.edit().putString("boards", arr.toString()).apply()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }
        setContent {
            TickDropApp()
        }
    }
}

@Composable
fun TickDropApp() {
    val ctx = LocalContext.current
    val store = remember { TickStore(ctx) }
    var boards by remember { mutableStateOf(store.loadBoards()) }
    var activeBoardId by remember { mutableStateOf(boards.firstOrNull()?.id) }
    var isDark by remember { mutableStateOf(store.isDarkMode) }
    val undoStack = remember { mutableStateListOf<List<CheckListBoard>>() }
    val redoStack = remember { mutableStateListOf<List<CheckListBoard>>() }

    LaunchedEffect(boards) {
        NotificationPinHelper.syncPinnedNotifications(ctx, boards)
    }

    fun commitBoards(next: List<CheckListBoard>) {
        undoStack.add(boards)
        if (undoStack.size > 30) undoStack.removeAt(0)
        redoStack.clear()
        boards = next
        store.saveBoards(next)
    }

    fun undo() {
        if (undoStack.isNotEmpty()) {
            redoStack.add(boards)
            val prev = undoStack.removeAt(undoStack.lastIndex)
            boards = prev
            store.saveBoards(prev)
        }
    }

    fun redo() {
        if (redoStack.isNotEmpty()) {
            undoStack.add(boards)
            val next = redoStack.removeAt(redoStack.lastIndex)
            boards = next
            store.saveBoards(next)
        }
    }

    val activeBoard = boards.find { it.id == activeBoardId }

    MaterialTheme {
        if (activeBoard == null) {
            BoardsHomeScreen(
                boards = boards,
                isDark = isDark,
                onToggleDark = { isDark = !isDark; store.isDarkMode = isDark },
                onOpenBoard = { activeBoardId = it.id },
                onAddBoard = { title, colorIdx ->
                    val nb = CheckListBoard(title = title, colorIndex = colorIdx)
                    commitBoards(listOf(nb) + boards)
                    activeBoardId = nb.id
                },
                onDeleteBoard = { id -> commitBoards(boards.filterNot { it.id == id }) }
            )
        } else {
            BoardDetailScreen(
                board = activeBoard,
                isDark = isDark,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                onBack = { activeBoardId = null },
                onToggleDark = { isDark = !isDark; store.isDarkMode = isDark },
                onUndo = { undo() },
                onRedo = { redo() },
                onUpdateBoard = { updated ->
                    commitBoards(boards.map { if (it.id == updated.id) updated else it })
                },
                onDeleteBoard = {
                    commitBoards(boards.filterNot { it.id == activeBoard.id })
                    activeBoardId = null
                }
            )
        }
    }
}

@Composable
fun BoardsHomeScreen(
    boards: List<CheckListBoard>,
    isDark: Boolean,
    onToggleDark: () -> Unit,
    onOpenBoard: (CheckListBoard) -> Unit,
    onAddBoard: (String, Int) -> Unit,
    onDeleteBoard: (String) -> Unit
) {
    var showNewDialog by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var newColor by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }

    val bg = if (isDark) Color(0xFF121214) else Color(0xFFFDFBF4)
    val fg = if (isDark) Color.White else Color(0xFF2B2B25)
    val sorted = boards
        .filter { search.isBlank() || it.title.contains(search, ignoreCase = true) }
        .sortedByDescending { it.pinned }

    Scaffold(
        containerColor = bg,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showNewDialog = true },
                containerColor = Color(0xFF333330),
                contentColor = Color.White,
                shape = RoundedCornerShape(18.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("New list")
            }
        }
    ) { pad ->
        Column(modifier = Modifier.fillMaxSize().padding(pad).padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("TickDrop Pro", color = fg, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("Unlimited lists • Notification shade pinning unlocked", color = fg.copy(alpha = 0.6f), fontSize = 11.sp)
                }
                IconButton(onClick = onToggleDark) {
                    Icon(if (isDark) Icons.Default.LightMode else Icons.Default.DarkMode, contentDescription = null, tint = fg)
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search lists...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.height(14.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(sorted, key = { it.id }) { b ->
                    val tint = TickColors[b.colorIndex % TickColors.size]
                    val cardBg = if (isDark) Color(0xFF1E1E22) else tint
                    val cardFg = if (isDark) Color.White else Color(0xFF2B2B25)
                    val doneCount = b.items.count { it.done }
                    Surface(
                        color = cardBg,
                        shape = RoundedCornerShape(16.dp),
                        border = if (isDark) BorderStroke(1.5.dp, tint.copy(alpha = 0.6f)) else null,
                        modifier = Modifier.fillMaxWidth().clickable { onOpenBoard(b) }
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (b.pinned) {
                                        Icon(Icons.Default.PushPin, contentDescription = null, tint = cardFg, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(b.title, color = cardFg, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Text("$doneCount / ${b.items.size} done", color = cardFg.copy(alpha = 0.7f), fontSize = 12.sp)
                            }
                            IconButton(onClick = { onDeleteBoard(b.id) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = cardFg.copy(alpha = 0.65f))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            title = { Text("New Checklist") },
            text = {
                Column {
                    OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text("List name") }, singleLine = true)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TickColors.forEachIndexed { idx, c ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (newColor == idx) 2.5.dp else 1.dp, Color.Black, CircleShape)
                                    .clickable { newColor = idx }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (newTitle.isNotBlank()) {
                        onAddBoard(newTitle.trim(), newColor)
                        newTitle = ""
                        showNewDialog = false
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun BoardDetailScreen(
    board: CheckListBoard,
    isDark: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onBack: () -> Unit,
    onToggleDark: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onUpdateBoard: (CheckListBoard) -> Unit,
    onDeleteBoard: () -> Unit
) {
    val ctx = LocalContext.current
    val baseTint = TickColors[board.colorIndex % TickColors.size]
    val bg = if (isDark) Color(0xFF141416) else baseTint
    val cardBg = if (isDark) Color(0xFF202024) else Color.Black.copy(alpha = 0.055f)
    val fg = if (isDark) Color(0xFFF3F3EE) else Color(0xFF33332B)
    val muted = fg.copy(alpha = 0.55f)

    var showAddDialog by remember { mutableStateOf(false) }
    var addText by remember { mutableStateOf("") }
    var editingItem by remember { mutableStateOf<TaskItem?>(null) }
    var editText by remember { mutableStateOf("") }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf(board.title) }
    var showPalette by remember { mutableStateOf(false) }

    val pending = board.items.filter { !it.done }
    val completed = board.items.filter { it.done }

    Scaffold(
        containerColor = bg,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = Color(0xFF353532),
                contentColor = Color.White,
                shape = RoundedCornerShape(18.dp)
            ) {
                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add task", fontWeight = FontWeight.Medium)
            }
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth().background(bg)) {
                if (showPalette) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TickColors.forEachIndexed { idx, c ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (board.colorIndex == idx) 2.5.dp else 1.dp, fg, CircleShape)
                                    .clickable { onUpdateBoard(board.copy(colorIndex = idx)) }
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Transparent,
                            border = BorderStroke(1.5.dp, fg),
                            modifier = Modifier.size(36.dp).clickable {
                                val allDone = board.items.all { it.done }
                                onUpdateBoard(board.copy(items = board.items.map { it.copy(done = !allDone) }))
                            }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color.Transparent,
                            border = BorderStroke(1.dp, muted),
                            modifier = Modifier.clickable { showPalette = !showPalette }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy((-6).dp)
                            ) {
                                Box(Modifier.size(16.dp).clip(CircleShape).background(TickColors[1]))
                                Box(Modifier.size(16.dp).clip(CircleShape).background(TickColors[2]))
                                Box(Modifier.size(16.dp).clip(CircleShape).background(TickColors[3]))
                                Spacer(Modifier.width(10.dp))
                                Text("Plus Unlocked", color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onToggleDark) {
                            Icon(if (isDark) Icons.Default.WbSunny else Icons.Default.DarkMode, contentDescription = null, tint = fg)
                        }
                        IconButton(onClick = onUndo, enabled = canUndo) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, tint = if (canUndo) fg else muted.copy(alpha = 0.35f))
                        }
                        IconButton(onClick = onRedo, enabled = canRedo) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = null, tint = if (canRedo) fg else muted.copy(alpha = 0.35f))
                        }
                    }
                }
            }
        }
    ) { pad ->
        Column(modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = fg)
                }
                Row {
                    IconButton(onClick = {
                        val cal = Calendar.getInstance()
                        TimePickerDialog(ctx, { _, h, m ->
                            val target = Calendar.getInstance().apply {
                                set(Calendar.HOUR_OF_DAY, h)
                                set(Calendar.MINUTE, m)
                                set(Calendar.SECOND, 0)
                                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
                            }
                            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                            val pi = PendingIntent.getBroadcast(
                                ctx, board.id.hashCode(),
                                Intent(ctx, ReminderReceiver::class.java).putExtra("title", board.title),
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )
                            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target.timeInMillis, pi)
                            Toast.makeText(ctx, String.format("Reminder set for %02d:%02d", h, m), Toast.LENGTH_SHORT).show()
                        }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show()
                    }) {
                        Icon(Icons.Default.NotificationsNone, contentDescription = null, tint = fg)
                    }
                    IconButton(onClick = {
                        val nextPinned = !board.pinned
                        onUpdateBoard(board.copy(pinned = nextPinned))
                        Toast.makeText(
                            ctx,
                            if (nextPinned) "Pinned to notification shade!" else "Unpinned from notifications",
                            Toast.LENGTH_SHORT
                        ).show()
                    }) {
                        Icon(Icons.Default.PushPin, contentDescription = null, tint = if (board.pinned) fg else muted)
                    }
                    IconButton(onClick = {
                        val shareTxt = buildString {
                            append(board.title).append("\n")
                            board.items.forEach { append(if (it.done) "[x] " else "[ ] ").append(it.text).append("\n") }
                        }
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareTxt)
                        }, "Share Checklist"))
                    }) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = fg)
                    }
                    IconButton(onClick = onDeleteBoard) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = fg)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    board.title,
                    color = fg,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { renameText = board.title; showRenameDialog = true }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = board.quickGrid,
                        onClick = { onUpdateBoard(board.copy(quickGrid = !board.quickGrid)) },
                        label = { Text("2-Col", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = board.dailyReset,
                        onClick = { onUpdateBoard(board.copy(dailyReset = !board.dailyReset)) },
                        label = { Text("Daily reset", fontSize = 11.sp) }
                    )
                }
            }

            if (board.quickGrid) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(board.items, key = { it.id }) { item ->
                        Surface(
                            color = cardBg,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                onUpdateBoard(board.copy(items = board.items.map {
                                    if (it.id == item.id) it.copy(done = !it.done) else it
                                }))
                            }
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (item.done) fg else Color.Transparent)
                                        .border(1.5.dp, if (item.done) fg else muted, RoundedCornerShape(5.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (item.done) Icon(Icons.Default.Check, contentDescription = null, tint = bg, modifier = Modifier.size(12.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    item.text,
                                    color = if (item.done) muted else fg,
                                    fontSize = 13.sp,
                                    textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(pending, key = { it.id }) { item ->
                        val idx = pending.indexOf(item)
                        Surface(
                            color = cardBg,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .border(1.5.dp, muted, RoundedCornerShape(6.dp))
                                        .clickable {
                                            onUpdateBoard(board.copy(items = board.items.map {
                                                if (it.id == item.id) it.copy(done = true) else it
                                            }))
                                        }
                                )
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    item.text,
                                    color = fg,
                                    fontSize = 15.sp,
                                    modifier = Modifier.weight(1f).clickable {
                                        editingItem = item
                                        editText = item.text
                                    }
                                )
                                if (idx > 0) {
                                    Icon(
                                        Icons.Default.KeyboardArrowUp,
                                        contentDescription = null,
                                        tint = muted,
                                        modifier = Modifier.size(20.dp).clickable {
                                            val reordered = pending.toMutableList()
                                            val moved = reordered.removeAt(idx)
                                            reordered.add(idx - 1, moved)
                                            onUpdateBoard(board.copy(items = reordered + completed))
                                        }
                                    )
                                }
                                Icon(Icons.Default.DragIndicator, contentDescription = null, tint = muted.copy(alpha = 0.7f), modifier = Modifier.size(20.dp))
                            }
                        }
                    }

                    if (completed.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Uncheck",
                                    color = muted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.clickable {
                                        onUpdateBoard(board.copy(items = board.items.map { it.copy(done = false) }))
                                    }
                                )
                                HorizontalDivider(modifier = Modifier.weight(1f).padding(horizontal = 10.dp), color = muted.copy(alpha = 0.25f))
                                Text(
                                    "Delete",
                                    color = muted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.clickable {
                                        onUpdateBoard(board.copy(items = board.items.filterNot { it.done }))
                                    }
                                )
                            }
                        }

                        items(completed, key = { it.id }) { item ->
                            Surface(
                                color = cardBg,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(fg)
                                            .clickable {
                                                onUpdateBoard(board.copy(items = board.items.map {
                                                    if (it.id == item.id) it.copy(done = false) else it
                                                }))
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = bg, modifier = Modifier.size(15.dp))
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Text(
                                        item.text,
                                        color = muted,
                                        fontSize = 15.sp,
                                        textDecoration = TextDecoration.LineThrough,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = null,
                                        tint = muted,
                                        modifier = Modifier.size(18.dp).clickable {
                                            onUpdateBoard(board.copy(items = board.items.filterNot { it.id == item.id }))
                                        }
                                    )
                                }
                            }
                        }

                        item {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                Text("${completed.size}/${board.items.size}", color = muted, fontSize = 12.sp)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(80.dp)) }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Task") },
            text = {
                OutlinedTextField(value = addText, onValueChange = { addText = it }, label = { Text("Task") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    if (addText.isNotBlank()) {
                        onUpdateBoard(board.copy(items = board.items + TaskItem(text = addText.trim())))
                        addText = ""
                        showAddDialog = false
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }

    if (editingItem != null) {
        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text("Edit Task") },
            text = {
                OutlinedTextField(value = editText, onValueChange = { editText = it }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    if (editText.isNotBlank()) {
                        onUpdateBoard(board.copy(items = board.items.map {
                            if (it.id == editingItem!!.id) it.copy(text = editText.trim()) else it
                        }))
                    }
                    editingItem = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingItem = null }) { Text("Cancel") } }
        )
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename List") },
            text = {
                OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    if (renameText.isNotBlank()) onUpdateBoard(board.copy(title = renameText.trim()))
                    showRenameDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") } }
        )
    }
}
