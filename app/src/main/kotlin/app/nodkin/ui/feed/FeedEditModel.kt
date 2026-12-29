package app.nodkin.ui.feed

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.nodkin.core.feed.Amount
import app.nodkin.core.feed.Contents
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.FeedProblem
import app.nodkin.core.feed.FeedRules
import app.nodkin.core.feed.FeedSource
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.VolumeUnit
import app.nodkin.nodkin
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What is on screen while adding or editing. Numbers stay as text until they are saved. */
data class FeedDraft(
    val kind: FeedKind,
    /** Null means now, whenever Save is tapped. */
    val start: Instant?,
    val zone: ZoneId,
    val left: String = "",
    val right: String = "",
    val chosenSide: Side? = null,
    val amount: String = "",
    val unit: VolumeUnit,
    val contents: Contents? = null,
    val notes: String = "",
) {
    /** With minutes on one side only, that side is the last one. */
    val lastSide: Side? get() = FeedRules.lastSide(minutes(left), minutes(right), chosenSide)

    /** Null when empty. Something that isn't a number counts as 0, which is refused. */
    val typedAmount: Amount? get() = if (amount.isBlank()) null else Amount(amount.replace(',', '.').toDoubleOrNull() ?: 0.0, unit)
}

private fun minutes(text: String): Duration = Duration.ofMinutes(text.toLongOrNull() ?: 0)

private val AmountText = Regex("""\d{0,4}([.,]\d{0,2})?""")

/** Whole digits and one decimal point or comma, up to two places. */
fun isAmount(text: CharSequence): Boolean = AmountText.matches(text)

/** "3.5" and "90", never "90.0". */
private fun plain(value: Double): String = BigDecimal(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

class FeedEditModel(app: Application) : AndroidViewModel(app) {
    private val nodkin = app.nodkin
    private var old: Feed? = null
    private var loaded: FeedDraft? = null

    /** The amount before the last change of unit, so changing back restores it exactly. */
    private var converted: Pair<FeedDraft, FeedDraft>? = null

    var draft by mutableStateOf<FeedDraft?>(null)
        private set
    var problem by mutableStateOf<FeedProblem?>(null)
        private set
    var isFirstBottle by mutableStateOf(false)
        private set

    /** Opens the feed with [id], or a new one of [kind]. A past feed starts out half an hour ago. */
    fun load(id: String?, kind: FeedKind, startsNow: Boolean, onMissing: () -> Unit) {
        if (draft != null) return
        viewModelScope.launch {
            val feed = id?.let { nodkin.feeds.byId(it) }
            if (id != null && feed == null) return@launch onMissing()
            old = feed
            val unit = nodkin.settings.feeds.first().shownUnit
            val last = nodkin.feeds.lastBottleWithAmount()?.amount
            isFirstBottle = last == null
            val offered = last?.to(unit)?.let { plain(it.value) }.orEmpty()
            val new = if (feed == null) {
                FeedDraft(
                    kind = kind,
                    start = if (startsNow) null else Instant.now().truncatedTo(ChronoUnit.MINUTES).minus(Duration.ofMinutes(30)),
                    zone = ZoneId.systemDefault(),
                    amount = offered,
                    unit = unit,
                )
            } else {
                fun text(length: Duration) = if (length.isZero) "" else length.toMinutes().toString()
                FeedDraft(
                    kind = feed.kind,
                    start = feed.start,
                    zone = feed.zone,
                    left = text(feed.left),
                    right = text(feed.right),
                    chosenSide = feed.lastSide,
                    amount = if (feed.kind == FeedKind.BOTTLE) feed.amount?.let { plain(it.value) }.orEmpty() else offered,
                    // A saved bottle keeps the unit it was entered in.
                    unit = feed.amount?.unit ?: unit,
                    contents = feed.contents,
                    notes = feed.notes,
                )
            }
            loaded = new
            draft = new
        }
    }

    fun change(new: FeedDraft) {
        draft = new
        problem = null
    }

    fun setMinutes(side: Side, text: String) {
        val now = draft ?: return
        val digits = text.filter(Char::isDigit).take(3)
        val new = if (side == Side.LEFT) now.copy(left = digits) else now.copy(right = digits)
        if (new != now) change(new)
    }

    fun setAmount(text: String) {
        val now = draft ?: return
        if (text != now.amount && isAmount(text)) change(now.copy(amount = text))
    }

    fun step(steps: Int) {
        val now = draft ?: return
        val from = now.typedAmount ?: Amount(0.0, now.unit)
        if (now.typedAmount != null || steps > 0) change(now.copy(amount = plain(from.plus(steps).value)))
    }

    fun setUnit(unit: VolumeUnit) {
        val now = draft ?: return
        if (unit == now.unit) return
        val last = converted
        val new = if (last != null && last.second.amount == now.amount && last.second.unit == now.unit && last.first.unit == unit) {
            now.copy(amount = last.first.amount, unit = unit)
        } else {
            now.copy(amount = now.typedAmount?.to(unit)?.let { plain(it.value) }.orEmpty(), unit = unit)
        }
        converted = now to new
        change(new)
        viewModelScope.launch {
            nodkin.settings.setFeeds(nodkin.settings.feeds.first().copy(unit = unit))
        }
    }

    fun save(onSaved: () -> Unit) {
        val now = draft ?: return
        viewModelScope.launch {
            problem = nodkin.feeds.save(build(now))
            if (problem == null) onSaved()
        }
    }

    private fun build(draft: FeedDraft): Feed {
        val now = Instant.now()
        val before = old
        val id = before?.id ?: UUID.randomUUID().toString()
        val start = draft.start ?: now
        val feed = when {
            draft.kind == FeedKind.BOTTLE -> Feed(
                id, FeedKind.BOTTLE, start, draft.zone,
                amount = draft.typedAmount, contents = draft.contents, source = FeedSource.TYPED, createdAt = now,
            )
            before != null && before.kind == FeedKind.BREAST ->
                FeedRules.retimed(before, start, exact(draft.left, loaded?.left, before.left), exact(draft.right, loaded?.right, before.right), draft.chosenSide)
            else -> FeedRules.typed(id, start, draft.zone, minutes(draft.left), minutes(draft.right), draft.chosenSide, now)
        }
        val saved = if (before == null) feed else feed.copy(source = before.source, createdAt = before.createdAt, importId = before.importId)
        return saved.copy(notes = draft.notes.trim())
    }

    /** Minutes that weren't touched keep the seconds the timer recorded. */
    private fun exact(text: String, shown: String?, recorded: Duration): Duration = if (text == shown) recorded else minutes(text)

    fun delete(onDeleted: (Feed) -> Unit) {
        val feed = old ?: return
        viewModelScope.launch { nodkin.feeds.delete(feed.id)?.let(onDeleted) }
    }
}
