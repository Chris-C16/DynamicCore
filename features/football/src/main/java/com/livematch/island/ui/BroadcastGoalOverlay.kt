package com.livematch.island.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livematch.island.crests.Big5ClubProfile
import com.livematch.island.island.Big5GoalCelebrationRenderer
import com.livematch.island.model.LiveMatch
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Scena gol in stile Broadcast Premier / Apple Sports per Compose.
 * Transizione fluida a strati: bagliore diagonale -> ingresso punteggio/marcatore -> assestamento.
 */
@Composable
fun BroadcastGoalOverlay(
    match: LiveMatch,
    scoringClub: Big5ClubProfile,
    scoringCrest: Bitmap?,
    clockLabel: String,
    font: FontFamily,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val theme = remember(scoringClub) { scoringClub.toGoalTheme() }
    val goalArtResId = remember(context, scoringClub) {
        Big5GoalCelebrationRenderer.resolveGoalArtResId(context, scoringClub)
    }

    val primary = remember(theme.primaryColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(theme.primaryColorHex)) }
            .getOrDefault(Color(0xFF1E3A8A))
    }
    val secondary = remember(theme.secondaryColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(theme.secondaryColorHex)) }
            .getOrDefault(Color(0xFF0F172A))
    }
    val accent = remember(theme.accentColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(theme.accentColorHex)) }
            .getOrDefault(Color.White)
    }

    val darkBaseA = remember(primary) { lerp(primary, Color(0xFF060911), 0.70f) }
    val darkBaseB = remember(secondary) { lerp(secondary, Color(0xFF05080F), 0.80f) }

    // Transizione a strati: bagliore diagonale -> ingresso punteggio/marcatore -> assestamento
    val introSweep = remember(match.id, scoringClub.id, match.homeScore, match.awayScore) { Animatable(0f) }
    val crestScale = remember(match.id, scoringClub.id, match.homeScore, match.awayScore) { Animatable(0.84f) }
    val scoreReveal = remember(match.id, scoringClub.id, match.homeScore, match.awayScore) { Animatable(0f) }
    val artReveal = remember(match.id, scoringClub.id, match.homeScore, match.awayScore) { Animatable(0f) }

    LaunchedEffect(match.id, scoringClub.id, match.homeScore, match.awayScore) {
        launch {
            introSweep.animateTo(1f, tween(durationMillis = 680, easing = FastOutSlowInEasing))
        }
        launch {
            crestScale.animateTo(1f, tween(durationMillis = 360, easing = FastOutSlowInEasing))
        }
        launch {
            delay(140L)
            scoreReveal.animateTo(1f, tween(durationMillis = 320, easing = FastOutSlowInEasing))
        }
        launch {
            delay(180L)
            artReveal.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
        }
    }

    val transition = rememberInfiniteTransition(label = "goalBroadcast")
    val ambientPulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ambientPulse"
    )

    val scorerLine = remember(match, clockLabel, scoringClub.officialName) {
        Big5GoalCelebrationRenderer.formatGoalScorerLine(match, clockLabel, scoringClub.officialName)
    }
    val leagueLabel = remember(match, scoringClub) {
        match.competitionHeaderText().takeIf { it.isNotBlank() } ?: scoringClub.league.displayName
    }

    val cardShape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .clipToBounds()
            .background(Brush.linearGradient(listOf(darkBaseA, darkBaseB)))
            .border(0.5.dp, Color(0x1AFFFFFF), cardShape)
            .clickable(onClick = onDismiss)
    ) {
        // Layer 1: Glow morbido dietro lo stemma + fascio di luce diagonale sottile
        Canvas(modifier = Modifier.matchParentSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primary.copy(alpha = 0.42f), Color.Transparent),
                    center = Offset(size.width * 0.15f, size.height * 0.54f),
                    radius = size.maxDimension * 0.44f
                ),
                radius = size.maxDimension * 0.44f,
                center = Offset(size.width * 0.15f, size.height * 0.54f)
            )
            val centerX = -size.width * 0.20f + introSweep.value * (size.width * 1.35f)
            val bandW = size.width * 0.18f
            val slant = size.height * 0.42f
            val path = Path().apply {
                moveTo(centerX - bandW * 0.5f + slant, 0f)
                lineTo(centerX + bandW * 0.5f + slant, 0f)
                lineTo(centerX + bandW * 0.5f - slant, size.height)
                lineTo(centerX - bandW * 0.5f - slant, size.height)
                close()
            }
            val sweepAlpha = (1f - (introSweep.value * 0.45f)).coerceIn(0.35f, 1f)
            drawPath(
                path = path,
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        accent.copy(alpha = 0.14f * sweepAlpha),
                        Color.White.copy(alpha = 0.22f * sweepAlpha),
                        accent.copy(alpha = 0.10f * sweepAlpha),
                        Color.Transparent
                    ),
                    startX = centerX - bandW,
                    endX = centerX + bandW
                )
            )
        }

        // Layer 2: Grafica identitaria a destra (35%-100% larghezza, allineata in basso a destra con padding top 9dp)
        if (goalArtResId != 0) {
            Image(
                painter = painterResource(id = goalArtResId),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.BottomEnd,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .fillMaxWidth(0.65f)
                    .fillMaxHeight()
                    .padding(top = 9.dp)
                    .alpha(artReveal.value)
            )
            // Scrim orizzontale calibrato nei colori scuri del club: 90% da 0% a 34%, poi sfuma a 0% entro il 54%
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to darkBaseA.copy(alpha = 0.90f),
                            0.34f to darkBaseA.copy(alpha = 0.88f),
                            0.54f to Color.Transparent,
                            1.0f to Color.Transparent
                        )
                    )
            )
        } else if (scoringCrest != null && !scoringCrest.isRecycled) {
            Image(
                bitmap = scoringCrest.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp)
                    .size(124.dp)
                    .alpha(artReveal.value * 0.17f)
            )
        }

        // Layer 3: Gerarchia Broadcast Premier / Apple Sports
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "GOAL • ${leagueLabel.uppercase()}",
                    fontFamily = font,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp,
                    letterSpacing = 0.8.sp,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Tocca per tornare",
                    fontFamily = font,
                    fontWeight = FontWeight.Medium,
                    fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    maxLines = 1
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(0.44f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (scoringCrest != null && !scoringCrest.isRecycled) {
                    Image(
                        bitmap = scoringCrest.asImageBitmap(),
                        contentDescription = scoringClub.officialName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(40.dp)
                            .graphicsLayer {
                                scaleX = crestScale.value
                                scaleY = crestScale.value
                            }
                            .clip(CircleShape)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(primary.copy(alpha = 0.55f))
                            .border(0.5.dp, Color(0x1AFFFFFF), RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "GOAL!",
                            fontFamily = font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 0.8.sp,
                            color = Color.White,
                            maxLines = 1
                        )
                    }

                    Text(
                        text = "${match.homeCode} ${match.homeScore} - ${match.awayScore} ${match.awayCode}",
                        fontFamily = font,
                        fontWeight = FontWeight.Black,
                        fontSize = 20.sp,
                        letterSpacing = 0.2.sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            alpha = scoreReveal.value
                            translationY = (1f - scoreReveal.value) * 10f
                        }
                    )

                    Text(
                        text = scorerLine,
                        fontFamily = font,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.5.sp,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            alpha = scoreReveal.value
                            translationY = (1f - scoreReveal.value) * 8f
                        }
                    )
                }
            }
        }
    }
}
