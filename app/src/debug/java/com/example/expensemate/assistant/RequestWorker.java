package com.example.expensemate.assistant;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.work.ExistingWorkPolicy;
import androidx.work.ForegroundInfo;
import androidx.work.OneTimeWorkRequest;
import androidx.work.OutOfQuotaPolicy;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.expensemate.AppServices;
import com.example.expensemate.MainActivity;
import com.example.expensemate.R;

import java.util.concurrent.atomic.AtomicInteger;

/** Fetches what Claude asked for, does it, and sends the answers back. */
public class RequestWorker extends Worker {
    private static final String TAG = "AssistantRequests";
    private static final String WORK = "assistant-requests";
    private static final String CHANNEL = "assistant";
    private static final int WORKING_ID = 7100;
    private static final int READ_ID = 7101;
    // Each change keeps its own notification; reads replace one another
    private static final AtomicInteger NEXT_CHANGE_ID = new AtomicInteger(7200);

    public RequestWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    static void start(Context context) {
        // Appended, not kept: a request can arrive just after a running worker found nothing more to do
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE,
                new OneTimeWorkRequest.Builder(RequestWorker.class)
                        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                        .build());
    }

    static boolean canNotify(Context context) {
        createChannel(context);
        NotificationChannel channel = context.getSystemService(NotificationManager.class)
                .getNotificationChannel(CHANNEL);
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
                && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        LinkState link = new LinkState(context);
        if (!link.isOn()) {
            return Result.success();
        }
        long started = SystemClock.elapsedRealtime();
        try {
            RelayClient relay = new RelayClient(link.url(), link.credential());
            AssistantTools tools = new AssistantTools(AppServices.forAssistant(context));
            new RequestRunner(relay, tools::run, (tool, notice) -> show(context, tool, notice),
                    () -> link.isOn() && canNotify(context), SystemClock::elapsedRealtime, 500).runAll();
            // After the requests, which someone is waiting for
            String token = link.newPushToken();
            if (token != null) {
                relay.setPushToken(token);
                link.setNewPushToken(null);
            }
            Log.i(TAG, "Finished in " + (SystemClock.elapsedRealtime() - started) + " ms");
        } catch (Exception e) {
            // Never tried again from here: by then nobody would be waiting for the answer
            Log.w(TAG, "Could not serve requests: " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
        return Result.success();
    }

    /** Android 11 and earlier run urgent work as a foreground service, which has to show this. */
    @NonNull
    @Override
    public ForegroundInfo getForegroundInfo() {
        createChannel(getApplicationContext());
        return new ForegroundInfo(WORKING_ID, notification(getApplicationContext(), "Answering Claude"));
    }

    @SuppressLint("MissingPermission") // canNotify was checked before the request ran
    private static void show(Context context, String tool, String notice) {
        int id = AssistantTools.ADD_TRANSACTION.equals(tool) ? NEXT_CHANGE_ID.getAndIncrement() : READ_ID;
        NotificationManagerCompat.from(context).notify(id, notification(context, notice));
    }

    private static Notification notification(Context context, String text) {
        PendingIntent open = PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_bolt)
                .setContentTitle("Claude")
                .setContentText(text)
                .setContentIntent(open)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .build();
    }

    private static void createChannel(Context context) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Claude access",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("What Claude read or changed");
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }
}
