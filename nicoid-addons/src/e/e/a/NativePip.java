package e.e.a;

import android.app.Activity;
import android.app.Application;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.preference.PreferenceManager;
import android.util.Log;
import android.util.Rational;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

public final class NativePip {
    private static final String SWITCH_POLICY = "app_switch_playback";
    private static final String POLICY = "android_pip";
    private static final int PLAYER = 0x7f0801d0;
    private static final int VIDEO_LAYOUT = 0x7f0801cf;
    private static final int VIDEO = 0x7f0801ce;
    private static final int COMMENTS = 0x7f08006e;
    private static final Map<Activity, LayoutState> layouts = new WeakHashMap<>();

    private NativePip() {}

    private static boolean supported(Activity activity) {
        return Build.VERSION.SDK_INT >= 26
            && activity.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }

    private static boolean selected(Activity activity) {
        return POLICY.equals(PreferenceManager.getDefaultSharedPreferences(activity)
            .getString(SWITCH_POLICY, "none"));
    }

    public static void addSetting(PreferenceActivity activity) {
        Preference preference = activity.findPreference(SWITCH_POLICY);
        if (!(preference instanceof ListPreference) || !supported(activity)) return;
        ListPreference list = (ListPreference) preference;
        if (list.findIndexOfValue(POLICY) >= 0) return;

        String language = PreferenceManager.getDefaultSharedPreferences(activity).getString("app_lang", "0");
        if ("-1".equals(language)) {
            String systemLanguage = Locale.getDefault().getLanguage();
            language = "ja".equals(systemLanguage) ? "0" : "zh".equals(systemLanguage) ? "2" : "1";
        }
        String label = "Android標準のピクチャー イン ピクチャー";
        if ("1".equals(language)) label = "Android picture-in-picture";
        if ("2".equals(language)) label = "Android 画中画";
        CharSequence[] entries = list.getEntries();
        CharSequence[] values = list.getEntryValues();
        entries = Arrays.copyOf(entries, entries.length + 1);
        values = Arrays.copyOf(values, values.length + 1);
        entries[entries.length - 1] = label;
        values[values.length - 1] = POLICY;
        list.setEntries(entries);
        list.setEntryValues(values);
        if (POLICY.equals(list.getValue())) list.setSummary(label);
    }

    public static void attach(Activity activity) {
        if (Build.VERSION.SDK_INT >= 31 && supported(activity)) Api31.attach(activity);
    }

    public static boolean leave(Activity activity) {
        if (!selected(activity)) return false;
        if (Build.VERSION.SDK_INT < 31 && supported(activity) && !activity.isFinishing()) {
            View player = activity.findViewById(PLAYER);
            Rect bounds = new Rect();
            if (playing(player) && player.getGlobalVisibleRect(bounds) && !bounds.isEmpty()) {
                Api26.enter(activity, bounds);
            }
        }
        return true;
    }

    public static void disarm(Activity activity) {
        if (Build.VERSION.SDK_INT >= 31 && selected(activity) && supported(activity)) Api31.disarm(activity);
    }

