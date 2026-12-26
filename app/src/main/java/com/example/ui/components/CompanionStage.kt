package com.example.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.SentimentSatisfiedAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.agent.AssistantMood

// Exact dark teal backdrop matching the generated companion illustrations for seamless blending
private val CompanionBackdropColor = Color(0xFF0A161B)

fun drawableForMood(mood: AssistantMood): Int = when (mood) {
    AssistantMood.HAPPY -> R.drawable.img_maya_happy
    AssistantMood.EXCITED -> R.drawable.img_maya_excited
    AssistantMood.LISTENING -> R.drawable.img_maya_listening
    AssistantMood.PROUD -> R.drawable.img_maya_proud
}

@Composable
fun TopCompanionHeader(
    assistantName: String,
    statusLabel: String,
    currentMood: AssistantMood,
    isActive: Boolean,
    onMenuClick: () -> Unit,
    onAvatarClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = onMenuClick,
            modifier = Modifier.testTag("top_menu_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Menu,
                contentDescription = "Open controls",
                tint = MaterialTheme.colorScheme.onBackground
            )
        }

        // Iconic central status pill from the companion layout
        Surface(
            shape = RoundedCornerShape(50.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(
                width = 1.2.dp,
                color = if (isActive) accent.copy(alpha = 0.85f) else MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier
                .clickable(onClick = onAvatarClick)
                .testTag("top_companion_pill")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                    modifier = Modifier.size(30.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = assistantName.firstOrNull()?.uppercase() ?: "M",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Text(
                        text = assistantName.uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusLabel.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }

                AnimatedEqualizerBars(
                    isActive = isActive,
                    barColor = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .height(16.dp)
                        .padding(end = 4.dp)
                )
            }
        }

        // Mini live expression avatar thumbnail
        Surface(
            shape = CircleShape,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
            color = CompanionBackdropColor,
            modifier = Modifier
                .size(48.dp)
                .clickable(onClick = onAvatarClick)
                .testTag("top_avatar_button")
        ) {
            CompanionAvatarImage(
                mood = currentMood,
                contentDescription = "$assistantName avatar",
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun CompanionPortraitStage(
    assistantName: String,
    currentMood: AssistantMood,
    isListening: Boolean,
    isSpeaking: Boolean,
    isWorking: Boolean,
    mouthOpenness: Float = 0f,
    isHandsFree: Boolean = false,
    onAvatarTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = MaterialTheme.colorScheme.background
    val isLive = isListening || isSpeaking || isWorking

    val smoothLip by animateFloatAsState(
        targetValue = if (isSpeaking) mouthOpenness.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(durationMillis = if (mouthOpenness > 0.12f) 55 else 85),
        label = "lip_sync_alpha"
    )

    val infinite = rememberInfiniteTransition(label = "avatar_glow")
    val glowAlpha by infinite.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_alpha"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(296.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(CompanionBackdropColor)
            .clickable(onClick = onAvatarTap)
            .testTag("companion_avatar_stage"),
        contentAlignment = Alignment.Center
    ) {
        // Subtle ambient aura behind her shoulders when listening/speaking
        if (isLive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                (if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                    .copy(alpha = glowAlpha),
                                Color.Transparent
                            )
                        )
                    )
            )
        }

        // While speaking, lock base to img_maya_happy so the pixel-matched img_maya_speaking
        // mouth frame blends seamlessly without ghosting hair/eyes across different poses.
        val displayedMood = if (isSpeaking) AssistantMood.HAPPY else currentMood
        val speakingPreviewPainter = if (LocalInspectionMode.current) {
            painterResource(R.drawable.img_maya_speaking)
        } else {
            null
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val bounce = if (isSpeaking) smoothLip else 0f
                    translationY = -bounce * 4.5f
                    scaleX = 1f + bounce * 0.012f
                    scaleY = 1f + bounce * 0.012f
                }
        ) {
            Crossfade(
                targetState = displayedMood,
                animationSpec = tween(durationMillis = 280),
                label = "mood_crossfade",
                modifier = Modifier.fillMaxSize()
            ) { mood ->
                CompanionAvatarImage(
                    mood = mood,
                    contentDescription = "$assistantName feeling ${mood.label}",
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Pre-mounted open-mouth layer driven directly by live audio RMS amplitude
            if (isSpeaking) {
                AsyncImage(
                    model = R.drawable.img_maya_speaking,
                    contentDescription = null,
                    placeholder = speakingPreviewPainter,
                    error = speakingPreviewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // Subtle crisp blend for mid-vowels and full open on louder syllables
                            alpha = (smoothLip * 1.25f).coerceIn(0f, 1f)
                        }
                )
            }
        }

        // Edge blend gradients so portrait melts into Obsidian dark canvas
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to bgColor.copy(alpha = 0.65f),
                        0.16f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1.0f to bgColor.copy(alpha = 0.96f)
                    )
                )
        )

        // Floating sound wave indicator (left) while speaking or listening
        if (isSpeaking || isListening || isWorking) {
            Surface(
                shape = RoundedCornerShape(50.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                border = BorderStroke(
                    1.dp,
                    (if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        .copy(alpha = 0.6f)
                ),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimatedEqualizerBars(
                        isActive = true,
                        barColor = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.height(14.dp)
                    )
                    Text(
                        text = when {
                            isSpeaking && isHandsFree -> "Speaking • Talk to interrupt"
                            isSpeaking -> "Speaking"
                            isListening && isHandsFree -> "Mic Live"
                            isListening -> "Listening"
                            else -> "Working"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Floating Mood Badge (right) matching reference screenshots
        Surface(
            shape = RoundedCornerShape(50.dp),
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
            border = BorderStroke(
                1.dp,
                when (currentMood) {
                    AssistantMood.EXCITED -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
                    AssistantMood.PROUD -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                    AssistantMood.LISTENING -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
                    AssistantMood.HAPPY -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                }
            ),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp)
                .testTag("companion_mood_badge")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = when (currentMood) {
                        AssistantMood.EXCITED -> Icons.Rounded.Celebration
                        AssistantMood.PROUD -> Icons.Rounded.AutoAwesome
                        AssistantMood.LISTENING -> Icons.Rounded.Hearing
                        AssistantMood.HAPPY -> Icons.Rounded.SentimentSatisfiedAlt
                    },
                    contentDescription = null,
                    tint = when (currentMood) {
                        AssistantMood.EXCITED -> MaterialTheme.colorScheme.tertiary
                        AssistantMood.PROUD -> MaterialTheme.colorScheme.primary
                        AssistantMood.LISTENING -> MaterialTheme.colorScheme.secondary
                        AssistantMood.HAPPY -> MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = currentMood.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun CompanionAvatarImage(
    mood: AssistantMood,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val resId = drawableForMood(mood)
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(resId)
    } else {
        null
    }
    AsyncImage(
        model = resId,
        contentDescription = contentDescription,
        placeholder = previewPainter,
        error = previewPainter,
        contentScale = ContentScale.Crop,
        modifier = modifier
    )
}

@Composable
fun AnimatedEqualizerBars(
    isActive: Boolean,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "eq")
    val heights = listOf(0.35f, 0.7f, 0.5f, 0.9f).mapIndexed { idx, base ->
        if (isActive) {
            val anim by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 380 + idx * 120, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "eq_bar_$idx"
            )
            anim
        } else {
            base * 0.45f
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp)
    ) {
        heights.forEach { fraction ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight(fraction.coerceIn(0.2f, 1f))
                    .clip(RoundedCornerShape(50))
                    .background(barColor)
            )
        }
    }
}

@Composable
fun moodTint(mood: AssistantMood): Color = when (mood) {
    AssistantMood.EXCITED -> MaterialTheme.colorScheme.tertiary
    AssistantMood.PROUD -> MaterialTheme.colorScheme.primary
    AssistantMood.LISTENING -> MaterialTheme.colorScheme.secondary
    AssistantMood.HAPPY -> MaterialTheme.colorScheme.error
}

@Composable
fun MoodHeartIcon(mood: AssistantMood, modifier: Modifier = Modifier) {
    Icon(
        imageVector = Icons.Rounded.Favorite,
        contentDescription = null,
        tint = moodTint(mood),
        modifier = modifier
    )
}
