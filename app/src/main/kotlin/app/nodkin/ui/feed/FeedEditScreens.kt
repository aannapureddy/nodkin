package app.nodkin.ui.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nodkin.R
import app.nodkin.core.feed.Amount
import app.nodkin.core.feed.Contents
import app.nodkin.core.feed.Feed
import app.nodkin.core.feed.FeedKind
import app.nodkin.core.feed.FeedProblem
import app.nodkin.core.feed.Side
import app.nodkin.core.feed.VolumeUnit
import app.nodkin.ui.Choices
import app.nodkin.ui.ConfirmDialog
import app.nodkin.ui.LocalTimeText
import app.nodkin.ui.PickTime
import app.nodkin.ui.edit.WhenRow
import app.nodkin.ui.rememberNow
import app.nodkin.ui.theme.Atkinson
import app.nodkin.ui.theme.NodkinColors
import app.nodkin.ui.timer.latestBefore

/** A bottle given now, in as few taps as possible. */
@Composable
fun BottleScreen(onDone: () -> Unit, onSaved: () -> Unit) {
    val model = viewModel<FeedEditModel>()
    LaunchedEffect(Unit) { model.load(null, FeedKind.BOTTLE, startsNow = true, onMissing = onDone) }
    val draft = model.draft ?: return
    val now by rememberNow()
    val words = LocalTimeText.current
    var pickingTime by remember { mutableStateOf(false) }
    var noting by rememberSaveable { mutableStateOf(false) }

    FeedScreen(
        title = stringResource(R.string.bottle),
        back = stringResource(R.string.back_to_home),
        onBack = onDone,
        buttons = { SaveButton(model, draft, saveText(draft), onSaved) },
    ) {
        AmountField(model, draft, hint = if (model.isFirstBottle) R.string.amount_hint_first else R.string.amount_hint)
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 28.dp, bottom = 16.dp), Arrangement.spacedBy(24.dp)) {
            UnitAndContents(model, draft)
            Column {
                val time = words.time((draft.start ?: now).atZone(draft.zone).toLocalTime())
                FeedRow(stringResource(R.string.time), if (draft.start == null) stringResource(R.string.now_time, time) else time) { pickingTime = true }
                if (noting) Notes(draft, model) else FeedRow(stringResource(R.string.add_note), "") { noting = true }
            }
            model.problem?.let { Problem(it) }
        }
    }
    if (pickingTime) {
        PickTime(
            title = stringResource(R.string.time),
            initial = (draft.start ?: now).atZone(draft.zone).toLocalTime(),
            onPick = {
                pickingTime = false
                model.change(draft.copy(start = latestBefore(now, it, draft.zone)))
            },
            onDismiss = { pickingTime = false },
        )
    }
}

/** Adds a past feed when [feedId] is null, otherwise edits that one. */
@Composable
fun EditFeedScreen(feedId: String?, onDone: () -> Unit, onSaved: () -> Unit, onDeleted: (Feed) -> Unit) {
    val model = viewModel<FeedEditModel>()
    LaunchedEffect(feedId) { model.load(feedId, FeedKind.BREAST, startsNow = false, onMissing = onDone) }
    val draft = model.draft ?: return
    val words = LocalTimeText.current
    val isNew = feedId == null

    FeedScreen(
        title = stringResource(if (isNew) R.string.add_feed else R.string.edit_feed),
        back = stringResource(R.string.back_to_home),
        onBack = onDone,
        buttons = {
            SaveButton(model, draft, stringResource(if (isNew) R.string.save_feed else R.string.save_changes), onSaved)
            if (!isNew) FeedButton(stringResource(R.string.delete_feed), { model.delete(onDeleted) }, Modifier.fillMaxWidth(), FeedButtonStyle.OUTLINE, 56.dp, 18.sp)
        },
    ) {
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 16.dp), Arrangement.spacedBy(22.dp)) {
            Choices(
                label = stringResource(R.string.type),
                options = listOf(FeedKind.BREAST to stringResource(R.string.breast), FeedKind.BOTTLE to stringResource(R.string.bottle)),
                chosen = draft.kind,
                onChoose = { kind -> kind?.let { model.change(draft.copy(kind = it)) } },
                color = NodkinColors.Feed,
            )
            draft.start?.let { start ->
                WhenRow(stringResource(R.string.started), start, draft.zone, { model.change(draft.copy(start = it)) }, dayLabel = stringResource(R.string.date_label))
            }
            model.problem?.let { Problem(it) }
        }
        if (draft.kind == FeedKind.BREAST) {
            Column(Modifier.padding(horizontal = 24.dp).padding(top = 22.dp), Arrangement.spacedBy(22.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Minutes(words.sideName(Side.LEFT), draft.left, Modifier.weight(1f)) { model.setMinutes(Side.LEFT, it) }
                    Minutes(words.sideName(Side.RIGHT), draft.right, Modifier.weight(1f)) { model.setMinutes(Side.RIGHT, it) }
                }
                Choices(
                    label = stringResource(R.string.last_side_used),
                    options = Side.entries.map { LastSide(it) to words.sideName(it) } + (LastSide(null) to stringResource(R.string.not_sure)),
                    chosen = LastSide(draft.lastSide),
                    onChoose = { choice -> choice?.let { model.change(draft.copy(chosenSide = it.side)) } },
                    color = NodkinColors.Feed,
                )
            }
        } else {
            AmountField(model, draft, hint = null)
            Column(Modifier.padding(horizontal = 24.dp).padding(top = 22.dp), Arrangement.spacedBy(22.dp)) { UnitAndContents(model, draft) }
        }
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) { Notes(draft, model) }
    }
}

