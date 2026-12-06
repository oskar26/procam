package dev.procam.proto;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Log;
import android.util.LruCache;
import android.util.Size;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.TouchDelegate;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * In-app gallery for the recordings in {@code DCIM/ProCam} (and older VidUltra locations).
 *
 * <p>Discovery runs off the UI thread over every external MediaStore volume and includes only
 * finished, readable, non-trashed files. Thumbnails are decoded off the UI thread into a small
 * LRU cache. The player is an immersive, auto-hiding GL surface with pinch/double-tap zoom;
 * the Apple Log LUT continues to be applied inside the same GL renderer. All icons and
 * surfaces are drawn in the same visual language as the camera UI.</p>
 */
public class GalleryActivity extends Activity {
    private static final String TAG = "PROCAM";
    private static final int REQ_MEDIA_PERMISSION = 3101;
    private static final int REQ_DELETE = 3102;

    private static final int VIEW_GRID = 0;
    private static final int VIEW_LIST = 1;
    private static final int SORT_NEWEST = 0;
    private static final int SORT_OLDEST = 1;
    private static final int SORT_LARGEST = 2;
    private static final int MAX_READABILITY_PROBES = 120;
    private static final int PREPARE_TIMEOUT_MS = 15000;
    private static final int CONTROLS_TIMEOUT_MS = 3000;
    private static final float MIN_PREVIEW_ZOOM = 1f;
    private static final float MAX_PREVIEW_ZOOM = 5f;
    private static final float DOUBLE_TAP_PREVIEW_ZOOM = 2.5f;

    private static final String STATE_VIEW = "gallery.view";
    private static final String STATE_SORT = "gallery.sort";
    private static final String STATE_PLAYER_URI = "gallery.player.uri";
    private static final String STATE_PLAYER_POSITION = "gallery.player.position";
    private static final String STATE_PLAYER_PLAY = "gallery.player.play";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService thumbPool = Executors.newFixedThreadPool(3);
    private final ExecutorService queryPool = Executors.newSingleThreadExecutor();
    private final ArrayList<VideoItem> videos = new ArrayList<>();
    private final ArrayList<VideoItem> shown = new ArrayList<>();
    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("d MMM yyyy", Locale.ENGLISH);
    private final SimpleDateFormat timeFormat =
            new SimpleDateFormat("HH:mm:ss", Locale.ENGLISH);

