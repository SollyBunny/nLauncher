package io.github.aurelia.nlauncher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Base64

/**
 * A favorite on the home screen. Most are plain apps, but an app can also pin a
 * shortcut (a browser page or a web app, for example); those carry their own label
 * and icon so they do not just look like the app that published them.
 *
 * Nothing is resolved here — [Favorites] does that, so the list is not tied to any
 * one ROM and nothing is resolved twice. The intent itself is never inspected or
 * restricted: a pinned shortcut can launch any intent the publishing app chose.
 */
class FavoriteApp(
    val intent: Intent,
    val label: String? = null,
    val icon: String? = null,
) {
    /** Stable identity for the label and icon caches. */
    val key: String = serializeIntent() + (label?.let { "|$it" } ?: "")

    private fun serializeIntent(): String = intent.toUri(Intent.URI_INTENT_SCHEME)

    /**
     * One line for the settings list. Plain intents keep the old format, so existing
     * favorites survive; shortcuts use a BASE64 envelope because the list is stored
     * as newline-separated lines and a label or an icon can contain anything.
     */
    fun serialize(): String {
        if (label == null && icon == null) return serializeIntent()
        val fields = listOf(serializeIntent(), label.orEmpty(), icon.orEmpty())
        return SHORTCUT_PREFIX + fields.joinToString("\n", transform = ::encode)
    }

    companion object {
        // '/' cannot occur in a URI scheme, so no intent URI can start with this.
        private const val SHORTCUT_PREFIX = "shortcut/:"

        fun deserialize(line: String): FavoriteApp? {
            if (line.startsWith(SHORTCUT_PREFIX)) {
                val fields =
                    runCatching {
                        line
                            .removePrefix(SHORTCUT_PREFIX)
                            .split('\n', limit = 3)
                            .map(::decode)
                    }.getOrNull()
                if (fields?.size == 3) {
                    val intent = runCatching { Intent.parseUri(fields[0], Intent.URI_INTENT_SCHEME) }.getOrNull()
                    if (intent != null) {
                        return FavoriteApp(
                            intent = intent,
                            label = fields[1].takeIf { it.isNotEmpty() },
                            icon = fields[2].takeIf { it.isNotEmpty() },
                        )
                    }
                }
            }
            // Any other line — including a malformed envelope that happens to be a
            // real intent URI — is still just an intent, with no restrictions.
            return runCatching { FavoriteApp(Intent.parseUri(line, Intent.URI_INTENT_SCHEME)) }.getOrNull()
        }

        private fun encode(value: String): String = Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        private fun decode(value: String): String = String(Base64.decode(value, Base64.NO_WRAP), Charsets.UTF_8)
    }
}

/**
 * The favorite apps, resolved through the [PackageManager] and then remembered.
 *
 * Labels are cheap enough to look up on the spot, and cost nothing at all the second
 * time; icons are loaded on a background thread (see [Icons]), because a launcher
 * redraws the home screen on every Home press. Anything resolved is dropped again
 * when packages change.
 */
object Favorites {
    private val labels = mutableMapOf<String, CharSequence>()
    private var watching = false

    /** [favorite]'s label, resolved once and cached from then on. */
    fun label(
        context: Context,
        favorite: FavoriteApp,
    ): CharSequence {
        favorite.label?.let { return it }
        watch(context)
        return labels.getOrPut(favorite.key) { resolveLabel(context.packageManager, favorite.intent) }
    }

    private fun resolveLabel(
        pm: PackageManager,
        intent: Intent,
    ): CharSequence {
        val resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved?.loadLabel(pm)
            ?: intent.component?.packageName
            ?: intent.action
            ?: "Unknown App"
    }

    private fun watch(context: Context) {
        if (watching) return
        watching = true
        // Only the labels are this cache's to drop; the icon cache is cleared by
        // PackageWatcher itself, which is the only thing that knows a package changed.
        PackageWatcher.onPackagesChanged(context) { labels.clear() }
    }
}
