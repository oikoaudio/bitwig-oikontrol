package com.oikoaudio.fire.multiclip;

import java.util.Locale;

/** Forgiving matcher for the documented {@code [Multiclip Seq]} project marker. */
final class MulticlipSeqGroup {
    private MulticlipSeqGroup() {}

    static boolean matches(final String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        final String normalized = name.toLowerCase(Locale.ROOT).replaceAll("[\\s_-]+", "");
        return normalized.contains("multiclipseq");
    }
}
