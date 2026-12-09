package io.github.kurox313.roomtop.apps

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import android.util.LruCache

data class InstalledApp(
    val packageName: String,
    val label: String,
    /** VR apps take over the headset when launched; 2D apps open as a system window. */
    val isVr: Boolean,
)

/**
 * Lists apps you can launch. Third-party apps cannot draw other Quest apps inside their own
 * windows, so tapping an app launches it the normal way.
 */
class AppRepository(private val context: Context) {

    private val pm: PackageManager = context.packageManager
    private val iconCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun load(): List<InstalledApp> {
        val vr = query(VR_CATEGORY).map { it.activityInfo.packageName }.toSet()
        val all = (query(Intent.CATEGORY_LAUNCHER) + query(VR_CATEGORY))
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName != context.packageName }
        return all.map {
            InstalledApp(
                packageName = it.activityInfo.packageName,
                label = it.loadLabel(pm)?.toString() ?: it.activityInfo.packageName,
                isVr = it.activityInfo.packageName in vr,
            )
        }.sortedBy { it.label.lowercase() }
    }

    private fun query(category: String): List<ResolveInfo> = try {
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)
    } catch (e: Exception) {
        Log.w(TAG, "Could not list apps for $category", e)
        emptyList()
    }

    fun icon(packageName: String, sizePx: Int = 192): Bitmap? {
        iconCache.get(packageName)?.let { return it }
        val drawable = try {
            pm.getApplicationIcon(packageName)
        } catch (e: Exception) {
            return null
        }
        val bitmap = drawable.toBitmap(sizePx)
        iconCache.put(packageName, bitmap)
        return bitmap
    }

    /** Launches an app. Returns false if it could not be started. */
    /**
     * Launches an app. Phone apps (Netflix, Crunchyroll and so on) ask for a tall portrait window,
     * which looks like a phone floating in the room; with [wideWindow] they open in a landscape,
     * tablet sized window instead, the size Quest gives its own 2D apps.
     */
    fun launch(packageName: String, wideWindow: Boolean = true): Boolean {
        val flat = pm.getLaunchIntentForPackage(packageName)
        val intent = flat
            ?: pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(VR_CATEGORY).setPackage(packageName), 0)
                .firstOrNull()?.let { info ->
                    Intent(Intent.ACTION_MAIN).addCategory(VR_CATEGORY)
                        .setClassName(info.activityInfo.packageName, info.activityInfo.name)
                }
            ?: return false
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (flat != null && wideWindow) {
                val options = ActivityOptions.makeBasic().setLaunchBounds(Rect(0, 0, WIDE_WIDTH, WIDE_HEIGHT))
                context.startActivity(intent, options.toBundle())
            } else {
                context.startActivity(intent)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Could not launch $packageName", e)
            false
        }
    }

    private fun Drawable.toBitmap(size: Int): Bitmap {
        if (this is BitmapDrawable && bitmap != null) return Bitmap.createScaledBitmap(bitmap, size, size, true)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        setBounds(0, 0, size, size)
        draw(canvas)
        return bmp
    }

    companion object {
        /** Landscape window for phone apps, in px. Matches the Quest's own 2D app windows. */
        const val WIDE_WIDTH = 1280
        const val WIDE_HEIGHT = 800
        private const val TAG = "Roomtop"
        const val VR_CATEGORY = "com.oculus.intent.category.VR"
    }
}