/** Lets "Not sure" be a choice of its own. */
private data class LastSide(val side: Side?)

@Composable
private fun saveText(draft: FeedDraft): String =
    draft.typedAmount?.let { stringResource(R.string.save_amount, LocalTimeText.current.amount(it)) } ?: stringResource(R.string.save_no_amount)

/** Saves, after a second look at an amount that is probably a typing mistake. */
@Composable
private fun SaveButton(model: FeedEditModel, draft: FeedDraft, text: String, onSaved: () -> Unit) {
    var checking by remember { mutableStateOf<Amount?>(null) }
    FeedButton(
        text,
        {
            val amount = draft.typedAmount
            if (draft.kind == FeedKind.BOTTLE && amount != null && amount.value > amount.unit.check) checking = amount else model.save(onSaved)
        },
        Modifier.fillMaxWidth(),
        FeedButtonStyle.SOLID,
        72.dp,
        24.sp,
    )
    checking?.let { amount ->
        val shown = LocalTimeText.current.amount(amount)
        ConfirmDialog(
            title = stringResource(R.string.amount_check, shown),
            text = stringResource(R.string.amount_check_text),
            confirm = stringResource(R.string.save_amount, shown),
            dismiss = stringResource(R.string.change_it),
            onConfirm = {
                checking = null
                model.save(onSaved)
            },
            onDismiss = { checking = null },
        )
    }
}

/**
 * A number to type, or to change with buttons, so the field and [value] follow each other. A tap
 * selects the whole number, so typing replaces it.
 */
@Composable
private fun numberField(value: String, touches: InteractionSource, onChange: (String) -> Unit): TextFieldState {
    val field = rememberTextFieldState(value)
    val change by rememberUpdatedState(onChange)
    LaunchedEffect(value) {
        if (field.text.toString() != value) field.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { change(it) }
    }
    val isFocused by touches.collectIsFocusedAsState()
    LaunchedEffect(isFocused) {
        if (isFocused) field.edit { selectAll() }
    }
    return field
}

