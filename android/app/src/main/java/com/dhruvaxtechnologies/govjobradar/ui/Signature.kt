package com.dhruvaxtechnologies.govjobradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.dhruvaxtechnologies.govjobradar.BuildConfig
import com.dhruvaxtechnologies.govjobradar.ui.theme.Amber

/** The developer's signature. Hidden: shown only after tapping the logo in Settings › About 8 times. */
object Signature {
    const val NAME = "Ravi Kumar"
    const val COMPANY = "DhruvaX Technologies"
    const val PLACE = "Bengaluru, India"
}

@Composable
fun SignatureDialog(onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF062A33), Color(0xFF0B5563), Color(0xFF13808F))))) {
            RadarMotif(Modifier.matchParentSize())
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("GovJob Radar", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(18.dp))
                Text("Designed & developed by", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                Text(Signature.NAME, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Light,
                    fontStyle = FontStyle.Italic, textAlign = TextAlign.Center)
                Box(Modifier.padding(vertical = 10.dp).width(90.dp).height(2.dp).background(Amber))
                Text(Signature.COMPANY, color = Amber, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(Signature.PLACE, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(18.dp))
                Text("Built so that no aspirant misses a government vacancy.", color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                Text("Version ${BuildConfig.VERSION_NAME}", color = Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.labelSmall)
                TextButton(onClick = onClose) { Text("Close", color = Color.White) }
            }
        }
    }
}
