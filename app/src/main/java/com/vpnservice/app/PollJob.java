package com.vpnservice.app;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Intent;

/** فحص دوري (كل 15 دقيقة) حتى لو التطبيق مسكّر */
public class PollJob extends JobService {
    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String j = StatusPoll.run(PollJob.this);
                    if (j != null && StatusClient.maintenance(j) && VpnSvc.running) {
                        startService(new Intent(PollJob.this, VpnSvc.class).setAction("stop"));
                    }
                } catch (Throwable ignored) { }
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return false; }
}
