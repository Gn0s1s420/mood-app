package app.moodshare;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.util.Date;

public class MoodWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager manager, int[] ids) {
        render(c);
        if (Store.pair(c) != null) RefreshJob.schedule(c);
    }

    static void render(Context c) {
        AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c, MoodWidget.class), views(c));
    }

    static RemoteViews views(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        JSONObject mood = Store.mood(c);
        String note = "";
        if (mood != null) {
            v.setTextViewText(R.id.who, mood.optString("name") + " · " + when(c, mood.optLong("time") * 1000));
            v.setTextViewText(R.id.emoji, mood.optString("emoji"));
            v.setTextViewText(R.id.label, mood.optString("label"));
            note = mood.optString("note");
        } else {
            v.setTextViewText(R.id.who, "Mood");
            v.setTextViewText(R.id.emoji, "💌");
            v.setTextViewText(R.id.label, Store.pair(c) == null ? "Tap to set up" : "No mood yet");
        }
        v.setTextViewText(R.id.note, note);
        v.setViewVisibility(R.id.note, note.isEmpty() ? View.GONE : View.VISIBLE);
        v.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return v;
    }

    /** A time for today, otherwise a date, so an old mood never looks current. */
    private static String when(Context c, long millis) {
        return DateUtils.isToday(millis) ? DateFormat.getTimeFormat(c).format(new Date(millis))
                : DateUtils.formatDateTime(c, millis, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH | DateUtils.FORMAT_NO_YEAR);
    }
}
