package sleepy.haven.browser.ui.theme

import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.launch
import sleepy.haven.browser.util.Haptics

/**
 * Gives every button in the app a tap of haptic feedback.
 *
 * Buttons, list rows, icon buttons and anything clickable draw their press
 * feedback through the theme's indication. This one draws the ripple as
 * before and, when a press ends in a click, plays a haptic. It does not play
 * for a press that turns into a scroll, or for a long press. Components that
 * draw no feedback at all (a Switch's own thumb) are not covered.
 */
@Composable
internal fun HapticIndicationProvider(content: @Composable () -> Unit) {
    val base = LocalIndication.current
    val haptic = remember(base) { HapticIndication(base) }
    CompositionLocalProvider(LocalIndication provides haptic, content = content)
}

private class HapticIndication(private val base: Indication) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        HapticIndicationNode(interactionSource, (base as? IndicationNodeFactory)?.create(interactionSource))

    override fun equals(other: Any?): Boolean = other is HapticIndication && other.base == base

    override fun hashCode(): Int = base.hashCode()
}

private class HapticIndicationNode(
    private val source: InteractionSource,
    ripple: DelegatableNode?,
) : DelegatingNode(), CompositionLocalConsumerModifierNode {
    init {
        if (ripple != null) delegate(ripple)
    }

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { interaction ->
                if (interaction is PressInteraction.Release) {
                    Haptics.perform(currentValueOf(LocalView), Haptics.Kind.CLICK)
                }
            }
        }
    }
}
