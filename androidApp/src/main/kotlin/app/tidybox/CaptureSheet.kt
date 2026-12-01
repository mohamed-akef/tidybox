package app.tidybox

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.tidybox.engine.TxType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CaptureSheet(defaultCurrency: String, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val speech = remember(context) { DeviceSpeech(context) }
    val available = remember(speech) { speech.isAvailable() }
    val id = remember { UUID.randomUUID() }
    var draft by remember { mutableStateOf(CaptureDraft(currency = defaultCurrency)) }
    var transcript by remember { mutableStateOf<String?>(null) }
    var listening by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }

    fun startSpeech() {
        if (listening || saving) return
        listening = true
        finishing = false
        error = null
        speech.start(locale, onTranscript = { text ->
            listening = false
            transcript = text
            draft = draftFromTranscript(text, locale, draft.currency)
        }, onError = {
            listening = false
            error = it
        })
    }

    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startSpeech() else error = R.string.speech_permission
    }

    DisposableEffect(lifecycle, speech) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                speech.close()
                listening = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            speech.close()
        }
    }

    val editable = !listening && !saving
    val reviewed = draft.reviewed(locale)
    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.capture_title), style = MaterialTheme.typography.titleLarge)
            if (available) {
                OutlinedButton(
                    enabled = !saving && !(listening && finishing),
                    onClick = {
                        when {
                            listening -> {
                                finishing = true
                                speech.stop()
                            }
                            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED ->
                                startSpeech()
                            else -> microphone.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                ) {
                    Text(stringResource(when {
                        listening && finishing -> R.string.speech_processing
                        listening -> R.string.speech_done
                        else -> R.string.speech_start
                    }))
                }
                Text(
                    if (listening) stringResource(R.string.speech_listening)
                    else transcript ?: stringResource(R.string.speech_example),
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Text(stringResource(R.string.speech_unavailable), style = MaterialTheme.typography.bodySmall)
            }
            error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(draft.type == TxType.PURCHASE, { draft = draft.copy(type = TxType.PURCHASE) },
                    { Text(stringResource(R.string.expense)) }, enabled = editable)
                FilterChip(draft.type == TxType.DEPOSIT, { draft = draft.copy(type = TxType.DEPOSIT) },
                    { Text(stringResource(R.string.income)) }, enabled = editable)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val invalidCurrency = draft.currency.isNotEmpty() && currencyCode(draft.currency) == null
                val invalidAmount = draft.amount.isNotEmpty() && draft.currency.isNotEmpty() && !invalidCurrency && reviewed == null
                OutlinedTextField(draft.amount, { draft = draft.copy(amount = it) }, Modifier.weight(1f), isError = invalidAmount,
                    enabled = editable, label = { Text(stringResource(R.string.capture_amount)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(draft.currency, { if (it.length <= 3) draft = draft.copy(currency = it.uppercase(Locale.ROOT)) },
                    Modifier.weight(1f), enabled = editable, isError = invalidCurrency, label = { Text(stringResource(R.string.capture_currency)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters), singleLine = true)
            }
            OutlinedTextField(draft.merchant, { draft = draft.copy(merchant = it) }, Modifier.fillMaxWidth(),
                enabled = editable, label = { Text(stringResource(R.string.capture_merchant)) }, singleLine = true)
            Text(stringResource(R.string.capture_payment), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (method in PaymentMethod.entries) {
                    FilterChip(draft.payment == method, { draft = draft.copy(payment = method.takeUnless { it == draft.payment }) },
                        { Text(stringResource(method.label)) }, enabled = editable)
                }
            }
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = editable && reviewed != null,
                onClick = {
                    if (saving || reviewed == null) return@Button
                    saving = true
                    error = null
                    val source = if (transcript == null) CaptureSource.MANUAL else CaptureSource.VOICE
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                storeCapture(Db.get(context), RulePacks.current(context), reviewed, source, System.currentTimeMillis(), id)
                            }
                            onSaved()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            saving = false
                            error = R.string.capture_save_failed
                        }
                    }
                },
            ) { Text(stringResource(R.string.capture_save)) }
        }
    }
}
