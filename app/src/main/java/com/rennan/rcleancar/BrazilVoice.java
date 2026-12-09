package com.rennan.rcleancar;

import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;

import java.util.Locale;
import java.util.Set;

/**
 * Força a voz em português do BRASIL, mesmo com a central configurada em Portugal.
 * Prefere voz offline (não depende de internet).
 */
final class BrazilVoice {
    static final Locale PT_BR = new Locale("pt", "BR");

    private BrazilVoice() {}

    /** @return true se conseguiu uma voz brasileira; false se ela não está instalada. */
    static boolean apply(TextToSpeech tts) {
        Voice best = find(tts);
        if (best != null) {
            try {
                tts.setVoice(best);
                tts.setSpeechRate(1.0f);
                tts.setPitch(0.92f);
                return true;
            } catch (Exception ignored) { }
        }
        int r = tts.setLanguage(PT_BR);
        tts.setSpeechRate(1.0f);
        tts.setPitch(0.92f);
        return r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
    }

    static Voice find(TextToSpeech tts) {
        Set<Voice> voices;
        try {
            voices = tts.getVoices();
        } catch (Exception e) {
            return null;
        }
        if (voices == null) return null;
        Voice offline = null, online = null;
        for (Voice v : voices) {
            Locale l = v.getLocale();
            if (l == null || !"pt".equals(l.getLanguage())) continue;
            String country = l.getCountry();
            if (!"BR".equalsIgnoreCase(country) && !"BRA".equalsIgnoreCase(country)) continue;
            if (v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
            if (v.isNetworkConnectionRequired()) {
                if (online == null) online = v;
            } else if (offline == null || v.getQuality() > offline.getQuality()) {
                offline = v;
            }
        }
        return offline != null ? offline : online;
    }
}
