package dev.procam.proto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Shared look, icons and custom views for {@link GalleryActivity}. The palette and typography
 * are the camera UI's ({@link CameraUi}/{@link SettingsSheet}): pure black, near-black rounded
 * surfaces, signal yellow for active things, grey uppercase labels.
 */
final class GalleryStyle {
    private GalleryStyle() {}

    static final int BG = 0xFF000000;
    static final int CARD = 0xFF141416;
    static final int CARD_2 = 0xFF1C1C1E;
    static final int CARD_3 = 0xFF2C2C2E;
    static final int YELLOW = 0xFFF6C200;
    static final int WHITE = 0xFFFFFFFF;
    static final int GREY = 0xFF98989F;
    static final int GREY_DARK = 0xFF6E6E73;
    static final int BORDER = 0x26FFFFFF;
    static final int RED = 0xFFFF453A;

    static final Typeface REGULAR = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL);
    static final Typeface MEDIUM = Typeface.create(Typeface.DEFAULT, 500, false);
    static final Typeface SEMIBOLD = Typeface.create(Typeface.DEFAULT, 600, false);

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static float sp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().scaledDensity;
    }

    static int mix(int from, int to, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int a = (int) (((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * t);
        int r = (int) (((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
        int g = (int) (((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
        int b = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    static GradientDrawable rounded(Context c, int fill, float radiusDp) {
        return rounded(c, fill, radiusDp, 0, 0f);
    }

    static GradientDrawable rounded(Context c, int fill, float radiusDp, int stroke, float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0) d.setStroke(Math.max(1, dp(c, strokeDp)), stroke);
        return d;
    }

    static StateListDrawable pressable(Context c, int normal, int pressed, float radiusDp,
                                       int stroke, float strokeDp) {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed}, rounded(c, pressed, radiusDp, stroke, strokeDp));
        d.addState(new int[]{android.R.attr.state_focused}, rounded(c, pressed, radiusDp, stroke, strokeDp));
        d.addState(new int[]{}, rounded(c, normal, radiusDp, stroke, strokeDp));
        return d;
    }
}

/** Crisp line/filled icons drawn in the same language as {@link Icons}. */
final class GalleryIcons {
    private GalleryIcons() {}

    static final int CHEVRON_LEFT = 1;
    static final int REFRESH = 2;
    static final int CLOSE = 3;
    static final int PLAY = 4;
    static final int PAUSE = 5;
    static final int SHARE = 6;
    static final int TRASH = 7;
    static final int OPEN_WITH = 8;
    static final int FILM = 9;
    static final int LOCK = 10;
    static final int INFO = 11;
    static final int GRID = 12;
    static final int LIST = 13;

    private static final Path P = new Path();
    private static final RectF R = new RectF();

    private static void stroke(Paint p, int color, float s) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, s * 0.09f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
    }

    private static void fill(Paint p, int color) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
    }

    static void draw(Canvas c, Paint p, int icon, float x, float y, float s, int color) {
        switch (icon) {
            case CHEVRON_LEFT: {
                stroke(p, color, s);
                P.reset();
                P.moveTo(x + s * 0.16f, y - s * 0.27f);
                P.lineTo(x - s * 0.18f, y);
                P.lineTo(x + s * 0.16f, y + s * 0.27f);
                c.drawPath(P, p);
                break;
            }
            case REFRESH: {
                stroke(p, color, s);
                float r = s * 0.31f;
                R.set(x - r, y - r, x + r, y + r);
                c.drawArc(R, 42, 274, false, p);
                float end = (float) Math.toRadians(316);
                float ex = x + r * (float) Math.cos(end);
                float ey = y + r * (float) Math.sin(end);
                float tx = -(float) Math.sin(end), ty = (float) Math.cos(end);
                float nx = -ty, ny = tx;
                float len = s * 0.16f;
                P.reset();
                P.moveTo(ex + tx * len, ey + ty * len);
                P.lineTo(ex + nx * len * 0.72f, ey + ny * len * 0.72f);
                P.lineTo(ex - nx * len * 0.72f, ey - ny * len * 0.72f);
                P.close();
                fill(p, color);
                c.drawPath(P, p);
                break;
            }
            case CLOSE: {
                stroke(p, color, s);
                c.drawLine(x - s * 0.27f, y - s * 0.27f, x + s * 0.27f, y + s * 0.27f, p);
                c.drawLine(x + s * 0.27f, y - s * 0.27f, x - s * 0.27f, y + s * 0.27f, p);
                break;
            }
            case PLAY: {
                fill(p, color);
                P.reset();
                P.moveTo(x - s * 0.21f, y - s * 0.31f);
                P.lineTo(x + s * 0.33f, y);
                P.lineTo(x - s * 0.21f, y + s * 0.31f);
                P.close();
                c.drawPath(P, p);
                break;
            }
            case PAUSE: {
                fill(p, color);
                float bw = s * 0.15f, bh = s * 0.58f, gap = s * 0.14f;
                R.set(x - gap - bw, y - bh / 2, x - gap, y + bh / 2);
                c.drawRoundRect(R, bw * 0.32f, bw * 0.32f, p);
                R.set(x + gap, y - bh / 2, x + gap + bw, y + bh / 2);
                c.drawRoundRect(R, bw * 0.32f, bw * 0.32f, p);
                break;
            }
            case SHARE: {
                stroke(p, color, s);
                float left = x - s * 0.31f, right = x + s * 0.31f;
                float top = y - s * 0.07f, bottom = y + s * 0.33f, rr = s * 0.07f;
                P.reset();
                P.moveTo(left, top);
                P.lineTo(left, bottom - rr);
                P.quadTo(left, bottom, left + rr, bottom);
                P.lineTo(right - rr, bottom);
                P.quadTo(right, bottom, right, bottom - rr);
                P.lineTo(right, top);
                c.drawPath(P, p);
                c.drawLine(x, y + s * 0.03f, x, y - s * 0.36f, p);
                P.reset();
                P.moveTo(x - s * 0.13f, y - s * 0.23f);
                P.lineTo(x, y - s * 0.36f);
                P.lineTo(x + s * 0.13f, y - s * 0.23f);
                c.drawPath(P, p);
                break;
            }
            case TRASH: {
                stroke(p, color, s);
                c.drawLine(x - s * 0.34f, y - s * 0.22f, x + s * 0.34f, y - s * 0.22f, p);
                P.reset();
                P.moveTo(x - s * 0.12f, y - s * 0.22f);
                P.lineTo(x - s * 0.12f, y - s * 0.30f);
                P.lineTo(x + s * 0.12f, y - s * 0.30f);
                P.lineTo(x + s * 0.12f, y - s * 0.22f);
                c.drawPath(P, p);
                P.reset();
                P.moveTo(x - s * 0.25f, y - s * 0.14f);
                P.lineTo(x - s * 0.21f, y + s * 0.27f);
                P.quadTo(x - s * 0.20f, y + s * 0.34f, x - s * 0.13f, y + s * 0.34f);
                P.lineTo(x + s * 0.13f, y + s * 0.34f);
                P.quadTo(x + s * 0.20f, y + s * 0.34f, x + s * 0.21f, y + s * 0.27f);
                P.lineTo(x + s * 0.25f, y - s * 0.14f);
                c.drawPath(P, p);
                c.drawLine(x - s * 0.08f, y - s * 0.02f, x - s * 0.07f, y + s * 0.20f, p);
                c.drawLine(x + s * 0.08f, y - s * 0.02f, x + s * 0.07f, y + s * 0.20f, p);
                break;
            }
            case OPEN_WITH: {
                stroke(p, color, s);
                P.reset();
                P.moveTo(x - s * 0.34f, y - s * 0.15f);
                P.lineTo(x - s * 0.34f, y + s * 0.32f);
                P.lineTo(x + s * 0.32f, y + s * 0.32f);
                P.lineTo(x + s * 0.32f, y - s * 0.13f);
                c.drawPath(P, p);
                c.drawLine(x - s * 0.06f, y + s * 0.05f, x + s * 0.29f, y - s * 0.30f, p);
                P.reset();
                P.moveTo(x + s * 0.11f, y - s * 0.30f);
                P.lineTo(x + s * 0.29f, y - s * 0.30f);
                P.lineTo(x + s * 0.29f, y - s * 0.12f);
                c.drawPath(P, p);
                break;
            }
            case FILM: {
                stroke(p, color, s);
                float left = x - s * 0.37f, right = x + s * 0.37f;
                float top = y - s * 0.27f, bottom = y + s * 0.27f;
                R.set(left, top, right, bottom);
                c.drawRoundRect(R, s * 0.08f, s * 0.08f, p);
                fill(p, color);
                float hw = s * 0.055f, hh = s * 0.055f;
                for (int i = -1; i <= 1; i++) {
                    float hy = y + i * s * 0.155f - hh / 2f;
                    R.set(left + s * 0.06f, hy, left + s * 0.06f + hw, hy + hh);
                    c.drawRoundRect(R, hw * 0.4f, hw * 0.4f, p);
                    R.set(right - s * 0.06f - hw, hy, right - s * 0.06f, hy + hh);
                    c.drawRoundRect(R, hw * 0.4f, hw * 0.4f, p);
                }
                break;
            }
            case LOCK: {
                stroke(p, color, s);
                R.set(x - s * 0.23f, y - s * 0.02f, x + s * 0.23f, y + s * 0.33f);
                c.drawRoundRect(R, s * 0.06f, s * 0.06f, p);
                P.reset();
                P.moveTo(x - s * 0.15f, y - s * 0.02f);
                P.lineTo(x - s * 0.15f, y - s * 0.16f);
                P.cubicTo(x - s * 0.15f, y - s * 0.37f, x + s * 0.15f, y - s * 0.37f,
                        x + s * 0.15f, y - s * 0.16f);
                P.lineTo(x + s * 0.15f, y - s * 0.02f);
                c.drawPath(P, p);
                fill(p, color);
                c.drawCircle(x, y + s * 0.15f, s * 0.045f, p);
                break;
            }
            case INFO: {
                stroke(p, color, s);
                c.drawCircle(x, y, s * 0.34f, p);
                c.drawLine(x, y + s * 0.02f, x, y + s * 0.26f, p);
                fill(p, color);
                c.drawCircle(x, y - s * 0.17f, Math.max(1.6f, s * 0.055f), p);
                break;
            }
            case GRID: {
                stroke(p, color, s);
                float q = s * 0.30f, gap = s * 0.07f;
                R.set(x - q - gap / 2, y - q - gap / 2, x - gap / 2, y - gap / 2);
                c.drawRoundRect(R, s * 0.035f, s * 0.035f, p);
                R.set(x + gap / 2, y - q - gap / 2, x + q + gap / 2, y - gap / 2);
                c.drawRoundRect(R, s * 0.035f, s * 0.035f, p);
                R.set(x - q - gap / 2, y + gap / 2, x - gap / 2, y + q + gap / 2);
                c.drawRoundRect(R, s * 0.035f, s * 0.035f, p);
                R.set(x + gap / 2, y + gap / 2, x + q + gap / 2, y + q + gap / 2);
                c.drawRoundRect(R, s * 0.035f, s * 0.035f, p);
                break;
            }
            case LIST: {
                stroke(p, color, s);
                float left = x - s * 0.30f, right = x + s * 0.32f;
                for (int i = -1; i <= 1; i++) {
                    float yy = y + i * s * 0.22f;
                    fill(p, color);
                    c.drawCircle(left + s * 0.06f, yy, Math.max(1.4f, s * 0.045f), p);
                    stroke(p, color, s);
                    c.drawLine(left + s * 0.17f, yy, right, yy, p);
                }
                break;
            }
            default:
                break;
        }
    }
}

/** A static icon, optionally on a round tile. */
class GalleryIconView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int icon;
    private int bgColor;
    private int iconColor;
    private float iconScale = 0.46f;

    GalleryIconView(Context c, int icon, int bgColor, int iconColor) {
        super(c);
        this.icon = icon;
        this.bgColor = bgColor;
        this.iconColor = iconColor;
        setWillNotDraw(false);
    }

    void setIcon(int icon) {
        this.icon = icon;
        invalidate();
    }

    void setIconColor(int color) {
        iconColor = color;
        invalidate();
    }

    void setIconScale(float scale) {
        iconScale = scale;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int def = GalleryStyle.dp(getContext(), 40);
        setMeasuredDimension(resolveSize(def, widthSpec), resolveSize(def, heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h);
        float cx = w / 2f, cy = h / 2f;
        if (bgColor != 0) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(bgColor);
            canvas.drawCircle(cx, cy, s / 2f, paint);
        }
        GalleryIcons.draw(canvas, paint, icon, cx, cy, s * iconScale, iconColor);
    }
}

/** 48dp round icon button with a springy press. */
class GalleryIconButton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int icon;
    private int bgColor;
    private int iconColor;
    private float iconScale = 0.44f;

    GalleryIconButton(Context c, int icon, int bgColor, int iconColor) {
        super(c);
        this.icon = icon;
        this.bgColor = bgColor;
        this.iconColor = iconColor;
        setClickable(true);
        setFocusable(true);
    }

    void setIcon(int icon) {
        this.icon = icon;
        invalidate();
    }

    void setIconColor(int color) {
        iconColor = color;
        invalidate();
    }

    void setIconScale(float scale) {
        iconScale = scale;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int def = GalleryStyle.dp(getContext(), 48);
        setMeasuredDimension(resolveSize(def, widthSpec), resolveSize(def, heightSpec));
    }

    @Override
    public void setPressed(boolean pressed) {
        if (isPressed() == pressed) return;
        super.setPressed(pressed);
        animate().cancel();
        animate().scaleX(pressed ? 0.92f : 1f).scaleY(pressed ? 0.92f : 1f)
                .setDuration(pressed ? 90 : 190).start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h);
        float cx = w / 2f, cy = h / 2f;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(isPressed() ? GalleryStyle.mix(bgColor, 0xFFFFFFFF, 0.10f) : bgColor);
        canvas.drawCircle(cx, cy, s / 2f, paint);
        GalleryIcons.draw(canvas, paint, icon, cx, cy, s * iconScale, iconColor);
    }
}