    public static Intent playerLaunch(Activity activity, Intent intent) {
        if (intent == null || !selected(activity)) return intent;
        disarm(activity);
        return new Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION);
    }

    public static void updateLayout(Activity activity) {
        if (supported(activity)) Api26.updateLayout(activity);
    }

    private static Method isPlaying;

    private static boolean playing(View player) {
        if (player == null || !player.isShown()) return false;
        try {
            if (isPlaying == null) isPlaying = player.getClass().getMethod("isPlaying");
            return Boolean.TRUE.equals(isPlaying.invoke(player));
        } catch (ReflectiveOperationException error) {
            Log.d("nicoid-pip", "Player state unavailable", error);
            return false;
        }
    }

    private static Rational aspect(Rect bounds) {
        Rational aspect = new Rational(bounds.width(), bounds.height());
        if (aspect.doubleValue() > 2.39 || aspect.doubleValue() < 1.0 / 2.39) {
            return new Rational(16, 9);
        }
        return aspect;
    }

    private static final class Api31 implements Application.ActivityLifecycleCallbacks, Runnable {
        private static final Map<Activity, java.lang.ref.WeakReference<Api31>> trackers = new WeakHashMap<>();
        private final Activity activity;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Rect lastBounds = new Rect();
        private final Rect bounds = new Rect();
        private boolean armed;
        private boolean resumed;

        private Api31(Activity activity) {
            this.activity = activity;
        }

        static void attach(Activity activity) {
            Api31 tracker = new Api31(activity);
            trackers.put(activity, new java.lang.ref.WeakReference<>(tracker));
            activity.registerActivityLifecycleCallbacks(tracker);
        }

        static void disarm(Activity activity) {
            java.lang.ref.WeakReference<Api31> reference = trackers.get(activity);
            Api31 tracker = reference == null ? null : reference.get();
            if (tracker != null && tracker.armed) {
                tracker.handler.removeCallbacks(tracker);
                tracker.configure(false);
                // Resume observation if this action stayed on the player screen.
                tracker.handler.postDelayed(tracker, 350);
            }
        }

        private void configure(boolean enabled) {
            if (armed == enabled && (!enabled || bounds.equals(lastBounds))) return;
            PictureInPictureParams.Builder params = new PictureInPictureParams.Builder().setAutoEnterEnabled(enabled);
            if (enabled) params.setSourceRectHint(bounds).setAspectRatio(aspect(bounds));
            try {
                activity.setPictureInPictureParams(params.build());
                armed = enabled;
                if (enabled) lastBounds.set(bounds);
            } catch (IllegalStateException | IllegalArgumentException | SecurityException error) {
                Log.d("nicoid-pip", "Could not configure picture-in-picture", error);
            }
        }

        @Override public void run() {
            if (!resumed || activity.isFinishing() || !selected(activity)) {
                configure(false);
                return;
            }
            if (!activity.isInPictureInPictureMode()) {
                View player = activity.findViewById(PLAYER);
                configure(playing(player) && player.getGlobalVisibleRect(bounds) && !bounds.isEmpty());
            }
            // The original VideoView does not expose one unified playback callback.
            handler.postDelayed(this, 200);
        }

        @Override public void onActivityResumed(Activity ignored) {
            resumed = true;
            handler.removeCallbacks(this);
            run();
        }

        @Override public void onActivityPaused(Activity ignored) {
            resumed = false;
            handler.removeCallbacks(this);
        }
        @Override public void onActivityStopped(Activity ignored) { configure(false); }
        @Override public void onActivityDestroyed(Activity ignored) {
            handler.removeCallbacks(this);
            trackers.remove(activity);
            activity.unregisterActivityLifecycleCallbacks(this);
        }

        @Override public void onActivityCreated(Activity ignored, Bundle state) {}
        @Override public void onActivityStarted(Activity ignored) {}
        @Override public void onActivitySaveInstanceState(Activity ignored, Bundle state) {}
    }

    private static final class Api26 {
        static void enter(Activity activity, Rect bounds) {
            if (activity.isInPictureInPictureMode()) return;
            try {
                activity.enterPictureInPictureMode(new PictureInPictureParams.Builder()
                    .setAspectRatio(aspect(bounds)).setSourceRectHint(bounds).build());
            } catch (IllegalStateException | IllegalArgumentException | SecurityException error) {
                Log.d("nicoid-pip", "Picture-in-picture unavailable", error);
            }
        }

        static void updateLayout(Activity activity) {
            if (!activity.isInPictureInPictureMode()) {
                LayoutState state = layouts.remove(activity);
                if (state != null) state.restore();
                return;
            }
            View frame = activity.findViewById(VIDEO_LAYOUT);
            if (!(frame instanceof ViewGroup)) return;
            LayoutState state = layouts.get(activity);
            if (state == null) {
                state = new LayoutState();
                layouts.put(activity, state);
            }
            ViewGroup videoFrame = (ViewGroup) frame;
            state.fill(videoFrame);
            for (int i = 0; i < videoFrame.getChildCount(); i++) {
                View child = videoFrame.getChildAt(i);
                if (child.getId() == VIDEO || child.getId() == COMMENTS) {
                    state.fill(child);
                } else {
                    state.hide(child);
                }
            }

            View content = activity.findViewById(android.R.id.content);
            View branch = videoFrame;
            while (branch != content && branch.getParent() instanceof ViewGroup) {
                ViewGroup parent = (ViewGroup) branch.getParent();
                for (int i = 0; i < parent.getChildCount(); i++) {
                    View child = parent.getChildAt(i);
                    if (child != branch) state.hide(child);
                }
                branch = parent;
            }
        }
    }

    private static final class LayoutState {
        private final Map<View, Float> alpha = new WeakHashMap<>();
        private final Map<View, int[]> dimensions = new WeakHashMap<>();

        void fill(View view) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params == null || (params.width == -1 && params.height == -1)) return;
            if (!dimensions.containsKey(view)) dimensions.put(view, new int[]{params.width, params.height});
            params.width = ViewGroup.LayoutParams.MATCH_PARENT;
            params.height = ViewGroup.LayoutParams.MATCH_PARENT;
            view.setLayoutParams(params);
        }

        void hide(View view) {
            if (!alpha.containsKey(view)) alpha.put(view, view.getAlpha());
            view.setAlpha(0);
        }

        void restore() {
            for (Map.Entry<View, Float> entry : alpha.entrySet()) {
                entry.getKey().setAlpha(entry.getValue());
            }
            for (Map.Entry<View, int[]> entry : dimensions.entrySet()) {
                View view = entry.getKey();
                ViewGroup.LayoutParams params = view.getLayoutParams();
                if (params == null) continue;
                params.width = entry.getValue()[0];
                params.height = entry.getValue()[1];
                view.setLayoutParams(params);
            }
        }
    }
}
