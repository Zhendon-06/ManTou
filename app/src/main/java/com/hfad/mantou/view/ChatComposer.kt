package com.hfad.mantou.view

import android.widget.LinearLayout
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import com.hfad.mantou.R
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

internal const val COMPOSER_WORKSPACE_TAG = "com.hfad.mantou:id/composerWorkspace"
internal const val COMPOSER_SHELL_TAG = "com.hfad.mantou:id/composerShell"
internal const val COMPOSER_PREVIEW_TAG = "com.hfad.mantou:id/composerPreview"

internal class ChatComposerState {
    var compact by mutableStateOf(false)
    var showWorkspace by mutableStateOf(true)
    var showShell by mutableStateOf(false)
    var workspaceLabel by mutableStateOf("工作区 · 根目录")
    var workspacePath by mutableStateOf("")
    var inputPreview by mutableStateOf("")
    var hasDraft by mutableStateOf(false)
}

private val outerMargin = 16.dp
private val capsuleGap = 8.dp
private val shortcutSize = 48.dp
private val bottomMargin = 12.dp
private val shadowHeadroom = 8.dp
private val editorCornerRadius = 28.dp
private val expandedEditorHeight = HorizontalAlignmentLine(::maxOf)
private val editorShadow = Shadow(14.dp, color = Color(0x1F242624), offset = DpOffset(0.dp, 5.dp))
private val shortcutShadow = Shadow(9.dp, color = Color(0x19242624), offset = DpOffset(0.dp, 3.dp))

@Composable
internal fun ChatComposer(
    state: ChatComposerState,
    nativeEditor: LinearLayout,
    onWorkspace: () -> Unit,
    onShell: () -> Unit,
    onEdit: () -> Unit,
    onMotionFinished: (Boolean) -> Unit
) {
    val compact = state.compact
    var position by remember { mutableFloatStateOf(if (compact) 1f else 0f) }
    var velocity by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(compact) {
        val destination = if (compact) 1f else 0f
        val durationScale = coroutineContext[MotionDurationScale]
        if (position != destination && durationScale?.scaleFactor != 0f) {
            val animation = TargetBasedAnimation(
                spring(dampingRatio = 0.83f, stiffness = 230f, visibilityThreshold = 0.003f),
                Float.VectorConverter, position, destination, AnimationVector1D(velocity)
            )
            var previousFrame = withFrameNanos { it }
            var playTime = 0L
            while (playTime < animation.durationNanos) {
                withFrameNanos { frame ->
                    val scale = durationScale?.scaleFactor ?: 1f
                    // A delayed frame should not skip a large part of the slide while the chat is flinging.
                    val step = (frame - previousFrame).coerceIn(0L, 34_000_000L)
                    playTime = if (scale > 0f) playTime + (step / scale).toLong() else animation.durationNanos
                    position = animation.getValueFromNanos(playTime)
                    velocity = animation.getVelocityVectorFromNanos(playTime).value
                    previousFrame = frame
                }
            }
        }
        position = destination
        velocity = 0f
        onMotionFinished(compact)
    }
    val progress = remember { { position } }
    val color = colorResource(R.color.mt_text_primary)
    val secondary = colorResource(R.color.mt_dialog_secondary)

    BoxWithConstraints(Modifier.semantics { testTagsAsResourceId = true }) {
        val fullEditorWidth = (maxWidth - outerMargin * 2).coerceAtLeast(0.dp)
        Layout(content = {
            EditorCapsule(state, nativeEditor, fullEditorWidth, progress, color, secondary, onEdit)
            if (state.showWorkspace) {
                WorkspaceCapsule(state, progress, color, secondary, onWorkspace)
                if (state.showShell) ShellCapsule(progress, color, secondary, onShell)
            }
        }) { children, constraints ->
            val width = constraints.maxWidth
            val margin = outerMargin.roundToPx()
            val gap = capsuleGap.roundToPx()
            val side = shortcutSize.roundToPx()
            val available = (width - margin * 2).coerceAtLeast(0)
            val shell = children.getOrNull(2)
            val maxShellWidth = (available - side - gap).coerceAtLeast(side)
            val expandedShellWidth = shell?.maxIntrinsicWidth(side)?.coerceIn(side, maxShellWidth) ?: 0
            val expandedWorkspaceWidth = (available - expandedShellWidth - if (shell == null) 0 else gap)
                .coerceAtLeast(0)

            val fraction = progress()
            // Create horizontal clearance before the side capsules enter the editor's row.
            val widthFraction = FastOutSlowInEasing.transform((fraction / 0.64f).coerceIn(0f, 1f))
            val rowFraction = ((fraction - 0.58f) / 0.42f).coerceIn(0f, 1.025f)
            val editorStart = if (children.size > 1) (widthFraction * (side + gap)).roundToInt() else 0
            val editorEnd = if (shell == null) 0 else editorStart
            val editorWidth = (available - editorStart - editorEnd).coerceAtLeast(0)
            val editor = children[0].measure(Constraints.fixedWidth(editorWidth))
            val workspace = children.getOrNull(1)?.measure(Constraints.fixed(lerp(expandedWorkspaceWidth, side, widthFraction), side))
            val terminal = shell?.measure(Constraints.fixed(lerp(expandedShellWidth, side, widthFraction), side))
            val rowOffset = ((editor.height + gap) * (1f - rowFraction)).roundToInt()
            // Keep the Android host at a stable size while Compose moves the capsules inside it.
            // Resizing the host every frame would also remeasure the chat list and its bottom inset.
            val bottom = if (compact && fraction == 1f) side
                else editor[expandedEditorHeight] + (if (workspace == null) 0 else gap + side)

            val shadowTop = shadowHeadroom.roundToPx()
            layout(width, bottom + shadowTop + bottomMargin.roundToPx()) {
                val rowTop = bottom + shadowTop - side - rowOffset
                editor.placeRelative(margin + editorStart, bottom + shadowTop - editor.height)
                workspace?.placeRelative(margin, rowTop)
                terminal?.placeRelative(width - margin - terminal.width, rowTop)
            }
        }
    }
}

