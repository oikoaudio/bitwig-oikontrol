package com.oikoaudio.fire.multiclip;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MulticlipSeqGroupTest {
    @Test
    void matchesRecommendedMulticlipSeqNamesWithoutDependingOnCaseOrSeparators() {
        assertTrue(MulticlipSeqGroup.matches("Multiclip Seq"));
        assertTrue(MulticlipSeqGroup.matches("[MULTICLIP-SEQ] drums"));
        assertTrue(MulticlipSeqGroup.matches("my_multiclip_seq_grid"));
    }

    @Test
    void rejectsLegacyPolySeqNames() {
        assertFalse(MulticlipSeqGroup.matches("PolySeq"));
        assertFalse(MulticlipSeqGroup.matches("[poly-seq] percussion"));
    }

    @Test
    void rejectsUnmarkedGroups() {
        assertFalse(MulticlipSeqGroup.matches("Drums"));
        assertFalse(MulticlipSeqGroup.matches("Polyphonic sequence"));
        assertFalse(MulticlipSeqGroup.matches(""));
    }
}
