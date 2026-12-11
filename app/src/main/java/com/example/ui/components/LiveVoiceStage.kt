package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BanterLevel
import com.example.model.LiveCallPhase
import com.example.model.LiveCallUiState

@Composable
fun LiveVoiceStage(
    liveState: LiveCallUiState,
    banterLevel: BanterLevel,
    nickname: String,
    onToggleCall: () -> Unit,
    onToggleMute: () -> Unit,
    onPokeRoast: () -> Unit,
    onSelectBanterLevel: (BanterLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCallActive = liveState.phase != LiveCallPhase.IDLE && liveState.phase != LiveCallPhase.ERROR

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // Live status pill
            LivePhasePill(phase = liveState.phase)

            Spacer(modifier = Modifier.height(8.dp))

            // Centerpiece animated head with real-time lip-sync mouth
            AnimatedBratanHead(
                mouthOpenness = liveState.mouthOpenness,
                micAmplitude = liveState.micAmplitude,
                phase = liveState.phase,
                banterLevel = banterLevel,
                onTapHead = onPokeRoast,
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Live caption / subtitle card
            AnimatedVisibility(
                visible = liveState.liveBuddyCaption.isNotBlank() ||
                    liveState.liveUserCaption.isNotBlank() ||
                    liveState.errorMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (liveState.errorMessage != null) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (liveState.errorMessage != null) {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (liveState.errorMessage != null) {
                            Text(
                                text = liveState.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            if (liveState.liveUserCaption.isNotBlank()) {
                                Text(
                                    text = "${stringResource(R.string.live_you_prefix)} ${liveState.liveUserCaption}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (liveState.liveBuddyCaption.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                }
                            }
                            if (liveState.liveBuddyCaption.isNotBlank()) {
                                Text(
                                    text = liveState.liveBuddyCaption,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (liveState.liveBuddyCaption.isBlank() &&
                liveState.liveUserCaption.isBlank() &&
                liveState.errorMessage == null
            ) {
                val hintTitle = if (nickname.isNotBlank()) {
                    "$nickname, ${stringResource(R.string.live_idle_hint)}"
                } else {
                    stringResource(R.string.live_idle_hint)
                }
                Text(
                    text = hintTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.live_tap_head_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Banter intensity chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BanterLevel.entries.forEach { level ->
                    val selected = level == banterLevel
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            },
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectBanterLevel(level) }
                            .testTag("live_level_${level.id}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = level.badgeEmoji, style = MaterialTheme.typography.bodyMedium)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = banterLevelLabel(level),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }

        // Bottom Call Controls Dock
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Mute / Unmute Mic
                FilledIconButton(
                    onClick = onToggleMute,
                    enabled = isCallActive,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (liveState.isMicMuted) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = if (liveState.isMicMuted) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    ),
                    modifier = Modifier
                        .size(52.dp)
                        .testTag("live_mute_button"),
                ) {
                    Icon(
                        imageVector = if (liveState.isMicMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        contentDescription = stringResource(
                            if (liveState.isMicMuted) R.string.live_unmute_desc else R.string.live_mute_desc
                        ),
                    )
                }

                // Start / End Live Conversation
                FilledIconButton(
                    onClick = onToggleCall,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (isCallActive) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                        contentColor = if (isCallActive) {
                            MaterialTheme.colorScheme.onError
                        } else {
                            MaterialTheme.colorScheme.onSecondary
                        },
                    ),
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .testTag("live_call_toggle_button"),
                ) {
                    Icon(
                        imageVector = if (isCallActive) Icons.Rounded.CallEnd else Icons.Rounded.Call,
                        contentDescription = stringResource(
                            if (isCallActive) R.string.live_end_call else R.string.live_start_call
                        ),
                        modifier = Modifier.size(30.dp),
                    )
                }

                // Poke for instant live spoken roast
                FilledIconButton(
                    onClick = onPokeRoast,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier
                        .size(52.dp)
                        .testTag("live_poke_roast_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = stringResource(R.string.live_poke_roast),
                    )
                }
            }
        }
    }
}

@Composable
private fun LivePhasePill(phase: LiveCallPhase) {
    val (label, accent) = when (phase) {
        LiveCallPhase.IDLE -> stringResource(R.string.buddy_status_online) to MaterialTheme.colorScheme.onSurfaceVariant
        LiveCallPhase.CONNECTING -> stringResource(R.string.live_connecting) to MaterialTheme.colorScheme.tertiary
        LiveCallPhase.LISTENING -> stringResource(R.string.live_listening) to MaterialTheme.colorScheme.secondary
        LiveCallPhase.THINKING -> stringResource(R.string.live_thinking) to MaterialTheme.colorScheme.tertiary
        LiveCallPhase.SPEAKING -> stringResource(R.string.live_speaking) to MaterialTheme.colorScheme.primary
        LiveCallPhase.ERROR -> "Xatolik" to MaterialTheme.colorScheme.error
    }

    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
    ) {
        Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = accent,
            )
        }
    }
}
