package dev.procam.proto;

import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

/**
 * Blurs the gallery content that sits behind a translucent sheet.
 *
 * <p>Blur the page root (for example {@code GalleryActivity.galleryPage}) right before showing a
 * sheet and clear it on dismiss. The sheet must be a separate child of the window root, drawn
 * above the blurred page, otherwise it would be blurred along with the content behind it.
 *
 * <p>A radius of roughly 24–30dp looks right for gallery sheets; convert it with the display
 * density, e.g. {@code 28 * getResources().getDisplayMetrics().density}. Larger values cost more
 * GPU time and mostly stop being visible past about 40dp.
 *
 * <p>Render effects need API 31 (Android 12) and hardware acceleration. On older releases both
 * methods do nothing, so callers need no version check of their own.
 */
final class GalleryBlur {
    private GalleryBlur() {
    }

    /**
     * Blurs {@code background} with the given radius in pixels. No-op when the view is null, the
     * radius is not positive, or the platform is older than API 31.
     */
    static void apply(View background, float radiusPx) {
        if (background == null || !(radiusPx > 0f) || Float.isInfinite(radiusPx)) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        background.setRenderEffect(
                RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP));
    }

    /**
     * Removes any blur previously set by {@link #apply}. No-op when the view is null or the
     * platform is older than API 31.
     */
    static void clear(View background) {
        if (background == null) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        background.setRenderEffect(null);
    }
}
