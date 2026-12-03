package se.habets.watchy;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

final class WatchNotifications {
    private static final String CHANNEL = "watch_checkins";
    private static final int CHECK_IN = 1;

    static void createChannel(Context context) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Watch check-ins",
            NotificationManager.IMPORTANCE_DEFAULT);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    static void checkIn(Context context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            return;

        createChannel(context);
        Intent openApp = new Intent(context, Messages.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent open = PendingIntent.getActivity(context, 0, openApp, PendingIntent.FLAG_IMMUTABLE);
        Notification alert = new Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_watch_alert)
            .setContentTitle("Watchy checked in")
            .setContentText("The watch requested a sync.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build();
        context.getSystemService(NotificationManager.class).notify(CHECK_IN, alert);
    }

    private WatchNotifications() {}
}
