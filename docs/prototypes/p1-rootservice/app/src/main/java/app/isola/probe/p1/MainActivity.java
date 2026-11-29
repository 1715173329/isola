package app.isola.probe.p1;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView tv = new TextView(this);
        tv.setText("Isola P1 probe: measuring. Results go to logcat tag P1.");
        tv.setPadding(48, 96, 48, 48);
        setContentView(tv);
        String mode = getIntent().getStringExtra("mode");
        final String m = mode == null ? "cold" : mode;
        new Thread(() -> {
            try {
                Probe.run(this, m);
            } catch (Throwable t) {
                Log.e(App.T, "FAIL " + Log.getStackTraceString(t));
            }
            Log.i(App.T, "DONE mode=" + m);
        }, "p1-probe").start();
    }
}
