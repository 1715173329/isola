package app.isola.probe.p1;

import android.content.Intent;
import android.os.IBinder;


import com.topjohnwu.superuser.ipc.RootService;

/** libsu RootService: runs in libsu's root process and serves the shared RootImpl. */
public class ProbeService extends RootService {
    @Override
    public IBinder onBind(Intent intent) {
        return new RootImpl();
    }
}
