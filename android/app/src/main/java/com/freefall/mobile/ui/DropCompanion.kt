package com.freefall.mobile.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.freefall.mobile.core.CompanionState
import kotlin.math.PI
import kotlin.math.sin

private val Canopy = Color(0xFFFF7048)
private val CanopyDeep = Color(0xFFE94B36)
private val Sky = Color(0xFF8ED8E8)
private val Hold = Color(0xFFF3B849)
private val Cutaway = Color(0xFFE35B72)
private val Landed = Color(0xFF54C69A)

@Composable
fun DropCompanion(state: CompanionState, modifier: Modifier = Modifier, size: Int = 84) {
    val transition = rememberInfiniteTransition(label = "drop-motion")
    val breath by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    val shimmer by transition.animateFloat(-1f, 1f, infiniteRepeatable(tween(1150), RepeatMode.Restart), label = "shimmer")
    val audio by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "audio")
    val flight by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1250, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "flight")

    Box(modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size.dp)) {
            val k = this.size.minDimension / 84f
            val c = Offset(this.size.width / 2, this.size.height / 2)
            val r = 27f * k
            val glow = when (state) {
                CompanionState.WAITING, CompanionState.PAUSED -> Hold.copy(alpha = .18f)
                CompanionState.ERROR -> Cutaway.copy(alpha = .2f)
                CompanionState.DONE -> Landed.copy(alpha = .2f)
                else -> Canopy.copy(alpha = .18f)
            }
            drawCircle(glow, r + 13f * k, c)
            if (state == CompanionState.LISTENING) {
                drawCircle(Canopy.copy(alpha = .45f - .2f * audio), r + (7f + 13f * audio) * k, c, style = Stroke(1.4f * k))
                drawCircle(Canopy.copy(alpha = .16f), r + (15f + 14f * audio) * k, c, style = Stroke(1f * k))
            }

            val drop = Path().apply {
                moveTo(c.x - 31f*k, c.y - 31f*k)
                lineTo(c.x + 5f*k, c.y - 22f*k)
                cubicTo(c.x + 31f*k, c.y - 15f*k, c.x + 30f*k, c.y + 16f*k, c.x + 1f*k, c.y + 29f*k)
                cubicTo(c.x - 18f*k, c.y + 35f*k, c.x - 33f*k, c.y + 15f*k, c.x - 31f*k, c.y - 31f*k)
                close()
            }
            val shades = when (state) {
                CompanionState.WAITING, CompanionState.PAUSED -> listOf(Color(0xFFFFDA83), Hold)
                CompanionState.ERROR -> listOf(Color(0xFFFF9AA6), Cutaway)
                CompanionState.DONE -> listOf(Color(0xFF9CE8CB), Landed)
                else -> listOf(Color(0xFFFFA27A), Canopy, CanopyDeep)
            }
            drawPath(drop, Brush.linearGradient(shades, Offset(c.x-r,c.y-r), Offset(c.x+r,c.y+r)))
            drawPath(drop, Color.White.copy(alpha=.96f), style=Stroke(2f*k))
            drawCircle(Color.White.copy(alpha=.22f), 7f*k, Offset(c.x-6f*k,c.y-13f*k))

            if (state == CompanionState.THINKING) {
                val x = c.x + shimmer * 35f * k
                drawLine(Sky.copy(alpha=.85f), Offset(x-4f*k,c.y-22f*k), Offset(x+4f*k,c.y+22f*k), 6f*k, cap=StrokeCap.Round)
            }
            if (state == CompanionState.WORKING) {
                val t=flight
                val a=Offset(c.x-33f*k,c.y+24f*k)
                val b=Offset(c.x+34f*k,c.y-28f*k)
                val control=Offset(c.x+(t-.5f)*20f*k,c.y-48f*k)
                val x=(1-t)*(1-t)*a.x+2*(1-t)*t*control.x+t*t*b.x
                val y=(1-t)*(1-t)*a.y+2*(1-t)*t*control.y+t*t*b.y
                val trail=Path().apply { moveTo(a.x,a.y); quadraticTo(control.x,control.y,x,y) }
                drawPath(trail, Canopy.copy(alpha=.5f), style=Stroke(2f*k, cap=StrokeCap.Round, pathEffect=PathEffect.dashPathEffect(floatArrayOf(4f*k,4f*k))))
                drawCircle(Color.White, 2f*k, Offset(x,y))
            }
            when(state) {
                CompanionState.WAITING, CompanionState.PAUSED -> {
                    drawRoundRect(Color.White, Offset(c.x-5f*k,c.y-6f*k), Size(3f*k,12f*k), CornerRadius(1f*k))
                    drawRoundRect(Color.White, Offset(c.x+2f*k,c.y-6f*k), Size(3f*k,12f*k), CornerRadius(1f*k))
                }
                CompanionState.ERROR -> {
                    drawLine(Color.White, Offset(c.x,c.y-9f*k), Offset(c.x,c.y+4f*k), 3f*k, cap=StrokeCap.Round)
                    drawCircle(Color.White, 1.7f*k, Offset(c.x,c.y+10f*k))
                }
                CompanionState.DONE -> {
                    val check=Path().apply{moveTo(c.x-8f*k,c.y);lineTo(c.x-2f*k,c.y+6f*k);lineTo(c.x+9f*k,c.y-7f*k)}
                    drawPath(check,Color.White,style=Stroke(3f*k,cap=StrokeCap.Round))
                    drawCircle(Landed.copy(alpha=.22f+.2f*sin(PI.toFloat()*breath)),r+(6f+10f*breath)*k,c,style=Stroke(2f*k))
                }
                else -> Unit
            }
            if(state==CompanionState.ERROR){
                drawLine(Cutaway,Offset(c.x-r,c.y+r+4f*k),Offset(c.x+r,c.y+r+4f*k),2f*k,pathEffect=PathEffect.dashPathEffect(floatArrayOf(5f*k,3f*k)))
            }
        }
    }
}
