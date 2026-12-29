package com.dhruvaxtechnologies.govjobradar.ui

import android.content.Context
import android.content.Intent
import android.net.Uri

const val SUPPORT_EMAIL = "experimentxcosmo@gmail.com"

/** Opens the mail app with a message to the developer. Without a mail app, copies the address. */
fun contactDeveloper(ctx: Context, email: String, subject: String) {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email"))
        .putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
        .putExtra(Intent.EXTRA_SUBJECT, subject)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        ctx.startActivity(intent)
    } catch (e: android.content.ActivityNotFoundException) {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)
            ?.setPrimaryClip(android.content.ClipData.newPlainText("email", email))
        android.widget.Toast.makeText(ctx, "📋 $email", android.widget.Toast.LENGTH_LONG).show()
    }
}
