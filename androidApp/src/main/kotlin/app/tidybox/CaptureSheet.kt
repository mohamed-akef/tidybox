package app.tidybox

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import app.tidybox.engine.knownCategories
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CaptureSheet(
    defaultCurrency: String,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val speech = remember(context) { DeviceSpeech(context) }
    val available = remember(speech) { speech.isAvailable() }
    val model = remember { DeviceTransactionModel() }
    val gemma = remember(context) { GemmaTransactionModel(context.applicationContext) }
    val gemmaDownload = remember(gemma) { GemmaModelDownload(context.applicationContext, gemma) }
    var gemmaInstalled by remember(gemma) { mutableStateOf(gemma.installed()) }
    var download by remember { mutableStateOf(GemmaDownloadProgress(GemmaDownloadStatus.IDLE)) }
    var downloadRefresh by remember { mutableStateOf(0) }
    var changingDownload by remember { mutableStateOf(false) }
    val id = remember { UUID.randomUUID() }
    val pack = remember(context) { RulePacks.current(context) }
    val categories = remember(pack) { knownCategories(pack) }
    var merchantRules by remember { mutableStateOf(emptyMap<String, String>()) }
    var categoryOverride by remember { mutableStateOf<String?>(null) }
    var modelCategory by remember { mutableStateOf<String?>(null) }
    var modelStatus by remember { mutableStateOf<TransactionModelStatus?>(null) }
    var modelNotice by remember { mutableStateOf<Int?>(null) }
    var preparingModel by remember { mutableStateOf(false) }
    var analysisJob by remember { mutableStateOf<Job?>(null) }
    var draft by remember { mutableStateOf(CaptureDraft(currency = defaultCurrency)) }
    var transcript by remember { mutableStateOf<String?>(null) }
    var listening by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(context) {
        merchantRules = withContext(Dispatchers.IO) {
            Db.get(context).tidyBoxQueries.rules().executeAsList().associate { it.merchant_key to it.category }
        }
    }
    LaunchedEffect(available, gemmaInstalled) {
        if (available && !gemmaInstalled) modelStatus = model.status()
    }
    LaunchedEffect(available, gemmaInstalled, gemmaDownload, downloadRefresh) {
        if (!available || !gemma.supported || gemmaInstalled) return@LaunchedEffect
        while (true) {
            download = gemmaDownload.progress()
            when (download.status) {
                GemmaDownloadStatus.ACTIVE, GemmaDownloadStatus.WAITING -> delay(1_000)
                GemmaDownloadStatus.COMPLETE -> {
                    download = GemmaDownloadProgress(GemmaDownloadStatus.VERIFYING)
                    gemmaInstalled = gemmaDownload.finish()
                    download = GemmaDownloadProgress(
                        if (gemmaInstalled) GemmaDownloadStatus.IDLE else GemmaDownloadStatus.FAILED,
                    )
                    break
                }
                else -> break
            }
        }
    }

    fun startSpeech() {
        if (listening || saving || analysisJob != null) return
        listening = true
        finishing = false
        error = null
        speech.start(onTranscript = { text ->
            listening = false
            transcript = text
            categoryOverride = null
            modelCategory = null
            modelNotice = null
            if (needsManualVoiceEntry(text)) {
                draft = CaptureDraft(type = null)
                modelNotice = R.string.speech_single_transaction
                return@start
            }
            val fallback = draftFromTranscript(text, ENGLISH_SPEECH_LOCALE, defaultCurrency)
            draft = fallback
            if (gemmaInstalled || modelStatus == TransactionModelStatus.READY || modelStatus == null) {
                val job = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val proposed = if (gemmaInstalled) {
                            gemma.interpret(text, categories, fallback)
                        } else {
                            if (modelStatus == null) modelStatus = model.status()
                            if (modelStatus != TransactionModelStatus.READY) return@launch
                            model.interpret(text, categories, fallback)
                        }
                        if (proposed == null) {
                            modelNotice = R.string.capture_ai_fallback
                        } else {
                            draft = proposed.draft
                            modelCategory = proposed.category
                            modelNotice = R.string.capture_ai_review
                        }
                    } finally {
                        analysisJob = null
                    }
                }
                analysisJob = job
                job.start()
            }
        }, onError = {
            listening = false
            error = it
        })
    }

    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startSpeech() else error = R.string.speech_permission
    }
    DisposableEffect(lifecycle, speech, model) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                speech.close()
                listening = false
                analysisJob?.cancel()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            speech.close()
            analysisJob?.cancel()
            model.close()
        }
    }

    val analyzing = analysisJob != null
    val editable = !listening && !saving && !analyzing
    val reviewed = draft.reviewed(locale)
    val ruleCategory = reviewed?.let { categorizeCapture(it, merchantRules, pack).category }
    val suggestedCategory = ruleCategory ?: modelCategory
    val uncategorized = stringResource(R.string.uncategorized)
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
                    enabled = !saving && !analyzing && !(listening && finishing),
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
                    else transcript?.let { stringResource(R.string.speech_transcript, it) }
                        ?: stringResource(R.string.speech_example, stringResource(R.string.speech_example_en)),
                    style = MaterialTheme.typography.bodySmall,
                )
                when {
                    analyzing -> {
                        Text(stringResource(R.string.capture_ai_running), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { analysisJob?.cancel() }) {
                            Text(stringResource(R.string.capture_ai_skip))
                        }
                    }
                    gemmaInstalled -> Text(stringResource(R.string.capture_gemma_ready), style = MaterialTheme.typography.bodySmall)
                    preparingModel -> Text(stringResource(R.string.capture_ai_preparing), style = MaterialTheme.typography.bodySmall)
                    modelStatus == TransactionModelStatus.DOWNLOADABLE || modelStatus == TransactionModelStatus.DOWNLOADING -> {
                        val downloadable = modelStatus == TransactionModelStatus.DOWNLOADABLE
                        TextButton(enabled = editable, onClick = {
                            preparingModel = true
                            scope.launch {
                                try {
                                    if (downloadable && !model.download()) modelNotice = R.string.capture_ai_download_failed
                                    else modelNotice = null
                                    modelStatus = model.status()
                                } finally {
                                    preparingModel = false
                                }
                            }
                        }) {
                            Text(stringResource(if (downloadable) R.string.capture_ai_download else R.string.capture_ai_check_download))
                        }
                    }
                    modelStatus == TransactionModelStatus.READY && transcript == null ->
                        Text(stringResource(R.string.capture_ai_ready), style = MaterialTheme.typography.bodySmall)
                    modelStatus == TransactionModelStatus.UNAVAILABLE && !gemma.supported ->
                        Text(stringResource(R.string.capture_ai_unavailable), style = MaterialTheme.typography.bodySmall)
                }
                if (gemma.supported) {
                    if (gemmaInstalled) {
                        TextButton(enabled = editable && !changingDownload, onClick = {
                            changingDownload = true
                            scope.launch {
                                try {
                                    if (gemma.remove()) {
                                        gemmaInstalled = false
                                        modelNotice = null
                                    } else {
                                        modelNotice = R.string.capture_gemma_remove_failed
                                    }
                                } finally {
                                    changingDownload = false
                                }
                            }
                        }) { Text(stringResource(R.string.capture_gemma_remove)) }
                    } else {
                        when (download.status) {
                            GemmaDownloadStatus.COMPLETE, GemmaDownloadStatus.VERIFYING ->
                                Text(stringResource(R.string.capture_gemma_verifying), style = MaterialTheme.typography.bodySmall)
                            GemmaDownloadStatus.ACTIVE, GemmaDownloadStatus.WAITING -> {
                                val label = if (download.status == GemmaDownloadStatus.WAITING) {
                                    stringResource(R.string.capture_gemma_waiting)
                                } else {
                                    stringResource(R.string.capture_gemma_progress, (download.fraction * 100).toInt())
                                }
                                Text(label, style = MaterialTheme.typography.bodySmall)
                                LinearProgressIndicator(progress = { download.fraction }, modifier = Modifier.fillMaxWidth())
                                TextButton(enabled = !changingDownload, onClick = {
                                    changingDownload = true
                                    scope.launch {
                                        try {
                                            if (gemmaDownload.cancel()) downloadRefresh++
                                        } finally {
                                            changingDownload = false
                                        }
                                    }
                                }) { Text(stringResource(R.string.capture_gemma_cancel)) }
                            }
                            GemmaDownloadStatus.IDLE, GemmaDownloadStatus.FAILED -> {
                                if (download.status == GemmaDownloadStatus.FAILED) {
                                    Text(stringResource(R.string.capture_gemma_download_failed), style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(enabled = editable && !changingDownload, onClick = {
                                    changingDownload = true
                                    scope.launch {
                                        try {
                                            if (gemmaDownload.start()) {
                                                download = GemmaDownloadProgress(GemmaDownloadStatus.ACTIVE)
                                                downloadRefresh++
                                            } else {
                                                download = GemmaDownloadProgress(GemmaDownloadStatus.FAILED)
                                            }
                                        } finally {
                                            changingDownload = false
                                        }
                                    }
                                }) { Text(stringResource(R.string.capture_gemma_download)) }
                            }
                        }
                    }
                }
                modelNotice?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
            } else {
                Text(stringResource(R.string.speech_unavailable), style = MaterialTheme.typography.bodySmall)
            }
            error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (editable && transcript != null && reviewed == null) {
                Text(stringResource(R.string.speech_review_needed), style = MaterialTheme.typography.bodySmall)
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(draft.type == TxType.PURCHASE, {
                    if (draft.type != TxType.PURCHASE) modelCategory = null
                    draft = draft.copy(type = TxType.PURCHASE)
                },
                    { Text(stringResource(R.string.expense)) }, enabled = editable)
                FilterChip(draft.type == TxType.DEPOSIT, {
                    if (draft.type != TxType.DEPOSIT) modelCategory = null
                    draft = draft.copy(type = TxType.DEPOSIT)
                },
                    { Text(stringResource(R.string.income)) }, enabled = editable)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val invalidCurrency = draft.currency.isNotEmpty() && currencyCode(draft.currency) == null
                val invalidAmount = draft.type != null && draft.amount.isNotEmpty() &&
                    draft.currency.isNotEmpty() && !invalidCurrency && reviewed == null
                OutlinedTextField(draft.amount, { draft = draft.copy(amount = it) }, Modifier.weight(1f), isError = invalidAmount,
                    enabled = editable, label = { Text(stringResource(R.string.capture_amount)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(draft.currency, { if (it.length <= 3) draft = draft.copy(currency = it.uppercase(Locale.ROOT)) },
                    Modifier.weight(1f), enabled = editable, isError = invalidCurrency, label = { Text(stringResource(R.string.capture_currency)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters), singleLine = true)
            }
            OutlinedTextField(draft.merchant, {
                draft = draft.copy(merchant = it)
                modelCategory = null
            }, Modifier.fillMaxWidth(),
                enabled = editable, label = { Text(stringResource(R.string.capture_merchant)) }, singleLine = true)
            CaptureChoice(
                label = stringResource(R.string.capture_category, categoryOverride ?: suggestedCategory ?: uncategorized),
                enabled = editable,
            ) { close ->
                DropdownMenuItem(text = { Text(stringResource(R.string.capture_auto_category, suggestedCategory ?: uncategorized)) }, onClick = {
                    categoryOverride = null
                    close()
                })
                for (category in categories) {
                    DropdownMenuItem(text = { Text(category) }, onClick = {
                        categoryOverride = category
                        close()
                    })
                }
            }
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
                    val chosenCategory = categoryOverride ?: modelCategory.takeIf { ruleCategory == null }
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                storeCapture(Db.get(context), pack, reviewed, source, System.currentTimeMillis(), id, chosenCategory)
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

@Composable
private fun CaptureChoice(label: String, enabled: Boolean, options: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled) { Text(label) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options { open = false }
        }
    }
}
