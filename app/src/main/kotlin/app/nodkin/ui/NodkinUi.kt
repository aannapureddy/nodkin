package app.nodkin.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.nodkin.MainActivity
import app.nodkin.R
import app.nodkin.core.feed.Feed
import app.nodkin.core.sleep.Gap
import app.nodkin.core.sleep.Sleep
import app.nodkin.core.sleep.Waking
import app.nodkin.data.FeedChange
import app.nodkin.data.MoveResult
import app.nodkin.data.SaveResult
import app.nodkin.ui.calendar.CalendarScreen
import app.nodkin.ui.edit.EditScreen
import app.nodkin.ui.feed.BottleScreen
import app.nodkin.ui.feed.EditFeedScreen
import app.nodkin.ui.feed.FeedActions
import app.nodkin.ui.feed.FeedTimerScreen
import app.nodkin.ui.feed.FeedViewModel
import app.nodkin.ui.feed.ForgottenFeedScreen
import app.nodkin.ui.home.HomeScreen
import app.nodkin.ui.imports.ImportScreen
import app.nodkin.ui.imports.ImportViewModel
import app.nodkin.ui.imports.PickExport
import app.nodkin.ui.reports.ReportsScreen
import app.nodkin.ui.settings.SettingsScreen
import app.nodkin.ui.setup.BabyForm
import app.nodkin.ui.setup.Setup
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.theme.NodkinText
import app.nodkin.ui.theme.NodkinTheme
import app.nodkin.ui.timer.TimerScreen
import java.time.Instant
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
internal data object Home : NavKey

@Serializable
internal data object Timer : NavKey

@Serializable
internal data object Settings : NavKey

@Serializable
internal data object Calendar : NavKey

@Serializable
internal data object Reports : NavKey

@Serializable
internal data object Import : NavKey

@Serializable
internal data object EditBaby : NavKey

@Serializable
internal data class EditSleep(val id: String?, val fromMs: Long? = null, val toMs: Long? = null) : NavKey

@Serializable
internal data object FeedTiming : NavKey

@Serializable
internal data object FeedForgotten : NavKey

@Serializable
internal data object Bottle : NavKey

@Serializable
internal data class EditFeed(val id: String?) : NavKey

private val Tabs = listOf(Home, Calendar, Reports, Settings)

/**
 * [shared] is a file another app has just sent, until [onSharedTaken]. [asked] is what the feed
 * notification wants shown, until [onAskedTaken].
 */
@Composable
fun NodkinUi(shared: Uri?, onSharedTaken: () -> Unit, asked: String?, onAskedTaken: () -> Unit) {
    val model = viewModel<MainViewModel>()
    val state = model.state.collectAsStateWithLifecycle().value

    // The timer notification can be swiped away. Opening the app brings it back.
    LifecycleResumeEffect(Unit) {
        model.refreshOutside()
        onPauseOrDispose {}
    }

    // What setup did, to say on the next screen.
    var news by rememberSaveable { mutableStateOf<String?>(null) }

    NodkinTheme {
        if (state == null) return@NodkinTheme
        CompositionLocalProvider(LocalTimeText provides rememberTimeText(state.clockFormat, state.today.zone)) {
            if (state.baby == null) {
                Setup(onSave = model::saveBaby, onImported = { news = it })
            } else {
                Screens(state, model, shared, onSharedTaken, news, onNewsTold = { news = null }, asked, onAskedTaken)
            }
        }
    }
}

