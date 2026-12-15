package com.rennan.rcleancar;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Grade de apps (v0.7): primeiro os atalhos do carro (Telefone, Música, Waze, Mensagens,
 * Vídeos, Rádio, Android Auto, Aura), depois todos os apps. Toque abre; segurar abre os
 * detalhes do app.
 */
public class AppsActivity extends Activity {

    private final List<AppList.Entry> apps = new ArrayList<>();
    private BaseAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int pad = dp(16);
        GridView grid = new GridView(this);
        grid.setBackground(Wallpaper.make(this));
        grid.setPadding(pad, pad, pad, pad);
        grid.setClipToPadding(false);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(130));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(12));
        setContentView(grid);

        adapter = new BaseAdapter() {
            @Override public int getCount() { return apps.size(); }
            @Override public Object getItem(int i) { return apps.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                View v = convert != null ? convert
                        : LayoutInflater.from(AppsActivity.this).inflate(R.layout.item_app, parent, false);
                AppList.Entry e = apps.get(i);
                ((ImageView) v.findViewById(R.id.app_icon)).setImageDrawable(e.icon);
                ((TextView) v.findViewById(R.id.app_label)).setText(e.label);
                return v;
            }
        };
        grid.setAdapter(adapter);

        grid.setOnItemClickListener((p, v, i, id) -> {
            AppList.Entry e = apps.get(i);
            Intent it = e.intent != null ? e.intent : getPackageManager().getLaunchIntentForPackage(e.pkg);
            if (it != null) {
                try {
                    startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ignored) { }
            }
        });
        grid.setOnItemLongClickListener((p, v, i, id) -> {
            if (apps.get(i).intent != null) return false;
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + apps.get(i).pkg)));
            } catch (Exception ignored) { }
            return true;
        });

        new Thread(() -> {
            final List<AppList.Entry> loaded = new ArrayList<>(carShortcuts());
            loaded.addAll(AppList.load(getApplicationContext(), true));
            runOnUiThread(() -> {
                apps.clear();
                apps.addAll(loaded);
                adapter.notifyDataSetChanged();
            });
        }).start();
    }

    private List<AppList.Entry> carShortcuts() {
        Shortcuts sc = new Shortcuts(this);
        List<AppList.Entry> out = new ArrayList<>();
        String[] slots = {Shortcuts.PHONE, Shortcuts.MUSIC, Shortcuts.NAV, Shortcuts.MESSAGES,
                Shortcuts.VIDEOS, Shortcuts.RADIO, Shortcuts.AUTO};
        for (String slot : slots) {
            Intent it = sc.intentFor(slot);
            if (it == null) continue; // app não instalado (ex.: rádio de outra marca)
            out.add(new AppList.Entry(slot, sc.label(slot), sc.icon(slot), it));
        }
        out.add(new AppList.Entry("aura", getString(R.string.label_jarvis), getDrawable(R.drawable.ic_tile_aura),
                new Intent(this, AuraActivity.class)));
        return out;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
