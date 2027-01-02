package app.tuba.teto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

// بتخلّي التلاوة شغالة والشاشة مطفية، وبتعرّف الموبايل إن فيه تلاوة شغالة (MediaSession):
// كده أزرار السماعة البلوتوث والعربية بتوصل لطُوبَى، واسم السورة بيظهر على شاشتها
public class AudioKeepService extends Service {
    interface Listener { void onMedia(String action); void onIdle(); }
    static AudioKeepService me;      // الخدمة وهي شغالة
    static Listener listener;        // الإضافة اللي بتوصّل الأزرار للتطبيق
    static boolean wantPaused;       // اتوقفت قبل ما الخدمة تلحق تبدأ
    private static final String CH = "tuba_quran";
    private static final int ID = 7;
    static final long IDLE_MS = 30 * 60 * 1000L; // واقفة مؤقتًا (أو في مكالمة): نستنى ٣٠ دقيقة عشان ترجع لوحدها أو زرار العربية يكمّل، وبعدها نقفل

    private PowerManager.WakeLock wl;
    private WifiManager.WifiLock wf;
    private MediaSession ms;
    private String title = "طُوبَى", text = "التلاوة شغالة";
    private boolean playing = true;
    private Bitmap art;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable idle = new Runnable() {
        @Override public void run() { if (listener != null) listener.onIdle(); stopSelf(); }
    };
    // السماعة أو العربية اتفصلت: نوقّف بدل ما الصوت يطلع من الموبايل
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction())) send("unplug"); }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    static void send(String action) { if (listener != null) listener.onMedia(action); }

    @Override
    public void onCreate() {
        super.onCreate();
        me = this;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null) {
            NotificationChannel c = new NotificationChannel(CH, "تلاوة القرآن", NotificationManager.IMPORTANCE_LOW);
            c.setShowBadge(false); nm.createNotificationChannel(c);
        }
        try {
            ms = new MediaSession(this, "tuba");
            ms.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { send("play"); }
                @Override public void onPause() { send("pause"); }
                @Override public void onStop() { send("pause"); }
                @Override public void onSkipToNext() { send("next"); }
                @Override public void onSkipToPrevious() { send("prev"); }
            }, h);
            if (Build.VERSION.SDK_INT < 26) ms.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            ms.setSessionActivity(openApp());
        } catch (Exception e) { ms = null; }
        try { registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)); } catch (Exception e) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String act = intent != null ? intent.getStringExtra("act") : null;
        if (act != null) { send(act); return START_NOT_STICKY; } // زرار من الإشعار
        if (intent != null && intent.getStringExtra("title") != null) title = intent.getStringExtra("title");
        if (intent != null && intent.getStringExtra("text") != null) text = intent.getStringExtra("text");
        playing = !wantPaused;
        refresh();
        Notification n = note();
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK); else startForeground(ID, n);
        return START_NOT_STICKY;
    }

    // تحديث والخدمة شغالة (من غير ما نبدأها تاني، عشان أندرويد بيمنع البدء والتطبيق في الخلفية)
    void update(String t, String x, boolean on) {
        if (t != null) title = t;
        if (x != null) text = x;
        playing = on;
        refresh();
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(ID, note()); } catch (Exception e) {}
    }

    boolean isPlaying() { return playing; }
    MediaSession session() { return ms; }

    private void refresh() {
        h.removeCallbacks(idle);
        if (playing) hold(); else { release(); h.postDelayed(idle, IDLE_MS); }
        if (ms == null) return;
        try {
            MediaMetadata.Builder m = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, text)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, "طُوبَى");
            if (icon() != null) m.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, icon());
            ms.setMetadata(m.build());
            ms.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP
                    | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, playing ? 1f : 0f)
                .build());
            ms.setActive(true);
        } catch (Exception e) {}
    }

    private Bitmap icon() {
        if (art != null) return art;
        try {
            Drawable d = getPackageManager().getApplicationIcon(getPackageName());
            Bitmap b = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 256, 256); d.draw(new Canvas(b)); art = b;
        } catch (Exception e) {}
        return art;
    }

    private PendingIntent openApp() {
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (open == null) open = new Intent();
        return PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification.Action button(int code, int icon, String label, String act) {
        Intent i = new Intent(this, AudioKeepService.class).putExtra("act", act);
        PendingIntent pi = PendingIntent.getService(this, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(icon, label, pi).build();
    }

    private Notification note() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        int icon = getResources().getIdentifier("ic_launcher_foreground", "mipmap", getPackageName());
        if (icon == 0) icon = getApplicationInfo().icon;
        if (icon == 0) icon = android.R.drawable.ic_media_play;
        b.setContentTitle(title).setContentText(text).setSmallIcon(icon).setContentIntent(openApp()).setOngoing(playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setShowWhen(false);
        b.addAction(button(1, android.R.drawable.ic_media_previous, "اللي قبله", "prev"));
        b.addAction(playing ? button(2, android.R.drawable.ic_media_pause, "وقّف", "pause") : button(3, android.R.drawable.ic_media_play, "شغّل", "play"));
        b.addAction(button(4, android.R.drawable.ic_media_next, "اللي بعده", "next"));
        if (ms != null) b.setStyle(new Notification.MediaStyle().setMediaSession(ms.getSessionToken()).setShowActionsInCompactView(0, 1, 2));
        return b.build();
    }

    private void hold() {
        try {
            if (wl == null) { wl = ((PowerManager) getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tuba:quran"); wl.setReferenceCounted(false); }
            wl.acquire(6 * 60 * 60 * 1000L);
        } catch (Exception e) {}
        try {
            if (wf == null) { wf = ((WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "tuba:quran"); wf.setReferenceCounted(false); }
            wf.acquire();
        } catch (Exception e) {}
    }

    private void release() {
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Exception e) {}
        try { if (wf != null && wf.isHeld()) wf.release(); } catch (Exception e) {}
    }

    @Override
    public void onDestroy() {
        me = null;
        h.removeCallbacks(idle);
        try { unregisterReceiver(noisy); } catch (Exception e) {}
        release();
        if (ms != null) { try { ms.setActive(false); ms.release(); } catch (Exception e) {} ms = null; }
        stopForeground(true);
        super.onDestroy();
    }
}
