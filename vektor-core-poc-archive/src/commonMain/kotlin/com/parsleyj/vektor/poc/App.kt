package com.parsleyj.vektor.poc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.parsleyj.vektor.poc.dom.SvgCircle
import com.parsleyj.vektor.poc.dom.SvgNode
import kotlinx.coroutines.delay

private const val DEMO_SVG = """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 200" width="320" height="200">
  <defs>
    <linearGradient id="grad" x1="0%" y1="0%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF6B6B"/>
      <stop offset="100%" stop-color="#4ECDC4"/>
    </linearGradient>
  </defs>
  <rect x="0" y="0" width="320" height="200" fill="url(#grad)"/>
  <g transform="translate(40,40)">
    <circle id="bubble" cx="40" cy="40" r="32" fill="#FFFFFF" fill-opacity="0.85" stroke="#1A535C" stroke-width="3"/>
    <rect x="100" y="20" width="160" height="40" rx="8" ry="8" fill="#FFE66D" stroke="#1A535C" stroke-width="2"/>
  </g>
  <path d="M 20 170 Q 160 100 300 170 L 300 200 L 20 200 Z" fill="#1A535C" fill-opacity="0.6"/>
  <text id="title" x="160" y="120" text-anchor="middle" font-size="22" font-weight="700" fill="#1A535C">VeKTor</text>
</svg>
"""

@Composable
fun App() {
    val result = remember { Vektor.parse(DEMO_SVG) }
    val doc = result.document ?: return
    val bubble = remember(doc) { doc.getElementById("bubble") as? SvgCircle }

    var pulse by remember { mutableStateOf(32f) }
    LaunchedEffect(bubble) {
        if (bubble == null) return@LaunchedEffect
        while (true) {
            delay(40)
            pulse = if (pulse > 38f) 26f else pulse + 0.4f
            bubble.setAttribute("r", pulse.toString())
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color(0xFF202830)).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(320f / 200f)
                    .clip(RoundedCornerShape(12.dp)),
            ) {
                Vektor(
                    document = doc,
                    modifier = Modifier.fillMaxSize(),
                    slotResolver = { node: SvgNode ->
                        if (node.id == "title") {
                            { TitleSlot() }
                        } else null
                    },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IssueChip("issues: ${result.issues.size}")
                IssueChip("bubble.r = ${pulse.toInt()}")
            }
        }
    }
}

@Composable
private fun TitleSlot() {
    val text: AnnotatedString = buildAnnotatedString {
        withStyle(SpanStyle(color = Color(0xFF1A535C), fontWeight = FontWeight.Bold, fontSize = 22.sp)) {
            append("Ve")
        }
        withStyle(SpanStyle(color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold, fontSize = 22.sp)) {
            append("K")
        }
        withStyle(SpanStyle(color = Color(0xFF1A535C), fontWeight = FontWeight.Bold, fontSize = 22.sp)) {
            append("Tor")
        }
    }
    BasicText(text)
}

@Composable
private fun IssueChip(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xFF303A45))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        BasicText(text, style = TextStyle(color = Color(0xFFB8C4D0), fontSize = 12.sp))
    }
}
