package dev.procam.proto;

import android.content.Context;

/** Holds the application context for background asset loading. */
final class AppContextHolder {
    private static volatile Context context;

    private AppContextHolder() {
    }

    static void init(Context c) {
        context = c.getApplicationContext();
    }

    static Context get() {
        return context;
    }
}
