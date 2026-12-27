package app.smartalarm.extension;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.util.Log;
import android.view.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Experimental Band 10 bridge. Does not play audio, take audio focus, or expose a receiver. */
public final class BandAlarmBridge {
    private static final String TAG = "SmartAlarmBand";
    private static final String GUARD = "jp.tanyu.SmartAlarm.AlarmKlaxonStopGuard";
    private static final String SERVICE = "jp.tanyu.SmartAlarm.AlarmKlaxon";
    private static final String RECEIVER = "jp.tanyu.SmartAlarm.AlarmDirectStopReceiver";
    private static final String ID = "alarmid";
    private static final String SESSION = "alarm_klaxon_session_id";
    private static final String ACTION = "app.smartalarm.extension.BAND_STOP";
    private static final Object LOCK = new Object();
    private static Bridge active;

    private BandAlarmBridge() {}

    // Both configuration and lifecycle remain inside the alarm app.
    public static void start(Context owner, Intent source) {
        try {
            if (Build.VERSION.SDK_INT < 28 || owner == null || source == null
                    || !SERVICE.equals(owner.getClass().getName())) return;
            final String id = source.getStringExtra(ID);
            final String token = source.getStringExtra(SESSION);
            if (!isCurrent(id, token)) return;
            Context app = owner.getApplicationContext();
            if (!PreferenceManager.getDefaultSharedPreferences(app)
                    .getBoolean("keysmartwatchnoti", false)) return;
            synchronized (LOCK) {
                if (active != null && active.owner == owner && token.equals(active.token)) return;
                releaseLocked();
                Bridge bridge = new Bridge(owner, app, source, id, token);
                active = bridge;
                try {
                    bridge.activate();
                    Log.i(TAG, "Band control enabled");
                } catch (RuntimeException | LinkageError error) {
                    releaseLocked();
                    Log.w(TAG, "Band control unavailable", error);
                }
            }
        } catch (RuntimeException | LinkageError error) {
            // Optional bridge must never interfere with the ordinary alarm.
            Log.w(TAG, "Could not start band control", error);
        }
    }

    // Fails closed if the version-specific guard is unavailable or the session has changed.
    private static boolean isCurrent(String id, String token) {
        if (id == null || token == null || token.isEmpty()) return false;
        try {
            Class<?> kind = Class.forName(GUARD);
            Field field = kind.getDeclaredField("a");
            field.setAccessible(true);
            Object state = field.get(null);
            Method method = state.getClass().getDeclaredMethod("sessionForAlarm", String.class);
            method.setAccessible(true);
            return token.equals(method.invoke(state, id));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Log.w(TAG, "Alarm session could not be verified", error);
            return false;
        }
    }

    // Only the custom action is checked here; all original stop flows are unchanged.
    public static boolean allowReceiver(Intent intent) {
        if (intent == null || !ACTION.equals(intent.getAction())) return true;
        try {
            synchronized (LOCK) {
                return active != null && active.token.equals(intent.getStringExtra(SESSION))
                        && active.id.equals(intent.getStringExtra(ID))
                        && isCurrent(active.id, active.token);
            }
        } catch (RuntimeException | LinkageError error) {
            return false;
        }
    }

    public static void stopSession(String token) {
        synchronized (LOCK) {
            if (active != null && active.token.equals(token)) releaseLocked();
        }
    }

    public static void destroy(Context owner) {
        synchronized (LOCK) {
            if (active != null && active.owner == owner) releaseLocked();
        }
    }

    private static void releaseLocked() {
        Bridge old = active;
        active = null;
        if (old == null) return;
        try {
            old.media.setActive(false);
        } catch (RuntimeException | LinkageError ignored) { }
        try {
            old.media.release();
        } catch (RuntimeException | LinkageError ignored) { }
    }

    private static final class Bridge extends MediaSession.Callback {
        final Context owner;
        final Context app;
        final String id, token;
        final Intent stop;
        final MediaSession media;
        long lastRequest = -2000;

        Bridge(Context owner, Context app, Intent source, String id, String token) {
            this.owner = owner;
            this.app = app;
            this.id = id;
            this.token = token;
            // Match the app's existing direct stop intent, preserving history identity.
            stop = new Intent(ACTION)
                    .setComponent(new ComponentName(app.getPackageName(), RECEIVER))
                    .putExtra(ID, id).putExtra(SESSION, token);
            for (String key : new String[]{"alarm_history_token", "alarm_history_kind"}) {
                if (source.hasExtra(key)) stop.putExtra(key, source.getStringExtra(key));
            }
            stop.putExtra("alarm_history_scheduled",
                    source.getLongExtra("alarm_history_scheduled", 0L));
            media = new MediaSession(app, "SmartAlarmBand");
        }

        void activate() {
            media.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                    | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            // Do not register a media button receiver that could launch us after the alarm.
            media.setMediaButtonReceiver((PendingIntent) null);
            media.setCallback(this, new Handler(Looper.getMainLooper()));
            media.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "アラーム停止：一時停止ボタン")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Smart Alarm")
                    .build());
            media.setPlaybackState(new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP
                            | PlaybackState.ACTION_PLAY_PAUSE)
                    .setState(PlaybackState.STATE_PLAYING, 0L, 1.0f)
                    .build());
            media.setActive(true);
        }

        private boolean trustedController() {
            try {
                String pkg = media.getCurrentControllerInfo().getPackageName();
                // Mi Fitness direct transport controls, or Android's mediated media-key route.
                // The latter cannot distinguish a band from other system media key sources.
                return "com.xiaomi.wearable".equals(pkg) || "android".equals(pkg);
            } catch (RuntimeException | LinkageError error) {
                return false;
            }
        }

        private void requestStop() {
            try {
                if (!trustedController()) return;
                synchronized (LOCK) {
                    if (active != this) return;
                    if (!isCurrent(id, token)) {
                        releaseLocked();
                        return;
                    }
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastRequest < 2000L) return;
                    lastRequest = now;
                    app.sendBroadcast(new Intent(stop));
                    Log.i(TAG, "Band stop requested");
                }
            } catch (RuntimeException | LinkageError error) {
                Log.w(TAG, "Band stop failed; ordinary stop remains available", error);
            }
        }

        @Override public void onPause() { requestStop(); }
        @Override public void onStop() { requestStop(); }

        @Override public boolean onMediaButtonEvent(Intent event) {
            if (event == null) return false;
            KeyEvent key = event.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (key == null) return false;
            int code = key.getKeyCode();
            if (code != KeyEvent.KEYCODE_MEDIA_PAUSE && code != KeyEvent.KEYCODE_MEDIA_STOP
                    && code != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false;
            if (!trustedController()) return false;
            if (key.getAction() == KeyEvent.ACTION_DOWN && key.getRepeatCount() == 0) requestStop();
            return true;
        }
    }
}