/** Filter pill: yellow when active, near-black otherwise. */
class GalleryChip extends TextView {
    private boolean active;

    GalleryChip(Context c, String label) {
        super(c);
        setText(label);
        setTextSize(10.5f);
        setTypeface(GalleryStyle.SEMIBOLD);
        setLetterSpacing(0.08f);
        setGravity(Gravity.CENTER);
        setIncludeFontPadding(false);
        setSingleLine(true);
        setPadding(GalleryStyle.dp(c, 12), 0, GalleryStyle.dp(c, 12), 0);
        setClickable(true);
        setFocusable(true);
        setActive(false);
    }

    void setActive(boolean active) {
        this.active = active;
        setSelected(active);
        Context c = getContext();
        if (active) {
            setBackground(GalleryStyle.pressable(c, GalleryStyle.YELLOW,
                    GalleryStyle.mix(GalleryStyle.YELLOW, 0xFF000000, 0.12f), 20f, 0, 0f));
            setTextColor(GalleryStyle.BG);
        } else {
            setBackground(GalleryStyle.pressable(c, GalleryStyle.CARD,
                    GalleryStyle.CARD_2, 20f, GalleryStyle.BORDER, 1f));
            setTextColor(0xFFC7C7CC);
        }
    }

    boolean isActive() {
        return active;
    }

