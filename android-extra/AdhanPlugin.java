package app.tuba.teto;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

// علامة للصفحة إن النسخة دي جواها ملفات الأذان (res/raw/adhan و res/raw/adhan_fajr)،
// فتنبيه الصلاة يأذّن بنفسه حتى والتطبيق مقفول. النسخ القديمة مفيهاش العلامة دي، فبتفضل على صوت الموبايل العادي.
@CapacitorPlugin(name = "Adhan")
public class AdhanPlugin extends Plugin {
    @PluginMethod
    public void info(PluginCall call) {
        boolean ok = true;
        for (String n : new String[] { "adhan", "adhan_fajr" })
            if (getContext().getResources().getIdentifier(n, "raw", getContext().getPackageName()) == 0) ok = false;
        JSObject r = new JSObject(); r.put("sound", ok); call.resolve(r);
    }
}
