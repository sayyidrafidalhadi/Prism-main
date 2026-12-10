package com.qorvode.meliqo

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.qorvode.meliqo.data.model.PlaylistItem

/**
 * The shortcuts a long press on Meliqo's app icon shows (Reddit 1.7: "long-press app icon quick actions"). Each opens a
 * meliqo:// link that [MainActivity] handles like a widget's. Published at start; dynamic, so they follow whichever
 * launcher icon (activity alias) is picked.
 */
object AppShortcuts {
    private class Spec(val id: String, val short: String, val long: String, val link: String, val icon: Int)

    private val specs = listOf(
        Spec("search", tr(R.string.search), tr(R.string.search), "meliqo://search", R.drawable.ic_shortcut_search),
        Spec("recognize", tr(R.string.recognize), tr(R.string.widget_recognize_empty), "meliqo://recognize", R.drawable.ic_shortcut_recognize),
        Spec("liked", tr(R.string.liked_songs), tr(R.string.liked_songs), "meliqo://liked", R.drawable.ic_shortcut_liked),
        Spec("downloads", tr(R.string.downloads), tr(R.string.downloads), "meliqo://downloads", R.drawable.ic_shortcut_downloads),
    )

    fun publish(context: Context) {
        val max = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context).coerceAtLeast(1)
        val shortcuts = specs.take(max).mapIndexed { i, s ->
            ShortcutInfoCompat.Builder(context, s.id)
                .setShortLabel(s.short)
                .setLongLabel(s.long)
                .setIcon(IconCompat.createWithResource(context, s.icon))
                .setRank(i)
                .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse(s.link), context, MeliqoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                .build()
        }
        ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
    }

    // ------------------------------------------------------------ A playlist on the Home screen (#407)

    /** The link a pinned playlist opens: meliqo://play?list=…, which starts it playing (not just its page). */
    const val PLAY_HOST = "play"

    /** Ids as YouTube and Meliqo write them ("VLPL…", "RD…", "LM", "meliqo:…"); anything else in a link is refused. */
    private val SAFE_ID = Regex("[A-Za-z0-9_:.\\-]{1,200}")

    fun playLink(item: PlaylistItem): Uri = Uri.Builder().scheme("meliqo").authority(PLAY_HOST)
        .appendQueryParameter("list", item.id)
        .appendQueryParameter("title", item.title)
        .apply {
            if (item.isMix) appendQueryParameter("mix", "1")
            item.seedVideoId?.let { appendQueryParameter("seed", it) }
            item.params?.let { appendQueryParameter("params", it) }
        }
        .build()

    /**
     * The shortcut's intent: Meliqo's own screen (the manifest activity, whichever launcher icon is picked), so it works
     * with Meliqo closed; the screen hands the link to [playlistIn] and plays it.
     */
    fun playIntent(context: Context, item: PlaylistItem): Intent =
        Intent(Intent.ACTION_VIEW, playLink(item), context, MeliqoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** The playlist a meliqo://play link names, or null if it isn't one (or names something that isn't an id). */
    fun playlistIn(uri: Uri): PlaylistItem? {
        if (uri.scheme != "meliqo" || uri.host != PLAY_HOST) return null
        val id = uri.getQueryParameter("list")?.takeIf { SAFE_ID.matches(it) } ?: return null
        val title = uri.getQueryParameter("title")?.take(200)?.takeIf { it.isNotBlank() } ?: tr(R.string.playlist)
        return PlaylistItem(
            id, title, "", null,
            isMix = uri.getQueryParameter("mix") == "1",
            seedVideoId = uri.getQueryParameter("seed")?.takeIf { SAFE_ID.matches(it) },
            params = uri.getQueryParameter("params")?.take(500),
        )
    }

    /**
     * A meliqo://play link handed to Meliqo's screen: [play] starts the playlist it names (Play, not shuffled). False if
     * the link isn't one.
     */
    fun startFrom(uri: Uri, play: (com.qorvode.meliqo.ui.components.Playable, String) -> Unit): Boolean {
        val item = playlistIn(uri) ?: return false
        play(com.qorvode.meliqo.ui.components.Playable.Of(item), item.title)
        return true
    }

    /** The launcher can pin one (Android 8+, or an older launcher that takes shortcuts). */
    fun canPin(context: Context): Boolean = runCatching { ShortcutManagerCompat.isRequestPinShortcutSupported(context) }.getOrDefault(false)

    fun pinShortcut(context: Context, item: PlaylistItem): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, "play_" + item.id.removePrefix("VL").take(60))
            .setShortLabel(item.title.ifBlank { tr(R.string.playlist) })
            .setLongLabel(tr(R.string.play, item.title))
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_play))
            .setIntent(playIntent(context, item))
            .build()

    /** "Add to Home screen": asks the launcher to pin [item] (it shows its own confirmation). False if it can't. */
    fun pin(context: Context, item: PlaylistItem): Boolean =
        canPin(context) && runCatching { ShortcutManagerCompat.requestPinShortcut(context, pinShortcut(context, item), null) }.getOrDefault(false)
}