    private final LruCache<String, Bitmap> thumbCache = new LruCache<String, Bitmap>(cacheSizeKb()) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };
    private final HashMap<String, ArrayList<GalleryThumbTarget>> pendingThumbs = new HashMap<>();
    private final ArrayList<GalleryRow> rows = new ArrayList<>();
    private final ArrayList<String> monthNames = new ArrayList<>();
    private final ArrayList<Integer> monthRows = new ArrayList<>();

    private FrameLayout root;
    private LinearLayout galleryPage;
    private LinearLayout header;
    private LinearLayout headerRow;
    private LinearLayout sortRow;
    private LinearLayout permissionBanner;
    private ListView list;
    private GalleryAdapter adapter;
    private GalleryIconButton modeButton;
    private GalleryChip sortChip;
    private GalleryMonthRail monthRail;
    private TextView countLabel;
    private View loading;
    private ScrollView emptyPanel;
    private LinearLayout emptyBox;
    private GalleryEmptyArt emptyArt;
    private TextView emptyTitle;
    private TextView emptyHint;
    private TextView emptySecondary;
    private GalleryActionButton emptyAction;
    private GalleryIconButton refreshButton;

    private int insetLeft, insetTop, insetRight, insetBottom;
    private int gestureBottom;
    private int loadGeneration;
    private int viewMode = VIEW_GRID;
    private int sortMode = SORT_NEWEST;
    private boolean destroyed;
    private boolean playerOpen;
    private boolean observing;
    private boolean resumed;
    private boolean loadingVisible;
    private boolean lastLoadDone;
    private boolean lastQueryFailed;
    private boolean reloadPending;
    private String highlightedKey;

    private String restoreUri;
    private int restorePosition;
    private boolean restorePlay;
    private boolean restorePending;

    // player
    private FrameLayout playerRoot;
    private FrameLayout playerStage;
    private View playerTap;
    private FrameLayout playerControls;
    private LinearLayout playerTopBar;
    private LinearLayout playerBottomBar;
    private TextView playerTitle;
    private TextView playerCurrent;
    private TextView playerTotal;
    private GallerySeekBar playerSeek;
    private GalleryPlayButton playerPlay;
    private GalleryPlayButton playerFlash;
    private GallerySpinner playerBusy;
    private LutVideoView videoView;
    private FrameLayout playerError;
    private View playerErrorCard;
    private GestureDetector playerGestures;
    private ScaleGestureDetector playerScaleGestures;
    private ValueAnimator previewZoomAnimator;
    private float previewZoom = 1f;
    private float previewPanX;
    private float previewPanY;
    private float previewBaseW = 1f;
    private float previewBaseH = 1f;
    private float lastPinchFocusX;
    private float lastPinchFocusY;
    private boolean pinchFocusValid;
    private boolean immersiveActive;
    private int savedSystemBarsBehavior;
    private int savedSystemBarsAppearance;
    private VideoItem currentItem;
    private boolean controlsVisible = true;
    private boolean scrubbing;
    private boolean playIntent;
    private boolean playerPrepared;
    private int initialSeekMs;

    // overlay (long-press sheet / delete confirmation)
    private FrameLayout sheetRoot;
    private View sheetCard;
    private boolean sheetIsBottom;

    private final ArrayList<Uri> observedUris = new ArrayList<>();

    private final ContentObserver mediaObserver = new ContentObserver(ui) {
        @Override
        public void onChange(boolean selfChange) {
            onChange(selfChange, null);
        }

        @Override
        public void onChange(boolean selfChange, Uri uri) {
            ui.removeCallbacks(refreshFromStore);
            ui.postDelayed(refreshFromStore, 650);
        }
    };

    private final Runnable refreshFromStore = () -> {
        if (destroyed) return;
        if (playerOpen || sheetRoot != null) {
            reloadPending = true;
            return;
        }
        loadVideos(false);
    };

    private final Runnable hideControls = () -> {
        if (playerOpen && videoView != null && videoView.isPlaying() && !scrubbing
                && !isPreviewZoomed()) {
            setControlsVisible(false);
        }
    };

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!playerOpen || videoView == null) return;
            if (!scrubbing) {
                int position = Math.max(0, videoView.getCurrentPosition());
                if (playerSeek != null) playerSeek.setProgress(position);
                if (playerCurrent != null) playerCurrent.setText(durationLabel(position));
            }
            if (playerPlay != null) playerPlay.setPlaying(videoView.isPlaying());
            if (videoView.isPlaying()) ui.postDelayed(this, 350);
        }
    };

    private final Runnable flashHide = () -> {
        if (playerFlash == null) return;
        playerFlash.animate().cancel();
        playerFlash.animate().alpha(0f).setDuration(220).withEndAction(() -> {
            if (playerFlash != null) playerFlash.setVisibility(View.INVISIBLE);
        }).start();
    };

    private final Runnable prepareTimeout = () -> {
        if (playerOpen) showPlayerError();
    };

    // ------------------------------------------------------------------ model

    private static final class VideoItem {
        final String volume;
        final long id;
        final Uri uri;
        final String name;
        final String mime;
        final long durationMs;
        final long epochMs;
        final long sizeBytes;
        final String relativePath;
        final String cacheKey;

        VideoItem(String volume, long id, Uri uri, String name, String mime,
                  long durationMs, long epochMs, long sizeBytes, String relativePath) {
            this.volume = volume;
            this.id = id;
            this.uri = uri;
            this.name = name == null ? "" : name;
            this.mime = mime == null ? "" : mime;
            this.durationMs = durationMs;
            this.epochMs = epochMs;
            this.sizeBytes = sizeBytes;
            this.relativePath = relativePath == null ? "" : relativePath;
            this.cacheKey = volume + ":" + id;
        }
    }

    /** One row in the flattened gallery: a day header, a row of grid cells, or a list item. */
    private static final class GalleryRow {
        static final int HEADER = 0;
        static final int GRID = 1;
        static final int ITEM = 2;

        final int type;
        final long dayKey;
        final String dayLabel;
        final int dayCount;
        final ArrayList<VideoItem> items;
        final VideoItem item;

        GalleryRow(int type, long dayKey, String dayLabel, int dayCount,
                   ArrayList<VideoItem> items, VideoItem item) {
            this.type = type;
            this.dayKey = dayKey;
            this.dayLabel = dayLabel;
            this.dayCount = dayCount;
            this.items = items;
            this.item = item;
        }
    }

    private static final class QueryResult {
        final ArrayList<VideoItem> items = new ArrayList<>();
        boolean failed;
        boolean permissionDenied;
        int probes;
        int unreadable;
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppContextHolder.init(this);
        if (savedInstanceState != null) {
            viewMode = savedInstanceState.getInt(STATE_VIEW, VIEW_GRID);
            sortMode = savedInstanceState.getInt(STATE_SORT, SORT_NEWEST);
            String uri = savedInstanceState.getString(STATE_PLAYER_URI);
            if (!TextUtils.isEmpty(uri)) {
                restoreUri = uri;
                restorePosition = savedInstanceState.getInt(STATE_PLAYER_POSITION, 0);
                restorePlay = savedInstanceState.getBoolean(STATE_PLAYER_PLAY, true);
                restorePending = true;
            }
        }
        configureWindow();
        buildGallery();
        setContentView(root);
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.setSystemBarsAppearance(0,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            Insets cut = insets.getInsets(WindowInsets.Type.displayCutout());
            insetLeft = Math.max(bars.left, cut.left);
            insetTop = Math.max(bars.top, cut.top);
            insetRight = Math.max(bars.right, cut.right);
            insetBottom = Math.max(bars.bottom, cut.bottom);
            gestureBottom = insets.getInsets(WindowInsets.Type.systemGestures()).bottom;
            applyInsets();
            return insets;
        });
        applyInsets();
        root.requestApplyInsets();
    }

    private void configureWindow() {
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(GalleryStyle.BG));
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(GalleryStyle.BG);
        window.setStatusBarContrastEnforced(false);
        window.setNavigationBarContrastEnforced(false);
        window.setDecorFitsSystemWindows(false);
        WindowManager.LayoutParams lp = window.getAttributes();
        lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        window.setAttributes(lp);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        startObserving();
        if (!playerOpen) {
            loadVideos(videos.isEmpty());
        } else {
            enterPlayerFullscreen();
            if (!playerPrepared && playerError == null) {
                ui.removeCallbacks(prepareTimeout);
                ui.postDelayed(prepareTimeout, PREPARE_TIMEOUT_MS);
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        ui.removeCallbacks(refreshFromStore);
        ui.removeCallbacks(prepareTimeout);
        stopObserving();
        if (playerOpen) {
            if (videoView != null && videoView.isPlaying()) {
                try {
                    videoView.pause();
                } catch (Exception ignored) {
                }
            }
            playIntent = false;
            if (playerPlay != null) playerPlay.setPlaying(false);
            stopTicker();
            updateKeepScreenOn();
            updateProgressNow();
            setControlsVisible(true);
        }
        exitPlayerFullscreen();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // Immersive sticky is implicit: reclaim the bars whenever the player regains focus.
        if (hasFocus && playerOpen) enterPlayerFullscreen();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyColumns();
        updateEmptyLayout();
        if (root != null) {
            applyInsets();
            root.requestApplyInsets();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_VIEW, viewMode);
        outState.putInt(STATE_SORT, sortMode);
        if (playerOpen && currentItem != null) {
            outState.putString(STATE_PLAYER_URI, currentItem.uri.toString());
            int position = videoView != null ? videoView.getCurrentPosition() : initialSeekMs;
            outState.putInt(STATE_PLAYER_POSITION, Math.max(0, position));
            outState.putBoolean(STATE_PLAYER_PLAY, playIntent);
        }
    }

    @Override
    public void onBackPressed() {
        if (sheetRoot != null) {
            dismissSheet(true, null);
            return;
        }
        if (playerOpen) {
            closePlayer();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        cancelPreviewZoomAnimation();
        exitPlayerFullscreen();
        ui.removeCallbacksAndMessages(null);
        stopObserving();
        thumbPool.shutdownNow();
        queryPool.shutdownNow();
        if (adapter != null) adapter.releaseAll();
        freeThumbCache();
        pendingThumbs.clear();
        if (videoView != null) {
            try {
                videoView.stopPlayback();
            } catch (Exception ignored) {
            }
            videoView = null;
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        sheetRoot = null;
        sheetCard = null;
        playerRoot = null;
        playerControls = null;
        playerTopBar = null;
        playerBottomBar = null;
        playerTitle = null;
        playerCurrent = null;
        playerTotal = null;
        playerSeek = null;
        playerPlay = null;
        playerFlash = null;
        playerBusy = null;
        playerStage = null;
        playerTap = null;
        playerError = null;
        playerErrorCard = null;
        super.onDestroy();
    }

    // ------------------------------------------------------------------ gallery UI

    private void buildGallery() {
        root = new FrameLayout(this);
        root.setBackgroundColor(GalleryStyle.BG);

        galleryPage = new LinearLayout(this);
        galleryPage.setOrientation(LinearLayout.VERTICAL);
        galleryPage.setBackgroundColor(GalleryStyle.BG);
        root.addView(galleryPage, match());

        header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        galleryPage.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(headerRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        GalleryIconButton back = new GalleryIconButton(this, GalleryIcons.CHEVRON_LEFT,
                GalleryStyle.CARD, GalleryStyle.WHITE);
        back.setContentDescription("Back");
        back.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            finish();
        });
        headerRow.addView(back, new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 48), GalleryStyle.dp(this, 48)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titlesLp.setMarginStart(GalleryStyle.dp(this, 10));
        titlesLp.setMarginEnd(GalleryStyle.dp(this, 10));
        headerRow.addView(titles, titlesLp);

        TextView title = new TextView(this);
        title.setText("ProCam Gallery");
        title.setTextColor(GalleryStyle.WHITE);
        title.setTextSize(19f);
        title.setTypeface(GalleryStyle.SEMIBOLD);
        title.setLetterSpacing(-0.01f);
        title.setIncludeFontPadding(false);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        countLabel = new TextView(this);
        countLabel.setText("LOADING\u2026");
        countLabel.setTextColor(GalleryStyle.GREY);
        countLabel.setTextSize(10f);
        countLabel.setTypeface(GalleryStyle.SEMIBOLD);
        countLabel.setLetterSpacing(0.12f);
        countLabel.setIncludeFontPadding(false);
        countLabel.setSingleLine(true);
        countLabel.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        countLp.topMargin = GalleryStyle.dp(this, 4);
        titles.addView(countLabel, countLp);

        refreshButton = new GalleryIconButton(this, GalleryIcons.REFRESH,
                GalleryStyle.CARD, GalleryStyle.WHITE);
        refreshButton.setContentDescription("Refresh");
        refreshButton.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            refreshClicked();
        });

        modeButton = new GalleryIconButton(this, GalleryIcons.LIST,
                GalleryStyle.CARD, GalleryStyle.WHITE);
        modeButton.setContentDescription("Switch to list view");
        modeButton.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            selectView(viewMode == VIEW_GRID ? VIEW_LIST : VIEW_GRID);
        });
        LinearLayout.LayoutParams modeLp = new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 44), GalleryStyle.dp(this, 44));
        modeLp.setMarginEnd(GalleryStyle.dp(this, 8));
        headerRow.addView(modeButton, modeLp);
        headerRow.addView(refreshButton, new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 48), GalleryStyle.dp(this, 48)));

        sortRow = new LinearLayout(this);
        sortRow.setOrientation(LinearLayout.HORIZONTAL);
        sortRow.setGravity(Gravity.CENTER_VERTICAL);
        sortChip = new GalleryChip(this, "NEWEST");
        compactChip(sortChip);
        sortChip.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showSortMenu();
        });
        LinearLayout.LayoutParams sortLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, GalleryStyle.dp(this, 38));
        sortRow.addView(sortChip, sortLp);
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipsLp.topMargin = GalleryStyle.dp(this, 14);
        chipsLp.setMarginStart(GalleryStyle.dp(this, 12));
        header.addView(sortRow, chipsLp);
        updateModeChips();

        permissionBanner = buildPermissionBanner();
        LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, GalleryStyle.dp(this, 40));
        bannerLp.topMargin = GalleryStyle.dp(this, 10);
        header.addView(permissionBanner, bannerLp);
        permissionBanner.setVisibility(View.GONE);

        FrameLayout content = new FrameLayout(this);
        LinearLayout.LayoutParams contentLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        galleryPage.addView(content, contentLp);

        list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setScrollingCacheEnabled(false);
        adapter = new GalleryAdapter();
        list.setAdapter(adapter);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int state) {
            }

            @Override
            public void onScroll(AbsListView view, int first, int visible, int total) {
                updateRailActive(first);
            }
        });
        content.addView(list, match());

        monthRail = new GalleryMonthRail(this);
        monthRail.setListener(index -> {
            if (index >= 0 && index < monthRows.size() && list != null) {
                list.setSelectionFromTop(monthRows.get(index), GalleryStyle.dp(this, 6));
            }
        });
        FrameLayout.LayoutParams railLp = new FrameLayout.LayoutParams(
                GalleryStyle.dp(this, 46), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        railLp.topMargin = GalleryStyle.dp(this, 8);
        railLp.bottomMargin = GalleryStyle.dp(this, 18);
        railLp.rightMargin = GalleryStyle.dp(this, 2);
        content.addView(monthRail, railLp);

        emptyPanel = buildEmptyPanel();
        content.addView(emptyPanel, match());
        emptyPanel.setVisibility(View.GONE);

        GallerySpinner spinner = new GallerySpinner(this);
        loading = spinner;
        content.addView(loading, new FrameLayout.LayoutParams(
                GalleryStyle.dp(this, 44), GalleryStyle.dp(this, 44), Gravity.CENTER));

        loadingVisible = true;
        updateContentVisibility();
    }

    private ScrollView buildEmptyPanel() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackgroundColor(GalleryStyle.BG);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(GalleryStyle.dp(this, 28), GalleryStyle.dp(this, 28),
                GalleryStyle.dp(this, 28), GalleryStyle.dp(this, 28));
        emptyBox = box;

        emptyArt = new GalleryEmptyArt(this);
        box.addView(emptyArt, new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 132), GalleryStyle.dp(this, 132)));

        emptyTitle = new TextView(this);
        emptyTitle.setTextColor(GalleryStyle.WHITE);
        emptyTitle.setTextSize(20f);
        emptyTitle.setTypeface(GalleryStyle.SEMIBOLD);
        emptyTitle.setIncludeFontPadding(false);
        emptyTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = GalleryStyle.dp(this, 18);
        box.addView(emptyTitle, titleLp);

        emptyHint = new TextView(this);
        emptyHint.setTextColor(GalleryStyle.GREY);
        emptyHint.setTextSize(13f);
        emptyHint.setTypeface(GalleryStyle.REGULAR);
        emptyHint.setGravity(Gravity.CENTER);
        emptyHint.setLineSpacing(0f, 1.25f);
        emptyHint.setMaxWidth(GalleryStyle.dp(this, 320));
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = GalleryStyle.dp(this, 8);
        box.addView(emptyHint, hintLp);

        emptyAction = new GalleryActionButton(this, "Refresh", GalleryIcons.REFRESH, false);
        emptyAction.setMinimumHeight(GalleryStyle.dp(this, 48));
        LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, GalleryStyle.dp(this, 48));
        actionLp.topMargin = GalleryStyle.dp(this, 22);
        box.addView(emptyAction, actionLp);
        emptyAction.setOnClickListener(v -> refreshClicked());

        emptySecondary = new TextView(this);
        emptySecondary.setTextColor(GalleryStyle.YELLOW);
        emptySecondary.setTextSize(12.5f);
        emptySecondary.setTypeface(GalleryStyle.SEMIBOLD);
        emptySecondary.setGravity(Gravity.CENTER);
        emptySecondary.setIncludeFontPadding(false);
        emptySecondary.setPadding(GalleryStyle.dp(this, 14), GalleryStyle.dp(this, 14),
                GalleryStyle.dp(this, 14), GalleryStyle.dp(this, 14));
        emptySecondary.setClickable(true);
        emptySecondary.setFocusable(true);
        LinearLayout.LayoutParams secondaryLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        secondaryLp.topMargin = GalleryStyle.dp(this, 4);
        box.addView(emptySecondary, secondaryLp);
        emptySecondary.setVisibility(View.GONE);

        scroll.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        updateEmptyLayout();
        return scroll;
    }

    /** Keeps the empty/permission state fully visible in short (landscape) windows. */
    private void updateEmptyLayout() {
        if (emptyBox == null || emptyArt == null) return;
        android.content.res.Configuration config = getResources().getConfiguration();
        boolean compact = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                && config.screenHeightDp < 520;
        int side = GalleryStyle.dp(this, 28);
        int vertical = GalleryStyle.dp(this, compact ? 8 : 28);
        emptyBox.setPadding(side, vertical, side, vertical);

        LinearLayout.LayoutParams artLp =
                (LinearLayout.LayoutParams) emptyArt.getLayoutParams();
        int art = GalleryStyle.dp(this, compact ? 64 : 132);
        artLp.width = art;
        artLp.height = art;
        emptyArt.setLayoutParams(artLp);

        LinearLayout.LayoutParams titleLp =
                (LinearLayout.LayoutParams) emptyTitle.getLayoutParams();
        titleLp.topMargin = GalleryStyle.dp(this, compact ? 8 : 18);
        emptyTitle.setLayoutParams(titleLp);
        emptyTitle.setTextSize(compact ? 19f : 20f);

        LinearLayout.LayoutParams hintLp =
                (LinearLayout.LayoutParams) emptyHint.getLayoutParams();
        hintLp.topMargin = GalleryStyle.dp(this, compact ? 3 : 8);
        emptyHint.setLayoutParams(hintLp);
        emptyHint.setTextSize(compact ? 12f : 13f);

        LinearLayout.LayoutParams actionLp =
                (LinearLayout.LayoutParams) emptyAction.getLayoutParams();
        actionLp.height = GalleryStyle.dp(this, compact ? 44 : 48);
        actionLp.topMargin = GalleryStyle.dp(this, compact ? 10 : 22);
        emptyAction.setLayoutParams(actionLp);

        emptySecondary.setPadding(GalleryStyle.dp(this, 14),
                GalleryStyle.dp(this, compact ? 6 : 14), GalleryStyle.dp(this, 14),
                GalleryStyle.dp(this, compact ? 6 : 14));
    }

    private void refreshClicked() {
        spinRefresh();
        loadVideos(shown.isEmpty());
    }

    /** Small row under the filters when only some videos (or none but app-owned) are visible. */
    private LinearLayout buildPermissionBanner() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(GalleryStyle.dp(this, 12), 0, GalleryStyle.dp(this, 14), 0);
        row.setBackground(GalleryStyle.pressable(this, GalleryStyle.CARD,
                GalleryStyle.CARD_2, 12f, GalleryStyle.BORDER, 1f));
        row.setClickable(true);
        row.setFocusable(true);

        GalleryIconView lock = new GalleryIconView(this, GalleryIcons.LOCK,
                0, GalleryStyle.YELLOW);
        lock.setIconScale(0.92f);
        LinearLayout.LayoutParams lockLp = new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 18), GalleryStyle.dp(this, 18));
        lockLp.setMarginEnd(GalleryStyle.dp(this, 8));
        row.addView(lock, lockLp);

        TextView status = new TextView(this);
        status.setText("LIMITED ACCESS");
        status.setTextColor(GalleryStyle.GREY);
        status.setTextSize(10f);
        status.setTypeface(GalleryStyle.SEMIBOLD);
        status.setLetterSpacing(0.1f);
        status.setIncludeFontPadding(false);
        status.setSingleLine(true);
        row.addView(status, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView action = new TextView(this);
        action.setText("SHOW ALL");
        action.setTextColor(GalleryStyle.YELLOW);
        action.setTextSize(10f);
        action.setTypeface(GalleryStyle.SEMIBOLD);
        action.setLetterSpacing(0.08f);
        action.setIncludeFontPadding(false);
        action.setSingleLine(true);
        row.addView(action, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        row.setContentDescription("Limited access. Show all videos");
        row.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            openAppSettings();
        });
        return row;
    }

    private void spinRefresh() {
        if (refreshButton == null) return;
        refreshButton.animate().cancel();
        refreshButton.setRotation(0f);
        refreshButton.animate().rotation(360f).setDuration(480).withEndAction(() -> {
            if (refreshButton != null) refreshButton.setRotation(0f);
        }).start();
    }

    private void selectView(int mode) {
        if (viewMode == mode) return;
        viewMode = mode;
        highlightedKey = null;
        rebuildRows();
        if (list != null) list.setSelection(0);
        updateModeChips();
        updateContentVisibility();
    }

    private void selectSort(int mode) {
        if (sortMode == mode) return;
        sortMode = mode;
        highlightedKey = null;
        rebuildRows();
        if (list != null) list.setSelection(0);
        updateModeChips();
        updateContentVisibility();
    }

    private void updateModeChips() {
        if (modeButton != null) {
            modeButton.setIcon(viewMode == VIEW_GRID ? GalleryIcons.LIST : GalleryIcons.GRID);
            modeButton.setContentDescription(viewMode == VIEW_GRID
                    ? "Switch to list view" : "Switch to grid view");
        }
        if (sortChip != null) {
            sortChip.setText(sortLabel(sortMode) + " \u25BE");
            sortChip.setActive(true);
            sortChip.setContentDescription("Sort recordings, currently " + sortLabel(sortMode));
        }
    }

    private String sortLabel(int mode) {
        if (mode == SORT_OLDEST) return "OLDEST";
        if (mode == SORT_LARGEST) return "LARGEST";
        return "NEWEST";
    }

    /** Apple-style compact menu instead of three permanent sort chips. */
    private void showSortMenu() {
        if (sortChip == null) return;
        PopupWindow popup = new PopupWindow(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(GalleryStyle.dp(this, 6), GalleryStyle.dp(this, 6),
                GalleryStyle.dp(this, 6), GalleryStyle.dp(this, 6));
        panel.setBackground(GalleryStyle.rounded(this, GalleryStyle.CARD_2, 16f,
                GalleryStyle.BORDER, 1f));
        panel.setElevation(GalleryStyle.dp(this, 20));

        int[] values = {SORT_NEWEST, SORT_OLDEST, SORT_LARGEST};
        for (int value : values) {
            boolean active = value == sortMode;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(GalleryStyle.dp(this, 14), 0, GalleryStyle.dp(this, 12), 0);
            row.setBackground(GalleryStyle.pressable(this,
                    active ? GalleryStyle.mix(GalleryStyle.YELLOW, GalleryStyle.CARD_2, 0.22f)
                            : Color.TRANSPARENT,
                    GalleryStyle.CARD_3, 10f, 0, 0f));
            TextView label = new TextView(this);
            label.setText(sortLabel(value));
            label.setTextColor(GalleryStyle.WHITE);
            label.setTextSize(12f);
            label.setTypeface(GalleryStyle.SEMIBOLD);
            label.setLetterSpacing(0.06f);
            label.setIncludeFontPadding(false);
            row.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView check = new TextView(this);
            check.setText(active ? "\u2713" : "");
            check.setTextColor(GalleryStyle.YELLOW);
            check.setTextSize(13f);
            row.addView(check);
            row.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                popup.dismiss();
                selectSort(value);
            });
            panel.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, GalleryStyle.dp(this, 44)));
        }

        popup.setContentView(panel);
        popup.setWidth(GalleryStyle.dp(this, 176));
        popup.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        popup.setFocusable(true);
        popup.setOutsideTouchable(true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setElevation(GalleryStyle.dp(this, 16));
        popup.showAsDropDown(sortChip, 0, GalleryStyle.dp(this, 6));
    }

    private void compactChip(GalleryChip chip) {
        chip.setTextSize(10.5f);
        chip.setPadding(GalleryStyle.dp(this, 12), 0,
                GalleryStyle.dp(this, 12), 0);
    }

    /** Sort the recordings and flatten them into day headers plus grid or list rows. */
    private void rebuildRows() {
        shown.clear();
        shown.addAll(videos);
        if (sortMode == SORT_OLDEST) {
            shown.sort((a, b) -> Long.compare(a.epochMs, b.epochMs));
        } else if (sortMode == SORT_LARGEST) {
            shown.sort((a, b) -> Long.compare(b.sizeBytes, a.sizeBytes));
        } else {
            shown.sort((a, b) -> Long.compare(b.epochMs, a.epochMs));
        }

        rows.clear();
        monthNames.clear();
        monthRows.clear();
        if (shown.isEmpty()) {
            if (adapter != null) adapter.notifyDataSetChanged();
            return;
        }

        SimpleDateFormat monthFormat = new SimpleDateFormat("MMM yyyy", Locale.ENGLISH);

        // Size sorted ranking ignores dates entirely: no day headers and no month rail.
        if (sortMode == SORT_LARGEST) {
            if (viewMode == VIEW_LIST) {
                for (VideoItem item : shown) {
                    rows.add(new GalleryRow(GalleryRow.ITEM, 0, "", 0, null, item));
                }
            } else {
                int columns = desiredColumns();
                for (int i = 0; i < shown.size(); i += columns) {
                    ArrayList<VideoItem> chunk = new ArrayList<>();
                    for (int j = i; j < Math.min(i + columns, shown.size()); j++) {
                        chunk.add(shown.get(j));
                    }
                    rows.add(new GalleryRow(GalleryRow.GRID, 0, "", 0, chunk, null));
                }
            }
            if (monthRail != null) monthRail.setMonths(new ArrayList<>(), new int[0], -1);
            if (adapter != null) adapter.notifyDataSetChanged();
            return;
        }

        Calendar day = Calendar.getInstance();
        Calendar today = Calendar.getInstance();
        today.set(Calendar.HOUR_OF_DAY, 0);
        today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0);
        today.set(Calendar.MILLISECOND, 0);
        Calendar yesterday = (Calendar) today.clone();
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        SimpleDateFormat fullFormat = new SimpleDateFormat("EEEE, d MMM yyyy", Locale.ENGLISH);

        int index = 0;
        while (index < shown.size()) {
            long epoch = shown.get(index).epochMs;
            day.setTimeInMillis(epoch > 0 ? epoch : System.currentTimeMillis());
            day.set(Calendar.HOUR_OF_DAY, 0);
            day.set(Calendar.MINUTE, 0);
            day.set(Calendar.SECOND, 0);
            day.set(Calendar.MILLISECOND, 0);
            long dayKey = day.getTimeInMillis();
            int end = index;
            while (end < shown.size()) {
                Calendar other = Calendar.getInstance();
                other.setTimeInMillis(shown.get(end).epochMs > 0
                        ? shown.get(end).epochMs : System.currentTimeMillis());
                if (other.get(Calendar.YEAR) != day.get(Calendar.YEAR)
                        || other.get(Calendar.DAY_OF_YEAR) != day.get(Calendar.DAY_OF_YEAR)) {
                    break;
                }
                end++;
            }
            String label;
            if (dayKey == today.getTimeInMillis()) {
                label = "Today";
            } else if (dayKey == yesterday.getTimeInMillis()) {
                label = "Yesterday";
            } else {
                label = fullFormat.format(day.getTime());
            }
            String month = monthFormat.format(day.getTime()).toUpperCase(Locale.ENGLISH);
            if (monthNames.isEmpty() || !month.equals(monthNames.get(monthNames.size() - 1))) {
                monthNames.add(month);
                monthRows.add(rows.size());
            }
            int dayCount = end - index;
            rows.add(new GalleryRow(GalleryRow.HEADER, dayKey, label, dayCount, null, null));
            if (viewMode == VIEW_LIST) {
                for (int i = index; i < end; i++) {
                    rows.add(new GalleryRow(GalleryRow.ITEM, dayKey, label, dayCount,
                            null, shown.get(i)));
                }
            } else {
                int columns = desiredColumns();
                for (int i = index; i < end; i += columns) {
                    ArrayList<VideoItem> chunk = new ArrayList<>();
                    for (int j = i; j < Math.min(i + columns, end); j++) {
                        chunk.add(shown.get(j));
                    }
                    rows.add(new GalleryRow(GalleryRow.GRID, dayKey, label, dayCount,
                            chunk, null));
                }
            }
            index = end;
        }

        if (monthRail != null) {
            int[] indexes = new int[monthRows.size()];
            for (int i = 0; i < indexes.length; i++) indexes[i] = monthRows.get(i);
            monthRail.setMonths(new ArrayList<>(monthNames), indexes, 0);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void updateRailActive(int firstVisible) {
        if (monthRail == null || monthRows.isEmpty()) return;
        int active = 0;
        for (int i = 0; i < monthRows.size(); i++) {
            if (monthRows.get(i) <= firstVisible) active = i;
            else break;
        }
        monthRail.setActive(active);
    }

    private void updateContentVisibility() {
        if (list == null) return;
        boolean spinner = loadingVisible && shown.isEmpty();
        if (loading != null) loading.setVisibility(spinner ? View.VISIBLE : View.GONE);
        if (spinner) {
            list.setVisibility(View.INVISIBLE);
            emptyPanel.setVisibility(View.GONE);
        } else if (shown.isEmpty()) {
            list.setVisibility(View.INVISIBLE);
            emptyPanel.setVisibility(View.VISIBLE);
            configureStatePanel();
        } else {
            list.setVisibility(View.VISIBLE);
            emptyPanel.setVisibility(View.GONE);
        }
        if (monthRail != null) {
            boolean sizeRank = sortMode == SORT_LARGEST;
            monthRail.setVisibility(shown.isEmpty() || sizeRank ? View.GONE : View.VISIBLE);
        }
        if (permissionBanner != null) {
            boolean showBanner = lastLoadDone && !hasFullMediaAccess() && !videos.isEmpty();
            permissionBanner.setVisibility(showBanner ? View.VISIBLE : View.GONE);
        }
        updateCount();
    }

    private void updateCount() {
        if (countLabel == null) return;
        if (!lastLoadDone || (loadingVisible && shown.isEmpty())) {
            countLabel.setText("LOADING\u2026");
            return;
        }
        if (videos.isEmpty() && !hasFullMediaAccess()) {
            countLabel.setText(hasPartialMediaAccess() ? "LIMITED ACCESS" : "ACCESS NEEDED");
            return;
        }
        if (videos.isEmpty() && lastQueryFailed) {
            countLabel.setText("COULDN'T LOAD");
            return;
        }
        int n = shown.size();
        countLabel.setText(n + (n == 1 ? " RECORDING" : " RECORDINGS"));
    }

    private void configureStatePanel() {
        if (!lastLoadDone || emptyTitle == null) return;

        if (videos.isEmpty() && !hasFullMediaAccess()) {
            emptyArt.setMode(GalleryEmptyArt.LOCK);
            emptyTitle.setText("Video access needed");
            if (hasPartialMediaAccess()) {
                emptyHint.setText("You've allowed some videos. Choose all to see every recording.");
                emptyAction.setLabel("Choose videos");
            } else {
                emptyHint.setText("Allow access to show clips from earlier versions. Your own recordings are always visible.");
                emptyAction.setLabel("Allow access");
            }
            emptyAction.setIcon(GalleryIcons.LOCK);
            emptyAction.setPrimary(true);
            emptyAction.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                requestMediaAccess();
            });
            emptySecondary.setText("Open app settings");
            emptySecondary.setVisibility(View.VISIBLE);
            emptySecondary.setOnClickListener(v -> openAppSettings());
            return;
        }

        if (videos.isEmpty() && lastQueryFailed) {
            emptyArt.setMode(GalleryEmptyArt.FILM);
            emptyTitle.setText("Couldn't load recordings");
            emptyHint.setText("Your videos are still on this device. Try again.");
            emptyAction.setLabel("Try again");
            emptyAction.setIcon(GalleryIcons.REFRESH);
            emptyAction.setPrimary(false);
            emptyAction.setOnClickListener(v -> refreshClicked());
            emptySecondary.setVisibility(View.GONE);
            emptySecondary.setOnClickListener(null);
            return;
        }

        if (videos.isEmpty()) {
            emptyArt.setMode(GalleryEmptyArt.FILM);
            emptyTitle.setText("No recordings yet");
            emptyHint.setText("Record a clip with ProCam and it will appear here.");
            emptyAction.setLabel("Refresh");
            emptyAction.setIcon(GalleryIcons.REFRESH);
            emptyAction.setPrimary(false);
            emptyAction.setOnClickListener(v -> refreshClicked());
            emptySecondary.setVisibility(View.GONE);
            emptySecondary.setOnClickListener(null);
            return;
        }

        emptyArt.setMode(GalleryEmptyArt.FILM);
        emptyTitle.setText("No recordings");
        emptyHint.setText("Record a clip with ProCam and it will appear here.");
        emptyAction.setLabel("Refresh");
        emptyAction.setIcon(GalleryIcons.REFRESH);
        emptyAction.setPrimary(false);
        emptyAction.setOnClickListener(v -> refreshClicked());
        emptySecondary.setVisibility(View.GONE);
        emptySecondary.setOnClickListener(null);
    }

    private int desiredColumns() {
        int widthDp = getResources().getConfiguration().screenWidthDp;
        return widthDp >= 600 ? 3 : 2;
    }

    private void applyColumns() {
        // The flattened rows depend on the column count; rebuild them on a size change.
        if (list == null || rows.isEmpty()) return;
        int first = list.getFirstVisiblePosition();
        rebuildRows();
        list.setSelection(first);
    }

    private void applyInsets() {
        if (header != null) {
            header.setPadding(GalleryStyle.dp(this, 12) + insetLeft,
                    GalleryStyle.dp(this, 10) + insetTop,
                    GalleryStyle.dp(this, 12) + insetRight,
                    GalleryStyle.dp(this, 12));
        }
        if (list != null) {
            list.setPadding(GalleryStyle.dp(this, 14) + insetLeft,
                    GalleryStyle.dp(this, 2),
                    GalleryStyle.dp(this, 42) + insetRight,
                    GalleryStyle.dp(this, 20) + insetBottom);
        }
        if (monthRail != null) {
            FrameLayout.LayoutParams railLp =
                    (FrameLayout.LayoutParams) monthRail.getLayoutParams();
            railLp.rightMargin = GalleryStyle.dp(this, 2) + insetRight;
            monthRail.setLayoutParams(railLp);
        }
        if (emptyPanel != null) {
            emptyPanel.setPadding(insetLeft, 0, insetRight, insetBottom);
        }
        if (playerTopBar != null) {
            playerTopBar.setPadding(GalleryStyle.dp(this, 8) + insetLeft,
                    GalleryStyle.dp(this, 8) + insetTop,
                    GalleryStyle.dp(this, 12) + insetRight,
                    GalleryStyle.dp(this, 16));
        }
        if (playerBottomBar != null) {
            // While immersive the system-bar inset is zero, so keep the controls clear of the
            // gesture area with the system-gesture inset instead.
            playerBottomBar.setPadding(GalleryStyle.dp(this, 16) + insetLeft,
                    GalleryStyle.dp(this, 12),
                    GalleryStyle.dp(this, 16) + insetRight,
                    GalleryStyle.dp(this, 12) + Math.max(insetBottom, gestureBottom));
        }
        if (sheetCard != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sheetCard.getLayoutParams();
            if (lp != null) {
                lp.width = sheetWidth(sheetIsBottom);
                if (lp.height > 0) {
                    // Keep the fixed-height sheet proportional to the current window. Do not
                    // subtract the top inset here: the card is anchored above the bottom inset
                    // and the extra height is what keeps the last metadata rows visible.
                    int free = getResources().getDisplayMetrics().heightPixels;
                    lp.height = Math.max(GalleryStyle.dp(this, 260),
                            Math.round(free * 0.82f));
                }
                if (sheetIsBottom) lp.bottomMargin = GalleryStyle.dp(this, 12) + insetBottom;
                sheetCard.setLayoutParams(lp);
            }
        }
        if (playerErrorCard != null) {
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) playerErrorCard.getLayoutParams();
            if (lp != null) {
                lp.width = errorCardWidth();
                playerErrorCard.setLayoutParams(lp);
            }
        }
    }

    private int rootWidth() {
        if (root != null && root.getWidth() > 0) return root.getWidth();
        return getResources().getDisplayMetrics().widthPixels;
    }

    private int sheetWidth(boolean menu) {
        int max = GalleryStyle.dp(this, menu ? 460 : 380);
        return Math.max(GalleryStyle.dp(this, 220), Math.min(rootWidth() - GalleryStyle.dp(this, 24), max));
    }

    private int errorCardWidth() {
        return Math.max(GalleryStyle.dp(this, 220),
                Math.min(rootWidth() - GalleryStyle.dp(this, 48), GalleryStyle.dp(this, 360)));
    }

    // ------------------------------------------------------------------ media discovery

    private boolean hasFullMediaAccess() {
        return checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasPartialMediaAccess() {
        return Build.VERSION.SDK_INT >= 34
                && checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMediaAccess() {
        if (isFinishing() || isDestroyed()) return;
        String[] permissions = Build.VERSION.SDK_INT >= 34
                ? new String[]{Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}
                : new String[]{Manifest.permission.READ_MEDIA_VIDEO};
        try {
            requestPermissions(permissions, REQ_MEDIA_PERMISSION);
        } catch (Exception e) {
            Log.w(TAG, "gallery permission request: " + e);
        }
    }

    private void openAppSettings() {
        try {
            Intent intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null));
            startActivity(intent);
        } catch (Exception e) {
            toast("Couldn't open settings");
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == REQ_MEDIA_PERMISSION) loadVideos(videos.isEmpty());
    }

    private void startObserving() {
        if (observing) return;
        HashSet<Uri> uris = new HashSet<>();
        try {
            uris.add(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL));
            uris.add(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY));
            Set<String> volumes = MediaStore.getExternalVolumeNames(this);
            for (String volume : volumes) {
                try {
                    uris.add(MediaStore.Video.Media.getContentUri(volume));
                } catch (Exception ignored) {
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "gallery volume list: " + e);
        }
        for (Uri uri : uris) {
            try {
                getContentResolver().registerContentObserver(uri, true, mediaObserver);
                observedUris.add(uri);
            } catch (Exception e) {
                Log.w(TAG, "gallery observer: " + e);
            }
        }
        observing = !observedUris.isEmpty();
    }

    private void stopObserving() {
        for (Uri uri : observedUris) {
            try {
                getContentResolver().unregisterContentObserver(mediaObserver);
            } catch (Exception ignored) {
            }
        }
        observedUris.clear();
        observing = false;
    }

    /** Queries every external MediaStore volume for finished, readable ProCam recordings. */
    private QueryResult queryVideos() {
        QueryResult result = new QueryResult();
        Set<String> volumes = null;
        try {
            volumes = MediaStore.getExternalVolumeNames(this);
        } catch (Exception e) {
            Log.w(TAG, "gallery volumes: " + e);
        }
        if (volumes == null || volumes.isEmpty()) {
            volumes = Collections.singleton(MediaStore.VOLUME_EXTERNAL);
        }
        HashSet<String> seen = new HashSet<>();
        boolean primary = volumes.contains(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        for (String volume : volumes) {
            if (primary && MediaStore.VOLUME_EXTERNAL_PRIMARY.equals(volume)) continue;
            queryVolume(volume, result, seen);
        }
        // The aggregated "external" URI is what older builds and many OEM galleries use.
        // On some devices the per-volume "external_primary" URI hides media the app does not
        // own even with READ_MEDIA_VIDEO granted; the aggregated URI still returns everything.
        if (primary) queryVolume(MediaStore.VOLUME_EXTERNAL, result, seen);
        Log.i(TAG, "gallery: " + result.items.size() + " videos, " + result.unreadable
                + " unreadable, volumes=" + volumes);
        Collections.sort(result.items, (a, b) -> {
            int byDate = Long.compare(b.epochMs, a.epochMs);
            if (byDate != 0) return byDate;
            return b.name.compareToIgnoreCase(a.name);
        });
        return result;
    }

    private void queryVolume(String volume, QueryResult result, HashSet<String> seen) {
        Uri collection;
        try {
            collection = MediaStore.Video.Media.getContentUri(volume);
        } catch (Exception e) {
            result.failed = true;
            return;
        }
        try (Cursor raw = getContentResolver().query(collection,
                new String[]{MediaStore.Video.Media._ID}, null, null, null)) {
            Log.i(TAG, "gallery raw " + volume + " = " + (raw == null ? -1 : raw.getCount()));
        } catch (Exception e) {
            Log.w(TAG, "gallery raw " + volume + ": " + e);
        }
        logCount("proCamPath", collection,
                MediaStore.Video.Media.RELATIVE_PATH + " LIKE ?", new String[]{"%DCIM/ProCam%"});
        logCount("vidUltraPath", collection,
                MediaStore.Video.Media.RELATIVE_PATH + " LIKE ?", new String[]{"%VidUltra%"});
        logCount("vuName", collection,
                MediaStore.Video.Media.DISPLAY_NAME + " LIKE ?", new String[]{"VU_%"});
        logCount("owner", collection,
                MediaStore.Video.Media.OWNER_PACKAGE_NAME + " = ?", new String[]{getPackageName()});

        String[] projection = {
                MediaStore.Video.Media._ID,                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.DATE_MODIFIED,
                MediaStore.Video.Media.MIME_TYPE,
                MediaStore.Video.Media.RELATIVE_PATH,
                MediaStore.Video.Media.OWNER_PACKAGE_NAME,
                MediaStore.Video.Media.SIZE
        };
        String order = MediaStore.Video.Media.DATE_ADDED + " DESC, "
                + MediaStore.Video.Media.DATE_MODIFIED + " DESC, "
                + MediaStore.Video.Media._ID + " DESC";

        // Query every video and filter in Java. Some MediaProvider builds mis-evaluate an OR of
        // LIKE clauses plus owner/state predicates, returning only app-owned rows; a plain scan
        // of the cursor (a few hundred rows) is instant and always sees the whole library.
        Cursor cursor = null;
        Exception lastError = null;
        try {
            cursor = getContentResolver().query(collection, projection, null, null, order);
        } catch (Exception e) {
            lastError = e;
            if (e instanceof SecurityException) result.permissionDenied = true;
        }
        if (cursor == null) {
            result.failed = true;
            if (lastError != null) {
                Log.w(TAG, "gallery query " + volume + ": " + lastError);
            }
            return;
        }

        try {
            int idCol = cursor.getColumnIndex(MediaStore.Video.Media._ID);
            int nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME);
            int durationCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION);
            int addedCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED);
            int modifiedCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED);
            int mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE);
            int sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE);
            int relCol = cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH);
            int ownerCol = cursor.getColumnIndex(MediaStore.Video.Media.OWNER_PACKAGE_NAME);
            while (cursor.moveToNext()) {
                long id = idCol >= 0 && !cursor.isNull(idCol) ? cursor.getLong(idCol) : -1;
                if (id <= 0) continue;
                long size = sizeCol >= 0 && !cursor.isNull(sizeCol) ? cursor.getLong(sizeCol) : 0;
                if (size <= 0) continue;

                String name = nameCol >= 0 && !cursor.isNull(nameCol)
                        ? cursor.getString(nameCol) : "";
                String rel = relCol >= 0 && !cursor.isNull(relCol)
                        ? cursor.getString(relCol) : "";
                String owner = ownerCol >= 0 && !cursor.isNull(ownerCol)
                        ? cursor.getString(ownerCol) : "";
                boolean ours = getPackageName().equals(owner)
                        || rel.contains("DCIM/ProCam") || rel.contains("VidUltra")
                        || name.startsWith("VU_") || name.startsWith("VidUltra");
                if (!ours) continue;

                Uri uri = ContentUris.withAppendedId(collection, id);
                if (result.probes < MAX_READABILITY_PROBES) {
                    result.probes++;
                    // Never hide a recording just because a probe failed: some OEMs refuse the
                    // probe but still render thumbnails and hand playback to another app.
                    if (!isReadable(uri)) result.unreadable++;
                }

                long duration = durationCol >= 0 && !cursor.isNull(durationCol)                        ? cursor.getLong(durationCol) : 0;
                long added = addedCol >= 0 && !cursor.isNull(addedCol)
                        ? cursor.getLong(addedCol) : 0;
                long modified = modifiedCol >= 0 && !cursor.isNull(modifiedCol)
                        ? cursor.getLong(modifiedCol) : 0;
                // The aggregate EXTERNAL volume and a per-volume URI can return the same file with
                // different volume names/ids. Deduplicate by the file identity, not by the URI.
                String key = name + "|" + size + "|" + modified + "|" + rel;
                if (!seen.add(key)) continue;
                long epoch = added > 0 ? added * 1000L : (modified > 0 ? modified * 1000L : 0);
                String mime = mimeCol >= 0 && !cursor.isNull(mimeCol)
                        ? cursor.getString(mimeCol) : "video/mp4";
                if (TextUtils.isEmpty(mime)) mime = "video/mp4";
                result.items.add(new VideoItem(volume, id, uri, name, mime, duration, epoch,
                        size, rel));
            }
        } catch (Exception e) {
            result.failed = true;
            if (e instanceof SecurityException) result.permissionDenied = true;
            Log.w(TAG, "gallery read " + volume + ": " + e);
        } finally {
            try {
                cursor.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void logCount(String label, Uri collection, String selection, String[] args) {
        try (Cursor c = getContentResolver().query(collection,
                new String[]{MediaStore.Video.Media._ID}, selection, args, null)) {
            Log.i(TAG, "gallery count " + label + " = " + (c == null ? -1 : c.getCount()));
        } catch (Exception e) {
            Log.w(TAG, "gallery count " + label + ": " + e);
        }
    }

    private boolean isReadable(Uri uri) {
        try (AssetFileDescriptor afd = getContentResolver().openAssetFileDescriptor(uri, "r")) {
            return afd != null;
        } catch (SecurityException e) {
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private void loadVideos(boolean showSpinner) {
        if (destroyed) return;
        final int generation = ++loadGeneration;
        if (showSpinner && shown.isEmpty()) setLoading(true);
        try {
            queryPool.execute(() -> {
                if (destroyed || generation != loadGeneration) return;
                final QueryResult result = queryVideos();
                ui.post(() -> {
                    if (destroyed || generation != loadGeneration) return;
                    applyQueryResult(result);
                });
            });
        } catch (Exception e) {
            lastLoadDone = true;
            lastQueryFailed = true;
            setLoading(false);
            updateContentVisibility();
        }
    }

    private void setLoading(boolean show) {
        loadingVisible = show;
        updateContentVisibility();
    }

    private void applyQueryResult(QueryResult result) {
        lastLoadDone = true;
        lastQueryFailed = result.failed;

        int firstVisible = 0;
        int firstTop = 0;
        if (list != null) {
            firstVisible = list.getFirstVisiblePosition();
            View firstChild = list.getChildAt(0);
            if (firstChild != null) firstTop = firstChild.getTop();
        }

        boolean hadItems = !videos.isEmpty();
        if (result.failed && result.items.isEmpty() && hadItems) {
            // Keep showing the last good list instead of blanking it on a transient failure.
            setLoading(false);
            updateContentVisibility();
            return;
        }

        videos.clear();
        videos.addAll(result.items);
        setLoading(false);
        rebuildRows();
        if (list != null && firstVisible > 0 && !rows.isEmpty()) {
            list.setSelectionFromTop(Math.min(firstVisible, rows.size() - 1), firstTop);
        }
        updateContentVisibility();
        attemptRestorePlayer();
    }

    private void attemptRestorePlayer() {
        if (!restorePending || playerOpen || destroyed || !resumed) return;
        if (!lastLoadDone || lastQueryFailed) return;
        restorePending = false;
        VideoItem found = null;
        for (VideoItem item : videos) {
            if (item.uri.toString().equals(restoreUri)) {
                found = item;
                break;
            }
        }
        if (found == null) {
            toast("That video is no longer available");
            return;
        }
        openPlayer(found, restorePosition, restorePlay);
    }

    // ------------------------------------------------------------------ grid adapter

    private final class GalleryAdapter extends BaseAdapter {
        private final WeakHashMap<View, Boolean> views = new WeakHashMap<>();

        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int position) {
            return rows.get(position);
        }

        @Override
        public long getItemId(int position) {
            GalleryRow row = rows.get(position);
            VideoItem item = row.type == GalleryRow.ITEM ? row.item
                    : (row.type == GalleryRow.GRID && !row.items.isEmpty()
                    ? row.items.get(0) : null);
            return item == null ? row.dayKey + row.type : item.id;
        }

        @Override
        public int getViewTypeCount() {
            return 3;
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            GalleryRow row = rows.get(position);
            if (row.type == GalleryRow.HEADER) {
                return dayHeader(row);
            }
            if (row.type == GalleryRow.ITEM) {
                return listRow(row.item);
            }
            return gridRow(row);
        }

        private View dayHeader(GalleryRow row) {
            LinearLayout headerView = new LinearLayout(GalleryActivity.this);
            headerView.setOrientation(LinearLayout.HORIZONTAL);
            headerView.setGravity(Gravity.BOTTOM);
            headerView.setPadding(GalleryStyle.dp(GalleryActivity.this, 2),
                    GalleryStyle.dp(GalleryActivity.this, 20),
                    GalleryStyle.dp(GalleryActivity.this, 52), GalleryStyle.dp(GalleryActivity.this, 10));

            TextView label = new TextView(GalleryActivity.this);
            label.setText(row.dayLabel);
            label.setTextColor(GalleryStyle.WHITE);
            label.setTextSize(16f);
            label.setTypeface(GalleryStyle.SEMIBOLD);
            label.setIncludeFontPadding(false);
            label.setSingleLine(true);
            headerView.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView count = new TextView(GalleryActivity.this);
            count.setText(row.dayCount + (row.dayCount == 1 ? " clip" : " clips"));
            count.setTextColor(GalleryStyle.GREY);
            count.setTextSize(10f);
            count.setTypeface(GalleryStyle.SEMIBOLD);
            count.setLetterSpacing(0.06f);
            count.setIncludeFontPadding(false);
            headerView.addView(count, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return headerView;
        }

        private void expandHitTarget(View parent, View child, int minDp) {
            parent.post(() -> {
                Rect r = new Rect();
                child.getHitRect(r);
                int min = GalleryStyle.dp(GalleryActivity.this, minDp);
                int dx = Math.max(0, (min - r.width()) / 2);
                int dy = Math.max(0, (min - r.height()) / 2);
                r.inset(-dx, -dy);
                parent.setTouchDelegate(new TouchDelegate(r, child));
            });
        }

        private View gridRow(GalleryRow row) {
            LinearLayout line = new LinearLayout(GalleryActivity.this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setPadding(0, 0, 0, GalleryStyle.dp(GalleryActivity.this, 16));
            int gap = GalleryStyle.dp(GalleryActivity.this, 10);
            for (int i = 0; i < row.items.size(); i++) {
                VideoItem item = row.items.get(i);
                FrameLayout cell = new FrameLayout(GalleryActivity.this);
                GalleryThumbView thumb = new GalleryThumbView(GalleryActivity.this);
                cell.addView(thumb, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                GalleryIconButton info = new GalleryIconButton(GalleryActivity.this,
                        GalleryIcons.INFO, 0xCC121212, GalleryStyle.WHITE);
                info.setContentDescription("Information for " + titleOf(item));
                FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                        GalleryStyle.dp(GalleryActivity.this, 28),
                        GalleryStyle.dp(GalleryActivity.this, 28),
                        Gravity.TOP | Gravity.END);
                ilp.topMargin = GalleryStyle.dp(GalleryActivity.this, 6);
                ilp.rightMargin = GalleryStyle.dp(GalleryActivity.this, 6);
                cell.addView(info, ilp);
                expandHitTarget(cell, info, 48);
                info.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    showInfo(item);
                });
                bindThumb(thumb, item);
                cell.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    openPlayer(item, 0, true);
                });
                cell.setOnLongClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    showOptions(item);
                    return true;
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) lp.setMarginStart(gap);
                line.addView(cell, lp);
            }
            for (int i = row.items.size(); i < desiredColumns(); i++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMarginStart(gap);
                line.addView(new View(GalleryActivity.this), lp);
            }
            return line;
        }

        private View listRow(VideoItem item) {
            GalleryListRow row = new GalleryListRow(GalleryActivity.this);
            String format = formatOf(item);
            row.setItem(shortTitleOf(item), durationLabel(item.durationMs) + " \u00B7 "
                            + sizeLabel(item.sizeBytes),
                    format + " \u00B7 " + dateLabel(item.epochMs), durationLabel(item.durationMs),
                    titleOf(item), () -> showInfo(item));
            bindThumb(row.thumbnail(), item);
            expandHitTarget(row, row.infoButton(), 48);
            row.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                openPlayer(item, 0, true);
            });
            row.setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                showOptions(item);
                return true;
            });
            return row;
        }

        private void bindThumb(GalleryThumbTarget target, VideoItem item) {
            if (!(target instanceof View)) return;
            View view = (View) target;
            String duration = item.durationMs > 0 ? durationLabel(item.durationMs) : "";
            String date = dateLabel(item.epochMs);
            String description = titleOf(item) + (date.isEmpty() ? "" : ", " + date)
                    + (duration.isEmpty() ? "" : ", " + duration);
            if (target instanceof GalleryThumbView) {
                // Inside a day section the header already carries the date. In size order
                // there are no sections, so each card keeps its date. The subtitle is the
                // file size: it fills the line and is the value LARGEST sorts by.
                String size = sizeLabel(item.sizeBytes);
                String cardSubtitle = size;
                if (sortMode == SORT_LARGEST && !date.isEmpty()) {
                    cardSubtitle = size.isEmpty() ? date : size + " \u00B7 " + date;
                }
                ((GalleryThumbView) target).setItem(shortTitleOf(item), cardSubtitle, duration,
                        description);
            } else if (target instanceof GalleryMiniThumb) {
                ((GalleryMiniThumb) target).setItem(duration);
            }
            view.setTag(item);
            views.put(view, Boolean.TRUE);
            loadThumbnail(target, item);
        }

        void notifyItemChanged(VideoItem item) {
            notifyDataSetChanged();
        }

        void releaseAll() {
            for (View v : views.keySet()) {
                if (v instanceof GalleryThumbView) ((GalleryThumbView) v).release();
                else if (v instanceof GalleryListRow) ((GalleryListRow) v).thumbnail().release();
                else if (v instanceof GalleryMiniThumb) ((GalleryMiniThumb) v).release();
            }
            views.clear();
        }
    }

    private int[] thumbnailTarget() {
        int width = list != null
                ? list.getWidth() - list.getPaddingLeft() - list.getPaddingRight() : 0;
        if (width <= 0) {
            width = getResources().getDisplayMetrics().widthPixels
                    - GalleryStyle.dp(this, 42) - insetLeft - insetRight;
        }
        int columns = desiredColumns();
        int gap = GalleryStyle.dp(this, 10) * (columns - 1);
        int cell = Math.max(GalleryStyle.dp(this, 120), (width - gap) / columns);
        int tw = Math.max(220, Math.min(720, cell));
        int th = Math.max(124, Math.round(tw * 9f / 16f));
        return new int[]{tw, th};
    }

    private void loadThumbnail(final GalleryThumbTarget target, final VideoItem item) {
        if (destroyed || !(target instanceof View)) return;
        Bitmap cached = thumbCache.get(item.cacheKey);
        if (cached != null && !cached.isRecycled()) {
            target.setThumbnail(cached);
            return;
        }
        target.setThumbnail(null);
        ArrayList<GalleryThumbTarget> waiting = pendingThumbs.get(item.cacheKey);
        if (waiting != null) {
            if (!waiting.contains(target)) waiting.add(target);
            return;
        }
        waiting = new ArrayList<>();
        waiting.add(target);
        pendingThumbs.put(item.cacheKey, waiting);

        final int[] dims = thumbnailTarget();
        try {
            thumbPool.execute(() -> {
                if (destroyed) return;
                Bitmap bm = null;
                try {
                    bm = getContentResolver().loadThumbnail(item.uri,
                            new Size(dims[0], dims[1]), null);
                } catch (Throwable first) {
                    if (MediaStore.VOLUME_EXTERNAL_PRIMARY.equals(item.volume)) {
                        try {
                            bm = MediaStore.Video.Thumbnails.getThumbnail(
                                    getContentResolver(), item.id,
                                    MediaStore.Video.Thumbnails.MINI_KIND, null);
                        } catch (Throwable ignored) {
                            // Try the frame decoder below.
                        }
                    }
                }
                if (bm == null) {
                    bm = decodeFrameFallback(item, dims[0], dims[1]);
                }
                final Bitmap result = bm;
                ui.post(() -> deliverThumbnail(item, result));
            });
        } catch (Exception e) {
            pendingThumbs.remove(item.cacheKey);
        }
    }

    /** Last-resort thumbnail: one scaled frame decoded with MediaMetadataRetriever. */
    private Bitmap decodeFrameFallback(VideoItem item, int width, int height) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(this, item.uri);
            long timeUs = item.durationMs > 1200 ? 1_000_000L : 0L;
            return retriever.getScaledFrameAtTime(timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC, width, height);
        } catch (Throwable ignored) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
    }

    private void deliverThumbnail(VideoItem item, Bitmap bm) {
        ArrayList<GalleryThumbTarget> waiters = pendingThumbs.remove(item.cacheKey);
        if (destroyed) {
            recycle(bm);
            return;
        }
        if (bm != null && !bm.isRecycled()) {
            thumbCache.put(item.cacheKey, bm);
        }
        if (waiters == null) return;
        for (GalleryThumbTarget target : waiters) {
            if (!(target instanceof View)) continue;
            Object tag = ((View) target).getTag();
            if (tag instanceof VideoItem
                    && item.cacheKey.equals(((VideoItem) tag).cacheKey)) {
                target.setThumbnail(bm);
            }
        }
    }

    private static void recycle(Bitmap b) {
        if (b == null || b.isRecycled()) return;
        try {
            b.recycle();
        } catch (Exception ignored) {
        }
    }

    private void freeThumbCache() {
        Map<String, Bitmap> snapshot = thumbCache.snapshot();
        // Evict first: sizeOf() must not run after the bitmaps are recycled, or LruCache
        // reports inconsistent sizes and onDestroy throws.
        thumbCache.evictAll();
        for (Bitmap bm : snapshot.values()) recycle(bm);
    }

    private static int cacheSizeKb() {
        long kb = Runtime.getRuntime().maxMemory() / 1024L / 12L;
        return (int) Math.max(8L * 1024L, Math.min(32L * 1024L, kb));
    }

    private String titleOf(VideoItem item) {
        if (TextUtils.isEmpty(item.name)) return "Untitled recording";
        int dot = item.name.lastIndexOf('.');
        String base = dot > 0 ? item.name.substring(0, dot) : item.name;
        return base.isEmpty() ? "Untitled recording" : base;
    }

    /** A take is distinguished by its time of day; the raw filename belongs in Info. */
    private String shortTitleOf(VideoItem item) {
        if (item.epochMs > 0 && item.name != null && item.name.startsWith("VU_")) {
            return timeFormat.format(new Date(item.epochMs));
        }
        return titleOf(item);
    }

    private String dateLabel(long epochMs) {
        return epochMs > 0 ? dateFormat.format(new Date(epochMs)) : "";
    }

    private static String durationLabel(long ms) {
        long total = Math.max(0L, ms) / 1000L;
        long h = total / 3600L;
        long m = (total % 3600L) / 60L;
        long s = total % 60L;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    private String metaOf(VideoItem item) {
        String date = dateLabel(item.epochMs);
        String duration = item.durationMs > 0 ? durationLabel(item.durationMs) : "";
        if (date.isEmpty()) return duration;
        if (duration.isEmpty()) return date;
        return date + " \u00B7 " + duration;
    }

    private String formatOf(VideoItem item) {
        String mime = item.mime == null ? "" : item.mime.toLowerCase(Locale.ENGLISH);
        if (mime.contains("hevc") || mime.contains("h265")) return "HEVC";
        if (mime.contains("avc") || mime.contains("h264")) return "H.264";
        if (mime.contains("av1")) return "AV1";
        if (mime.startsWith("video/")) return mime.substring(6).toUpperCase(Locale.ENGLISH);
        return "MP4";
    }

    private String logProfileOf(VideoItem item) {
        String name = (item.name + " " + item.relativePath).toLowerCase(Locale.ENGLISH);
        if (name.contains("applelog") || name.contains("apple_log")
                || name.contains("apple log")) return "Apple Log";
        ColorSpaces.Profile best = null;
        int bestLen = 0;
        for (ColorSpaces.Profile profile : ColorSpaces.LOG_PROFILES) {
            String tag = profile.fileTag.toLowerCase(Locale.ENGLISH);
            if (tag.length() > bestLen && name.contains(tag)) {
                best = profile;
                bestLen = tag.length();
            }
        }
        return best == null ? "Rec.709" : best.name;
    }

    private String dateTimeLabel(long epochMs) {
        if (epochMs <= 0) return "";
        return new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.ENGLISH)
                .format(new Date(epochMs));
    }

    private String sizeLabel(long bytes) {
        if (bytes <= 0) return "";
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 1) return String.format(Locale.US, "%.2f GB", gb);
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 10) return String.format(Locale.US, "%.0f MB", mb);
        if (mb >= 1) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%d KB", Math.max(1, Math.round(bytes / 1024.0)));
    }

    /** Small information panel with camera, file and stream metadata. */
    private void showInfo(final VideoItem item) {
        if (playerOpen || sheetRoot != null || destroyed) return;
        highlightedKey = item.cacheKey;
        if (adapter != null) adapter.notifyDataSetChanged();

        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(GalleryStyle.BG);
        scrim.setOnClickListener(v -> dismissSheet(true, null));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        card.setClipToOutline(true);
        card.setBackground(GalleryStyle.rounded(this, 0xF21B1B1D, 24f,
                0x33FFFFFF, 1f));
        card.setPadding(GalleryStyle.dp(this, 18), GalleryStyle.dp(this, 10),
                GalleryStyle.dp(this, 18), GalleryStyle.dp(this, 14));
        card.setElevation(GalleryStyle.dp(this, 24));

        View grabber = new View(this);
        grabber.setBackground(GalleryStyle.rounded(this, GalleryStyle.CARD_3, 2f));
        LinearLayout.LayoutParams grabberLp = new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 38), GalleryStyle.dp(this, 4));
        grabberLp.gravity = Gravity.CENTER_HORIZONTAL;
        grabberLp.bottomMargin = GalleryStyle.dp(this, 14);
        card.addView(grabber, grabberLp);

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(heading, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout headingText = new LinearLayout(this);
        headingText.setOrientation(LinearLayout.VERTICAL);
        heading.addView(headingText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText("Recording info");
        title.setTextColor(GalleryStyle.WHITE);
        title.setTextSize(18f);
        title.setTypeface(GalleryStyle.SEMIBOLD);
        title.setIncludeFontPadding(false);
        headingText.addView(title);

        TextView file = new TextView(this);
        file.setText(titleOf(item));
        file.setTextColor(GalleryStyle.GREY);
        file.setTextSize(11.5f);
        file.setTypeface(GalleryStyle.MEDIUM);
        file.setIncludeFontPadding(false);
        file.setSingleLine(true);
        file.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams fileLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fileLp.topMargin = GalleryStyle.dp(this, 4);
        headingText.addView(file, fileLp);

        GalleryIconButton delete = new GalleryIconButton(this, GalleryIcons.TRASH,
                0x33FF453A, 0xFFFF453A);
        delete.setContentDescription("Delete recording");
        delete.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            dismissSheet(false, () -> showDeleteConfirm(item));
        });
        LinearLayout.LayoutParams deleteLp = new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 36), GalleryStyle.dp(this, 36));
        deleteLp.setMarginStart(GalleryStyle.dp(this, 8));
        heading.addView(delete, deleteLp);

        GalleryIconButton close = new GalleryIconButton(this, GalleryIcons.CLOSE,
                GalleryStyle.CARD_2, GalleryStyle.WHITE);
        close.setContentDescription("Close info");
        close.setOnClickListener(v -> dismissSheet(true, null));
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 36), GalleryStyle.dp(this, 36));
        closeLp.setMarginStart(GalleryStyle.dp(this, 8));
        heading.addView(close, closeLp);

        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(details, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // Let the detail list take the free space and keep the action buttons on screen.
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scrollLp.topMargin = GalleryStyle.dp(this, 10);
        card.addView(scroll, scrollLp);

        addInfoRow(details, "Captured", dateTimeLabel(item.epochMs));
        addInfoRow(details, "Duration", item.durationMs > 0 ? durationLabel(item.durationMs) : "—");
        addInfoRow(details, "File size", item.sizeBytes > 0 ? sizeLabel(item.sizeBytes) : "—");
        addInfoRow(details, "Format", formatOf(item) + " \u00B7 " + (item.mime.isEmpty()
                ? "video" : item.mime));
        addInfoRow(details, "Log profile", logProfileOf(item));
        addInfoRow(details, "Camera", Build.MANUFACTURER + " " + Build.MODEL);
        if (!item.relativePath.isEmpty()) addInfoRow(details, "Folder", item.relativePath);

        final TextView loading = new TextView(this);
        loading.setText("Reading stream details\u2026");
        loading.setTextColor(GalleryStyle.GREY);
        loading.setTextSize(11f);
        loading.setTypeface(GalleryStyle.MEDIUM);
        loading.setIncludeFontPadding(false);
        LinearLayout.LayoutParams loadingLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        loadingLp.topMargin = GalleryStyle.dp(this, 10);
        details.addView(loading, loadingLp);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonsLp.topMargin = GalleryStyle.dp(this, 12);
        card.addView(buttons, buttonsLp);

        TextView share = dialogButton("Share", GalleryStyle.CARD_2, GalleryStyle.CARD_3,
                GalleryStyle.WHITE, true);
        share.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            dismissSheet(false, () -> shareVideo(item));
        });
        buttons.addView(share, new LinearLayout.LayoutParams(
                0, GalleryStyle.dp(this, 46), 1f));

        TextView open = dialogButton("Open with", GalleryStyle.CARD_2, GalleryStyle.CARD_3,
                GalleryStyle.WHITE, true);
        open.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            dismissSheet(false, () -> openExternal(item));
        });
        LinearLayout.LayoutParams openLp = new LinearLayout.LayoutParams(
                0, GalleryStyle.dp(this, 46), 1f);
        openLp.setMarginStart(GalleryStyle.dp(this, 8));
        buttons.addView(open, openLp);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                sheetWidth(true),
                Math.round(getResources().getDisplayMetrics().heightPixels * 0.82f),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        cardLp.bottomMargin = GalleryStyle.dp(this, 12) + insetBottom;
        scrim.addView(card, cardLp);
        presentOverlay(scrim, card, true);

        final String mime = item.mime;
        try {
            thumbPool.execute(() -> {
                final VideoInfo info = VideoInfo.load(this, item.uri, mime);
                ui.post(() -> {
                    if (destroyed || details.getParent() == null) return;
                    details.removeView(loading);
                    if (!info.resolution.isEmpty()) addInfoRow(details, "Resolution", info.resolution);
                    if (!info.codec.isEmpty()) addInfoRow(details, "Codec", info.codec);
                    if (!info.frameRate.isEmpty()) addInfoRow(details, "Frame rate", info.frameRate);
                    if (!info.bitrate.isEmpty()) addInfoRow(details, "Bitrate", info.bitrate);
                    if (!info.container.isEmpty()) addInfoRow(details, "Container", info.container);
                    if (!info.color.isEmpty()) addInfoRow(details, "Color", info.color);
                    if (!info.rotation.isEmpty()) addInfoRow(details, "Rotation", info.rotation);
                    if (info.resolution.isEmpty() && info.codec.isEmpty()
                            && info.frameRate.isEmpty() && info.bitrate.isEmpty()) {
                        TextView none = new TextView(GalleryActivity.this);
                        none.setText("Stream details are not available for this file.");
                        none.setTextColor(GalleryStyle.GREY);
                        none.setTextSize(11f);
                        details.addView(none);
                    }
                });
            });
        } catch (Exception e) {
            details.removeView(loading);
        }
    }

    private void addInfoRow(LinearLayout box, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(GalleryStyle.dp(this, 34));

        TextView left = new TextView(this);
        left.setText(label);
        left.setTextColor(GalleryStyle.GREY);
        left.setTextSize(12f);
        left.setTypeface(GalleryStyle.MEDIUM);
        left.setIncludeFontPadding(false);
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0.42f));

        TextView right = new TextView(this);
        right.setText(value);
        right.setTextColor(GalleryStyle.WHITE);
        right.setTextSize(12.5f);
        right.setTypeface(GalleryStyle.MEDIUM);
        right.setIncludeFontPadding(false);
        right.setGravity(Gravity.END);
        right.setTextIsSelectable(true);
        row.addView(right, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0.58f));

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = GalleryStyle.dp(this, 2);
        box.addView(row, rowLp);

        View line = new View(this);
        line.setBackgroundColor(0x12FFFFFF);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, GalleryStyle.dp(this, 0.5f)));
        lineLp.topMargin = GalleryStyle.dp(this, 2);
        box.addView(line, lineLp);
    }

    private void showOptions(final VideoItem item) {
        if (playerOpen || sheetRoot != null || destroyed) return;
        highlightedKey = item.cacheKey;
        if (adapter != null) adapter.notifyDataSetChanged();

        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(GalleryStyle.BG);
        scrim.setOnClickListener(v -> dismissSheet(true, null));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        card.setClipToOutline(true);
        card.setBackground(GalleryStyle.rounded(this, GalleryStyle.CARD, 24f,
                GalleryStyle.BORDER, 1f));
        card.setPadding(GalleryStyle.dp(this, 16), GalleryStyle.dp(this, 10),
                GalleryStyle.dp(this, 16), GalleryStyle.dp(this, 12));
        card.setElevation(GalleryStyle.dp(this, 24));

        View grabber = new View(this);
        grabber.setBackground(GalleryStyle.rounded(this, GalleryStyle.CARD_3, 2f));
        LinearLayout.LayoutParams grabberLp = new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 38), GalleryStyle.dp(this, 4));
        grabberLp.gravity = Gravity.CENTER_HORIZONTAL;
        grabberLp.bottomMargin = GalleryStyle.dp(this, 14);
        card.addView(grabber, grabberLp);

        TextView title = new TextView(this);
        title.setText(titleOf(item));
        title.setTextColor(GalleryStyle.WHITE);
        title.setTextSize(17f);
        title.setTypeface(GalleryStyle.SEMIBOLD);
        title.setIncludeFontPadding(false);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView meta = new TextView(this);
        meta.setText(metaOf(item));
        meta.setTextColor(GalleryStyle.GREY);
        meta.setTextSize(12f);
        meta.setTypeface(GalleryStyle.MEDIUM);
        meta.setIncludeFontPadding(false);
        meta.setSingleLine(true);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = GalleryStyle.dp(this, 5);
        card.addView(meta, metaLp);

        View divider = new View(this);
        divider.setBackgroundColor(0x14FFFFFF);
        LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, GalleryStyle.dp(this, 0.7f)));
        dividerLp.topMargin = GalleryStyle.dp(this, 14);
        dividerLp.bottomMargin = GalleryStyle.dp(this, 4);
        card.addView(divider, dividerLp);

        card.addView(sheetRow(GalleryIcons.OPEN_WITH, "Open with", false,
                        () -> dismissSheet(false, () -> openExternal(item))),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        GalleryStyle.dp(this, 54)));
        card.addView(sheetRow(GalleryIcons.SHARE, "Share", false,
                        () -> dismissSheet(false, () -> shareVideo(item))),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        GalleryStyle.dp(this, 54)));
        card.addView(sheetRow(GalleryIcons.INFO, "Details", false,
                        () -> dismissSheet(false, () -> showInfo(item))),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        GalleryStyle.dp(this, 54)));
        card.addView(sheetRow(GalleryIcons.TRASH, "Delete", true,
                        () -> dismissSheet(false, () -> showDeleteConfirm(item))),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        GalleryStyle.dp(this, 54)));

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                sheetWidth(true), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        cardLp.bottomMargin = GalleryStyle.dp(this, 12) + insetBottom;
        scrim.addView(card, cardLp);
        presentOverlay(scrim, card, true);
    }

    private LinearLayout sheetRow(int icon, String label, boolean destructive, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(GalleryStyle.dp(this, 54));
        row.setPadding(GalleryStyle.dp(this, 8), 0, GalleryStyle.dp(this, 12), 0);
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(GalleryStyle.pressable(this, Color.TRANSPARENT,
                0x1FFFFFFF, 14f, 0, 0f));

        GalleryIconView iconView = new GalleryIconView(this, icon,
                destructive ? 0x33FF453A : GalleryStyle.CARD_2,
                destructive ? GalleryStyle.RED : GalleryStyle.WHITE);
        iconView.setIconScale(0.48f);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 40), GalleryStyle.dp(this, 40));
        iconLp.setMarginEnd(GalleryStyle.dp(this, 14));
        row.addView(iconView, iconLp);

        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(destructive ? GalleryStyle.RED : GalleryStyle.WHITE);
        text.setTextSize(15f);
        text.setTypeface(GalleryStyle.MEDIUM);
        text.setIncludeFontPadding(false);
        text.setSingleLine(true);
        row.addView(text, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            action.run();
        });
        return row;
    }

    private void showDeleteConfirm(final VideoItem item) {
        if (destroyed || sheetRoot != null) return;
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(GalleryStyle.BG);
        scrim.setOnClickListener(v -> dismissSheet(true, null));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setClickable(true);
        card.setClipToOutline(true);
        card.setBackground(GalleryStyle.rounded(this, GalleryStyle.CARD, 24f,
                GalleryStyle.BORDER, 1f));
        card.setPadding(GalleryStyle.dp(this, 22), GalleryStyle.dp(this, 22),
                GalleryStyle.dp(this, 22), GalleryStyle.dp(this, 20));
        card.setElevation(GalleryStyle.dp(this, 24));

        GalleryIconView iconView = new GalleryIconView(this, GalleryIcons.TRASH,
                0x33FF453A, GalleryStyle.RED);
        iconView.setIconScale(0.46f);
        card.addView(iconView, new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 54), GalleryStyle.dp(this, 54)));

        TextView title = new TextView(this);
        title.setText("Delete recording?");
        title.setTextColor(GalleryStyle.WHITE);
        title.setTextSize(19f);
        title.setTypeface(GalleryStyle.SEMIBOLD);
        title.setGravity(Gravity.CENTER);
        title.setIncludeFontPadding(false);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = GalleryStyle.dp(this, 16);
        card.addView(title, titleLp);

        TextView message = new TextView(this);
        message.setText(titleOf(item) + " will be permanently deleted from this device. This can't be undone.");
        message.setTextColor(GalleryStyle.GREY);
        message.setTextSize(13f);
        message.setGravity(Gravity.CENTER);
        message.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams messageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        messageLp.topMargin = GalleryStyle.dp(this, 8);
        card.addView(message, messageLp);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonsLp.topMargin = GalleryStyle.dp(this, 22);
        card.addView(buttons, buttonsLp);

        TextView cancel = dialogButton("Cancel", GalleryStyle.CARD_2, GalleryStyle.CARD_3,
                GalleryStyle.WHITE, true);
        cancel.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            dismissSheet(true, null);
        });
        buttons.addView(cancel, new LinearLayout.LayoutParams(
                0, GalleryStyle.dp(this, 48), 1f));

        TextView delete = dialogButton("Delete", GalleryStyle.RED,
                GalleryStyle.mix(GalleryStyle.RED, GalleryStyle.BG, 0.16f),
                GalleryStyle.WHITE, false);
        delete.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            dismissSheet(false, null);
            deleteVideo(item);
        });
        LinearLayout.LayoutParams deleteLp = new LinearLayout.LayoutParams(
                0, GalleryStyle.dp(this, 48), 1f);
        deleteLp.setMarginStart(GalleryStyle.dp(this, 10));
        buttons.addView(delete, deleteLp);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                sheetWidth(false), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        scrim.addView(card, cardLp);
        presentOverlay(scrim, card, false);
    }

    private TextView dialogButton(String label, int fill, int pressedFill, int textColor,
                                  boolean border) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextColor(textColor);
        button.setTextSize(14f);
        button.setTypeface(GalleryStyle.SEMIBOLD);
        button.setGravity(Gravity.CENTER);
        button.setIncludeFontPadding(false);
        button.setClickable(true);
        button.setFocusable(true);
        button.setBackground(GalleryStyle.pressable(this, fill, pressedFill, 24f,
                border ? GalleryStyle.BORDER : 0, 1f));
        return button;
    }

    private void presentOverlay(FrameLayout scrim, View card, boolean bottom) {
        if (root == null) return;
        if (sheetRoot != null) {
            root.removeView(sheetRoot);
            sheetRoot = null;
            sheetCard = null;
        }
        sheetRoot = scrim;
        sheetCard = card;
        sheetIsBottom = bottom;
        if (galleryPage != null) {
            GalleryBlur.apply(galleryPage, 28f * getResources().getDisplayMetrics().density);
        }
        scrim.setAlpha(0f);
        root.addView(scrim, match());
        if (bottom) {
            card.setAlpha(0f);
            int start = root.getHeight() > 0 ? root.getHeight() : GalleryStyle.dp(this, 720);
            card.setTranslationY(start);
            scrim.animate().alpha(0.74f).setDuration(220).start();
            card.animate().translationY(0f).alpha(1f).setDuration(260).start();
        } else {
            card.setAlpha(0f);
            card.setScaleX(0.92f);
            card.setScaleY(0.92f);
            scrim.animate().alpha(0.74f).setDuration(220).start();
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start();
        }
    }

    private void dismissSheet(boolean animate, Runnable after) {
        if (sheetRoot == null) {
            if (after != null) after.run();
            return;
        }
        final FrameLayout oldScrim = sheetRoot;
        final View oldCard = sheetCard;
        final boolean bottom = sheetIsBottom;
        sheetRoot = null;
        sheetCard = null;
        clearHighlight();

        if (!animate) {
            if (root != null) root.removeView(oldScrim);
            GalleryBlur.clear(galleryPage);
            if (after != null) after.run();
            reloadIfPending();
            return;
        }
        oldScrim.animate().cancel();
        if (oldCard != null) {
            oldCard.animate().cancel();
            if (bottom) {
                oldCard.animate().translationY(oldCard.getHeight() + GalleryStyle.dp(this, 40))
                        .setDuration(220).start();
            } else {
                oldCard.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f)
                        .setDuration(170).start();
            }
        }
        oldScrim.animate().alpha(0f).setDuration(210).withEndAction(() -> {
            if (root != null) root.removeView(oldScrim);
            GalleryBlur.clear(galleryPage);
            if (after != null) after.run();
            reloadIfPending();
        }).start();
    }

    private void clearHighlight() {
        if (highlightedKey == null) return;
        highlightedKey = null;
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void reloadIfPending() {
        if (reloadPending && !playerOpen && sheetRoot == null && !destroyed) {
            reloadPending = false;
            loadVideos(false);
        }
    }

    // ------------------------------------------------------------------ actions

    private void openExternal(VideoItem item) {
        String mime = TextUtils.isEmpty(item.mime) ? "video/mp4" : item.mime;
        Intent view = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(item.uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        view.setClipData(ClipData.newRawUri("video", item.uri));
        try {
            startActivity(Intent.createChooser(view, "Open with"));
        } catch (Exception e) {
            toast("No app can open this video");
        }
    }

    private void shareVideo(VideoItem item) {
        String mime = TextUtils.isEmpty(item.mime) ? "video/mp4" : item.mime;
        Intent share = new Intent(Intent.ACTION_SEND)
                .setType(mime)
                .putExtra(Intent.EXTRA_STREAM, item.uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        share.setClipData(ClipData.newRawUri("video", item.uri));
        try {
            startActivity(Intent.createChooser(share, "Share video"));
        } catch (Exception e) {
            toast("No app can share this video");
        }
    }

    private void deleteVideo(VideoItem item) {
        try {
            int deleted = getContentResolver().delete(item.uri, null, null);
            if (deleted > 0) {
                onDeleted(item);
            } else {
                requestSystemDelete(item);
            }
        } catch (SecurityException e) {
            requestSystemDelete(item);
        } catch (Exception e) {
            toast("Couldn't delete recording");
        }
    }

    private void requestSystemDelete(VideoItem item) {
        try {
            PendingIntent request = MediaStore.createDeleteRequest(
                    getContentResolver(), Collections.singletonList(item.uri));
            startIntentSenderForResult(request.getIntentSender(), REQ_DELETE,
                    null, 0, 0, 0);
        } catch (Exception e) {
            toast("Couldn't delete recording");
        }
    }

    private void onDeleted(VideoItem item) {
        thumbCache.remove(item.cacheKey);
        for (int i = videos.size() - 1; i >= 0; i--) {
            if (videos.get(i).cacheKey.equals(item.cacheKey)) videos.remove(i);
        }
        for (int i = shown.size() - 1; i >= 0; i--) {
            if (shown.get(i).cacheKey.equals(item.cacheKey)) shown.remove(i);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
        updateContentVisibility();
        toast("Recording deleted");
        loadVideos(false);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_DELETE && resultCode == RESULT_OK) loadVideos(false);
    }

    // ------------------------------------------------------------------ player

    private void openPlayer(VideoItem item, int startPosition, boolean autoPlay) {
        if (playerOpen || destroyed || item == null) return;
        if (sheetRoot != null) dismissSheet(false, null);
        playerOpen = true;
        currentItem = item;
        initialSeekMs = Math.max(0, startPosition);
        playIntent = autoPlay;
        playerPrepared = false;
        controlsVisible = true;
        scrubbing = false;
        resetPreviewZoom();
        galleryPage.setVisibility(View.INVISIBLE);
        buildPlayer(item);
        enterPlayerFullscreen();
        ui.removeCallbacks(prepareTimeout);
        ui.postDelayed(prepareTimeout, PREPARE_TIMEOUT_MS);
        try {
            videoView.setVideoURI(item.uri);
            videoView.requestFocus();
        } catch (Exception e) {
            Log.w(TAG, "gallery player: " + e);
            showPlayerError();
        }
        setControlsVisible(true);
        applyInsets();
        root.requestApplyInsets();
    }

    private void buildPlayer(VideoItem item) {
        playerRoot = new FrameLayout(this);
        playerRoot.setBackgroundColor(GalleryStyle.BG);
        root.addView(playerRoot, match());

        // The video surface fills the whole window (edge to edge, below the transient system
        // bars); the GL renderer inside LutVideoView aspect-fits and applies preview zoom, so
        // the SurfaceView itself never has to be transformed.
        playerStage = new FrameLayout(this);
        playerRoot.addView(playerStage, match());

        // Critical: a background on VideoView fills the hole its SurfaceView punches in the
        // window and the decoded frames stay invisible. Keep it null.
        final GalleryChip[] lutChipRef = new GalleryChip[1];
        videoView = new LutVideoView(this);
        videoView.setBackground(null);
        videoView.setLutEnabled("Apple Log".equals(logProfileOf(item)));
        videoView.setOnLutAvailabilityListener(available -> runOnUiThread(() -> {
            GalleryChip chip = lutChipRef[0];
            if (chip == null) return;
            chip.setEnabled(available);
            chip.setAlpha(available ? 1f : 0.4f);
            if (!available && videoView != null && videoView.isLutEnabled()) {
                videoView.setLutEnabled(false);
                chip.setActive(false);
                android.widget.Toast.makeText(this, "LUT preview unavailable for this clip",
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        }));
        playerStage.addView(videoView, match());
        videoView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l == or - ol && b - t == ob - ot) return;
            clampPreviewPan();
            applyPreviewZoom();
        });

        playerTap = new View(this);
        playerTap.setBackground(null);
        playerTap.setClickable(true);
        playerTap.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        playerGestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (playerScaleGestures != null && playerScaleGestures.isInProgress()) return true;
                toggleControls();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (playerScaleGestures != null && playerScaleGestures.isInProgress()) return true;
                togglePreviewZoom(e.getX(), e.getY());
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2,
                                    float distanceX, float distanceY) {
                if (previewZoom <= MIN_PREVIEW_ZOOM + 0.001f) return false;
                if (playerScaleGestures != null && playerScaleGestures.isInProgress()) return false;
                panPreviewBy(-distanceX, -distanceY);
                return true;
            }
        });
        playerScaleGestures = new ScaleGestureDetector(this,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScaleBegin(ScaleGestureDetector detector) {
                        cancelPreviewZoomAnimation();
                        ui.removeCallbacks(hideControls);
                        lastPinchFocusX = detector.getFocusX();
                        lastPinchFocusY = detector.getFocusY();
                        pinchFocusValid = true;
                        return true;
                    }

                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        float focusX = detector.getFocusX();
                        float focusY = detector.getFocusY();
                        if (pinchFocusValid) {
                            // Two-finger drag: keep the content under the moving pinch focus.
                            float dx = focusX - lastPinchFocusX;
                            float dy = focusY - lastPinchFocusY;
                            if (Math.abs(dx) > 0.01f || Math.abs(dy) > 0.01f) {
                                panPreviewBy(dx, dy);
                            }
                        }
                        lastPinchFocusX = focusX;
                        lastPinchFocusY = focusY;
                        zoomPreviewBy(detector.getScaleFactor(), focusX, focusY);
                        return true;
                    }

                    @Override
                    public void onScaleEnd(ScaleGestureDetector detector) {
                        pinchFocusValid = false;
                        clampPreviewPan();
                        applyPreviewZoom();
                        if (controlsVisible) scheduleHide();
                    }
                });
        playerScaleGestures.setQuickScaleEnabled(false);
        playerTap.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                cancelPreviewZoomAnimation();
            }
            if (playerScaleGestures != null) playerScaleGestures.onTouchEvent(event);
            if (playerGestures != null) playerGestures.onTouchEvent(event);
            return true;
        });
        playerRoot.addView(playerTap, match());

        playerFlash = new GalleryPlayButton(this);
        playerFlash.setClickable(false);
        playerFlash.setFocusable(false);
        playerFlash.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        playerFlash.setVisibility(View.INVISIBLE);
        playerFlash.setAlpha(0f);
        playerRoot.addView(playerFlash, new FrameLayout.LayoutParams(
                GalleryStyle.dp(this, 84), GalleryStyle.dp(this, 84), Gravity.CENTER));

        playerBusy = new GallerySpinner(this);
        playerRoot.addView(playerBusy, new FrameLayout.LayoutParams(
                GalleryStyle.dp(this, 48), GalleryStyle.dp(this, 48), Gravity.CENTER));

        playerControls = new FrameLayout(this);
        playerRoot.addView(playerControls, match());

        playerTopBar = new LinearLayout(this);
        playerTopBar.setOrientation(LinearLayout.HORIZONTAL);
        playerTopBar.setGravity(Gravity.CENTER_VERTICAL);
        playerTopBar.setBackground(topScrim());
        playerControls.addView(playerTopBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP));

        GalleryIconButton back = new GalleryIconButton(this, GalleryIcons.CHEVRON_LEFT,
                0xB3000000, GalleryStyle.WHITE);
        back.setContentDescription("Back");
        back.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            closePlayer();
        });
        playerTopBar.addView(back, new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 48), GalleryStyle.dp(this, 48)));

        playerTitle = new TextView(this);
        playerTitle.setText(shortTitleOf(item));
        playerTitle.setTextColor(GalleryStyle.WHITE);
        playerTitle.setTextSize(15f);
        playerTitle.setTypeface(GalleryStyle.SEMIBOLD);
        playerTitle.setIncludeFontPadding(false);
        playerTitle.setSingleLine(true);
        playerTitle.setEllipsize(TextUtils.TruncateAt.END);
        playerTitle.setContentDescription(titleOf(item));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.setMarginStart(GalleryStyle.dp(this, 8));
        titleLp.setMarginEnd(GalleryStyle.dp(this, 6));
        playerTopBar.addView(playerTitle, titleLp);

        GalleryIconButton playerShare = new GalleryIconButton(this, GalleryIcons.SHARE,
                0xB3000000, GalleryStyle.WHITE);
        playerShare.setContentDescription("Share recording");
        playerShare.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            closePlayer();
            shareVideo(item);
        });
        LinearLayout.LayoutParams playerShareLp = new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 36), GalleryStyle.dp(this, 36));
        playerShareLp.setMarginEnd(GalleryStyle.dp(this, 6));
        playerTopBar.addView(playerShare, playerShareLp);

        GalleryIconButton playerDelete = new GalleryIconButton(this, GalleryIcons.TRASH,
                0xB3000000, 0xFFFF453A);
        playerDelete.setContentDescription("Delete recording");
        playerDelete.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            closePlayer();
            showDeleteConfirm(item);
        });
        LinearLayout.LayoutParams playerDeleteLp = new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 36), GalleryStyle.dp(this, 36));
        playerDeleteLp.setMarginEnd(GalleryStyle.dp(this, 6));
        playerTopBar.addView(playerDelete, playerDeleteLp);

        GalleryIconButton playerInfo = new GalleryIconButton(this, GalleryIcons.INFO,
                0xB3000000, GalleryStyle.WHITE);
        playerInfo.setContentDescription("Recording info and actions");
        playerInfo.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            closePlayer();
            showInfo(item);
        });
        LinearLayout.LayoutParams playerInfoLp = new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 36), GalleryStyle.dp(this, 36));
        playerInfoLp.setMarginEnd(GalleryStyle.dp(this, 8));
        playerTopBar.addView(playerInfo, playerInfoLp);

        if ("Apple Log".equals(logProfileOf(item))) {
            GalleryChip lutChip = new GalleryChip(this, "LUT");
            compactChip(lutChip);
            lutChipRef[0] = lutChip;
            boolean lutReady = videoView.isLutAvailable();
            lutChip.setEnabled(lutReady);
            lutChip.setAlpha(lutReady ? 1f : 0.4f);
            lutChip.setActive(videoView.isLutEnabled() && lutReady);
            lutChip.setContentDescription("Toggle Apple Log to Rec.709 preview");
            lutChip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                boolean on = !videoView.isLutEnabled();
                videoView.setLutEnabled(on);
                lutChip.setActive(on);
            });
            LinearLayout.LayoutParams lutLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, GalleryStyle.dp(this, 36));
            lutLp.setMarginEnd(GalleryStyle.dp(this, 10));
            playerTopBar.addView(lutChip, lutLp);
        }

        playerBottomBar = new LinearLayout(this);
        playerBottomBar.setOrientation(LinearLayout.HORIZONTAL);
        playerBottomBar.setGravity(Gravity.CENTER_VERTICAL);
        playerBottomBar.setBackground(bottomScrim());
        playerControls.addView(playerBottomBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        playerCurrent = timeLabel();
        playerCurrent.setMinWidth(GalleryStyle.dp(this, 46));
        playerBottomBar.addView(playerCurrent, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        playerSeek = new GallerySeekBar(this);
        playerSeek.setMax(item.durationMs > 0
                ? (int) Math.min(Integer.MAX_VALUE, item.durationMs) : 1);
        playerSeek.setListener(new GallerySeekBar.Listener() {
            @Override
            public void onScrubStart() {
                scrubbing = true;
                ui.removeCallbacks(hideControls);
            }

            @Override
            public void onScrub(float fraction) {
                if (playerCurrent == null || playerSeek == null) return;
                playerCurrent.setText(durationLabel((long) (fraction * playerSeek.getMaxValue())));
            }

            @Override
            public void onScrubEnd(float fraction) {
                scrubbing = false;
                if (playerSeek == null) return;
                int target = (int) (fraction * playerSeek.getMaxValue());
                if (videoView != null) videoView.seekTo(target);
                playerSeek.setProgress(target);
                if (playerCurrent != null) playerCurrent.setText(durationLabel(target));
                setControlsVisible(true);
                if (videoView != null && videoView.isPlaying()) startTicker();
            }
        });
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(
                0, GalleryStyle.dp(this, 38), 1f);
        seekLp.setMarginStart(GalleryStyle.dp(this, 8));
        seekLp.setMarginEnd(GalleryStyle.dp(this, 8));
        playerBottomBar.addView(playerSeek, seekLp);

        playerTotal = timeLabel();
        playerTotal.setGravity(Gravity.END);
        playerTotal.setMinWidth(GalleryStyle.dp(this, 46));
        playerTotal.setText(item.durationMs > 0 ? durationLabel(item.durationMs) : "0:00");
        playerBottomBar.addView(playerTotal, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        playerPlay = new GalleryPlayButton(this);
        playerPlay.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            togglePlayback(false);
        });
        playerPlay.setVisibility(View.INVISIBLE);
        playerControls.addView(playerPlay, new FrameLayout.LayoutParams(
                GalleryStyle.dp(this, 84), GalleryStyle.dp(this, 84), Gravity.CENTER));

        videoView.setOnPreparedListener(this::onPlayerPrepared);
        videoView.setOnCompletionListener(this::onPlayerCompletion);
        videoView.setOnErrorListener((mp, what, extra) -> {
            showPlayerError();
            return true;
        });
        videoView.setOnInfoListener((mp, what, extra) -> {
            if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                setPlayerBusy(true);
            } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END
                    || what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                setPlayerBusy(false);
            }
            return false;
        });
    }

    private void onPlayerPrepared(MediaPlayer mp) {
        if (!playerOpen || videoView == null || playerError != null) return;
        playerPrepared = true;
        ui.removeCallbacks(prepareTimeout);
        clampPreviewPan();
        applyPreviewZoom();
        int duration = Math.max(0, mp.getDuration());
        if (duration <= 0 && currentItem != null) {
            duration = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, currentItem.durationMs));
        }
        if (playerSeek != null) playerSeek.setMax(Math.max(1, duration));
        if (playerTotal != null) playerTotal.setText(durationLabel(duration));
        int start = initialSeekMs;
        if (start > 0 && (duration <= 0 || start < duration) && videoView != null) {
            videoView.seekTo(start);
            if (playerSeek != null) playerSeek.setProgress(start);
            if (playerCurrent != null) playerCurrent.setText(durationLabel(start));
        }
        initialSeekMs = 0;
        setPlayerBusy(false);

        if (playIntent) {
            try {
                videoView.start();
            } catch (Exception e) {
                showPlayerError();
                return;
            }
            if (playerPlay != null) playerPlay.setPlaying(true);
            updateKeepScreenOn();
            startTicker();
        } else {
            if (playerPlay != null) playerPlay.setPlaying(false);
            updateKeepScreenOn();
            updateProgressNow();
        }
        setControlsVisible(true);
    }

    private void onPlayerCompletion(MediaPlayer mp) {
        if (!playerOpen) return;
        playIntent = false;
        if (playerPlay != null) playerPlay.setPlaying(false);
        stopTicker();
        updateKeepScreenOn();
        if (playerSeek != null) playerSeek.setProgress(playerSeek.getMaxValue());
        if (playerCurrent != null) {
            int duration = videoView != null ? videoView.getDuration() : -1;
            if (duration <= 0 && playerSeek != null) duration = playerSeek.getMaxValue();
            playerCurrent.setText(durationLabel(Math.max(0, duration)));
        }
        setControlsVisible(true);
    }

    private void setPlayerBusy(boolean busy) {
        if (playerBusy != null) playerBusy.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (playerPlay != null) {
            playerPlay.setVisibility(busy ? View.INVISIBLE
                    : (controlsVisible ? View.VISIBLE : View.INVISIBLE));
        }
    }

    private void showPlayerError() {
        if (!playerOpen || playerRoot == null) return;
        ui.removeCallbacks(prepareTimeout);
        stopTicker();
        playIntent = false;
        updateKeepScreenOn();
        if (playerBusy != null) playerBusy.setVisibility(View.GONE);
        if (playerPlay != null) playerPlay.setVisibility(View.INVISIBLE);
        setControlsVisible(true);
        if (playerError != null) return;
        try {
            if (videoView != null && videoView.isPlaying()) videoView.pause();
        } catch (Exception ignored) {
        }

        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0xCC000000);
        overlay.setClickable(true);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setClickable(true);
        card.setClipToOutline(true);
        card.setBackground(GalleryStyle.rounded(this, GalleryStyle.CARD, 24f,
                GalleryStyle.BORDER, 1f));
        card.setPadding(GalleryStyle.dp(this, 22), GalleryStyle.dp(this, 22),
                GalleryStyle.dp(this, 22), GalleryStyle.dp(this, 18));
        card.setElevation(GalleryStyle.dp(this, 24));

        GalleryIconView iconView = new GalleryIconView(this, GalleryIcons.FILM,
                GalleryStyle.CARD_2, GalleryStyle.GREY);
        iconView.setIconScale(0.46f);
        card.addView(iconView, new LinearLayout.LayoutParams(
                GalleryStyle.dp(this, 56), GalleryStyle.dp(this, 56)));

        TextView title = new TextView(this);
        title.setText("Can't play this video");
        title.setTextColor(GalleryStyle.WHITE);
        title.setTextSize(18f);
        title.setTypeface(GalleryStyle.SEMIBOLD);
        title.setGravity(Gravity.CENTER);
        title.setIncludeFontPadding(false);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = GalleryStyle.dp(this, 16);
        card.addView(title, titleLp);

        TextView hint = new TextView(this);
        hint.setText("This video may use an unsupported codec, or the file may be unavailable. Try opening it in another app.");
        hint.setTextColor(GalleryStyle.GREY);
        hint.setTextSize(13f);
        hint.setGravity(Gravity.CENTER);
        hint.setLineSpacing(0f, 1.25f);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = GalleryStyle.dp(this, 8);
        card.addView(hint, hintLp);

        GalleryActionButton open = new GalleryActionButton(this, "Open with",
                GalleryIcons.OPEN_WITH, true);
        open.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (currentItem != null) openExternal(currentItem);
        });
        LinearLayout.LayoutParams openLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, GalleryStyle.dp(this, 46));
        openLp.topMargin = GalleryStyle.dp(this, 22);
        card.addView(open, openLp);

        TextView close = new TextView(this);
        close.setText("Close");
        close.setTextColor(0xFFC7C7CC);
        close.setTextSize(13f);
        close.setTypeface(GalleryStyle.MEDIUM);
        close.setGravity(Gravity.CENTER);
        close.setIncludeFontPadding(false);
        close.setPadding(GalleryStyle.dp(this, 18), GalleryStyle.dp(this, 14),
                GalleryStyle.dp(this, 18), GalleryStyle.dp(this, 14));
        close.setClickable(true);
        close.setFocusable(true);
        close.setOnClickListener(v -> closePlayer());
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        closeLp.topMargin = GalleryStyle.dp(this, 6);
        card.addView(close, closeLp);

        int width = errorCardWidth();
        overlay.addView(card, new FrameLayout.LayoutParams(width,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        playerRoot.addView(overlay, match());
        playerError = overlay;
        playerErrorCard = card;
    }

    // ------------------------------------------------------------------ preview zoom

    private void resetPreviewZoom() {
        cancelPreviewZoomAnimation();
        pinchFocusValid = false;
        previewZoom = MIN_PREVIEW_ZOOM;
        previewPanX = 0f;
        previewPanY = 0f;
        if (videoView != null) videoView.resetDisplayTransform();
    }

    private void togglePreviewZoom(float focusX, float focusY) {
        if (!playerOpen || videoView == null) return;
        if (!controlsVisible) setControlsVisible(true);
        if (playerRoot != null) {
            playerRoot.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
        float target = previewZoom > MIN_PREVIEW_ZOOM + 0.05f
                ? MIN_PREVIEW_ZOOM : DOUBLE_TAP_PREVIEW_ZOOM;
        animatePreviewZoom(target, focusX, focusY);
        if (controlsVisible) scheduleHide();
    }

    private void zoomPreviewBy(float factor, float focusX, float focusY) {
        if (!playerOpen || videoView == null || !Float.isFinite(factor)) return;
        float target = clampFloat(previewZoom * factor, MIN_PREVIEW_ZOOM, MAX_PREVIEW_ZOOM);
        float old = previewZoom;
        float ratio = target / old;
        if (Math.abs(ratio - 1f) < 0.0001f) return;
        if (!controlsVisible) setControlsVisible(true);
        float w = Math.max(1f, videoView.getWidth());
        float h = Math.max(1f, videoView.getHeight());
        float cx = w * 0.5f + previewPanX;
        float cy = h * 0.5f + previewPanY;
        previewPanX = focusX - (focusX - cx) * ratio - w * 0.5f;
        previewPanY = focusY - (focusY - cy) * ratio - h * 0.5f;
        previewZoom = target;
        clampPreviewPan();
        applyPreviewZoom();
    }

    private void panPreviewBy(float dx, float dy) {
        if (!playerOpen || videoView == null) return;
        previewPanX += dx;
        previewPanY += dy;
        clampPreviewPan();
        applyPreviewZoom();
    }

    private void animatePreviewZoom(final float targetZoom, float focusX, float focusY) {
        if (!playerOpen || videoView == null) return;
        cancelPreviewZoomAnimation();
        final float startZoom = previewZoom;
        final float startPanX = previewPanX;
        final float startPanY = previewPanY;
        float w = Math.max(1f, videoView.getWidth());
        float h = Math.max(1f, videoView.getHeight());
        float ratio = targetZoom / Math.max(0.0001f, startZoom);
        float cx = w * 0.5f + startPanX;
        float cy = h * 0.5f + startPanY;
        updatePreviewBaseSize();
        float maxX = Math.max(0f, (previewBaseW * targetZoom - w) * 0.5f);
        float maxY = Math.max(0f, (previewBaseH * targetZoom - h) * 0.5f);
        final float endPanX = clampFloat(
                focusX - (focusX - cx) * ratio - w * 0.5f, -maxX, maxX);
        final float endPanY = clampFloat(
                focusY - (focusY - cy) * ratio - h * 0.5f, -maxY, maxY);

        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(300L);
        animator.setInterpolator(new DecelerateInterpolator(1.7f));
        animator.addUpdateListener(a -> {
            if (!playerOpen || videoView == null) return;
            float t = (float) a.getAnimatedValue();
            previewZoom = startZoom + (targetZoom - startZoom) * t;
            float frameMaxX = Math.max(0f, (previewBaseW * previewZoom - w) * 0.5f);
            float frameMaxY = Math.max(0f, (previewBaseH * previewZoom - h) * 0.5f);
            previewPanX = clampFloat(
                    startPanX + (endPanX - startPanX) * t, -frameMaxX, frameMaxX);
            previewPanY = clampFloat(
                    startPanY + (endPanY - startPanY) * t, -frameMaxY, frameMaxY);
            applyPreviewZoom();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (previewZoomAnimator == animation) previewZoomAnimator = null;
                if (playerOpen && controlsVisible) scheduleHide();
            }
        });
        previewZoomAnimator = animator;
        animator.start();
    }

    private void cancelPreviewZoomAnimation() {
        if (previewZoomAnimator != null) {
            previewZoomAnimator.cancel();
            previewZoomAnimator = null;
        }
    }

    private void applyPreviewZoom() {
        if (videoView == null) return;
        videoView.setDisplayTransform(previewZoom, previewPanX, previewPanY);
    }

    /** Fits the video into the full-screen surface, matching LutVideoView's GL aspect fit. */
    private void updatePreviewBaseSize() {
        float viewW = Math.max(1f, videoView != null ? videoView.getWidth() : 1f);
        float viewH = Math.max(1f, videoView != null ? videoView.getHeight() : 1f);
        float aspect = viewW / viewH;
        if (videoView != null) {
            int vw = videoView.getVideoWidth();
            int vh = videoView.getVideoHeight();
            if (vw > 0 && vh > 0) aspect = (float) vw / (float) vh;
        }
        if (viewW / viewH > aspect) {
            previewBaseH = viewH;
            previewBaseW = viewH * aspect;
        } else {
            previewBaseW = viewW;
            previewBaseH = viewW / aspect;
        }
    }

    private void clampPreviewPan() {
        if (videoView == null) {
            previewPanX = 0f;
            previewPanY = 0f;
            return;
        }
        updatePreviewBaseSize();
        float viewW = Math.max(1f, videoView.getWidth());
        float viewH = Math.max(1f, videoView.getHeight());
        float maxX = Math.max(0f, (previewBaseW * previewZoom - viewW) * 0.5f);
        float maxY = Math.max(0f, (previewBaseH * previewZoom - viewH) * 0.5f);
        previewPanX = clampFloat(previewPanX, -maxX, maxX);
        previewPanY = clampFloat(previewPanY, -maxY, maxY);
    }

    // ------------------------------------------------------------------ immersive fullscreen

    private void enterPlayerFullscreen() {
        Window window = getWindow();
        WindowInsetsController controller = window.getInsetsController();
        if (!immersiveActive) {
            if (controller != null) {
                savedSystemBarsBehavior = controller.getSystemBarsBehavior();
                savedSystemBarsAppearance = controller.getSystemBarsAppearance();
            }
            immersiveActive = true;
            // Edge-to-edge black player; the gallery chrome is not visible behind it.
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            window.setStatusBarColor(Color.BLACK);
            window.setNavigationBarColor(Color.BLACK);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            window.setAttributes(lp);
        }
        if (controller != null) {
            controller.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsets.Type.systemBars());
        }
        if (root != null) root.requestApplyInsets();
    }

    private void exitPlayerFullscreen() {
        if (!immersiveActive) return;
        immersiveActive = false;
        Window window = getWindow();
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(GalleryStyle.BG);
        WindowManager.LayoutParams lp = window.getAttributes();
        lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        window.setAttributes(lp);
        WindowInsetsController controller = window.getInsetsController();
        if (controller != null) {
            controller.show(WindowInsets.Type.systemBars());
            controller.setSystemBarsBehavior(savedSystemBarsBehavior);
            controller.setSystemBarsAppearance(savedSystemBarsAppearance,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
        if (root != null) root.requestApplyInsets();
    }

    private void togglePlayback(boolean fromGesture) {
        if (!playerOpen || videoView == null) return;
        try {
            if (videoView.isPlaying()) {
                videoView.pause();
                playIntent = false;
                setPlayerBusy(false);
                if (playerPlay != null) playerPlay.setPlaying(false);
                stopTicker();
                updateKeepScreenOn();
                updateProgressNow();
                if (!fromGesture) {
                    setControlsVisible(true);
                } else if (controlsVisible) {
                    scheduleHide();
                }
            } else {
                int duration = videoView.getDuration();
                int position = videoView.getCurrentPosition();
                if (duration > 0 && position >= duration - 250) {
                    videoView.seekTo(0);
                    if (playerSeek != null) playerSeek.setProgress(0);
                    if (playerCurrent != null) playerCurrent.setText(durationLabel(0));
                }
                videoView.start();
                playIntent = true;
                if (playerPlay != null) playerPlay.setPlaying(true);
                updateKeepScreenOn();
                startTicker();
                if (!fromGesture) {
                    setControlsVisible(true);
                } else if (controlsVisible) {
                    scheduleHide();
                }
            }
        } catch (Exception e) {
            showPlayerError();
        }
        if (fromGesture && !controlsVisible) flashPlayState();
    }

    private void toggleControls() {
        if (!playerOpen) return;
        setControlsVisible(!controlsVisible);
    }

    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        if (playerControls == null) return;
        playerControls.animate().cancel();
        ui.removeCallbacks(hideControls);
        if (visible) {
            playerControls.setVisibility(View.VISIBLE);
            if (playerPlay != null) {
                boolean busy = playerBusy != null && playerBusy.getVisibility() == View.VISIBLE;
                playerPlay.setVisibility(busy ? View.INVISIBLE : View.VISIBLE);
            }
            playerControls.animate().alpha(1f).setDuration(240).start();
            if (videoView != null && videoView.isPlaying() && !scrubbing) scheduleHide();
        } else {
            // Zoom is only meaningful while the controls are reachable; never restore a stale
            // zoomed view when they come back.
            resetPreviewZoom();
            playerControls.animate().alpha(0f).setDuration(240).withEndAction(() -> {
                if (!controlsVisible && playerControls != null) {
                    playerControls.setVisibility(View.INVISIBLE);
                }
            }).start();
        }
    }

    private void scheduleHide() {
        ui.removeCallbacks(hideControls);
        if (playerOpen && videoView != null && videoView.isPlaying() && !scrubbing
                && !isPreviewZoomed()) {
            ui.postDelayed(hideControls, CONTROLS_TIMEOUT_MS);
        }
    }

    private boolean isPreviewZoomed() {
        return previewZoom > MIN_PREVIEW_ZOOM + 0.01f;
    }

    private void flashPlayState() {
        if (playerFlash == null) return;
        ui.removeCallbacks(flashHide);
        playerFlash.setPlaying(playerPlay != null && playerPlay.isPlaying());
        playerFlash.setVisibility(View.VISIBLE);
        playerFlash.setAlpha(0f);
        playerFlash.setScaleX(0.82f);
        playerFlash.setScaleY(0.82f);
        playerFlash.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(120).start();
        ui.postDelayed(flashHide, 520);
    }

    private void startTicker() {
        ui.removeCallbacks(ticker);
        if (playerOpen) ui.post(ticker);
    }

    private void stopTicker() {
        ui.removeCallbacks(ticker);
    }

    private void updateProgressNow() {
        if (videoView == null) return;
        int position = Math.max(0, videoView.getCurrentPosition());
        if (playerSeek != null) playerSeek.setProgress(position);
        if (playerCurrent != null) playerCurrent.setText(durationLabel(position));
    }

    private void updateKeepScreenOn() {
        if (playerOpen && videoView != null && videoView.isPlaying()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void closePlayer() {
        if (!playerOpen) return;
        playerOpen = false;
        ui.removeCallbacks(hideControls);
        ui.removeCallbacks(ticker);
        ui.removeCallbacks(flashHide);
        ui.removeCallbacks(prepareTimeout);
        resetPreviewZoom();
        exitPlayerFullscreen();
        updateKeepScreenOn();
        if (videoView != null) {
            try {
                videoView.setOnPreparedListener(null);
                videoView.setOnCompletionListener(null);
                videoView.setOnErrorListener(null);
                videoView.setOnInfoListener(null);
                videoView.stopPlayback();
            } catch (Exception ignored) {
            }
            videoView = null;
        }
        if (playerRoot != null && root != null) root.removeView(playerRoot);
        playerRoot = null;
        playerControls = null;
        playerTopBar = null;
        playerBottomBar = null;
        playerTitle = null;
        playerCurrent = null;
        playerTotal = null;
        playerSeek = null;
        playerPlay = null;
        playerFlash = null;
        playerBusy = null;
        playerStage = null;
        playerTap = null;
        playerError = null;
        playerErrorCard = null;
        playerGestures = null;
        playerScaleGestures = null;
        cancelPreviewZoomAnimation();
        previewZoom = MIN_PREVIEW_ZOOM;
        previewPanX = 0f;
        previewPanY = 0f;
        currentItem = null;
        scrubbing = false;
        playIntent = false;
        playerPrepared = false;
        initialSeekMs = 0;
        controlsVisible = true;
        if (galleryPage != null) galleryPage.setVisibility(View.VISIBLE);
        applyInsets();
        reloadPending = false;
        loadVideos(false);
    }

    private TextView timeLabel() {
        TextView t = new TextView(this);
        t.setTextColor(0xCCFFFFFF);
        t.setTextSize(11.5f);
        t.setTypeface(GalleryStyle.MEDIUM);
        t.setFontFeatureSettings("tnum");
        t.setSingleLine(true);
        t.setText("0:00");
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setIncludeFontPadding(false);
        return t;
    }

    private GradientDrawable topScrim() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xC9000000, 0x00000000});
    }

    private GradientDrawable bottomScrim() {
        return new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xD9000000, 0x00000000});
    }

    // ------------------------------------------------------------------ helpers

    private void toast(String text) {
        if (!destroyed) Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private static float clampFloat(float value, float min, float max) {
        return value < min ? min : (value > max ? max : value);
    }
}
