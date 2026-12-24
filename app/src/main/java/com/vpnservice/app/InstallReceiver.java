package com.vpnservice.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

public class InstallReceiver extends BroadcastReceiver {
    @SuppressWarnings("deprecation")
    @Override
    public void onReceive(Context c, Intent i) {
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        if (st == PackageInstaller.STATUS_SUCCESS || st == PackageInstaller.STATUS_FAILURE_ABORTED) return;
        String m;
        if (st == PackageInstaller.STATUS_FAILURE_CONFLICT) m = "توقيع النسخة الجديدة مختلف عن المنصبة";
        else if (st == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) m = "هذا الموبايل ما يدعم النسخة";
        else if (st == PackageInstaller.STATUS_FAILURE_STORAGE) m = "ماكو مساحة كافية";
        else m = "فشل التثبيت: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        Toast.makeText(c, m, Toast.LENGTH_LONG).show();
    }
}
