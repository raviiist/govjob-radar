package com.dhruvaxtechnologies.govjobradar.ui

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.dhruvaxtechnologies.govjobradar.GovJobApp
import com.dhruvaxtechnologies.govjobradar.data.Catalog
import com.dhruvaxtechnologies.govjobradar.data.Job

/** Colourful sector artwork, drawn by the app (no image files). Shown when there is no photo, and while it loads. */
@Composable
fun SectorArt(sectorId: String, modifier: Modifier = Modifier, iconSize: Dp = 48.dp) {
    val s = Catalog.sector(sectorId)
    val dark = lerp(s.tint, Color(0xFF0B1F26), 0.55f)
    Box(modifier.background(Brush.linearGradient(listOf(s.tint, dark))), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension
            drawCircle(Color.White.copy(alpha = 0.10f), radius = r * 0.60f, center = Offset(size.width * 0.88f, size.height * 0.12f))
            drawCircle(Color.White.copy(alpha = 0.07f), radius = r * 0.45f, center = Offset(size.width * 0.08f, size.height * 0.98f))
            drawCircle(Color.White.copy(alpha = 0.13f), radius = r * 0.32f, center = Offset(size.width * 0.5f, size.height * 0.5f),
                style = Stroke(width = 1.5.dp.toPx()))
            // radar sweep rings (the app's motif)
            for (i in 1..3) drawCircle(Color.White.copy(alpha = 0.05f), radius = r * 0.18f * i,
                center = Offset(size.width * 0.5f, size.height * 0.5f), style = Stroke(width = 1.dp.toPx()))
        }
        Icon(s.icon, null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(iconSize))
    }
}

private fun onMetered(context: Context): Boolean = runCatching {
    (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
}.getOrDefault(false)

/**
 * The job picture: a free-licence sector photo (Wikimedia Commons, credited) when allowed by
 * Settings › Photos, over the sector artwork, which stays visible if there is no photo or no internet.
 */
@Composable
fun JobPhoto(app: GovJobApp, job: Job, modifier: Modifier = Modifier, iconSize: Dp = 48.dp, showCredit: Boolean = false) {
    val profile by app.prefs.profile.collectAsState()
    val feed by app.repo.feed.collectAsState()
    val ctx = LocalContext.current
    val allowed = remember(profile.photos) { profile.photos == "always" || (profile.photos == "wifi" && !onMetered(ctx)) }
    val options = feed.photos[job.sector].orEmpty().ifEmpty { feed.photos["other"].orEmpty() }
    // Same job always gets the same photo; different jobs in a sector get different ones.
    val photo = if (options.isEmpty()) null else options[(job.id.hashCode() and 0x7fffffff) % options.size]
    Box(modifier) {
        SectorArt(job.sector, Modifier.fillMaxSize(), iconSize)
        if (photo != null && allowed && photo.url.isNotBlank()) {
            AsyncImage(model = photo.url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            // darken the bottom so text/badges on top stay readable
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)))))
            if (showCredit && photo.credit.isNotBlank()) {
                Text("Photo: ${photo.credit}", color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
    }
}
