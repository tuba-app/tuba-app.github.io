package app.tuba.teto;

import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.WebView;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

// يخلّي التلاوة شغالة والشاشة مقفولة: خدمة في المقدمة + نمنع الـ WebView إنه يهدى لما التطبيق يختفي
@CapacitorPlugin(name = "KeepAlive")
public class KeepAlivePlugin extends Plugin {
    private boolean on = false, away = false;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable keep = new Runnable() {
        @Override public void run() {
            if (!on) return;
            try {
                WebView v = getBridge().getWebView();
                v.dispatchWindowVisibilityChanged(View.VISIBLE);
                v.resumeTimers();
                v.onResume();
            } catch (Exception e) {}
            h.removeCallbacks(this); h.postDelayed(this, 1000);
        }
    };

    // أزرار السماعة والعربية والإشعار: بنصحّي الـ WebView ونبعتله الزرار (التطبيق بيسمع حدث "media")
    @Override
    public void load() {
        AudioKeepService.listener = new AudioKeepService.Listener() {
            @Override public void onMedia(final String action) {
                h.post(new Runnable() { @Override public void run() {
                    if (on && away) keep.run();
                    notifyListeners("media", new JSObject().put("action", action));
                } });
            }
            @Override public void onIdle() { on = false; h.removeCallbacks(keep); }
        };
    }

    @PluginMethod
    public void start(PluginCall call) {
        String title = call.getString("title", "طُوبَى"), text = call.getString("text", "التلاوة شغالة");
        AudioKeepService.wantPaused = false;
        AudioKeepService s = AudioKeepService.me;
        if (s != null) { on = true; s.update(title, text, true); call.resolve(); return; }
        Intent i = new Intent(getContext(), AudioKeepService.class);
        i.putExtra("title", title);
        i.putExtra("text", text);
        try {
            if (Build.VERSION.SDK_INT >= 26) getContext().startForegroundService(i); else getContext().startService(i);
            on = true;
        } catch (Exception e) { call.reject(e.getMessage()); return; }
        call.resolve();
    }

    // وقف مؤقت: الخدمة بتفضل شوية عشان ▶ من العربية أو السماعة يكمّل
    @PluginMethod
    public void pause(PluginCall call) {
        AudioKeepService.wantPaused = true;
        AudioKeepService s = AudioKeepService.me;
        if (s != null) s.update(null, null, false);
        call.resolve();
    }

    @PluginMethod
    public void stop(PluginCall call) {
        on = false; h.removeCallbacks(keep);
        try { getContext().stopService(new Intent(getContext(), AudioKeepService.class)); } catch (Exception e) {}
        call.resolve();
    }

    @Override protected void handleOnPause() { away = true; if (on) { h.removeCallbacks(keep); h.postDelayed(keep, 300); } }
    @Override protected void handleOnStop() { away = true; if (on) { h.removeCallbacks(keep); h.postDelayed(keep, 300); } }
    @Override protected void handleOnResume() { away = false; h.removeCallbacks(keep); }
    @Override protected void handleOnDestroy() { on = false; h.removeCallbacks(keep); AudioKeepService.listener = null; try { getContext().stopService(new Intent(getContext(), AudioKeepService.class)); } catch (Exception e) {} }
}
