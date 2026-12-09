package app.tidybox

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material.icons.filled.Lock
import java.time.LocalDateTime
import java.time.format.FormatStyle
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.material3.SnackbarResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.tidybox.db.RecentTx
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import app.tidybox.db.TidyBoxDb
import app.tidybox.db.TxDetail
import app.tidybox.engine.TxType
import app.tidybox.engine.knownCategories
import app.tidybox.sms.backfill
import app.tidybox.sms.seenSenders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Currency
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TidyTheme { App() } }
    }
}

private val PERMS = arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
private val EXPENSE = setOf("PURCHASE", "BILL", "GOV", "ATM_OUT", "TRANSFER_OUT", "INVESTMENT")
private val INCOME = setOf("SALARY", "DEPOSIT", "TRANSFER_IN", "REFUND")
private const val DAY = 86_400_000L

private fun RecentTx.month(): String =
    occurred_at?.take(7) ?: SimpleDateFormat("yyyy-MM", Locale.US).format(Date(received_at))

// ---------------------------------------------------------------- look
// A ledger, not a neon wallet: ink on cool paper, one brand green, brick for money out. The same
// on every phone (no wallpaper-derived colours), so screenshots and support match what users see.
private val Green = Color(0xFF146C5A)
private val GreenSoft = Color(0xFFD5EDE3)
private val Brick = Color(0xFFB9422C)
private val Ink = Color(0xFF16201B)
private val Paper = Color(0xFFF6F7F5)
private val PaperRaised = Color(0xFFFFFFFF)
private val Mist = Color(0xFFE6EAE7)
private val Night = Color(0xFF0C100F)
private val NightRaised = Color(0xFF161B1A)
private val NightMist = Color(0xFF232A2B)

private val LightScheme = lightColorScheme(
    primary = Green, onPrimary = Color.White, primaryContainer = GreenSoft, onPrimaryContainer = Ink,
    secondaryContainer = GreenSoft, onSecondaryContainer = Ink, tertiary = Green,
    error = Brick, background = Paper, onBackground = Ink, surface = Paper, onSurface = Ink,
    surfaceVariant = Mist, onSurfaceVariant = Color(0xFF5B6660), outlineVariant = Mist,
    surfaceContainer = PaperRaised, surfaceContainerHigh = PaperRaised, surfaceContainerLow = PaperRaised,
    inverseSurface = Ink, inverseOnSurface = Paper, inversePrimary = Color(0xFF7FD1B4),
)
private val DarkScheme = darkColorScheme(
    primary = Color(0xFF7FD1B4), onPrimary = Ink, primaryContainer = Color(0xFF1E4A3F), onPrimaryContainer = Color(0xFFD5EDE3),
    secondaryContainer = Color(0xFF1E4A3F), onSecondaryContainer = Color(0xFFD5EDE3), tertiary = Color(0xFF7FD1B4),
    error = Color(0xFFF0907A), background = Night, onBackground = Color(0xFFEDEFEE), surface = Night, onSurface = Color(0xFFEDEFEE),
    surfaceVariant = NightMist, onSurfaceVariant = Color(0xFFA5AFAA), outlineVariant = NightMist,
    surfaceContainer = NightRaised, surfaceContainerHigh = NightMist, surfaceContainerLow = NightRaised,
    inverseSurface = Color(0xFFEDEFEE), inverseOnSurface = Ink, inversePrimary = Green,
)

/** Money is set in tabular figures so columns of amounts line up. */
private val TextStyle.tabular get() = copy(fontFeatureSettings = "tnum")

// Geist (OFL, assets/geist-OFL.txt), bundled: no font download, the app has no network.
// Arabic glyphs fall back to the system font per character.
private val Geist = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
)

@Composable
private fun TidyTheme(content: @Composable () -> Unit) {
    val base = MaterialTheme.typography
    fun TextStyle.g(w: FontWeight = FontWeight.Normal, track: Float? = null) =
        copy(fontFamily = Geist, fontWeight = w, letterSpacing = track?.sp ?: letterSpacing)
    val typography = base.copy(
        displayMedium = base.displayMedium.g(FontWeight.SemiBold, -1.5f),
        displaySmall = base.displaySmall.g(FontWeight.SemiBold, -1.2f).copy(lineHeight = 40.sp),
        headlineSmall = base.headlineSmall.g(FontWeight.Medium, -0.4f),
        titleLarge = base.titleLarge.g(FontWeight.SemiBold, -0.3f),
        titleMedium = base.titleMedium.g(FontWeight.Medium),
        titleSmall = base.titleSmall.g(FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.g(FontWeight.Medium), bodyMedium = base.bodyMedium.g(), bodySmall = base.bodySmall.g(),
        labelLarge = base.labelLarge.g(FontWeight.Medium), labelMedium = base.labelMedium.g(FontWeight.Medium), labelSmall = base.labelSmall.g(FontWeight.Medium, 0.3f),
    )
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkScheme else LightScheme, typography = typography, content = content)
}