    @Override
    public void setPressed(boolean pressed) {
        if (isPressed() == pressed) return;
        super.setPressed(pressed);
        animate().cancel();
        animate().scaleX(pressed ? 0.96f : 1f).scaleY(pressed ? 0.96f : 1f)
                .setDuration(pressed ? 90 : 160).start();
    }
}

/** Rounded action button with an icon and a label, used by empty/permission states. */
class GalleryActionButton extends LinearLayout {
    private final GalleryIconView iconView;
    private final TextView label;
    private boolean primary;

    GalleryActionButton(Context c, String text, int icon, boolean primary) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);
        setClickable(true);
        setFocusable(true);
        setPadding(GalleryStyle.dp(c, 20), 0, GalleryStyle.dp(c, 22), 0);

        iconView = new GalleryIconView(c, icon, 0, GalleryStyle.WHITE);
        iconView.setIconScale(0.95f);
        LayoutParams ilp = new LayoutParams(GalleryStyle.dp(c, 20), GalleryStyle.dp(c, 20));
        ilp.setMarginEnd(GalleryStyle.dp(c, 8));
        addView(iconView, ilp);

        label = new TextView(c);
        label.setText(text);
        label.setTextSize(14f);
        label.setTypeface(GalleryStyle.SEMIBOLD);
        label.setIncludeFontPadding(false);
        label.setSingleLine(true);
        addView(label, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setPrimary(primary);
        setContentDescription(text);
    }

    void setLabel(String text) {
        label.setText(text);
        setContentDescription(text);
    }

    void setIcon(int icon) {
        iconView.setIcon(icon);
    }

    void setPrimary(boolean primary) {
        this.primary = primary;
        Context c = getContext();
        if (primary) {
            setBackground(GalleryStyle.pressable(c, GalleryStyle.YELLOW,
                    GalleryStyle.mix(GalleryStyle.YELLOW, 0xFF000000, 0.14f), 24f, 0, 0f));
            label.setTextColor(GalleryStyle.BG);
            iconView.setIconColor(GalleryStyle.BG);
        } else {
            setBackground(GalleryStyle.pressable(c, GalleryStyle.CARD,
                    GalleryStyle.CARD_2, 24f, GalleryStyle.BORDER, 1f));
            label.setTextColor(GalleryStyle.WHITE);
            iconView.setIconColor(GalleryStyle.YELLOW);
        }
    }

    boolean isPrimary() {
        return primary;
    }

    @Override
    public void setPressed(boolean pressed) {
        if (isPressed() == pressed) return;
        super.setPressed(pressed);
        animate().cancel();
        animate().scaleX(pressed ? 0.97f : 1f).scaleY(pressed ? 0.97f : 1f)
                .setDuration(pressed ? 90 : 170).start();
    }
}

/**
 * One grid card: a 16:9 rounded thumbnail, a yellow duration pill, the filename and the date.
 * Bitmaps are owned by the activity's cache; this view never recycles one.
 */
class GalleryThumbView extends View implements GalleryThumbTarget {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint namePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint datePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint durationPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF thumbRect = new RectF();
    private final RectF borderRect = new RectF();
    private final RectF pillRect = new RectF();
    private final Matrix matrix = new Matrix();
    private final float radius;
    private final float namePad;
    private final float pillInset;
    private final float pillHeight;

    private Bitmap bitmap;
    private BitmapShader shader;
    private Bitmap shaderBitmap;
    private String rawName = "";
    private CharSequence nameText = "";
    private String dateText = "";
    private String durationText = "";
    private float nameBaseline;
    private float dateBaseline;
    private float thumbHeight;
    private float pillWidth;
    private boolean highlighted;

    GalleryThumbView(Context c) {
        super(c);
        radius = GalleryStyle.dp(c, 16);
        namePad = GalleryStyle.dp(c, 2);
        pillInset = GalleryStyle.dp(c, 8);

        namePaint.setTypeface(GalleryStyle.SEMIBOLD);
        namePaint.setTextSize(GalleryStyle.sp(c, 12.5f));
        namePaint.setColor(GalleryStyle.WHITE);

        datePaint.setTypeface(GalleryStyle.MEDIUM);
        datePaint.setTextSize(GalleryStyle.sp(c, 10.5f));
        datePaint.setColor(GalleryStyle.GREY);

        durationPaint.setTypeface(GalleryStyle.SEMIBOLD);
        durationPaint.setTextSize(GalleryStyle.sp(c, 10f));
        durationPaint.setColor(GalleryStyle.BG);
        pillHeight = Math.max(GalleryStyle.dp(c, 18),
                -durationPaint.ascent() + durationPaint.descent()
                        + GalleryStyle.dp(c, 6));

        border.setStyle(Paint.Style.STROKE);
        setWillNotDraw(false);
        setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    setPressed(true);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    setPressed(false);
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    void setItem(String name, String date, String duration, String description) {
        rawName = name == null ? "" : name;
        dateText = date == null ? "" : date;
        durationText = duration == null ? "" : duration;
        setContentDescription(description);
        pillWidth = durationText.isEmpty() ? 0f : durationPaint.measureText(durationText)
                + GalleryStyle.dp(getContext(), 14);
        rebuildName();
        invalidate();
    }

    void setHighlighted(boolean highlighted) {
        if (this.highlighted == highlighted) return;
        this.highlighted = highlighted;
        invalidate();
    }

    /** Takes a reference only; the cache keeps ownership. */
    @Override
    public void setThumbnail(Bitmap bm) {
        if (bitmap == bm) {
            updateShader();
            invalidate();
            return;
        }
        bitmap = bm;
        updateShader();
        invalidate();
    }

    Bitmap getThumbnail() {
        return bitmap;
    }

    void release() {
        setThumbnail(null);
    }

    @Override
    public void setPressed(boolean pressed) {
        if (isPressed() == pressed) return;
        super.setPressed(pressed);
        animate().cancel();
        animate().scaleX(pressed ? 0.965f : 1f).scaleY(pressed ? 0.965f : 1f)
                .setDuration(pressed ? 90 : 180).start();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) {
            w = GalleryStyle.dp(getContext(), 180);
        }
        int textBlock = GalleryStyle.dp(getContext(), 6)
                - Math.round(namePaint.ascent())
                + Math.round(namePaint.descent())
                + GalleryStyle.dp(getContext(), 3)
                - Math.round(datePaint.ascent())
                + Math.round(datePaint.descent())
                + GalleryStyle.dp(getContext(), 4);
        int h = Math.round(w * 9f / 16f)
                + Math.max(GalleryStyle.dp(getContext(), 42), textBlock);
        setMeasuredDimension(Math.max(1, w), Math.max(1, h));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        thumbHeight = w * 9f / 16f;
        thumbRect.set(0, 0, w, thumbHeight);
        borderRect.set(0.5f, 0.5f, w - 0.5f, thumbHeight - 0.5f);
        nameBaseline = thumbHeight + GalleryStyle.dp(getContext(), 6) - namePaint.ascent();
        dateBaseline = nameBaseline + namePaint.descent()
                + GalleryStyle.dp(getContext(), 3) - datePaint.ascent();
        rebuildName();
        updateShader();
    }

