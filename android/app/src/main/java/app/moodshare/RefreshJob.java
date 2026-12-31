package app.moodshare;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

/** Checks for a new mood about every 15 minutes, the shortest interval Android allows. */
public class RefreshJob extends JobService {
    private static final int PERIODIC = 1;
    private static final int NOW = 2;

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        ComponentName job = new ComponentName(c, RefreshJob.class);
        // Rescheduling would restart the 15 minutes, so leave an existing job alone.
        if (js.getPendingJob(PERIODIC) == null) {
            js.schedule(new JobInfo.Builder(PERIODIC, job).setPeriodic(15 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build());
        }
        js.schedule(new JobInfo.Builder(NOW, job).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
    }

    static void cancel(Context c) { c.getSystemService(JobScheduler.class).cancelAll(); }

    @Override public boolean onStartJob(JobParameters params) {
        JSONObject pair = Store.pair(this);
        if (pair == null) return false;
        LiveService.start(this); // in case the phone stopped it
        new Thread(() -> {
            boolean failed = false;
            try {
                JSONObject mood = Feed.fetch(pair);
                if (mood != null) Store.saveMood(this, mood, pair);
                MoodWidget.render(this);
            } catch (Exception e) {
                Log.w("Mood", "Refresh failed: " + e.getClass().getSimpleName());
                failed = true;
            }
            jobFinished(params, failed && params.getJobId() == NOW);
        }).start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) { return true; }
}