// Category colours: one per category, used for the bar, the avatar tint and the chip dot.
private val CATEGORY_COLOR = mapOf(
    "Cash" to Color(0xFF6B7280), "Finance" to Color(0xFF3B5BDB), "Food" to Color(0xFFE8590C), "Fuel" to Color(0xFF7A5230),
    "Government" to Color(0xFF495057), "Groceries" to Color(0xFF2F9E44), "Health" to Color(0xFFE03131), "Income" to Color(0xFF1E8E5A),
    "Other" to Color(0xFF868E96), "Services" to Color(0xFF0B7285), "Shopping" to Color(0xFFC2255C), "Software" to Color(0xFF6741D9),
    "Telecom" to Color(0xFF1971C2), "Transfer" to Color(0xFF0CA678), "Transport" to Color(0xFFB45309), "Travel" to Color(0xFF1098AD),
)
private val UNCATEGORIZED_COLOR = Color(0xFFADB5BD)
/** Dark mode lifts every hue toward white: the light-mode inks sank to 2:1 on Night. */
@Composable
@ReadOnlyComposable
private fun categoryColor(cat: String?): Color {
    val c = CATEGORY_COLOR[cat] ?: UNCATEGORIZED_COLOR
    return if (isSystemInDarkTheme()) lerp(c, Color.White, 0.25f) else c
}

