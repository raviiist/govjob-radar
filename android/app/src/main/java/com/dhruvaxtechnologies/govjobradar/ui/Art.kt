package com.dhruvaxtechnologies.govjobradar.ui

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.ui.graphics.StrokeCap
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
import com.dhruvaxtechnologies.govjobradar.data.Photo

/** Radar rings and a sweep line: the app's own motif, drawn (no image files). */
@Composable
fun RadarMotif(modifier: Modifier = Modifier, alpha: Float = 1f) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val c = Offset(w * 0.86f, h * 0.30f)
        for (i in 1..4) drawCircle(Color.White.copy(alpha = 0.08f * alpha), radius = h * 0.22f * i, center = c,
            style = Stroke(width = 1.5.dp.toPx()))
        drawLine(Color(0xFFE8A33D).copy(alpha = 0.55f * alpha), c, Offset(c.x - h * 0.75f, c.y + h * 0.55f),
            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(Color(0xFFE8A33D).copy(alpha = 0.8f * alpha), radius = 3.dp.toPx(), center = Offset(c.x - h * 0.42f, c.y + h * 0.31f))
        drawCircle(Color.White.copy(alpha = 0.6f * alpha), radius = 2.dp.toPx(), center = Offset(c.x - h * 0.20f, c.y - h * 0.30f))
    }
}

/** Colourful sector artwork, drawn by the app. Shown when there is no photo, and while it loads. */
@Composable
fun SectorArt(sectorId: String, modifier: Modifier = Modifier, iconSize: Dp = 48.dp) {
    val s = Catalog.sector(sectorId)
    val dark = lerp(s.tint, Color(0xFF0B1F26), 0.55f)
    Box(modifier.background(Brush.linearGradient(listOf(s.tint, dark))), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension
            drawCircle(Color.White.copy(alpha = 0.10f), radius = r * 0.60f, center = Offset(size.width * 0.88f, size.height * 0.12f))
            drawCircle(Color.White.copy(alpha = 0.07f), radius = r * 0.45f, center = Offset(size.width * 0.08f, size.height * 0.98f))
            for (i in 1..3) drawCircle(Color.White.copy(alpha = 0.06f), radius = r * 0.18f * i,
                center = Offset(size.width * 0.5f, size.height * 0.5f), style = Stroke(width = 1.dp.toPx()))
        }
        if (iconSize > 0.dp) Icon(s.icon, null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(iconSize))
    }
}

private fun onMetered(context: Context): Boolean = runCatching {
    (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
}.getOrDefault(false)

/** Whether photos may be loaded now (Settings › Photos: Always / Wi-Fi only / Off). */
@Composable
fun photosAllowed(app: GovJobApp): Boolean {
    val profile by app.prefs.profile.collectAsState()
    val ctx = LocalContext.current
    return remember(profile.photos) { profile.photos == "always" || (profile.photos == "wifi" && !onMetered(ctx)) }
}

/** Photos for a sector (falls back to the general set). */
@Composable
fun sectorPhotos(app: GovJobApp, sectorId: String): List<Photo> {
    val feed by app.repo.feed.collectAsState()
    return feed.photos[sectorId].orEmpty().ifEmpty { feed.photos["other"].orEmpty() }.filter { it.url.isNotBlank() }
}

/** A photo over drawn artwork, darkened at the bottom so white text on top stays readable. */
@Composable
private fun PhotoLayer(photo: Photo?, allowed: Boolean, showCredit: Boolean, scrim: Float = 0.45f, art: @Composable BoxScope.() -> Unit) {
    val ctx = LocalContext.current
    Box(Modifier.fillMaxSize()) {
        art()
        if (photo != null && allowed) {
            AsyncImage(model = photo.url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.10f), Color.Black.copy(alpha = scrim)))))
            if (showCredit && photo.credit.isNotBlank()) {
                // Tap the credit to see the photo and its licence on Wikimedia Commons.
                Text("Photo: ${photo.credit}", color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.45f)).clickable { openUrl(ctx, photo.page) }
                        .padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
    }
}

/** The job picture: a free-licence sector photo (Wikimedia Commons, credited) over the sector artwork. */
@Composable
fun JobPhoto(app: GovJobApp, job: Job, modifier: Modifier = Modifier, iconSize: Dp = 48.dp, showCredit: Boolean = false) {
    val options = sectorPhotos(app, job.sector)
    // Same job always gets the same photo; different jobs in a sector get different ones.
    val photo = if (options.isEmpty()) null else options[(job.id.hashCode() and 0x7fffffff) % options.size]
    Box(modifier) {
        PhotoLayer(photo, photosAllowed(app), showCredit) { SectorArt(job.sector, Modifier.fillMaxSize(), iconSize) }
    }
}

/** Sector tile background on the home tabs. */
@Composable
fun SectorPhoto(app: GovJobApp, sectorId: String, modifier: Modifier = Modifier) {
    val options = sectorPhotos(app, sectorId)
    Box(modifier) {
        PhotoLayer(options.firstOrNull(), photosAllowed(app), false, scrim = 0.70f) { SectorArt(sectorId, Modifier.fillMaxSize(), 0.dp) }
    }
}

/** The home header picture: changes every day, from all the sector photos. */
@Composable
fun HeaderPhoto(app: GovJobApp, modifier: Modifier = Modifier) {
    val feed by app.repo.feed.collectAsState()
    val all = remember(feed.photos) {
        listOf("civil_services", "other", "space_research", "railways", "defence", "judiciary")
            .flatMap { feed.photos[it].orEmpty() }.filter { it.url.isNotBlank() }
    }
    val photo = if (all.isEmpty()) null else all[(java.time.LocalDate.now().toEpochDay() % all.size).toInt()]
    val allowed = photosAllowed(app)
    Box(modifier) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF0B5563), Color(0xFF0B2A33), Color(0xFF13808F)))))
        if (photo != null && allowed) {
            AsyncImage(model = photo.url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        // Teal-to-dark wash keeps the title readable on any photo.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xE6062A33), Color(0x99062A33), Color(0x40062A33)))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66000000), Color.Transparent, Color(0x88000000)))))
        RadarMotif(Modifier.fillMaxSize(), alpha = if (photo != null && allowed) 0.7f else 1f)
        if (photo != null && allowed && photo.credit.isNotBlank()) {
            val ctx = LocalContext.current
            Text("Photo: ${photo.credit.substringBefore(" · Wikimedia")}", color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelSmall, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomEnd).clickable { openUrl(ctx, photo.page) }.padding(horizontal = 8.dp, vertical = 3.dp))
        }
    }
}
