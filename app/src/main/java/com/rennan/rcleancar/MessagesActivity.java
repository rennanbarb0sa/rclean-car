package com.rennan.rcleancar;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Mensagens do WhatsApp/Telegram que chegaram na central: ouvir em voz alta e responder
 * falando. A resposta só é enviada depois de você confirmar o texto na tela.
 * Pela voz: "Aura, lê minhas mensagens" / "Aura, responde a Maria que já estou chegando".
 */
public class MessagesActivity extends Activity implements Messages.Listener {
    private static final int REQ_DICTATE = 11;

    private final List<Messages.Msg> items = new ArrayList<>();
    private BaseAdapter adapter;
    private TextView empty;
    private TextToSpeech tts;
    private boolean ttsReady;
    private Messages.Msg replyingTo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Wallpaper.make(this));
        root.setPadding(dp(18), dp(14), dp(18), dp(14));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(getString(R.string.msg_title), 24, R.color.text);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView readAll = pill(getString(R.string.msg_read_all));
        readAll.setOnClickListener(v -> readAllUnread());
        head.addView(readAll);
        TextView clear = pill(getString(R.string.msg_clear));
        clear.setOnClickListener(v -> {
            Messages.clear();
            refresh();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(10));
        head.addView(clear, lp);
        root.addView(head);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(dp(10));
        list.setClipToPadding(false);
        list.setPadding(0, dp(12), 0, 0);
        empty = text("", 17, R.color.text_secondary);
        empty.setGravity(Gravity.CENTER);
        root.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        list.setEmptyView(empty);
        setContentView(root);

        adapter = new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                return row(items.get(i));
            }
        };
        list.setAdapter(adapter);

        tts = new TextToSpeech(this, st -> {
            if (st == TextToSpeech.SUCCESS) {
                BrazilVoice.apply(tts);
                tts.setPitch(1.05f);
                ttsReady = true;
            }
        });

        if (!MediaListener.isEnabled(this)) {
            final Context app = getApplicationContext();
            new Thread(() -> {
                MediaListener.ensureEnabled(app);
                runOnUiThread(this::refresh);
            }).start();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Messages.setListener(this);
        refresh();
    }

    @Override
    protected void onPause() {
        Messages.setListener(null);
        if (tts != null) tts.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }

    @Override
    public void onChanged() {
        runOnUiThread(this::refresh);
    }

    private void refresh() {
        items.clear();
        items.addAll(Messages.all());
        adapter.notifyDataSetChanged();
        empty.setText(MediaListener.isEnabled(this) ? R.string.msg_empty : R.string.msg_no_access);
    }

    private View row(final Messages.Msg m) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(R.drawable.bg_glass_tile);
        card.setPadding(dp(16), dp(12), dp(12), dp(12));

        TextView avatar = text(initials(m.from), 18, R.color.bg);
        avatar.setGravity(Gravity.CENTER);
        avatar.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(m.read ? 0xFF8A7454 : getColor(R.color.accent));
        avatar.setBackground(circle);
        card.addView(avatar, new LinearLayout.LayoutParams(dp(46), dp(46)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), 0, dp(8), 0);
        TextView who = text(m.from, 17, R.color.text);
        who.setTypeface(m.read ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
        who.setMaxLines(1);
        TextView sub = text(m.appName() + " · " + DateUtils.getRelativeTimeSpanString(m.time), 11, R.color.text_secondary);
        TextView body = text(m.text, 15, R.color.text_secondary);
        body.setMaxLines(2);
        col.addView(who);
        col.addView(sub);
        col.addView(body);
        card.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView listen = pill(getString(R.string.msg_listen));
        listen.setOnClickListener(v -> {
            say(m.from + " diz: " + m.text);
            Messages.markRead(m);
            refresh();
        });
        card.addView(listen);
        if (m.reply != null) {
            TextView reply = pill(getString(R.string.msg_reply));
            reply.setOnClickListener(v -> dictateReply(m));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(dp(8));
            card.addView(reply, lp);
        }
        return card;
    }

    private void readAllUnread() {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        List<Messages.Msg> all = Messages.all();
        for (int i = all.size() - 1; i >= 0; i--) { // da mais antiga para a mais nova
            Messages.Msg m = all.get(i);
            if (m.read) continue;
            sb.append(m.from).append(" diz: ").append(m.text).append(". ");
            Messages.markRead(m);
            n++;
        }
        say(n == 0 ? getString(R.string.msg_none_unread) : sb.toString());
        refresh();
    }

    private void dictateReply(Messages.Msg m) {
        replyingTo = m;
        Intent it = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.msg_dictate, m.from));
        try {
            startActivityForResult(it, REQ_DICTATE);
        } catch (Exception e) {
            Toast.makeText(this, R.string.msg_no_dictation, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_DICTATE || resultCode != RESULT_OK || data == null || replyingTo == null) return;
        ArrayList<String> res = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (res == null || res.isEmpty()) return;
        final String text = res.get(0);
        final Messages.Msg m = replyingTo;
        // confirma antes de enviar: nada sai sem você ver o texto
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.msg_confirm_title, m.from))
                .setMessage("\"" + text + "\"")
                .setPositiveButton(R.string.msg_send, (d, w) -> {
                    boolean ok = Messages.reply(getApplicationContext(), m, text);
                    Toast.makeText(this, ok ? R.string.msg_sent : R.string.msg_send_fail, Toast.LENGTH_SHORT).show();
                    refresh();
                })
                .setNegativeButton(R.string.close, null)
                .show();
    }

    private void say(String s) {
        if (!ttsReady) return;
        Bundle b = new Bundle();
        b.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC);
        tts.speak(s, TextToSpeech.QUEUE_FLUSH, b, "msg");
    }

    private static String initials(String name) {
        String[] parts = name.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (!p.isEmpty() && Character.isLetterOrDigit(p.charAt(0))) sb.append(Character.toUpperCase(p.charAt(0)));
            if (sb.length() == 2) break;
        }
        return sb.length() == 0 ? "?" : sb.toString();
    }

    private TextView text(String s, float sp, int colorRes) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(getColor(colorRes));
        return t;
    }

    private TextView pill(String s) {
        TextView t = text(s, 14, R.color.bg);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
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