/** Signed amounts stay left-to-right inside Arabic text, so "−3,199.00" never renders as "3,199.00−". */
private fun ltr(s: String) = "\u2066$s\u2069"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(PERMS.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }) }
    var rows by remember { mutableStateOf(emptyList<RecentTx>()) }
    var status by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf<Long?>(null) }
    var captureCurrency by remember { mutableStateOf<String?>(null) }
    var capturesSaved by remember { mutableIntStateOf(0) }
    val locale = LocalConfiguration.current.locales[0]
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted = it.values.all { v -> v } }

    var seen by remember { mutableStateOf(emptyList<String>()) }
    var refreshing by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    var loaded by remember { mutableStateOf(false) }
    fun reload() { scope.launch { rows = withContext(Dispatchers.IO) { Db.get(ctx).tidyBoxQueries.recentTx().executeAsList() }; loaded = true } }
    fun import(sinceMillis: Long) {
        scope.launch {
            refreshing = true
            val (n, found) = withContext(Dispatchers.IO) { backfill(ctx, sinceMillis) { c -> scope.launch { status = ctx.getString(R.string.importing, c) } } }
            status = if (n == 0 && found == 0) ctx.getString(R.string.up_to_date) else ctx.getString(R.string.imported, n, found)
            refreshing = false
            reload()
            if (rows.isNotEmpty() || n > 0) snackbar.showSnackbar(status)
            // Nothing landed: show the sender IDs on the phone so one tap fixes the allowlist.
            seen = if (found == 0) withContext(Dispatchers.IO) { seenSenders(ctx) } else emptyList()
        }
    }
    // Import is automatic: the moment SMS is readable, history is read once. Manual ranges in
    // Settings remain for re-runs. The receiver handles everything that arrives after this.
    LaunchedEffect(granted) {
        // New app version = possibly new templates: re-read what the old engine rejected.
        if (EngineVersion.changed(ctx)) {
            val n = withContext(Dispatchers.IO) { reparseUnread(Db.get(ctx), RulePacks.current(ctx), KeepRaw.get(ctx)) }
            if (n > 0) status = ctx.getString(R.string.reparsed, n)
        }
        reload()
        if (granted && !Imported.get(ctx)) { Imported.set(ctx); import(0) }
    }
    fun allow(id: String) { Senders.set(ctx, Senders.get(ctx) + id); import(0) }

    picking?.let { t ->
        TxSheet(t, onDismiss = { picking = null }, onChanged = { reload() }, onRemoved = { id ->
            picking = null
            reload()
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                val undo = snackbar.showSnackbar(ctx.getString(R.string.removed), ctx.getString(R.string.undo), duration = SnackbarDuration.Long)
                if (undo == SnackbarResult.ActionPerformed) {
                    withContext(Dispatchers.IO) { Db.get(ctx).tidyBoxQueries.setHidden(0, id) }
                    reload()
                }
            }
        })
    }
    captureCurrency?.let { currency ->
        CaptureSheet(currency, onDismiss = { captureCurrency = null }, onSaved = {
            captureCurrency = null
            capturesSaved++
            reload()
            scope.launch { snackbar.showSnackbar(ctx.getString(R.string.capture_saved)) }
        })
    }

    BackHandler(enabled = settings) { settings = false }
    // The inbox leaves composition while Settings shows; this keeps its month, filter and scroll.
    val saved = rememberSaveableStateHolder()
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, floatingActionButton = {
        if (!settings) {
            val label = stringResource(R.string.capture_title)
            ExtendedFloatingActionButton(
                text = { Text(label) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                modifier = Modifier.semantics { contentDescription = label },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                onClick = {
                    captureCurrency = rows.firstNotNullOfOrNull { currencyCode(it.currency) }
                        ?: runCatching { Currency.getInstance(locale).currencyCode }.getOrDefault("")
                },
            )
        }
    }, topBar = {
        TopAppBar(
            title = { Text(stringResource(if (settings) R.string.settings else R.string.app_name), style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { if (settings) IconButton(onClick = { settings = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.inbox)) } },
            actions = { if (!settings) IconButton(onClick = { settings = true }) { Icon(Icons.Outlined.Settings, stringResource(R.string.settings)) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
    }) { pad ->
        if (settings) Settings(Modifier.padding(pad).padding(horizontal = 20.dp), granted, status, ::import, onReload = ::reload)
        // Pull down = read the whole SMS inbox again and re-run the engine on anything unread.
        else PullToRefreshBox(isRefreshing = refreshing, onRefresh = { if (granted && !refreshing) import(0) }, modifier = Modifier.padding(pad)) {
            saved.SaveableStateProvider("inbox") {
                Inbox(Modifier.padding(horizontal = 16.dp), granted, loaded, rows, status, seen, capturesSaved,
                    onAsk = { ask.launch(PERMS) }, onPick = { picking = it.id }, onAllow = ::allow)
            }
        }
    }
}

private fun money(v: Double, currency: String): String {
    val digits = maxOf(2, currencyFractionDigits(currency))
    return NumberFormat.getNumberInstance(Locale.getDefault()).apply {
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }.format(v)
}
private fun whole(v: Double): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(Math.round(v))

private fun RecentTx.day(): LocalDate =
    occurred_at?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        ?: Instant.ofEpochMilli(received_at).atZone(ZoneId.systemDefault()).toLocalDate()
private fun RecentTx.time(): String = occurred_at?.drop(11)?.take(5)
    ?: Instant.ofEpochMilli(received_at).atZone(ZoneId.systemDefault()).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))

@Composable
private fun Inbox(modifier: Modifier, granted: Boolean, loaded: Boolean, rows: List<RecentTx>, status: String, seen: List<String>, capturesSaved: Int, onAsk: () -> Unit, onPick: (RecentTx) -> Unit, onAllow: (String) -> Unit) {
    val uncategorized = stringResource(R.string.uncategorized)
    val today = LocalDate.now()
    val dayFmt = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMM"), Locale.getDefault())
    // One month on screen at a time, newest first; ‹ › in the summary move through history.
    val months = remember(rows) { rows.groupBy { it.month() }.toSortedMap(reverseOrder()) }
    val keys = months.keys.toList()
    var monthIdx by rememberSaveable { mutableIntStateOf(0) }
    val idx = monthIdx.coerceIn(0, maxOf(0, keys.size - 1))
    val month = keys.getOrNull(idx)
    val txs = month?.let { months[it] }.orEmpty()
    val mainCurrency = txs.groupingBy { it.currency }.eachCount().maxByOrNull { it.value }?.key
    // Tap a category chip to see only that category; "" is the uncategorized bucket.
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    // Saveable so a trip to Settings (which re-enters this composable) doesn't replay the jump.
    var handledSaves by rememberSaveable { mutableIntStateOf(capturesSaved) }
    LaunchedEffect(capturesSaved) {
        if (capturesSaved != handledSaves) {
            handledSaves = capturesSaved
            monthIdx = 0
            filter = null
            listState.scrollToItem(0)
        }
    }
    val shown = if (filter == null) txs else txs.filter { (it.category ?: "") == filter }

    // Phone-width column centred on tablets and landscape: a ledger reads badly at 1200 dp.
    LazyColumn(modifier.fillMaxWidth().wrapContentWidth().widthIn(max = 640.dp), state = listState, contentPadding = PaddingValues(bottom = 88.dp)) {
        if (!granted) item {
            Surface(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(20.dp)) {
                    Text(stringResource(R.string.privacy_line), style = MaterialTheme.typography.bodyLarge)
                    OutlinedButton(onClick = onAsk, Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.allow_sms)) }
                    Text(stringResource(R.string.android15_note), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        // Nothing until the first read finishes, so "no transactions" never flashes over real data.
        if (loaded && rows.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Lock, contentDescription = null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Text(stringResource(R.string.empty), Modifier.padding(top = 16.dp).widthIn(max = 320.dp), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                Text(status, style = MaterialTheme.typography.bodySmall)
                if (seen.isNotEmpty()) {
                    Text(stringResource(R.string.scan_help), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        for (id in seen) TextButton(onClick = { onAllow(id) }) { Text("+ $id") }
                    }
                }
            }
        }
        if (month != null) {
            item(key = "m-$month") {
                MonthSummary(month, txs, mainCurrency ?: "", uncategorized, filter,
                    hasNewer = idx > 0, hasOlder = idx < keys.size - 1,
                    onNewer = { monthIdx = idx - 1 }, onOlder = { monthIdx = idx + 1 },
                    onFilter = { filter = if (filter == it) null else it })
            }
            shown.groupBy { it.day() }.toSortedMap(reverseOrder()).forEach { (day, dayTxs) ->
                item(key = "d-$day") {
                    val label = when (day) {
                        today -> stringResource(R.string.today)
                        today.minusDays(1) -> stringResource(R.string.yesterday)
                        else -> day.format(dayFmt)
                    }
                    Column {
                        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 24.dp, bottom = 8.dp)) {
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val daySpent = dayTxs.filter { it.type in EXPENSE && it.currency == mainCurrency }.sumOf { it.amount }
                            if (daySpent > 0 && mainCurrency != null) Text(ltr("−" + money(daySpent, mainCurrency)), style = MaterialTheme.typography.labelLarge.tabular, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        // One surface per day, rows divided inside it: a ledger page, not a stack of cards.
                        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                            Column {
                                dayTxs.forEachIndexed { i, t ->
                                    if (i > 0) HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                    TxRow(t, uncategorized, mainCurrency, onPick)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TxRow(t: RecentTx, uncategorized: String, mainCurrency: String?, onPick: (RecentTx) -> Unit) {
    val name = t.merchant ?: t.type.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
    val category = t.category ?: uncategorized
    val payment = t.payment_method?.let { stringResource(PaymentMethod.valueOf(it).label) }
    val tint = categoryColor(t.category)
    val (sign, color) = when (t.type) {
        in EXPENSE -> "−" to MaterialTheme.colorScheme.error
        in INCOME -> "+" to MaterialTheme.colorScheme.tertiary
        else -> "" to MaterialTheme.colorScheme.onSurface
    }
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "press")
    ListItem(
        modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clickable(interactionSource = press, indication = LocalIndication.current) { onPick(t) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Avatar(t.category, name) },
        headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge) },
        // No merchant (transfers, top-ups): the sender is the only who-was-it the user gets.
        supportingContent = { Text(listOfNotNull(category, payment, t.sender.takeIf { t.merchant == null && t.capture_source == null }, t.time()).joinToString(" · "), style = MaterialTheme.typography.bodySmall) },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(ltr(sign + money(t.amount, t.currency)), style = MaterialTheme.typography.titleMedium.tabular, color = color)
                if (t.currency != mainCurrency) Text(t.currency, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

/** Category icon on a tinted rounded square; the merchant's initial when uncategorized. Decorative: the row names the category. */
@Composable
private fun Avatar(category: String?, name: String, size: Int = 44) {
    val tint = categoryColor(category)
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size / 3.6f).dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        val icon = categoryIcon(category)
        if (icon != null) Icon(icon, contentDescription = null, Modifier.size((size / 2).dp), tint = tint)
        else Text(name.first().uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The month at a glance: totals in the month's main currency, then the tidy box — one bar,
 * every category in proportion — with every category chip visible (wrapped, never scrolled).
 * Rows in other currencies are listed, never converted or summed (design §7); the note says so.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthSummary(month: String, txs: List<RecentTx>, main: String, uncategorized: String, filter: String?, hasNewer: Boolean, hasOlder: Boolean, onNewer: () -> Unit, onOlder: () -> Unit, onFilter: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val inMain = txs.filter { it.currency == main }
    val spent = inMain.filter { it.type in EXPENSE }.sumOf { it.amount }
    val received = inMain.filter { it.type in INCOME }.sumOf { it.amount }
    val byCat = inMain.filter { it.type in EXPENSE }.groupBy { it.category }
        .mapValues { it.value.sumOf { t -> t.amount } }.entries.sortedByDescending { it.value }
    val fx = txs.size - inMain.size
    val title = runCatching { YearMonth.parse(month).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())) }.getOrDefault(month)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    // Swipe the summary sideways to move between months (mirrored in RTL).
    val swipe = Modifier.pointerInput(hasNewer, hasOlder, rtl) {
        var total = 0f
        detectHorizontalDragGestures(onDragStart = { total = 0f }, onDragEnd = {
            val towardsNewer = if (rtl) total > threshold else total < -threshold
            val towardsOlder = if (rtl) total < -threshold else total > threshold
            if (towardsNewer && hasNewer) onNewer() else if (towardsOlder && hasOlder) onOlder()
        }) { _, dx -> total += dx }
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp).then(swipe)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = onOlder, enabled = hasOlder) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.older_month)) }
            IconButton(onClick = onNewer, enabled = hasNewer) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.newer_month)) }
        }
        // Spent owns the width; Received sits under it. Side by side, the two collided at large font scales.
        Text(stringResource(R.string.spent), Modifier.padding(top = 8.dp, start = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.Bottom) {
            Text(ltr((if (spent > 0) "−" else "") + money(spent, main)), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.displayMedium.tabular.copy(fontSize = 44.sp, lineHeight = 48.sp),
                color = if (spent > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(main, Modifier.padding(start = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.padding(start = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.received), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(ltr((if (received > 0) "+" else "") + money(received, main)), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium.tabular, color = if (received > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (byCat.isNotEmpty()) {
            // The tidy box: spend as one bar, each category a segment in proportion.
            Row(Modifier.fillMaxWidth().padding(top = 16.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for ((cat, sum) in byCat) Box(Modifier.weight((sum / spent).toFloat().coerceAtLeast(0.01f)).fillMaxHeight().background(categoryColor(cat)))
            }
            FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((cat, sum) in byCat) Row(
                    // 48 dp touch area around a compact chip; selection is announced, not only coloured.
                    Modifier.selectable(selected = filter == (cat ?: ""), role = Role.Tab) { onFilter(cat ?: "") }
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (filter == (cat ?: "")) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    categoryIcon(cat)?.let { Icon(it, null, Modifier.size(16.dp), tint = categoryColor(cat)) }
                        ?: Box(Modifier.size(8.dp).clip(CircleShape).background(categoryColor(cat)))
                    Text(cat ?: uncategorized, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium)
                    Text(whole(sum), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium.tabular, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (fx > 0) Text(stringResource(R.string.fx_excluded, fx), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (filter != null) Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.showing_only, if (filter == "") uncategorized else filter), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            if (filter == "") TextButton(onClick = { scope.launch {
                // Merchant names and counts only — no amounts, no dates — straight into a GitHub
                // issue that grows the shared dictionary. The user sees the text before sending.
                val names = withContext(Dispatchers.IO) { Db.get(ctx).tidyBoxQueries.uncategorizedMerchants().executeAsList() }
                openIssue(ctx, ctx.getString(R.string.issue_uncategorized_title, names.size),
                    ctx.getString(R.string.share_uncategorized_intro) + "\n\n" + names.joinToString("\n") { "- ${it.merchant} ×${it.n}" }, "dictionary")
            } }) { Text(stringResource(R.string.open_issue)) }
            TextButton(onClick = { onFilter(filter) }) { Text(stringResource(R.string.clear_filter)) }
        }
        HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/**
 * Everything about one transaction, and every correction the user can make to it: direction
 * (expense / income), category, removal, and the original message it came from.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TxSheet(txId: Long, onDismiss: () -> Unit, onChanged: () -> Unit, onRemoved: (Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var t by remember { mutableStateOf<TxDetail?>(null) }
    fun load() { scope.launch { t = withContext(Dispatchers.IO) { Db.get(ctx).tidyBoxQueries.txDetail(txId).executeAsOneOrNull() } } }
    LaunchedEffect(txId) { load() }
    fun edit(block: (TidyBoxDb) -> Unit) { scope.launch { withContext(Dispatchers.IO) { block(Db.get(ctx)) }; load(); onChanged() } }
    val d = t ?: return
    val uncategorized = stringResource(R.string.uncategorized)
    val name = d.merchant ?: d.type.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
    val isExpense = d.type in EXPENSE
    val isIncome = d.type in INCOME
    val cats = remember { knownCategories(RulePacks.current(ctx)) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(d.category, name, size = 48)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    // Bank dates arrive as "yyyy-MM-dd HH:mm" or just "yyyy-MM-dd"; show them the phone's way.
                    val whenText = d.occurred_at?.let { s ->
                        runCatching {
                            if (s.length <= 10) LocalDate.parse(s).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                            else LocalDateTime.parse(s.take(16).replace(' ', 'T')).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
                        }.getOrDefault(s)
                    }
                        ?: Instant.ofEpochMilli(d.received_at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
                    Text(listOfNotNull(whenText, d.card_last4?.let { "••••\u00A0$it" }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    ltr((if (isExpense) "−" else if (isIncome) "+" else "") + money(d.amount, d.currency) + " " + d.currency),
                    Modifier.padding(start = 12.dp),
                    style = MaterialTheme.typography.titleMedium.tabular,
                    color = if (isExpense) MaterialTheme.colorScheme.error else if (isIncome) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                )
            }

            Text(stringResource(R.string.direction), Modifier.padding(top = 20.dp, bottom = 6.dp), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = isExpense, onClick = { edit { it.tidyBoxQueries.setType(TxType.PURCHASE.name, d.id) } }, label = { Text(stringResource(R.string.expense)) }, leadingIcon = selectedCheck(isExpense))
                FilterChip(selected = isIncome, onClick = { edit { it.tidyBoxQueries.setType(TxType.DEPOSIT.name, d.id) } }, label = { Text(stringResource(R.string.income)) }, leadingIcon = selectedCheck(isIncome))
            }

            Text(stringResource(R.string.category), Modifier.padding(top = 16.dp, bottom = 6.dp), style = MaterialTheme.typography.labelLarge)
            if (d.merchant_key != null) Text(stringResource(R.string.category_applies_to_merchant, d.merchant ?: ""), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (cat in cats) FilterChip(
                    selected = cat == (d.category ?: uncategorized),
                    onClick = { edit { db -> d.merchant_key?.let { correct(db, it, cat) } ?: correctRow(db, d.id, cat) } },
                    label = { Text(cat) },
                    leadingIcon = { categoryIcon(cat)?.let { Icon(it, null, Modifier.size(18.dp), tint = categoryColor(cat)) } },
                )
            }

            if (d.capture_source == null) {
                Text(stringResource(R.string.original_message), Modifier.padding(top = 20.dp, bottom = 6.dp), style = MaterialTheme.typography.labelLarge)
                Text(stringResource(R.string.from_sender, d.sender), style = MaterialTheme.typography.bodySmall)
                Surface(Modifier.fillMaxWidth().padding(top = 6.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(d.body.ifEmpty { stringResource(R.string.message_not_kept) }, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                val source = stringResource(if (d.capture_source == CaptureSource.VOICE.name) R.string.capture_source_voice else R.string.capture_source_manual)
                val payment = d.payment_method?.let { stringResource(PaymentMethod.valueOf(it).label) }
                Text(listOfNotNull(source, payment).joinToString(" · "), Modifier.padding(top = 20.dp), style = MaterialTheme.typography.bodySmall)
            }

            // Reversible: the inbox offers Undo in a snackbar, so no confirm dialog in the way.
            TextButton(onClick = {
                scope.launch {
                    withContext(Dispatchers.IO) { Db.get(ctx).tidyBoxQueries.setHidden(1, d.id) }
                    onRemoved(d.id)
                }
            }, Modifier.padding(top = 16.dp)) {
                Text(stringResource(R.string.remove_transaction), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/**
 * Opens GitHub's new-issue page in the browser with title and body filled in. The app itself
 * still opens no socket: the browser does, on an explicit tap, with text the user has seen.
 * URLs are capped so GitHub does not drop the body (it truncates around 8 KB).
 */
private fun openIssue(ctx: android.content.Context, title: String, body: String, label: String) {
    val url = "https://github.com/mohamed-akef/tidybox/issues/new?labels=" + Uri.encode(label) +
        "&title=" + Uri.encode(title) + "&body=" + Uri.encode(body.take(6000))
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

/** One settings topic: its title, then its controls on a raised page like the inbox's day groups. */
@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 4.dp, top = 28.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/** A text action that lines up with the copy above it; TextButton's own inset pushed it 12 dp in. */
@Composable
private fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    // Small radius: with no side padding, the default pill clipped the first glyph of a wrapped label.
    TextButton(onClick, enabled = enabled, shape = RoundedCornerShape(4.dp), contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp)) { Text(label) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Settings(modifier: Modifier, granted: Boolean, status: String, onImport: (Long) -> Unit, onReload: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var senders by remember { mutableStateOf(Senders.get(ctx).sorted()) }
    var newSender by remember { mutableStateOf("") }
    var seen by remember { mutableStateOf<List<String>?>(null) }
    fun allow(id: String) { Senders.set(ctx, Senders.get(ctx) + id); senders = Senders.get(ctx).sorted(); seen = seen?.minus(id) }
    var passphrase by remember { mutableStateOf("") }
    var backupStatus by remember { mutableStateOf("") }
    var keepRaw by remember { mutableStateOf(KeepRaw.get(ctx)) }
    var showSenders by rememberSaveable { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val includeRaw = keepRaw
        scope.launch {
            withContext(Dispatchers.IO) {
                val pw = passphrase.toCharArray()
                try {
                    ctx.contentResolver.openOutputStream(uri)!!.use {
                        it.write(exportEncrypted(Db.get(ctx), pw, includeRaw && KeepRaw.get(ctx)))
                    }
                }
                finally { pw.fill('\u0000') }
            }
            backupStatus = ctx.getString(R.string.exported)
        }
    }
    val importFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val retainRaw = keepRaw
        scope.launch {
            backupStatus = runCatching {
                withContext(Dispatchers.IO) {
                    val blob = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    val pw = passphrase.toCharArray()
                    try { importEncrypted(Db.get(ctx), Senders.get(ctx), RulePacks.current(ctx), retainRaw && KeepRaw.get(ctx), blob, pw) } finally { pw.fill('\u0000') }
                }
            }.map { ctx.getString(R.string.imported_backup, it.messages, it.corrections, it.captures) }.getOrElse { ctx.getString(R.string.import_failed) }
            onReload()
        }
    }
    var pack by remember { mutableStateOf(RulePacks.current(ctx)) }
    var packStatus by remember { mutableStateOf("") }
    val loadPack = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            packStatus = runCatching {
                withContext(Dispatchers.IO) {
                    val text = ctx.contentResolver.openInputStream(uri)!!.use { String(it.readBytes()) }
                    // A pack carries templates too: re-read what the old ones rejected.
                    RulePacks.install(ctx, text).also { recategorizeAll(Db.get(ctx), it); reparseUnread(Db.get(ctx), it, KeepRaw.get(ctx)) }
                }
            }.map { pack = it; "" }.getOrElse { ctx.getString(R.string.rulepack_bad) }
            onReload()
        }
    }
    val help = MaterialTheme.typography.bodySmall
    val helpColor = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth().wrapContentWidth().widthIn(max = 640.dp).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        Group(stringResource(R.string.senders_title)) {
            Text(stringResource(R.string.senders_help), style = help, color = helpColor)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(newSender, { newSender = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.sender_add)) }, singleLine = true)
                FilledTonalButton(enabled = newSender.isNotBlank(), onClick = { allow(newSender.trim()); newSender = "" }) { Text(stringResource(R.string.add)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Action(stringResource(R.string.scan_senders), enabled = granted) { scope.launch { seen = withContext(Dispatchers.IO) { seenSenders(ctx) } } }
                // Collapsed by default: 20+ IDs would push every other setting off the screen.
                Action(stringResource(if (showSenders) R.string.senders_hide else R.string.senders_show, senders.size)) { showSenders = !showSenders }
            }
            seen?.let { ids ->
                Text(stringResource(if (ids.isEmpty()) R.string.scan_none else R.string.scan_help), style = help, color = helpColor)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (id in ids) AssistChip(onClick = { allow(id) }, label = { Text(id) }, leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) })
                }
            }
            if (showSenders) Column {
                for ((i, s) in senders.withIndex()) {
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(s, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Action(stringResource(R.string.remove)) { Senders.set(ctx, Senders.get(ctx) - s); senders = Senders.get(ctx).sorted() }
                    }
                }
            }
        }

        Group(stringResource(R.string.import_history)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, since) in listOf(R.string.range_1m to now - 30 * DAY, R.string.range_3m to now - 90 * DAY, R.string.range_12m to now - 365 * DAY, R.string.range_all to 0L)) {
                    OutlinedButton(enabled = granted, onClick = { onImport(since) }) { Text(stringResource(label)) }
                }
            }
            if (status.isNotEmpty()) Text(status, style = help, color = helpColor)
        }

        val clipboard = LocalClipboardManager.current
        var copied by remember { mutableStateOf(false) }
        Group(stringResource(R.string.improve_title)) {
            Text(stringResource(R.string.unreadable_help), style = help, color = helpColor)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Action(stringResource(if (copied) R.string.copied else R.string.unreadable_copy)) {
                    scope.launch {
                        val sample = withContext(Dispatchers.IO) { unreadableSample(Db.get(ctx), RulePacks.current(ctx)) }
                        clipboard.setText(AnnotatedString(sample)); copied = sample.isNotEmpty()
                    }
                }
                Action(stringResource(R.string.open_issue)) {
                    scope.launch {
                        val sample = withContext(Dispatchers.IO) { unreadableSample(Db.get(ctx), RulePacks.current(ctx)) }
                        openIssue(ctx, ctx.getString(R.string.issue_unreadable_title), "**Bank / sender ID:** \n\n**Country and language:** \n\n```\n$sample\n```", "templates")
                    }
                }
            }
        }

        Group(stringResource(R.string.privacy_title)) {
            // Switch only, not the whole row: turning this off erases stored text at once.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.keep_raw), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(checked = keepRaw, onCheckedChange = { on ->
                    keepRaw = on
                    scope.launch { withContext(Dispatchers.IO) { KeepRaw.set(ctx, on, Db.get(ctx)) } }
                })
            }
            Text(stringResource(R.string.keep_raw_help), style = help, color = helpColor)
        }

        Group(stringResource(R.string.backup_title)) {
            Text(stringResource(R.string.backup_help), style = help, color = helpColor)
            OutlinedTextField(passphrase, { passphrase = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.passphrase)) }, singleLine = true,
                supportingText = { Text(stringResource(R.string.passphrase_hint)) },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(enabled = passphrase.length >= 8, onClick = { exportTo.launch("tidybox-backup.tdb") }) { Text(stringResource(R.string.export)) }
                OutlinedButton(enabled = passphrase.length >= 8, onClick = { importFrom.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.import_file)) }
            }
            if (backupStatus.isNotEmpty()) Text(backupStatus, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = help, color = helpColor)
            if (!keepRaw) Text(stringResource(R.string.backup_without_raw), style = help, color = helpColor)
        }

        Group(stringResource(R.string.rulepack_title)) {
            Text(stringResource(R.string.rulepack_help), style = help, color = helpColor)
            Text(stringResource(R.string.rulepack_current, pack.name, pack.version), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Action(stringResource(R.string.rulepack_load)) { loadPack.launch(arrayOf("application/json", "*/*")) }
                Action(stringResource(R.string.rulepack_reset)) {
                    RulePacks.reset(ctx); pack = RulePacks.current(ctx)
                    scope.launch { withContext(Dispatchers.IO) { recategorizeAll(Db.get(ctx), pack); reparseUnread(Db.get(ctx), pack, KeepRaw.get(ctx)) }; onReload() }
                }
            }
            if (packStatus.isNotEmpty()) Text(packStatus, style = help, color = MaterialTheme.colorScheme.error)
        }
    }
}
