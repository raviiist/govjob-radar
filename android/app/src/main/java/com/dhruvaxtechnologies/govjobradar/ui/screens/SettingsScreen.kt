package com.dhruvaxtechnologies.govjobradar.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.dhruvaxtechnologies.govjobradar.BuildConfig
import com.dhruvaxtechnologies.govjobradar.GovJobApp
import com.dhruvaxtechnologies.govjobradar.sync.Notifier
import com.dhruvaxtechnologies.govjobradar.ui.SectionTitle
import com.dhruvaxtechnologies.govjobradar.ui.openUrl
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as GovJobApp
    val feed by app.repo.feed.collectAsState()
    val scope = rememberCoroutineScope()
    var adminMsg by remember { mutableStateOf<String?>(null) }
    var adminEmail by remember { mutableStateOf(app.admin.signedInEmail()) }
    val site = BuildConfig.FEED_BASE_URL.trimEnd('/')
    var showSignature by remember { mutableStateOf(false) }
    var showCredits by remember { mutableStateOf(false) }
    if (showSignature) com.dhruvaxtechnologies.govjobradar.ui.SignatureDialog { showSignature = false }
    if (showCredits) androidx.compose.material3.AlertDialog(onDismissRequest = { showCredits = false },
        confirmButton = { androidx.compose.material3.TextButton({ showCredits = false }) { Text("Close") } },
        title = { Text("Photo credits") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Tap a photo to see it and its licence on Wikimedia Commons.", style = MaterialTheme.typography.labelSmall)
                feed.photos.values.flatten().distinctBy { it.url }.forEach { p ->
                    Text("• ${p.credit}", Modifier.fillMaxWidth().clickable { openUrl(ctx, p.page) }.padding(vertical = 4.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        })

    Scaffold(topBar = {
        TopAppBar(title = { Text("Settings") },
            navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            Row("My profile", "State, date of birth, qualification, category, pay level, notifications") { nav.navigate("profile") }
            val unlocked by app.billing.unlocked.collectAsState()
            Row(if (unlocked) "Full app unlocked ✓" else "Unlock full app",
                if (unlocked) "Thank you for your support" else app.billing.trialDaysLeft().let {
                    if (it > 0) "Free trial: $it day(s) left · restore an earlier purchase here" else "Free trial ended · or restore an earlier purchase"
                }) { nav.navigate("unlock") }
            val prof by app.prefs.profile.collectAsState()
            SectionTitle("Appearance")
            Text("Theme", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelLarge)
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                listOf("system" to "Phone setting", "light" to "Light", "dark" to "Dark").forEach { (k, v) ->
                    androidx.compose.material3.FilterChip(prof.theme == k, { app.prefs.saveProfile(prof.copy(theme = k)) }, { Text(v) })
                }
            }
            Text("Photos", Modifier.padding(start = 16.dp, top = 8.dp), style = MaterialTheme.typography.labelLarge)
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                listOf("always" to "Always", "wifi" to "Wi-Fi only", "off" to "Off").forEach { (k, v) ->
                    androidx.compose.material3.FilterChip(prof.photos == k, { app.prefs.saveProfile(prof.copy(photos = k)) }, { Text(v) })
                }
            }
            Text("Free-licence photos from Wikimedia Commons (credited), about 50–150 KB each, kept only in a small " +
                "cache on this phone. With photos off, the app shows its own artwork.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.padding(top = 8.dp))
            if (!Notifier.allowed(ctx)) Row("Notifications are off", "Tap to allow reminders and the morning summary") {
                ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            Row("Battery: allow background updates", "If updates stop, set battery usage for this app to \"Unrestricted\"") {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            val ok = app.prefs.lastSyncOk
            Text("Last successful update on this phone: " + (if (ok == 0L) "never" else DateFormat.getDateTimeInstance().format(Date(ok))) +
                "\nJobs in list: ${feed.jobs.size} · closed (last 30 days): ${feed.archive.size}",
                Modifier.padding(16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider()

            SectionTitle("About & disclaimer")
            AboutCard(onSignature = { showSignature = true })
            com.dhruvaxtechnologies.govjobradar.ui.DisclaimerContent(Modifier.padding(horizontal = 16.dp))
            Row("Privacy policy", "$site/privacy.html") { openUrl(ctx, "$site/privacy.html") }
            Row("Contact the developer", com.dhruvaxtechnologies.govjobradar.ui.SUPPORT_EMAIL) {
                com.dhruvaxtechnologies.govjobradar.ui.contactDeveloper(ctx, com.dhruvaxtechnologies.govjobradar.ui.SUPPORT_EMAIL,
                    "GovJob Radar ${BuildConfig.VERSION_NAME} feedback")
            }
            Row("Share GovJob Radar", "Tell friends and colleagues") {
                val link = "https://play.google.com/store/apps/details?id=${ctx.packageName}"
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "GovJob Radar – Central, State and Deputation government vacancies, " +
                        "updated every night from official websites: $link"), "Share app").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            val isAdminNow = adminEmail != null && app.admin.isAdmin()
            Row("Official sources (${feed.sources.size})", "Websites checked every night") { }
            feed.sources.sortedBy { it.name }.forEach { s ->
                // Names only for users; the developer (admin) can open the websites.
                val canOpen = isAdminNow
                val rowMod = if (canOpen) Modifier.fillMaxWidth().clickable { openUrl(ctx, s.home) } else Modifier.fillMaxWidth()
                Text("• ${s.name}${s.state?.let { " ($it)" } ?: ""}", rowMod.padding(horizontal = 24.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (canOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
            if (feed.photos.isNotEmpty()) Row("Photo credits", "Free-licence photos from Wikimedia Commons used in the app") { showCredits = true }
            var taps by remember { mutableStateOf(0) }
            Text("Version ${BuildConfig.VERSION_NAME}", Modifier.fillMaxWidth().clickable { taps++ }.padding(16.dp),
                style = MaterialTheme.typography.labelSmall)
            HorizontalDivider()

            // Small, unobtrusive: only the developer's Google account can actually open the Admin tab.
            // Developer-only: hidden until the version line is tapped 7 times (or already signed in).
            if (app.admin.isConfigured && (taps >= 7 || adminEmail != null)) {
                if (adminEmail != null && app.admin.isAdmin()) {
                    Row("Admin", "Signed in as $adminEmail") { nav.navigate("admin") }
                    Row("Admin sign out", "") { scope.launch { app.admin.signOut(); adminEmail = null } }
                } else {
                    Row("Developer sign-in", adminMsg ?: "For the app developer only") {
                        scope.launch {
                            app.admin.signIn(ctx).onSuccess { adminEmail = it; adminMsg = null; nav.navigate("admin") }
                                .onFailure { adminMsg = it.message ?: "Sign-in failed" }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Row(title: String, sub: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold)
        if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** App name card. Tapping the radar logo 8 times shows the developer's signature (a hidden easter egg). */
@Composable
private fun AboutCard(onSignature: () -> Unit) {
    var taps by remember { mutableStateOf(0) }
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(Modifier.size(52.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(0xFF0B5563),
                androidx.compose.ui.graphics.Color(0xFF13808F))))
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {
                taps++
                if (taps >= 8) { taps = 0; onSignature() }
            }) {
            com.dhruvaxtechnologies.govjobradar.ui.RadarMotif(Modifier.fillMaxSize())
        }
        androidx.compose.foundation.layout.Spacer(Modifier.size(12.dp))
        Column {
            Text("GovJob Radar", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Central, State & Deputation vacancies", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