    private void rebuildName() {
        float avail = getWidth() - namePad * 2f;
        if (avail <= 0 || rawName.isEmpty()) {
            nameText = rawName;
            return;
        }
        nameText = TextUtils.ellipsize(rawName, namePaint, avail, TextUtils.TruncateAt.END);
    }

    private void updateShader() {
        Bitmap bm = bitmap;
        if (bm == null || bm.isRecycled() || bm.getWidth() <= 0 || bm.getHeight() <= 0
                || thumbRect.width() <= 0 || thumbRect.height() <= 0) {
            shader = null;
            shaderBitmap = null;
            image.setShader(null);
            return;
        }
        try {
            if (shader == null || shaderBitmap != bm) {
                shader = new BitmapShader(bm, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                shaderBitmap = bm;
            }
            float scale = Math.max(thumbRect.width() / bm.getWidth(),
                    thumbRect.height() / bm.getHeight());
            matrix.setScale(scale, scale);
            matrix.postTranslate((thumbRect.width() - bm.getWidth() * scale) / 2f,
                    (thumbRect.height() - bm.getHeight() * scale) / 2f);
            shader.setLocalMatrix(matrix);
        } catch (Exception e) {
            shader = null;
            shaderBitmap = null;
        }
        image.setShader(shader);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        if (w <= 0 || thumbHeight <= 0) return;

        fill.setShader(null);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(GalleryStyle.CARD);
        canvas.drawRoundRect(thumbRect, radius, radius, fill);

        if (shader != null && bitmap != null && !bitmap.isRecycled()) {
            image.setShader(shader);
            canvas.drawRoundRect(thumbRect, radius, radius, image);
            image.setShader(null);
        } else {
            drawPlaceholder(canvas, w);
        }

        if (highlighted) {
            fill.setColor(0x14F6C200);
            canvas.drawRoundRect(thumbRect, radius, radius, fill);
        }

        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(highlighted ? GalleryStyle.dp(getContext(), 2f)
                : GalleryStyle.dp(getContext(), 1f));
        border.setColor(highlighted ? GalleryStyle.YELLOW : GalleryStyle.BORDER);
        canvas.drawRoundRect(borderRect, radius, radius, border);

        if (!durationText.isEmpty() && pillWidth > 0) {
            float right = w - pillInset;
            float bottom = thumbHeight - pillInset;
            pillRect.set(right - pillWidth, bottom - pillHeight, right, bottom);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(GalleryStyle.YELLOW);
            canvas.drawRoundRect(pillRect, pillHeight / 2f, pillHeight / 2f, fill);
            float baseline = pillRect.centerY() - (durationPaint.ascent() + durationPaint.descent()) / 2f;
            canvas.drawText(durationText, pillRect.left + GalleryStyle.dp(getContext(), 7),
                    baseline, durationPaint);
        }

        if (nameText.length() > 0) {
            canvas.drawText(nameText, 0, nameText.length(), namePad, nameBaseline, namePaint);
        }
        if (!dateText.isEmpty()) {
            canvas.drawText(dateText, namePad, dateBaseline, datePaint);
        }
    }

    private void drawPlaceholder(Canvas canvas, float w) {
        Context c = getContext();
        float size = Math.min(w, thumbHeight);
        fill.setShader(null);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(GalleryStyle.CARD_2);
        canvas.drawCircle(w / 2f, thumbHeight / 2f, size * 0.19f, fill);
        GalleryIcons.draw(canvas, fill, GalleryIcons.FILM, w / 2f, thumbHeight / 2f,
                size * 0.24f, 0x66FFFFFF);
    }
}

/** Empty/permission illustration: a small stack of film cards. */
class GalleryEmptyArt extends View {
    static final int FILM = 0;
    static final int LOCK = 1;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF card = new RectF();
    private final RectF film = new RectF();
    private final Path triangle = new Path();
    private int mode = FILM;

    GalleryEmptyArt(Context c) {
        super(c);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setMode(int mode) {
        if (this.mode == mode) return;
        this.mode = mode;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int def = GalleryStyle.dp(getContext(), 132);
        setMeasuredDimension(resolveSize(def, widthSpec), resolveSize(def, heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float s = Math.min(w, h);
        float cw = w * 0.58f, ch = h * 0.46f;
        float radius = GalleryStyle.dp(getContext(), 16);

        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x0FF6C200);
        canvas.drawCircle(cx, cy, s * 0.47f, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF0E0E10);
        paint.setStrokeWidth(GalleryStyle.dp(getContext(), 1.2f));
        canvas.save();
        canvas.rotate(-9, cx, cy);
        card.set(cx - cw / 2f, cy - ch / 2f, cx + cw / 2f, cy + ch / 2f);
        canvas.drawRoundRect(card, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0x1FFFFFFF);
        canvas.drawRoundRect(card, radius, radius, paint);
        canvas.restore();

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(GalleryStyle.CARD);
        canvas.save();
        canvas.rotate(5, cx, cy);
        card.set(cx - cw * 0.52f, cy - ch * 0.51f, cx + cw * 0.48f, cy + ch * 0.49f);
        canvas.drawRoundRect(card, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(GalleryStyle.BORDER);
        canvas.drawRoundRect(card, radius, radius, paint);
        canvas.restore();

        float fw = cw * 0.46f, fh = ch * 0.48f;
        film.set(cx - fw / 2f, cy - fh / 2f, cx + fw / 2f, cy + fh / 2f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(GalleryStyle.dp(getContext(), 1.4f));
        paint.setColor(0x55FFFFFF);
        canvas.drawRoundRect(film, GalleryStyle.dp(getContext(), 8),
                GalleryStyle.dp(getContext(), 8), paint);

        if (mode == FILM) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x33FFFFFF);
            float hw = fw * 0.065f, hh = fh * 0.085f;
            for (int i = 0; i < 3; i++) {
                float y = film.top + fh * (0.20f + i * 0.30f) - hh / 2f;
                float l = film.left + fw * 0.06f;
                canvas.drawRoundRect(l, y, l + hw, y + hh, hw / 2f, hw / 2f, paint);
                float r = film.right - fw * 0.06f - hw;
                canvas.drawRoundRect(r, y, r + hw, y + hh, hw / 2f, hw / 2f, paint);
            }
            paint.setColor(GalleryStyle.YELLOW);
            float t = fw * 0.24f;
            triangle.reset();
            triangle.moveTo(cx - t * 0.5f, cy - t);
            triangle.lineTo(cx + t * 0.9f, cy);
            triangle.lineTo(cx - t * 0.5f, cy + t);
            triangle.close();
            canvas.drawPath(triangle, paint);
        } else {
            GalleryIcons.draw(canvas, paint, GalleryIcons.LOCK, cx, cy,
                    s * 0.27f, GalleryStyle.YELLOW);
        }
    }
}

/** Full-size stage that keeps its child (the VideoView) at the video's aspect ratio. */
class GalleryAspectLayout extends FrameLayout {
    private float aspect = 16f / 9f;

    GalleryAspectLayout(Context c) {
        super(c);
        setBackgroundColor(GalleryStyle.BG);
    }

    void setAspect(float a) {
        if (a > 0.01f && Math.abs(a - aspect) > 0.001f) {
            aspect = a;
            requestLayout();
        }
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int h = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w, h);
        int vw = w, vh = Math.round(w / aspect);
        if (vh > h) {
            vh = h;
            vw = Math.round(h * aspect);
        }
        int cw = MeasureSpec.makeMeasureSpec(Math.max(1, vw), MeasureSpec.EXACTLY);
        int ch = MeasureSpec.makeMeasureSpec(Math.max(1, vh), MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(cw, ch);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            int cw = child.getMeasuredWidth(), ch = child.getMeasuredHeight();
            int left = (w - cw) / 2, top = (h - ch) / 2;
            child.layout(left, top, left + cw, top + ch);
        }
    }
}

/** Translucent round play / pause button drawn over the video. */
class GalleryPlayButton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path triangle = new Path();
    private final RectF bar = new RectF();
    private boolean playing;