@Composable
private fun Screens(
    state: MainState,
    model: MainViewModel,
    shared: Uri?,
    onSharedTaken: () -> Unit,
    news: String?,
    onNewsTold: () -> Unit,
    asked: String?,
    onAskedTaken: () -> Unit,
) {
    val imports = viewModel<ImportViewModel>()
    val feeds = viewModel<FeedViewModel>()
    val lastImport by imports.latest.collectAsStateWithLifecycle()
    val stack = rememberNavBackStack(Home)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val res = LocalResources.current
    val context = LocalContext.current
    val words = LocalTimeText.current
    val askForNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.refreshOutside()
    }

    fun tell(message: String) {
        scope.launch { snackbar.showSnackbar(message, duration = SnackbarDuration.Long) }
    }

    fun openImport(uri: Uri) = imports.open(
        uri,
        onReady = { if (Import !in stack) stack.add(Import) },
        onProblem = { tell(res.getString(it)) },
    )

    val pickExport = rememberLauncherForActivityResult(PickExport()) { uri -> uri?.let(::openImport) }
    LaunchedEffect(news) {
        if (news != null) {
            onNewsTold()
            tell(news)
        }
    }
    LaunchedEffect(shared) {
        if (shared != null) {
            onSharedTaken()
            openImport(shared)
        }
    }

    // Opening the app during a sleep goes straight to the timer, unless Home has feeds to show beside it.
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!opened && state.running != null && !state.feeds.shown) stack.add(Timer)
        opened = true
    }
    // The sleep may be stopped from the notification while the timer is on screen.
    LaunchedEffect(state.running == null) {
        if (state.running == null) stack.removeAll { it is Timer }
    }

    LaunchedEffect(state.feeds.running == null) {
        if (state.feeds.running == null) stack.removeAll { it is FeedTiming || it is FeedForgotten }
    }

    fun back() {
        if (stack.size > 1 && stack.removeAt(stack.lastIndex) == Import) imports.close()
    }

    fun openTimer() {
        if (Timer !in stack) stack.add(Timer)
    }

    fun askForNotificationsIfNeeded() {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun start() = model.start { result ->
        if (result is SaveResult.Saved) {
            // With a feed running too, Home shows both.
            if (state.feeds.running == null) openTimer()
            askForNotificationsIfNeeded()
        }
    }

    fun home() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    fun openFeedTimer() {
        if (FeedTiming !in stack) stack.add(FeedTiming)
    }

    fun openForgotten() {
        if (FeedForgotten !in stack) stack.add(FeedForgotten)
    }

    /** Offers to put a feed back exactly as it was. */
    fun offerUndo(message: String, before: Feed) {
        scope.launch {
            val answer = snackbar.showSnackbar(message, res.getString(R.string.undo), duration = SnackbarDuration.Long)
            if (answer == SnackbarResult.ActionPerformed) feeds.putBack(before) { tell(res.getString(R.string.undo_too_late)) }
        }
    }

    fun feedSaved(change: FeedChange) {
        home()
        offerUndo(res.getString(R.string.feed_saved), change.before)
    }

    fun openFeed(feed: Feed) {
        if (feed.isRunning) openFeedTimer() else stack.add(EditFeed(feed.id))
    }

    fun finishFeed(feed: Feed) = feeds.finish(feed, onAsk = ::openForgotten, onSaved = ::feedSaved)

    LaunchedEffect(asked) {
        if (asked != null) {
            onAskedTaken()
            if (state.feeds.running != null) {
                if (asked == MainActivity.OPEN_FEED) openFeedTimer()
                if (asked == MainActivity.END_FEED) openForgotten()
            }
        }
    }

    fun stop(sleep: Sleep) = model.stop(sleep.id) { stopped ->
        scope.launch {
            val length = words.length(stopped.clockLength(stopped.end ?: stopped.start))
            val answer = snackbar.showSnackbar(
                message = res.getString(R.string.saved_length, length),
                actionLabel = res.getString(R.string.undo),
                duration = SnackbarDuration.Long,
            )
            if (answer == SnackbarResult.ActionPerformed) model.resume(stopped.id)
        }
    }

    fun moveWaking(waking: Waking, to: Gap, onResult: (Boolean) -> Unit) = model.moveWaking(waking, to) { result ->
        if (result == MoveResult.NIGHT_CHANGED) tell(res.getString(R.string.night_changed))
        onResult(result != MoveResult.OUTSIDE)
    }

    fun removeWaking(waking: Waking) = model.removeWaking(waking) { removed ->
        // The Undo on screen always belongs to the latest removal.
        snackbar.currentSnackbarData?.dismiss()
        if (removed == null) {
            tell(res.getString(R.string.night_changed))
        } else {
            scope.launch {
                val answer = snackbar.showSnackbar(
                    message = res.getString(R.string.waking_removed),
                    actionLabel = res.getString(R.string.undo),
                    duration = SnackbarDuration.Long,
                )
                if (answer == SnackbarResult.ActionPerformed && !model.putBackWaking(removed)) tell(res.getString(R.string.night_changed))
            }
        }
    }

    fun upForDay(sleep: Sleep) = model.save(sleep.copy(upForDay = true)) {
        scope.launch {
            val answer = snackbar.showSnackbar(
                message = res.getString(R.string.up_for_day_done),
                actionLabel = res.getString(R.string.undo),
                duration = SnackbarDuration.Long,
            )
            if (answer == SnackbarResult.ActionPerformed) model.save(sleep) {}
        }
    }

    val top = stack.lastOrNull()
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        // Sits above the big buttons, so it never hides them.
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = if (top is FeedTiming) 256.dp else 106.dp)) },
        bottomBar = {
            if (top in Tabs) {
                BottomBar(top) { tab ->
                    // Home stays at the bottom of the stack, so Back always returns to it.
                    while (stack.size > 1) stack.removeAt(stack.lastIndex)
                    if (tab != Home) stack.add(tab)
                }
            }
        },
    ) { insets ->
        NavDisplay(
            backStack = stack,
            onBack = ::back,
            // Consumed, so a form that makes room for the keyboard doesn't do it twice.
            modifier = Modifier.padding(insets).consumeWindowInsets(insets),
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = entryProvider {
                entry<Home> {
                    HomeScreen(
                        state = state,
                        onStart = ::start,
                        onStop = ::stop,
                        onOpenTimer = ::openTimer,
                        onUpForDay = ::upForDay,
                        onSetWindow = { stack.add(Settings) },
                        onImport = { pickExport.launch(PickExport.AnyFile) },
                        onAddPastSleep = { stack.add(EditSleep(null)) },
                        feedActions = FeedActions(
                            onStart = { side ->
                                feeds.start(side) {
                                    openFeedTimer()
                                    askForNotificationsIfNeeded()
                                }
                            },
                            onTime = { feed, side -> feeds.time(feed.id, side) },
                            onDone = ::finishFeed,
                            onBottle = { stack.add(Bottle) },
                            onAddPast = { stack.add(EditFeed(null)) },
                            onOpen = ::openFeed,
                        ),
                    )
                }
                entry<FeedTiming> {
                    state.feeds.running?.let { feed ->
                        FeedTimerScreen(
                            feed = feed,
                            onBack = ::back,
                            onTime = { feeds.time(feed.id, it) },
                            onPause = { feeds.pause(feed.id) },
                            onDone = { finishFeed(feed) },
                            onDiscard = { feeds.discard(feed.id) },
                            onWrongSide = { side ->
                                feeds.wrongSide(feed.id) { offerUndo(res.getString(R.string.moved_to_side, words.side(side)), it.before) }
                            },
                            onChangeStart = { start, onResult -> feeds.changeStart(feed.id, start, onResult) },
                        )
                    }
                }
                entry<FeedForgotten> {
                    state.feeds.running?.let { feed ->
                        ForgottenFeedScreen(
                            feed = feed,
                            onBack = ::back,
                            onStillFeeding = {
                                feeds.stillFeeding(feed.id)
                                back()
                                openFeedTimer()
                            },
                            onEnd = { feeds.finishAfter(feed.id, it, ::feedSaved) },
                            onKeepAll = { feeds.finishAnyway(feed.id, ::feedSaved) },
                        )
                    }
                }
                entry<Bottle> {
                    BottleScreen(
                        onDone = ::back,
                        onSaved = {
                            back()
                            tell(res.getString(R.string.feed_saved))
                        },
                    )
                }
                entry<EditFeed> { key ->
                    EditFeedScreen(
                        feedId = key.id,
                        onDone = ::back,
                        onSaved = {
                            back()
                            tell(res.getString(R.string.feed_saved))
                        },
                        onDeleted = {
                            back()
                            offerUndo(res.getString(R.string.feed_deleted), it)
                        },
                    )
                }
                entry<Timer> {
                    state.running?.let { running ->
                        TimerScreen(
                            state = state,
                            running = running,
                            onStop = { stop(running) },
                            onDiscard = { model.delete(running.id) },
                            onSave = model::save,
                            onOpenSleep = { stack.add(EditSleep(it.id)) },
                            onSetWakeTime = { stack.add(EditSleep(running.id)) },
                        )
                    }
                }
                entry<EditSleep> { key ->
                    EditScreen(
                        sleepId = key.id,
                        offered = if (key.fromMs != null && key.toMs != null) {
                            Gap(Instant.ofEpochMilli(key.fromMs), Instant.ofEpochMilli(key.toMs))
                        } else {
                            null
                        },
                        onDone = ::back,
                        onOpenSleep = { if (it.isRunning) openTimer() else stack.add(EditSleep(it.id)) },
                    )
                }
                entry<Calendar> {
                    CalendarScreen(
                        state = state,
                        filter = model.calendarFilter,
                        onFilter = { model.calendarFilter = it },
                        onOpenSleep = { if (it.isRunning) openTimer() else stack.add(EditSleep(it.id)) },
                        onOpenFeed = ::openFeed,
                        onAdd = { stack.add(EditSleep(null, it.from.toEpochMilli(), it.to.toEpochMilli())) },
                        onMoveWaking = ::moveWaking,
                        onRemoveWaking = ::removeWaking,
                    )
                }
                entry<Reports> { ReportsScreen(state.today.date, state.today.zone, state.feeds) }
                entry<Settings> {
                    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
                    SettingsScreen(
                        state = state,
                        version = version,
                        lastImport = lastImport,
                        onEditBaby = { stack.add(EditBaby) },
                        onClockFormat = model::setClockFormat,
                        onManualWindow = model::setManualWindow,
                        onBedtime = { time -> state.baby?.let { model.saveBaby(it.copy(usualBedtime = time)) } },
                        onAlerts = model::setAlerts,
                        onFeeds = feeds::setSettings,
                        onImport = { pickExport.launch(PickExport.AnyFile) },
                        onUndoImport = { id -> imports.undo(id) { tell(res.getString(R.string.import_undone)) } },
                        tell = ::tell,
                    )
                }
                entry<Import> {
                    // The chosen file isn't kept if Android closes the app, so there is nothing to show then.
                    LaunchedEffect(Unit) { if (imports.preview == null) back() }
                    ImportScreen(
                        model = imports,
                        onImport = {
                            imports.save(
                                onDone = { sleepCount, feedCount ->
                                    // Unless another file was opened in the meantime.
                                    if (imports.preview == null) while (stack.size > 1) stack.removeAt(stack.lastIndex)
                                    tell(res.getString(R.string.imported, words.records(sleepCount, feedCount)))
                                },
                                onProblem = { tell(res.getString(it)) },
                            )
                        },
                        onCancel = ::back,
                    )
                }
                entry<EditBaby> {
                    BabyForm(
                        existing = state.baby,
                        onSave = {
                            model.saveBaby(it)
                            back()
                        },
                        onCancel = ::back,
                    )
                }
            },
        )
    }
}

@Composable
private fun BottomBar(current: NavKey?, onChoose: (NavKey) -> Unit) {
    Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
        HorizontalDivider(color = NodkinColors.Line)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            Tabs.forEach { tab ->
                val name = when (tab) {
                    Home -> R.string.nav_home
                    Calendar -> R.string.nav_calendar
                    Reports -> R.string.reports
                    else -> R.string.nav_settings
                }
                Tab(stringResource(name), tab == current, Modifier.weight(1f)) { if (tab != current) onChoose(tab) }
            }
        }
    }
}

@Composable
private fun Tab(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.selectable(selected = selected, role = Role.Tab, onClick = onClick).heightIn(min = 72.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = if (selected) NodkinText.Small.copy(fontWeight = NodkinText.BodyBold.fontWeight) else NodkinText.Small,
            color = if (selected) NodkinColors.Awake else NodkinColors.Quiet,
            // At the largest text sizes, a word shrinks a little rather than breaking in two.
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = NodkinText.Small.fontSize),
            maxLines = 1,
            softWrap = false,
        )
    }
}