@Composable
private fun EditorCapsule(
    state: ChatComposerState,
    nativeEditor: LinearLayout,
    fullWidth: Dp,
    progress: () -> Float,
    color: Color,
    secondary: Color,
    onEdit: () -> Unit
) {
    Layout(
        modifier = Modifier.composerSurface(RoundedCornerShape(editorCornerRadius), editorShadow),
        content = {
            // The editor keeps its full measurement so drafts and attachment chips do not reflow mid-motion.
            AndroidView(factory = { nativeEditor })
            val preview = state.inputPreview
            val previewAction = if (state.compact) {
                Modifier.testTag(COMPOSER_PREVIEW_TAG)
                    .semantics { contentDescription = preview }
                    .clickable(role = Role.Button, onClick = onEdit)
            } else Modifier
            Box(previewAction.padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                CapsuleText(preview, if (state.hasDraft) color else secondary, 16, Modifier.clearAndSetSemantics {})
            }
        }
    ) { children, constraints ->
        val editor = children[0].measure(Constraints.fixedWidth(fullWidth.roundToPx()))
        val fraction = progress().coerceIn(0f, 1f)
        val height = lerp(editor.height, shortcutSize.roundToPx(), fraction)
        val width = constraints.maxWidth
        val preview = children[1].measure(Constraints.fixed(width, height))
        layout(width, height, alignmentLines = mapOf(expandedEditorHeight to editor.height)) {
            if (fraction < 1f) editor.placeRelativeWithLayer(0, 0) {
                alpha = 1f - (progress() / 0.43f).coerceIn(0f, 1f)
                translationY = 8.dp.toPx() * progress()
            }
            if (fraction > 0f || state.compact) preview.placeRelativeWithLayer(0, 0) {
                alpha = ((progress() - 0.42f) / 0.48f).coerceIn(0f, 1f)
            }
        }
    }
}

@Composable
private fun WorkspaceCapsule(
    state: ChatComposerState,
    progress: () -> Float,
    color: Color,
    secondary: Color,
    onClick: () -> Unit
) {
    val description = if (state.compact) stringResource(R.string.chat_choose_workspace_directory) else state.workspacePath
    Row(
        modifier = shortcutSurface(COMPOSER_WORKSPACE_TAG, description, onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CapsuleIcon(R.drawable.ic_folder_outline, secondary, 18.dp)
        Row(
            Modifier.weight(1f).graphicsLayer { alpha = shortcutLabelAlpha(progress()) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            CapsuleText(state.workspaceLabel, color, 14, Modifier.weight(1f).padding(horizontal = 10.dp))
            CapsuleIcon(R.drawable.ic_chevron_down, secondary, 16.dp)
        }
    }
}

@Composable
private fun ShellCapsule(progress: () -> Float, color: Color, secondary: Color, onClick: () -> Unit) {
    Row(
        modifier = shortcutSurface(COMPOSER_SHELL_TAG, stringResource(R.string.linux_shell_title), onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CapsuleIcon(R.drawable.ic_terminal, secondary, 24.dp)
        Spacer(Modifier.width(7.dp))
        CapsuleText(
            stringResource(R.string.linux_shell_short_title), color, 14,
            Modifier.graphicsLayer { alpha = shortcutLabelAlpha(progress()) }
        )
    }
}

private fun shortcutSurface(tag: String, description: String, onClick: () -> Unit): Modifier =
    Modifier.testTag(tag)
        .semantics { contentDescription = description }
        .composerSurface(CircleShape, shortcutShadow)
        .clickable(role = Role.Button, onClick = onClick)

private fun Modifier.composerSurface(shape: Shape, shadow: Shadow): Modifier =
    dropShadow(shape, shadow).clip(shape).background(Color.White)

private fun shortcutLabelAlpha(progress: Float): Float = 1f - (progress / 0.43f).coerceIn(0f, 1f)

@Composable
private fun CapsuleText(text: String, color: Color, size: Int, modifier: Modifier = Modifier) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size.sp),
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun CapsuleIcon(resource: Int, tint: Color, size: Dp) {
    Image(painterResource(resource), contentDescription = null, Modifier.size(size), colorFilter = ColorFilter.tint(tint))
}
