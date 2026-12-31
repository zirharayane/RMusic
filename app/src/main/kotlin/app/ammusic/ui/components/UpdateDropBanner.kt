package app.ammusic.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ammusic.data.update.UpdateInfo
import app.ammusic.ui.theme.AmTheme
import app.ammusic.youtube.tr

@Composable
fun UpdateDropBanner(
    info: UpdateInfo?,
    progress: Float?,
    onInstall: (UpdateInfo) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AmTheme.colors

    AnimatedVisibility(
        visible = info != null,
        enter = fadeIn(spring(stiffness = 420f)) + scaleIn(initialScale = 0.92f, animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f)),
        exit = fadeOut(spring(stiffness = 480f)) + scaleOut(targetScale = 0.94f),
        modifier = modifier.fillMaxSize(),
    ) {
        if (info == null) return@AnimatedVisibility

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.68f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { if (progress == null) onDismiss() },
                )
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xFF121215))
                    .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(28.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(horizontal = 24.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(colors.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    AmIcon(AmIcons.Download, tint = colors.accent, size = 28.dp)
                }

                Spacer(Modifier.height(16.dp))

                AmText(
                    text = tr("Mise à jour v${info.versionName}", "Update v${info.versionName} available"),
                    style = AmTheme.type.section.copy(fontWeight = FontWeight.Bold, fontSize = 21.sp),
                    color = colors.text,
                    textAlign = TextAlign.Center,
                )

                if (info.changelog.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    AmText(
                        text = info.changelog.trim(),
                        style = AmTheme.type.footnote.copy(fontSize = 13.5.sp, lineHeight = 20.sp),
                        color = colors.textSecondary,
                        textAlign = TextAlign.Start,
                        maxLines = 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.04f))
                            .padding(14.dp),
                    )
                }

                Spacer(Modifier.height(20.dp))

                if (progress != null) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress.coerceIn(0.03f, 1f))
                                    .height(8.dp)
                                    .clip(CircleShape)
                                    .background(colors.accent),
                            )
                        }
                        AmText(
                            text = tr("Téléchargement : ${(progress * 100).toInt()}%", "Downloading: ${(progress * 100).toInt()}%"),
                            style = AmTheme.type.footnote.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.accent,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .pressable(haptic = true, label = "Later", onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            AmText(
                                text = tr("Plus tard", "Later"),
                                style = AmTheme.type.subhead.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.textSecondary,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1.4f)
                                .height(48.dp)
                                .clip(CircleShape)
                                .background(colors.accent)
                                .pressable(haptic = true, label = "Update", onClick = { onInstall(info) }),
                            contentAlignment = Alignment.Center,
                        ) {
                            AmText(
                                text = tr("Mettre à jour", "Update now"),
                                style = AmTheme.type.subhead.copy(fontWeight = FontWeight.Bold),
                                color = Color.Black,
                            )
                        }
                    }
                }
            }
        }
    }
}
