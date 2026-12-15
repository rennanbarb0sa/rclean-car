package com.rennan.rcleancar;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Lista dos apps que aparecem na gaveta (têm ícone de abrir). */
final class AppList {
    private AppList() {}

    static final class Entry {
        final String pkg;
        final String label;
        final Drawable icon;
        /** Atalho próprio do RClean Car (Telefone, Mensagens...); null = app instalado. */
        final Intent intent;

        Entry(String pkg, String label, Drawable icon) {
            this(pkg, label, icon, null);
        }

        Entry(String pkg, String label, Drawable icon, Intent intent) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
            this.intent = intent;
        }
    }

    static List<Entry> load(Context c, boolean withIcons) {
        PackageManager pm = c.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> found = pm.queryIntentActivities(main, 0);
        Set<String> seen = new HashSet<>();
        List<Entry> out = new ArrayList<>();
        for (ResolveInfo ri : found) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(c.getPackageName()) || !seen.add(pkg)) continue;
            String label = ri.loadLabel(pm).toString();
            out.add(new Entry(pkg, label, withIcons ? ri.loadIcon(pm) : null));
        }
        final Collator collator = Collator.getInstance(new Locale("pt", "BR"));
        out.sort((a, b) -> collator.compare(a.label, b.label));
        return out;
    }

    static boolean isInstalled(Context c, String pkg) {
        if (pkg == null) return false;
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static String labelOf(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    static Drawable iconOf(Context c, String pkg) {
        try {
            return c.getPackageManager().getApplicationIcon(pkg);
        } catch (Exception e) {
            return null;
        }
    }
}