@Composable
private fun AmountField(model: FeedEditModel, draft: FeedDraft, hint: Int?) {
    val words = LocalTimeText.current
    val label = stringResource(R.string.amount_drunk)
    val unit = stringResource(if (draft.unit == VolumeUnit.ML) R.string.unit_ml else R.string.unit_oz)
    val step = words.amount(Amount(draft.unit.step, draft.unit))
    val touches = remember { MutableInteractionSource() }
    val field = numberField(draft.amount, touches, model::setAmount)
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 24.dp), Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.padding(horizontal = 8.dp), fontSize = 20.sp, lineHeight = 26.sp)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            FeedButton("−", { model.step(-1) }, Modifier.size(88.dp), size = 40.sp, spoken = stringResource(R.string.less_by, step))
            Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.Bottom) {
                Column(Modifier.widthIn(max = 150.dp).weight(1f, fill = false)) {
                    BasicTextField(
                        state = field,
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label, $unit" },
                        inputTransformation = { if (!isAmount(asCharSequence())) revertAllChanges() },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = TextStyle(
                            fontFamily = Atkinson,
                            fontSize = 52.sp,
                            fontWeight = FontWeight.Bold,
                            color = NodkinColors.Text,
                            textAlign = TextAlign.Center,
                        ),
                        interactionSource = touches,
                        cursorBrush = SolidColor(NodkinColors.Feed),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    HorizontalDivider(thickness = 3.dp, color = NodkinColors.Feed)
                }
                Text(unit, Modifier.padding(bottom = 8.dp), fontSize = 22.sp)
            }
            FeedButton("+", { model.step(1) }, Modifier.size(88.dp), size = 40.sp, spoken = stringResource(R.string.more_by, step))
        }
        hint?.let { Text(stringResource(it), Modifier.padding(horizontal = 8.dp), color = NodkinColors.Quiet) }
    }
}

@Composable
private fun UnitAndContents(model: FeedEditModel, draft: FeedDraft) {
    Choices(
        label = stringResource(R.string.units),
        options = listOf(VolumeUnit.ML to stringResource(R.string.unit_ml), VolumeUnit.OZ to stringResource(R.string.unit_oz)),
        chosen = draft.unit,
        onChoose = { unit -> unit?.let(model::setUnit) },
        color = NodkinColors.Feed,
    )
    Choices(
        label = stringResource(R.string.contents_label),
        options = listOf(
            Contents.BREAST_MILK to stringResource(R.string.breast_milk),
            Contents.FORMULA to stringResource(R.string.formula),
            Contents.BOTH to stringResource(R.string.both),
        ),
        chosen = draft.contents,
        onChoose = { model.change(draft.copy(contents = it)) },
        optional = true,
        color = NodkinColors.Feed,
    )
}

@Composable
private fun Minutes(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    val min = stringResource(R.string.min)
    val touches = remember { MutableInteractionSource() }
    Column(modifier, Arrangement.spacedBy(6.dp)) {
        Text(label)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                state = numberField(value, touches, onChange),
                modifier = Modifier.weight(1f).semantics { contentDescription = "$label, $min" },
                inputTransformation = { if (length > 3 || !asCharSequence().all(Char::isDigit)) revertAllChanges() },
                lineLimits = TextFieldLineLimits.SingleLine,
                interactionSource = touches,
                textStyle = TextStyle(fontFamily = Atkinson, fontSize = 26.sp, fontWeight = FontWeight.Bold),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors(),
            )
            Text(min)
        }
    }
}

@Composable
private fun Notes(draft: FeedDraft, model: FeedEditModel) {
    OutlinedTextField(
        value = draft.notes,
        onValueChange = { model.change(draft.copy(notes = it)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.notes)) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        shape = RoundedCornerShape(14.dp),
        colors = fieldColors(),
    )
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = NodkinColors.Panel,
    focusedContainerColor = NodkinColors.Panel,
    focusedBorderColor = NodkinColors.Feed,
    focusedLabelColor = NodkinColors.Feed,
    cursorColor = NodkinColors.Feed,
)

/** Takes focus when it appears, so a tap on Save always leads to the reason. */
@Composable
private fun Problem(problem: FeedProblem) {
    val words = LocalTimeText.current
    val text = when (problem) {
        FeedProblem.NoSideOrMinutes -> stringResource(R.string.feed_no_side_or_minutes)
        FeedProblem.NoAmount -> stringResource(R.string.amount_zero)
        FeedProblem.InTheFuture -> stringResource(R.string.feed_future)
        is FeedProblem.Overlaps -> stringResource(R.string.feed_overlaps, words.time(problem.other.start.atZone(problem.other.zone).toLocalTime()))
    }
    val focus = remember { FocusRequester() }
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(problem) {
        focus.requestFocus()
        view.bringIntoView()
    }
    val shape = RoundedCornerShape(16.dp)
    Text(
        text,
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(view)
            .focusRequester(focus)
            .focusable()
            .background(NodkinColors.DangerTint, shape)
            .border(2.dp, NodkinColors.Danger, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive },
    )
}