    GalleryPlayButton(Context c) {
        super(c);
        setClickable(true);
        setFocusable(true);
        setContentDescription("Play");
    }

    void setPlaying(boolean p) {
        if (playing == p) return;
        playing = p;
        setContentDescription(p ? "Pause" : "Play");
        invalidate();
    }

    boolean isPlaying() {
        return playing;
    }

    @Override
    public void setPressed(boolean pressed) {
        if (isPressed() == pressed) return;
        super.setPressed(pressed);
        animate().cancel();
        animate().scaleX(pressed ? 0.93f : 1f).scaleY(pressed ? 0.93f : 1f)
                .setDuration(pressed ? 90 : 180).start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h);
        float cx = w / 2f, cy = h / 2f;

        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(isPressed() ? 0xB3000000 : 0x99000000);
        canvas.drawCircle(cx, cy, s * 0.47f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, GalleryStyle.dp(getContext(), 0.8f)));
        paint.setColor(0x33FFFFFF);
        canvas.drawCircle(cx, cy, s * 0.47f, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(GalleryStyle.YELLOW);
        if (playing) {
            float bw = s * 0.085f, bh = s * 0.34f, gap = s * 0.11f;
            bar.set(cx - gap / 2f - bw, cy - bh / 2f, cx - gap / 2f, cy + bh / 2f);
            canvas.drawRoundRect(bar, bw / 2f, bw / 2f, paint);
            bar.set(cx + gap / 2f, cy - bh / 2f, cx + gap / 2f + bw, cy + bh / 2f);
            canvas.drawRoundRect(bar, bw / 2f, bw / 2f, paint);
        } else {
            float t = s * 0.19f;
            triangle.reset();
            triangle.moveTo(cx - t * 0.55f, cy - t);
            triangle.lineTo(cx + t * 0.85f, cy);
            triangle.lineTo(cx - t * 0.55f, cy + t);
            triangle.close();
            canvas.drawPath(triangle, paint);
        }
    }
}

/** Custom seek bar: a slim track, yellow progress and a soft round thumb. */
class GallerySeekBar extends View {
    interface Listener {
        void onScrubStart();
        void onScrub(float fraction);
        void onScrubEnd(float fraction);
    }

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progress = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int max = 1;
    private int value;
    private boolean dragging;
    private Listener listener;

    GallerySeekBar(Context c) {
        super(c);
        setClickable(true);
        setFocusable(true);
        setContentDescription("Seek");
        setWillNotDraw(false);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setMax(int max) {
        this.max = Math.max(1, max);
        if (value > this.max) value = this.max;
        invalidate();
    }

    int getMaxValue() {
        return max;
    }

    void setProgress(int value) {
        int v = Math.max(0, Math.min(max, value));
        if (v == this.value) return;
        this.value = v;
        invalidate();
    }

    int getProgress() {
        return value;
    }

    private float fraction() {
        return max <= 0 ? 0f : (float) value / (float) max;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int def = GalleryStyle.dp(getContext(), 160);
        int h = GalleryStyle.dp(getContext(), 36);
        setMeasuredDimension(resolveSize(def, widthSpec), resolveSize(h, heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float pad = GalleryStyle.dp(getContext(), 8);
        float left = pad, right = w - pad;
        if (right <= left) return;
        float cy = h / 2f;
        float th = GalleryStyle.dp(getContext(), dragging ? 4f : 3f);
        float f = fraction();

        track.setShader(null);
        track.setStyle(Paint.Style.FILL);
        track.setColor(0x40FFFFFF);
        rect.set(left, cy - th / 2f, right, cy + th / 2f);
        canvas.drawRoundRect(rect, th / 2f, th / 2f, track);

        if (f > 0) {
            progress.setStyle(Paint.Style.FILL);
            progress.setColor(GalleryStyle.YELLOW);
            rect.set(left, cy - th / 2f, left + (right - left) * f, cy + th / 2f);
            canvas.drawRoundRect(rect, th / 2f, th / 2f, progress);
        }

        float tx = left + (right - left) * f;
        float tr = GalleryStyle.dp(getContext(), dragging ? 7f : 5f);
        thumb.setStyle(Paint.Style.FILL);
        thumb.setColor(GalleryStyle.YELLOW);
        canvas.drawCircle(tx, cy, tr, thumb);
    }

    private void updateFromTouch(float x) {
        float pad = GalleryStyle.dp(getContext(), 8);
        float left = pad, right = getWidth() - pad;
        if (right <= left) return;
        float f = (x - left) / (right - left);
        f = Math.max(0f, Math.min(1f, f));
        value = Math.round(f * max);
        if (listener != null) listener.onScrub(f);
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                if (listener != null) listener.onScrubStart();
                updateFromTouch(event.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) updateFromTouch(event.getX());
                return true;
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    updateFromTouch(event.getX());
                    dragging = false;
                    if (listener != null) listener.onScrubEnd(fraction());
                    invalidate();
                }
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    if (listener != null) listener.onScrubEnd(fraction());
                    invalidate();
                }
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }
}

/** Yellow activity spinner in the camera's 12-spoke language. */
class GallerySpinner extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    GallerySpinner(Context c) {
        super(c);
        setWillNotDraw(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int def = GalleryStyle.dp(getContext(), 44);
        setMeasuredDimension(resolveSize(def, widthSpec), resolveSize(def, heightSpec));
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) postInvalidateOnAnimation();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!isShown()) return;
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float s = Math.min(w, h);
        long t = SystemClock.uptimeMillis();
        int spokes = 12;
        int lead = (int) ((t / 80L) % spokes);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(Math.max(2f, s * 0.075f));
        for (int k = 0; k < spokes; k++) {
            double angle = Math.PI * 2 * k / spokes - Math.PI / 2;
            int age = (lead - k + spokes) % spokes;
            int alpha = (int) (255 * Math.max(0.12f, 1f - age / (float) spokes));
            paint.setColor((alpha << 24) | (GalleryStyle.YELLOW & 0x00FFFFFF));
            float r0 = s * 0.27f, r1 = s * 0.44f;
            canvas.drawLine(cx + (float) Math.cos(angle) * r0,
                    cy + (float) Math.sin(angle) * r0,
                    cx + (float) Math.cos(angle) * r1,
                    cy + (float) Math.sin(angle) * r1, paint);
        }
        postInvalidateOnAnimation();
    }
}

