package com.rennan.rcleancar;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Telefone com os contatos favoritos em botões grandes (os mesmos que a Aura usa para
 * "liga pra mãe"). Toque liga; o teclado abre o discador da central.
 */
public class PhoneActivity extends Activity {
    private static final int[] COLORS = {0xFFF5B841, 0xFF34C759, 0xFF33CCFF, 0xFFE07A1F, 0xFFC2386B, 0xFF8E5BD6};

    private GridLayout grid;
    private TextView empty;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Wallpaper.make(this));
        root.setPadding(dp(18), dp(14), dp(18), dp(14));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(getString(R.string.phone_title), 24, getColor(R.color.text));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView keypad = pill(getString(R.string.phone_keypad));
        keypad.setOnClickListener(v -> start(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:"))));
        head.addView(keypad);
        TextView edit = pill(getString(R.string.phone_edit));
        edit.setOnClickListener(v -> start(new Intent(this, AuraSettingsActivity.class)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(10));
        head.addView(edit, lp);
        root.addView(head);

        TextView hint = text(getString(R.string.phone_hint), 13, getColor(R.color.text_secondary));
        hint.setPadding(0, dp(4), 0, dp(12));
        root.addView(hint);

        empty = text(getString(R.string.phone_empty), 17, getColor(R.color.text_secondary));
        empty.setGravity(Gravity.CENTER);
        root.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        ScrollView scroll = new ScrollView(this);
        grid = new GridLayout(this);
        grid.setColumnCount(4);
        scroll.addView(grid);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        fill();
    }

    private void fill() {
        grid.removeAllViews();
        List<Aura.Contact> list = Aura.contacts(this);
        empty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        grid.setVisibility(list.isEmpty() ? View.GONE : View.VISIBLE);
        for (int i = 0; i < list.size(); i++) {
            final Aura.Contact c = list.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackgroundResource(R.drawable.bg_glass_tile);
            card.setPadding(dp(8), dp(16), dp(8), dp(14));
            card.setClickable(true);
            card.setForeground(getDrawable(android.R.drawable.list_selector_background));
            card.setOnClickListener(v -> CommandRouter.call(getApplicationContext(), c.number));

            TextView avatar = text(initial(c.name), 26, 0xFF160F07);
            avatar.setGravity(Gravity.CENTER);
            avatar.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(COLORS[i % COLORS.length]);
            avatar.setBackground(circle);
            card.addView(avatar, new LinearLayout.LayoutParams(dp(64), dp(64)));

            TextView name = text(c.name, 16, getColor(R.color.text));
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(1);
            name.setPadding(0, dp(8), 0, 0);
            card.addView(name);
            TextView num = text(c.number, 12, getColor(R.color.text_secondary));
            num.setGravity(Gravity.CENTER);
            num.setMaxLines(1);
            card.addView(num);

            GridLayout.LayoutParams glp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            glp.width = 0;
            glp.setMargins(dp(6), dp(6), dp(6), dp(6));
            grid.addView(card, glp);
        }
    }

    private static String initial(String name) {
        String n = name.trim();
        return n.isEmpty() ? "?" : n.substring(0, 1).toUpperCase();
    }

    private void start(Intent it) {
        try {
            startActivity(it);
        } catch (Exception ignored) { }
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private TextView pill(String s) {
        TextView t = text(s, 14, getColor(R.color.bg));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(20));
        g.setColor(getColor(R.color.accent));
        t.setBackground(g);
        t.setPadding(dp(16), dp(10), dp(16), dp(10));
        t.setClickable(true);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
