package app.moodshare;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.job.JobScheduler;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = {29, 34})
public class WidgetTest {
    private final Context c = RuntimeEnvironment.getApplication();

    private static JSONObject pair(String id, String name) throws Exception {
        return new JSONObject().put("code", "ABCDEFGHJKLMNPQRSTUV").put("id", id).put("name", name).put("server", "https://example.invalid");
    }

    /** feed.json is real server output holding a mood encrypted by docs/app.js. */
    private static String feed() throws Exception {
        try (InputStream in = WidgetTest.class.getResourceAsStream("/feed.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private String text(View v, int id) { return ((TextView) v.findViewById(id)).getText().toString(); }

    @Test public void readsMoodEncryptedByWebApp() throws Exception {
        JSONObject mood = Feed.latest(feed(), pair("ME", "Sam"));
        assertEquals("Need a hug", mood.getString("label"));
        assertEquals("🤗", mood.getString("emoji"));
        assertEquals("Long day at work", mood.getString("note"));
    }

    @Test public void ignoresOwnMoodsAndWrongCode() throws Exception {
        assertNull(Feed.latest(feed(), pair("ME", "maya")));
        assertNull(Feed.latest(feed(), pair("ME", "Sam").put("code", "WRONG")));
        assertNull(Feed.latest("null", pair("ME", "Sam")));
    }

    @Test public void widgetShowsMood() throws Exception {
        long now = 1767100000000L; // Robolectric's clock starts in 1970
        SystemClock.setCurrentTimeMillis(now);
        View v = MoodWidget.views(c).apply(c, new FrameLayout(c));
        assertEquals("Tap to set up", text(v, R.id.label));
        JSONObject pair = pair("ME", "Sam");
        Store.savePair(c, pair);
        Store.saveMood(c, Feed.latest(feed(), pair).put("time", now / 1000), pair);
        v = MoodWidget.views(c).apply(c, new FrameLayout(c));
        assertEquals("Need a hug", text(v, R.id.label));
        assertTrue(text(v, R.id.who).matches("Maya · \\d+:\\d\\d.*"));
        Store.saveMood(c, Store.mood(c).put("time", now / 1000 + 1), pair);
        SystemClock.setCurrentTimeMillis(now + 2 * 86400000L);
        assertFalse(text(MoodWidget.views(c).apply(c, new FrameLayout(c)), R.id.who).contains(":"));
        String out = System.getenv("WIDGET_PNG");
        if (out != null) {
            int w = 150, h = 130;
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            v.layout(0, 0, w, h);
            Bitmap b = Bitmap.createBitmap(w * 3, h * 3, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(b);
            canvas.scale(3, 3);
            v.draw(canvas);
            try (FileOutputStream f = new FileOutputStream(new File(out))) { b.compress(Bitmap.CompressFormat.PNG, 100, f); }
        }
    }

    @Test public void olderMoodOrOldPairingNeverOverwrites() throws Exception {
        JSONObject pair = pair("ME", "Sam");
        Store.savePair(c, pair);
        Store.saveMood(c, new JSONObject().put("label", "new").put("time", 20), pair);
        Store.saveMood(c, new JSONObject().put("label", "old").put("time", 10), pair);
        assertEquals("new", Store.mood(c).getString("label"));
        Store.clear(c);
        Store.saveMood(c, new JSONObject().put("label", "late").put("time", 30), pair);
        assertNull(Store.mood(c));
    }

    @Test public void appOpensAndSchedulesChecks() throws Exception {
        Robolectric.buildActivity(MainActivity.class).setup();
        RefreshJob.schedule(c);
        assertEquals(2, c.getSystemService(JobScheduler.class).getAllPendingJobs().size());
        RefreshJob.cancel(c);
        assertEquals(0, c.getSystemService(JobScheduler.class).getAllPendingJobs().size());
    }

    @Test public void liveUpdatesRunOnlyWhilePaired() throws Exception {
        LiveService idle = Robolectric.buildService(LiveService.class).create().startCommand(0, 1).get();
        assertTrue(shadowOf(idle).isStoppedBySelf());
        Store.savePair(c, pair("ME", "Sam"));
        ServiceController<LiveService> live = Robolectric.buildService(LiveService.class).create().startCommand(0, 1);
        assertFalse(shadowOf(live.get()).isStoppedBySelf());
        assertNotNull(shadowOf(live.get()).getLastForegroundNotification());
        live.destroy();
    }
}
