package com.aborazan.orudi;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

/** Finds and opens a shop app (Ninja, Keeta). */
final class Launch {
    private Launch() {}

    static boolean open(Context c, String app) {
        String pkg = Prefs.pkg(c, app);
        Intent launch = pkg == null ? null : c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo ri : c.getPackageManager().queryIntentActivities(q, PackageManager.MATCH_ALL)) {
                String p = ri.activityInfo.packageName;
                CharSequence label = ri.loadLabel(c.getPackageManager());
                String l = label == null ? "" : label.toString().toLowerCase();
                boolean hit = app.equals(Prefs.appOf(c, p));
                for (String x : Prefs.appLabels(app)) if (l.contains(x)) hit = true;
                if (hit) {
                    Prefs.setPkg(c, app, p);
                    launch = c.getPackageManager().getLaunchIntentForPackage(p);
                    break;
                }
            }
        }
        if (launch == null) return false;
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(launch); return true; } catch (Exception e) { return false; }
    }
}