/** Something that can display a cached gallery thumbnail. */
interface GalleryThumbTarget {
    void setThumbnail(Bitmap bm);
}

/** Compact 16:9 thumbnail for list rows: image, duration pill and an optional log-profile badge. */
class GalleryMiniThumb extends View implements GalleryThumbTarget {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint pillText = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint badgeText = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF thumbRect = new RectF();
    private final RectF borderRect = new RectF();
    private final RectF pillRect = new RectF();
    private final RectF badgeRect = new RectF();
    private final Matrix matrix = new Matrix();
    private final float radius;
    private final float pillHeight;
    private final float badgeHeight;
    private Bitmap bitmap;
    private BitmapShader shader;
    private Bitmap shaderBitmap;
    private String durationText = "";
    private String badgeLabel = "";
    private float pillWidth;
    private float badgeWidth;

    GalleryMiniThumb(Context c) {
        super(c);
        radius = GalleryStyle.dp(c, 12);
        pillHeight = GalleryStyle.dp(c, 18);
        badgeHeight = GalleryStyle.dp(c, 16);
        pillText.setTypeface(GalleryStyle.SEMIBOLD);
        pillText.setTextSize(GalleryStyle.sp(c, 9.5f));
        pillText.setTextAlign(Paint.Align.CENTER);
        pillText.setColor(GalleryStyle.BG);

        badgeText.setTypeface(GalleryStyle.SEMIBOLD);
        badgeText.setTextSize(GalleryStyle.sp(c, 9f));
        badgeText.setTextAlign(Paint.Align.CENTER);
        badgeText.setLetterSpacing(0.06f);
        badgeText.setColor(GalleryStyle.YELLOW);

        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(GalleryStyle.dp(c, 1f));
        border.setColor(GalleryStyle.BORDER);
        setWillNotDraw(false);
    }

    void setItem(String duration) {
        durationText = duration == null ? "" : duration;
        pillWidth = durationText.isEmpty() ? 0f
                : pillText.measureText(durationText) + GalleryStyle.dp(getContext(), 12);
        invalidate();
    }

    /** Shows a small chip in the top-left corner; pass "" to hide it. */
    void setBadge(String badge) {
        String text = badge == null ? "" : badge.trim();
        if (text.equals(badgeLabel)) return;
        badgeLabel = text;
        badgeWidth = text.isEmpty() ? 0f
                : badgeText.measureText(text) + GalleryStyle.dp(getContext(), 10);
        invalidate();
    }

    @Override
    public void setThumbnail(Bitmap bm) {
        if (bitmap == bm) {
            updateShader();
            invalidate();
            return;
        }
        bitmap = bm;
        updateShader();
        invalidate();
    }

    Bitmap getThumbnail() {
        return bitmap;
    }

    void release() {
        setThumbnail(null);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int defW = GalleryStyle.dp(getContext(), 120);
        int defH = GalleryStyle.dp(getContext(), 68);
        int w = resolveSize(defW, widthSpec);
        int h = resolveSize(defH, heightSpec);
        setMeasuredDimension(Math.max(1, w), Math.max(1, h));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        thumbRect.set(0, 0, w, h);
        borderRect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f);
        updateShader();
    }

    private void updateShader() {
        Bitmap bm = bitmap;
        if (bm == null || bm.isRecycled() || bm.getWidth() <= 0 || bm.getHeight() <= 0
                || thumbRect.width() <= 0 || thumbRect.height() <= 0) {
            shader = null;
            shaderBitmap = null;
            image.setShader(null);
            return;
        }
        try {
            if (shader == null || shaderBitmap != bm) {
                shader = new BitmapShader(bm, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                shaderBitmap = bm;
            }
            float scale = Math.max(thumbRect.width() / bm.getWidth(),
                    thumbRect.height() / bm.getHeight());
            matrix.setScale(scale, scale);
            matrix.postTranslate((thumbRect.width() - bm.getWidth() * scale) / 2f,
                    (thumbRect.height() - bm.getHeight() * scale) / 2f);
            shader.setLocalMatrix(matrix);
        } catch (Exception e) {
            shader = null;
            shaderBitmap = null;
        }
        image.setShader(shader);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (thumbRect.width() <= 0 || thumbRect.height() <= 0) return;
        fill.setShader(null);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(GalleryStyle.CARD_2);
        canvas.drawRoundRect(thumbRect, radius, radius, fill);
        if (shader != null && bitmap != null && !bitmap.isRecycled()) {
            image.setShader(shader);
            canvas.drawRoundRect(thumbRect, radius, radius, image);
            image.setShader(null);
        } else {
            GalleryIcons.draw(canvas, fill, GalleryIcons.FILM, thumbRect.centerX(),
                    thumbRect.centerY(), Math.min(thumbRect.width(), thumbRect.height()) * 0.34f,
                    GalleryStyle.GREY_DARK);
        }

        float w = getWidth(), h = getHeight();
        float inset = GalleryStyle.dp(getContext(), 6);
        if (!durationText.isEmpty() && pillWidth > 0) {
            pillRect.set(w - inset - pillWidth, h - inset - pillHeight, w - inset, h - inset);
            pillPaint.setColor(GalleryStyle.YELLOW);
            canvas.drawRoundRect(pillRect, pillRect.height() / 2f, pillRect.height() / 2f, pillPaint);
            canvas.drawText(durationText, pillRect.centerX(),
                    pillRect.centerY() - (pillText.ascent() + pillText.descent()) / 2f, pillText);
        }
        if (!badgeLabel.isEmpty() && badgeWidth > 0) {
            badgeRect.set(inset, inset, inset + badgeWidth, inset + badgeHeight);
            pillPaint.setColor(0xCC000000);
            canvas.drawRoundRect(badgeRect, badgeHeight / 2f, badgeHeight / 2f, pillPaint);
            canvas.drawText(badgeLabel, badgeRect.centerX(),
                    badgeRect.centerY() - (badgeText.ascent() + badgeText.descent()) / 2f, badgeText);
        }
        border.setColor(GalleryStyle.BORDER);
        canvas.drawRoundRect(borderRect, radius, radius, border);
    }
}

/**
 * One full-width card row of the gallery list view: a large 16:9 thumbnail with a duration pill,
 * a one-line title, a compact date/size line and a small format chip. The card surface is inset
 * vertically so consecutive rows keep a small gap and read as separate cards.
 */
class GalleryListRow extends LinearLayout {
    private static final int THUMB_WIDTH_DP = 120;
    private static final int THUMB_HEIGHT_DP = 68;
    private static final int THUMB_GAP_DP = 10;
    private static final int INFO_SIZE_DP = 30;
    private static final int INFO_GAP_DP = 2;
    private static final int PAD_LEFT_DP = 10;
    private static final int PAD_RIGHT_DP = 10;
    private static final int PAD_VERTICAL_DP = 10;
    private static final int CARD_GAP_DP = 4;
    private static final int MIN_HEIGHT_DP = 88;
    private static final int COLUMN_MIN_WIDTH_DP = 72;

