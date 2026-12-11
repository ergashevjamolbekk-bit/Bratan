package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.model.AppScreenMode
import com.example.model.LiveCallPhase
import com.example.model.ReplyUiState
import com.example.model.VoicePlaybackState
import com.example.model.VoiceRecordingState
import com.example.ui.components.BratanTopBar
import com.example.ui.components.BuddySettingsSheet
import com.example.ui.components.ChatComposerBar
import com.example.ui.components.ChatMessageBubble
import com.example.ui.components.EmptyHangoutState
import com.example.ui.components.ErrorBannerCard
import com.example.ui.components.LiveVoiceStage
import com.example.ui.components.StreamingBuddyBubble
import kotlinx.coroutines.launch

private enum class PendingAudioAction {
    LIVE_CALL,
    VOICE_NOTE,
}

@Composable
fun ChatScreen(
    viewModel: ChatViewModel = viewModel(),
    modifier: Modifier = Modifier,
) {
    val screenMode by viewModel.screenMode.collectAsStateWithLifecycle()
    val liveState by viewModel.liveCallState.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val replyState by viewModel.replyState.collectAsStateWithLifecycle()
    val recordingState by viewModel.recordingState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()

    var inputText by rememberSaveable { mutableStateOf("") }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showClearDialog by rememberSaveable { mutableStateOf(false) }
    var pendingAudioAction by remember { mutableStateOf<PendingAudioAction?>(null) }

    val context = LocalContext.current
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    val copiedSnackbarText = stringResource(R.string.copied_snackbar)
    val micPermissionNeededText = stringResource(R.string.voice_permission_needed)

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingAudioAction
        pendingAudioAction = null
        if (granted) {
            when (action) {
                PendingAudioAction.LIVE_CALL -> viewModel.startOrRestartLiveCall()
                PendingAudioAction.VOICE_NOTE -> viewModel.startVoiceRecording()
                null -> Unit
            }
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(micPermissionNeededText)
            }
        }
    }

    fun ensureMicPermissionThen(action: PendingAudioAction, onGranted: () -> Unit) {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            onGranted()
        } else {
            pendingAudioAction = action
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val isLiveCallActive = liveState.phase != LiveCallPhase.IDLE && liveState.phase != LiveCallPhase.ERROR
    val isTyping = if (screenMode == AppScreenMode.LIVE) {
        liveState.phase == LiveCallPhase.THINKING || liveState.phase == LiveCallPhase.CONNECTING
    } else {
        replyState is ReplyUiState.Loading ||
            replyState is ReplyUiState.Streaming ||
            recordingState is VoiceRecordingState.Processing
    }
    val isListening = if (screenMode == AppScreenMode.LIVE) {
        liveState.phase == LiveCallPhase.LISTENING
    } else {
        recordingState is VoiceRecordingState.Recording
    }
    val isSpeaking = if (screenMode == AppScreenMode.LIVE) {
        liveState.phase == LiveCallPhase.SPEAKING
    } else {
        playbackState is VoicePlaybackState.Playing
    }

    LaunchedEffect(messages.size, replyState, screenMode) {
        if (screenMode == AppScreenMode.CHAT && messages.isNotEmpty()) {
            val extraItem = if (replyState !is ReplyUiState.Idle) 1 else 0
            val targetIndex = (messages.size - 1 + extraItem).coerceAtLeast(0)
            listState.animateScrollToItem(targetIndex)
        }
    }

    val primaryGlow = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    val secondaryGlow = MaterialTheme.colorScheme.secondary.copy(alpha = 0.11f)
    val bgColor = MaterialTheme.colorScheme.background

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(bgColor)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(primaryGlow, bgColor.copy(alpha = 0f)),
                        center = Offset(size.width * 0.88f, size.height * 0.15f),
                        radius = size.maxDimension * 0.58f,
                    ),
                    radius = size.maxDimension * 0.58f,
                    center = Offset(size.width * 0.88f, size.height * 0.15f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(secondaryGlow, bgColor.copy(alpha = 0f)),
                        center = Offset(size.width * 0.12f, size.height * 0.82f),
                        radius = size.maxDimension * 0.54f,
                    ),
                    radius = size.maxDimension * 0.54f,
                    center = Offset(size.width * 0.12f, size.height * 0.82f),
                )
            },
        containerColor = bgColor.copy(alpha = 0f),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding(),
                contentAlignment = Alignment.Center,
            ) {
                BratanTopBar(
                    screenMode = screenMode,
                    banterLevel = preferences.banterLevel,
                    autoSpeakEnabled = preferences.autoSpeakReplies,
                    isTyping = isTyping,
                    isListening = isListening,
                    isSpeaking = isSpeaking,
                    hasMessages = messages.isNotEmpty(),
                    onSelectMode = { mode -> viewModel.selectScreenMode(mode) },
                    onToggleAutoSpeak = { viewModel.toggleAutoSpeak() },
                    onOpenSettings = { showSettingsSheet = true },
                    onClearChat = { showClearDialog = true },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        },
        bottomBar = {
            if (screenMode == AppScreenMode.CHAT) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding(),
                    contentAlignment = Alignment.Center,
                ) {
                    ChatComposerBar(
                        inputText = inputText,
                        onInputChange = { inputText = it },
                        isBusy = isTyping,
                        recordingState = recordingState,
                        showQuickBoost = messages.isNotEmpty(),
                        onSendClick = {
                            val toSend = inputText
                            inputText = ""
                            viewModel.sendMessage(toSend)
                        },
                        onBoostClick = { viewModel.sendMoodBoost() },
                        onStartVoiceClick = {
                            ensureMicPermissionThen(PendingAudioAction.VOICE_NOTE) {
                                viewModel.startVoiceRecording()
                            }
                        },
                        onStopSendVoiceClick = { viewModel.stopAndSendVoiceRecording() },
                        onCancelVoiceClick = { viewModel.cancelVoiceRecording() },
                        modifier = Modifier.widthIn(max = 720.dp),
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
            ) {
                when (screenMode) {
                    AppScreenMode.LIVE -> {
                        LiveVoiceStage(
                            liveState = liveState,
                            banterLevel = preferences.banterLevel,
                            nickname = preferences.nickname,
                            onToggleCall = {
                                if (isLiveCallActive) {
                                    viewModel.stopLiveCall()
                                } else {
                                    ensureMicPermissionThen(PendingAudioAction.LIVE_CALL) {
                                        viewModel.startOrRestartLiveCall()
                                    }
                                }
                            },
                            onToggleMute = { viewModel.toggleLiveMute() },
                            onPokeRoast = { viewModel.pokeLiveHead() },
                            onSelectBanterLevel = { level -> viewModel.selectBanterLevel(level) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    AppScreenMode.CHAT -> {
                        if (messages.isEmpty() && replyState is ReplyUiState.Idle) {
                            EmptyHangoutState(
                                nickname = preferences.nickname,
                                banterLevel = preferences.banterLevel,
                                onStartVoiceChatClick = {
                                    viewModel.selectScreenMode(AppScreenMode.LIVE)
                                    ensureMicPermissionThen(PendingAudioAction.LIVE_CALL) {
                                        viewModel.startOrRestartLiveCall()
                                    }
                                },
                                onQuickPromptClick = { prompt -> viewModel.sendMessage(prompt) },
                                onBoostMoodClick = { viewModel.sendMoodBoost() },
                                onSelectBanterLevel = { level -> viewModel.selectBanterLevel(level) },
                                modifier = Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                            )
                        } else {
                            val lastBuddyId = messages.lastOrNull { !it.isFromUser }?.id
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .testTag("chat_message_list"),
                            ) {
                                itemsIndexed(
                                    items = messages,
                                    key = { _, item -> item.id },
                                ) { _, msg ->
                                    ChatMessageBubble(
                                        message = msg,
                                        isLatestBuddyMessage = msg.id == lastBuddyId && !isTyping,
                                        playbackState = playbackState,
                                        onPlayVoiceClick = { viewModel.togglePlayBuddyMessage(it) },
                                        onCopyClick = { text ->
                                            clipboardManager.setText(AnnotatedString(text))
                                            scope.launch {
                                                snackbarHostState.showSnackbar(copiedSnackbarText)
                                            }
                                        },
                                        onRegenerateClick = { viewModel.regenerateLastReply() },
                                    )
                                }

                                when (val current = replyState) {
                                    ReplyUiState.Loading -> {
                                        item(key = "streaming_loading") {
                                            StreamingBuddyBubble(streamingText = null)
                                        }
                                    }

                                    is ReplyUiState.Streaming -> {
                                        item(key = "streaming_text") {
                                            StreamingBuddyBubble(streamingText = current.text)
                                        }
                                    }

                                    is ReplyUiState.Error -> {
                                        item(key = "error_banner") {
                                            ErrorBannerCard(
                                                message = current.message,
                                                canRetry = current.failedPrompt != null,
                                                onRetry = { viewModel.retryFailedReply() },
                                            )
                                        }
                                    }

                                    ReplyUiState.Idle -> Unit
                                }

                                item(key = "bottom_spacer") {
                                    Spacer(modifier = Modifier.height(4.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSettingsSheet) {
        BuddySettingsSheet(
            currentPreferences = preferences,
            onDismiss = { showSettingsSheet = false },
            onSave = { nickname, level, autoSpeak ->
                viewModel.updatePreferences(
                    nickname = nickname,
                    banterLevel = level,
                    autoSpeakReplies = autoSpeak,
                )
            },
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.clear_chat_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.clear_chat_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        viewModel.clearChat()
                    },
                    modifier = Modifier.testTag("confirm_clear_chat_button"),
                ) {
                    Text(
                        text = stringResource(R.string.clear_chat_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearDialog = false },
                    modifier = Modifier.testTag("cancel_clear_chat_button"),
                ) {
                    Text(text = stringResource(R.string.cancel_action))
                }
            },
        )
    }
}
