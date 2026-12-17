package com.rennan.aura;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Microfone (16 kHz) e alto-falante (24 kHz) da Aura.
 *
 * O microfone usa a fonte de "chamada de voz", que liga o cancelamento de eco do
 * celular. Mesmo assim, a {@link Sessao} não manda o microfone enquanto a Aura fala
 * (o som do carro voltaria para o microfone).
 */
final class AuraAudio {

    interface MicListener {
        /** Chamado fora da thread principal, a cada 100 ms. {@code nivel}: 0..1. */
        void onMic(byte[] pcm, int len, float nivel);
    }

    static final int MIC_RATE = 16000;
    static final int OUT_RATE = 24000;

    // ---------- microfone ----------

    private AudioRecord rec;
    private Thread micThread;
    private volatile boolean micOn;
    private AcousticEchoCanceler aec;
    private NoiseSuppressor ns;

    boolean startMic(final MicListener l) {
        int min = AudioRecord.getMinBufferSize(MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int size = Math.max(min, MIC_RATE * 2 / 2); // 0,5 s
        rec = open(MediaRecorder.AudioSource.VOICE_COMMUNICATION, size);
        if (rec == null) rec = open(MediaRecorder.AudioSource.MIC, size);
        if (rec == null) return false;
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(rec.getAudioSessionId());
                if (aec != null) aec.setEnabled(true);
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(rec.getAudioSessionId());
                if (ns != null) ns.setEnabled(true);
            }
        } catch (Exception ignored) { }
        try {
            rec.startRecording();
        } catch (Exception e) {
            stopMic();
            return false;
        }
        micOn = true;
        micThread = new Thread(() -> {
            byte[] buf = new byte[MIC_RATE / 10 * 2]; // 100 ms
            while (micOn) {
                int n = rec.read(buf, 0, buf.length);
                if (n > 0) l.onMic(buf, n, nivel(buf, n));
            }
        }, "aura-mic");
        micThread.start();
        return true;
    }

    private static AudioRecord open(int source, int size) {
        try {
            AudioRecord r = new AudioRecord(source, MIC_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, size);
            if (r.getState() == AudioRecord.STATE_INITIALIZED) return r;
            r.release();
        } catch (Exception ignored) { }
        return null;
    }

    void stopMic() {
        micOn = false;
        if (micThread != null) {
            try {
                micThread.join(300);
            } catch (InterruptedException ignored) { }
            micThread = null;
        }
        if (rec != null) {
            try {
                rec.stop();
            } catch (Exception ignored) { }
            rec.release();
            rec = null;
        }
        if (aec != null) {
            aec.release();
            aec = null;
        }
        if (ns != null) {
            ns.release();
            ns = null;
        }
    }

    // ---------- alto-falante ----------

    private AudioTrack track;
    private Thread playThread;
    private volatile boolean playOn;
    private final LinkedBlockingQueue<byte[]> fila = new LinkedBlockingQueue<>();
    private volatile long escritos; // quadros entregues ao AudioTrack desde o último flush
    private volatile long baseCabeca; // posição de reprodução no último flush
    private volatile boolean escrevendo;
    private volatile float nivelSaida;

    void startPlayer() {
        int min = AudioTrack.getMinBufferSize(OUT_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        // "orientação de navegação": no Android Auto sai nas caixas do carro e
                        // abaixa a música sozinho, como a voz do Waze
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(OUT_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(Math.max(min, OUT_RATE / 2 * 2))
                .build();
        track.play();
        playOn = true;
        playThread = new Thread(() -> {
            while (playOn) {
                byte[] b;
                try {
                    b = fila.poll(200, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    break;
                }
                if (b == null) {
                    nivelSaida *= 0.6f;
                    continue;
                }
                escrevendo = true;
                nivelSaida = nivel(b, b.length);
                int w = track.write(b, 0, b.length);
                if (w > 0) escritos += w / 2;
                escrevendo = false;
            }
        }, "aura-voz");
        playThread.start();
    }

    void play(byte[] pcm) {
        if (playOn) fila.offer(pcm);
    }

    /** Dois toques suaves (sem tela no carro, é o aviso de que ela está ouvindo). */
    void playChime() {
        int len = OUT_RATE * 32 / 100; // 0,32 s
        byte[] b = new byte[len * 2];
        for (int i = 0; i < len; i++) {
            double t = i / (double) OUT_RATE;
            double f = t < 0.14 ? 880 : 1318.5; // lá e mi
            double local = t < 0.14 ? t : t - 0.16;
            double env = local < 0 ? 0 : Math.exp(-local * 18) * Math.min(1, local * 400);
            short v = (short) (Math.sin(2 * Math.PI * f * t) * env * 9000);
            b[2 * i] = (byte) v;
            b[2 * i + 1] = (byte) (v >> 8);
        }
        play(b);
    }

    /** Para de falar na hora (quando o Gemini avisa que foi interrompido). */
    void flush() {
        fila.clear();
        if (track == null) return;
        try {
            track.pause();
            track.flush();
            track.play();
        } catch (Exception ignored) { }
        escritos = 0;
        baseCabeca = cabeca();
    }

    private long cabeca() {
        return track == null ? 0 : (track.getPlaybackHeadPosition() & 0xffffffffL);
    }

    /** true enquanto ainda há voz da Aura para sair do alto-falante. */
    boolean isSpeaking() {
        if (track == null) return false;
        if (!fila.isEmpty() || escrevendo) return true;
        long tocados = cabeca() - baseCabeca;
        return escritos - tocados > OUT_RATE / 50; // mais de 20 ms ainda no buffer
    }

    float outLevel() {
        return nivelSaida;
    }

    void release() {
        stopMic();
        playOn = false;
        fila.clear();
        if (playThread != null) {
            playThread.interrupt();
            playThread = null;
        }
        if (track != null) {
            try {
                track.stop();
            } catch (Exception ignored) { }
            track.release();
            track = null;
        }
    }

    /** Volume aproximado (RMS) de 0 a 1. */
    static float nivel(byte[] b, int len) {
        long soma = 0;
        int n = len / 2;
        for (int i = 0; i + 1 < len; i += 2) {
            int s = (short) ((b[i] & 0xff) | (b[i + 1] << 8));
            soma += (long) s * s;
        }
        if (n == 0) return 0;
        double rms = Math.sqrt(soma / (double) n) / 32768.0;
        return (float) Math.min(1, rms * 6);
    }
}