    private final GalleryMiniThumb thumb;
    private final TextView title;
    private final TextView meta;
    private final TextView badge;
    private final GalleryIconButton info;

    GalleryIconButton infoButton() {
        return info;
    }

    GalleryListRow(Context c) {
        super(c);
        int gap = GalleryStyle.dp(c, CARD_GAP_DP);
        int pad = GalleryStyle.dp(c, PAD_VERTICAL_DP);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBaselineAligned(false);
        setPadding(GalleryStyle.dp(c, PAD_LEFT_DP), pad + gap,
                GalleryStyle.dp(c, PAD_RIGHT_DP), pad + gap);
        setMinimumHeight(GalleryStyle.dp(c, MIN_HEIGHT_DP));
        // The ListView itself has no divider, so the breathing room between cards lives in the
        // row: the card surface is inset by the gap while the row keeps that space transparent.
        setBackground(new InsetDrawable(
                GalleryStyle.pressable(c, GalleryStyle.CARD, GalleryStyle.CARD_2, 16f,
                        GalleryStyle.BORDER, 1f),
                0, gap, 0, gap));
        setClickable(true);
        setFocusable(true);
        // Always claim the full width the ListView offers. Without explicit AbsListView params a
        // row can be re-measured with its wrap-content width, which squeezes the weighted text
        // column and truncates the metadata immediately.
        setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        thumb = new GalleryMiniThumb(c);
        LayoutParams tlp = new LayoutParams(GalleryStyle.dp(c, THUMB_WIDTH_DP),
                GalleryStyle.dp(c, THUMB_HEIGHT_DP));
        tlp.setMarginEnd(GalleryStyle.dp(c, THUMB_GAP_DP));
        addView(thumb, tlp);

        LinearLayout column = new LinearLayout(c);
        column.setOrientation(VERTICAL);
        column.setGravity(Gravity.CENTER_VERTICAL);
        // Floor for the text block when the row is measured with a wrap-content spec; when the
        // row is full width the weight below supplies the real width.
        column.setMinimumWidth(GalleryStyle.dp(c, COLUMN_MIN_WIDTH_DP));
        addView(column, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        title = new TextView(c);
        title.setTextColor(GalleryStyle.WHITE);
        title.setTextSize(15f);
        title.setTypeface(GalleryStyle.SEMIBOLD);
        title.setIncludeFontPadding(false);
        title.setSingleLine(true);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(title, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        meta = new TextView(c);
        meta.setTextColor(GalleryStyle.GREY);
        meta.setTextSize(11.5f);
        meta.setTypeface(GalleryStyle.MEDIUM);
        meta.setIncludeFontPadding(false);
        meta.setSingleLine(true);
        meta.setMaxLines(1);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams mlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = GalleryStyle.dp(c, 4);
        column.addView(meta, mlp);

        badge = new TextView(c);
        badge.setTextColor(GalleryStyle.YELLOW);
        badge.setTextSize(9.5f);
        badge.setTypeface(GalleryStyle.SEMIBOLD);
        badge.setLetterSpacing(0.08f);
        badge.setAllCaps(true);
        badge.setIncludeFontPadding(false);
        badge.setSingleLine(true);
        badge.setMaxLines(1);
        badge.setEllipsize(TextUtils.TruncateAt.END);
        badge.setPadding(GalleryStyle.dp(c, 7), GalleryStyle.dp(c, 2),
                GalleryStyle.dp(c, 7), GalleryStyle.dp(c, 2));
        badge.setBackground(GalleryStyle.rounded(c,
                GalleryStyle.mix(GalleryStyle.CARD_2, GalleryStyle.YELLOW, 0.12f), 6f,
                GalleryStyle.mix(GalleryStyle.BORDER, GalleryStyle.YELLOW, 0.22f), 1f));
        LayoutParams blp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = GalleryStyle.dp(c, 5);
        column.addView(badge, blp);

        // No filled disc: the info action is a quiet grey glyph with a faint press state, so it
        // reads as secondary and takes far less width from the title/meta column.
        info = new GalleryIconButton(c, GalleryIcons.INFO, 0, GalleryStyle.GREY);
        info.setIconScale(0.50f);
        info.setContentDescription("Recording information");
        LayoutParams ilp = new LayoutParams(GalleryStyle.dp(c, INFO_SIZE_DP),
                GalleryStyle.dp(c, INFO_SIZE_DP));
        ilp.setMarginStart(GalleryStyle.dp(c, INFO_GAP_DP));
        addView(info, ilp);
    }

    private static ArrayList<String> parts(String value) {
        ArrayList<String> out = new ArrayList<>();
        if (value == null) return out;
        int start = 0;
        while (start <= value.length()) {
            int sep = value.indexOf(" \u00B7 ", start);
            String part = (sep < 0 ? value.substring(start) : value.substring(start, sep)).trim();
            if (!part.isEmpty()) out.add(part);
            if (sep < 0) break;
            start = sep + 3;
        }
        return out;
    }

    private static boolean looksLikeDate(String value) {
        if (value == null || value.isEmpty()) return false;
        boolean letters = false;
        for (int i = 0; i < value.length(); i++) {
            if (Character.isLetter(value.charAt(i))) {
                letters = true;
                break;
            }
        }
        if (!letters) return false;
        for (int i = 0; i <= value.length() - 4; i++) {
            char a = value.charAt(i), b = value.charAt(i + 1);
            if (!Character.isDigit(a) || !Character.isDigit(b)) continue;
            if (!(a == '1' && b == '9') && !(a == '2' && b == '0')) continue;
            if (Character.isDigit(value.charAt(i + 2)) && Character.isDigit(value.charAt(i + 3))) {
                return true;
            }
        }
        return false;
    }

    /** Returns "APPLE LOG", "LOG" or "" — the badge only exists when the clip is a log file. */
    private static String logBadge(String name, String format) {
        String hint = ((name == null ? "" : name) + " " + (format == null ? "" : format))
                .toLowerCase(Locale.ENGLISH);
        if (hint.contains("apple log") || hint.contains("applelog")
                || hint.contains("apple_log")) return "APPLE LOG";
        if (hint.contains("logc") || hint.contains("s-log") || hint.contains("slog")
                || hint.contains("v-log") || hint.contains("vlog")
                || hint.contains("f-log") || hint.contains("flog")
                || hint.contains("c-log") || hint.contains("clog")
                || hint.contains("n-log") || hint.contains("nlog")
                || hint.contains("d-log") || hint.contains("dlog")
                || hint.contains("log3g10") || hint.contains("davinci intermediate")
                || hint.contains("davinciintermediate") || hint.contains("acescct")
                || hint.contains("_log") || hint.contains(" log")) return "LOG";
        return "";
    }

    private static void appendMeta(StringBuilder out, String value) {
        if (value == null) return;
        String text = value.trim();
        if (text.isEmpty()) return;
        if (out.length() > 0) out.append(" \u00B7 ");
        out.append(text);
    }

    void setItem(String name, String details, String tag, String duration, String description,
                 Runnable onInfo) {
        String titleText = name == null ? "" : name;
        title.setText(titleText);

        // The activity passes "duration · size" and "format · date". The pill carries the
        // duration, the text column leads with date + size and the chip keeps the short
        // format/log tag so it cannot be squeezed out of a narrow column.
        ArrayList<String> detailParts = parts(details);
        String durationText = detailParts.isEmpty() ? "" : detailParts.get(0);
        String sizeText = detailParts.size() > 1 ? detailParts.get(1) : "";

        ArrayList<String> tagParts = parts(tag);
        int dateIndex = -1;
        for (int i = tagParts.size() - 1; i >= 0; i--) {
            if (looksLikeDate(tagParts.get(i))) {
                dateIndex = i;
                break;
            }
        }
        // The caller's contract is "format · date"; if the date is not recognisable (no letters,
        // e.g. an ISO date) fall back to the last segment.
        if (dateIndex < 0 && tagParts.size() > 1) dateIndex = tagParts.size() - 1;

        String dateText = dateIndex >= 0 ? tagParts.get(dateIndex) : "";
        StringBuilder formatHint = new StringBuilder();
        for (int i = 0; i < tagParts.size(); i++) {
            if (i == dateIndex) continue;
            if (formatHint.length() > 0) formatHint.append(' ');
            formatHint.append(tagParts.get(i));
        }

        StringBuilder metaText = new StringBuilder();
        // Size first: in LARGEST order this is the value the user is comparing, and the
        // date is never the reason a row is where it is.
        appendMeta(metaText, sizeText);
        appendMeta(metaText, dateText);
        if (metaText.length() == 0) appendMeta(metaText, durationText);
        String metaString = metaText.toString();
        meta.setText(metaString);
        meta.setVisibility(metaString.isEmpty() ? GONE : VISIBLE);

        String formatText = formatHint.toString();
        badge.setText(formatText);
        badge.setVisibility(formatText.isEmpty() ? GONE : VISIBLE);

        String pillDuration = duration == null ? "" : duration.trim();
        if (pillDuration.isEmpty()) pillDuration = durationText;
        thumb.setItem(pillDuration);
        thumb.setBadge(logBadge(titleText, formatText));

        setContentDescription(description);
        info.setContentDescription(titleText.isEmpty()
                ? "Recording information" : "Information for " + titleText);
        info.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (onInfo != null) onInfo.run();
        });
    }

