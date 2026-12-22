package io.github.aurelia.nlauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.Base64
import java.io.ByteArrayOutputStream

/**
 * Handles a request from another app to pin a shortcut on the home screen. This is
 * how a browser adds a page or installs a web app: the system resolves the default
 * launcher and sends it a [LauncherApps.PinItemRequest] for confirmation.
 *
 * The launcher keeps its own copy as a favorite, with the label and icon the
 * publishing app supplied, so the shortcut survives without depending on that app's
 * dynamic shortcuts. The request itself is accepted only after the user agrees.
 */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        @Suppress("DEPRECATION")
        val request = intent.getParcelableExtra(LauncherApps.EXTRA_PIN_ITEM_REQUEST) as? LauncherApps.PinItemRequest
        if (request == null ||
            !request.isValid ||
            request.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT
        ) {
            finish()
            return
        }

        val shortcut = request.shortcutInfo
        // A pinned shortcut can launch any intent its app chose — a URL, a WebAPK,
        // an app's deep link. Do not filter it by action, scheme or component.
        val launchIntent = shortcut?.intent ?: shortcut?.intents?.firstOrNull()
        if (launchIntent == null) {
            finish()
            return
        }

        val label = shortcut?.shortLabel?.toString() ?: shortcut?.longLabel?.toString()
        val icon =
            shortcut?.let {
                getSystemService(LauncherApps::class.java)
                    ?.getShortcutIconDrawable(it, resources.displayMetrics.densityDpi)
                    ?.let(::encodeIcon)
            }

        AlertDialog
            .Builder(this)
            .setTitle(R.string.add_shortcut_title)
            .setMessage(getString(R.string.add_shortcut_message, label ?: launchIntent.toString()))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (request.isValid && request.accept()) addFavorite(launchIntent, label, icon)
                finish()
            }.setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun addFavorite(
        intent: Intent,
        label: String?,
        icon: String?,
    ) {
        val favorite = FavoriteApp(intent, label, icon)
        val favorites = LauncherConfig.favorites.get(this)
        if (favorites.any { it.key == favorite.key }) return
        LauncherConfig.favorites.set(this, favorites + favorite)
    }

    /** Turn the shortcut's icon into a PNG string the favorite can carry with it. */
    private fun encodeIcon(drawable: Drawable): String? =
        runCatching {
            val size =
                maxOf(
                    drawable.intrinsicWidth.takeIf { it > 0 } ?: ICON_SIZE,
                    drawable.intrinsicHeight.takeIf { it > 0 } ?: ICON_SIZE,
                ).coerceAtMost(ICON_SIZE)
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            val bytes =
                ByteArrayOutputStream().use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                    stream.toByteArray()
                }
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        }.getOrNull()

    private companion object {
        const val ICON_SIZE = 192
    }
}
