package app.moodshare;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Resumes live updates after the phone restarts or the app is updated. */
public class StartReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent intent) {
        if (Store.pair(c) == null) return;
        RefreshJob.schedule(c);
        LiveService.start(c);
    }
}
