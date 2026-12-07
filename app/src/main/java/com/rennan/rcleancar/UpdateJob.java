package com.rennan.rcleancar;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import java.util.concurrent.TimeUnit;

/** Confere atualizações a cada 3 horas e logo que a central liga, quando tiver internet. */
public class UpdateJob extends JobService {
    private static final int PERIODIC_ID = 1001;
    private static final int NOW_ID = 1002;

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        ComponentName cn = new ComponentName(c, UpdateJob.class);

        if (js.getPendingJob(PERIODIC_ID) == null) {
            js.schedule(new JobInfo.Builder(PERIODIC_ID, cn)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(TimeUnit.HOURS.toMillis(3))
                    .setPersisted(true)
                    .build());
        }
        // Uma checagem logo que tiver internet.
        js.schedule(new JobInfo.Builder(NOW_ID, cn)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(TimeUnit.SECONDS.toMillis(30))
                .build());
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        final Context app = getApplicationContext();
        new Thread(() -> {
            try {
                Updater.checkAndDownload(app);
            } catch (Exception ignored) {
                // Sem internet, sem Release ou assinatura errada: tenta de novo depois.
            }
            Updater.installPending(app, false);
            jobFinished(params, false);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