    GalleryMiniThumb thumbnail() {
        return thumb;
    }
}

/**
 * Month fast-scroll rail: a vertical track with one tick per month and a yellow pill plus label
 * on the active month. Dragging over it jumps to the first row of a month and gives a light
 * clock tick each time the month changes, like the system gallery.
 */
class GalleryMonthRail extends View {
    interface Listener {
        void onMonth(int index);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pill = new RectF();
    private final ArrayList<String> months = new ArrayList<>();
    private final ArrayList<String> shortNames = new ArrayList<>();
    private int[] rows = new int[0];
    private int active = -1;
    private int touching = -1;
    private Listener listener;

    GalleryMonthRail(Context c) {
        super(c);
        label.setTypeface(GalleryStyle.SEMIBOLD);
        label.setTextSize(GalleryStyle.sp(c, 8.5f));
        label.setTextAlign(Paint.Align.CENTER);
        setContentDescription("Month scroll bar");
        setWillNotDraw(false);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setMonths(ArrayList<String> names, int[] rowIndexes, int activeIndex) {
        months.clear();
        shortNames.clear();
        if (names != null) {
            for (String name : names) {
                months.add(name);
                shortNames.add(shortName(name));
            }
        }
        rows = rowIndexes == null ? new int[0] : rowIndexes.clone();
        active = activeIndex;
        touching = -1;
        invalidate();
    }

    void setActive(int index) {
        if (active == index) return;
        active = index;
        invalidate();
    }

    /** "DEC 2026" -> "DEC"; kept in sync with the month list to avoid allocation while drawing. */
    private static String shortName(String name) {
        if (name == null) return "";
        String text = name.trim();
        int space = text.indexOf(' ');
        if (space > 0) text = text.substring(0, space);
        return text.length() > 3 ? text.substring(0, 3) : text;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = resolveSize(GalleryStyle.dp(getContext(), 46), widthSpec);
        setMeasuredDimension(w, MeasureSpec.getSize(heightSpec));
    }

    private float trackTop() {
        return GalleryStyle.dp(getContext(), 16);
    }

    private float trackBottom() {
        return Math.max(trackTop() + 1f, getHeight() - GalleryStyle.dp(getContext(), 16));
    }

    private float yFor(int index) {
        int n = months.size();
        if (n <= 0) return trackTop();
        if (n == 1) return (trackTop() + trackBottom()) / 2f;
        return trackTop() + (trackBottom() - trackTop()) * index / (float) (n - 1);
    }

    private int indexAt(float y) {
        int n = months.size();
        if (n <= 1) return n - 1;
        float t = (y - trackTop()) / Math.max(1f, trackBottom() - trackTop());
        return Math.max(0, Math.min(n - 1, Math.round(t * (n - 1))));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int n = months.size();
        if (n == 0) return;
        Context c = getContext();
        float w = getWidth();
        float trackX = w - GalleryStyle.dp(c, 6);
        float top = trackTop();
        float bottom = trackBottom();
        float textRight = trackX - GalleryStyle.dp(c, 9);

        // Minimal rail: a faint continuous track, short ticks and one yellow pill for the active
        // month. There is no scrim, so the rail adds no block of colour over the list.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(GalleryStyle.dp(c, 1f));
        paint.setColor(0x1FFFFFFF);
        canvas.drawLine(trackX, top, trackX, bottom, paint);

        int current = touching >= 0 && touching < n ? touching : active;
        float spacing = n > 1 ? (bottom - top) / (n - 1f) : Float.MAX_VALUE;
        boolean showLabels = spacing >= GalleryStyle.dp(c, 42f);
        float pillHeight = GalleryStyle.dp(c, 17);

        for (int i = 0; i < n; i++) {
            float y = yFor(i);
            boolean lit = i == current;

            // Ticks stay short; only the month under the finger gets the full accent length.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(GalleryStyle.dp(c, lit ? 1.6f : 1f));
            paint.setColor(lit ? GalleryStyle.YELLOW : 0x40FFFFFF);
            canvas.drawLine(trackX - GalleryStyle.dp(c, lit ? 7f : 3f), y, trackX, y, paint);

            if (!lit && !showLabels) continue;
            String text = i < shortNames.size() ? shortNames.get(i) : "";
            if (text.isEmpty()) continue;

            if (lit) {
                float textWidth = label.measureText(text);
                float pillRight = textRight + GalleryStyle.dp(c, 4);
                float pillLeft = pillRight - Math.max(GalleryStyle.dp(c, 22),
                        textWidth + GalleryStyle.dp(c, 10));
                pill.set(Math.max(GalleryStyle.dp(c, 1), pillLeft), y - pillHeight / 2f,
                        pillRight, y + pillHeight / 2f);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(GalleryStyle.YELLOW);
                canvas.drawRoundRect(pill, pillHeight / 2f, pillHeight / 2f, paint);
                label.setColor(GalleryStyle.BG);
                label.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(text, pill.centerX(),
                        pill.centerY() - (label.ascent() + label.descent()) / 2f, label);
            } else {
                label.setColor(0x73FFFFFF);
                label.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(text, textRight,
                        y - (label.ascent() + label.descent()) / 2f, label);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE: {
                int index = indexAt(ev.getY());
                if (index >= 0 && index != touching) {
                    touching = index;
                    active = index;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    if (listener != null && index < rows.length) listener.onMonth(index);
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                touching = -1;
                invalidate();
                return true;
            default:
                return super.onTouchEvent(ev);
        }
    }
}
