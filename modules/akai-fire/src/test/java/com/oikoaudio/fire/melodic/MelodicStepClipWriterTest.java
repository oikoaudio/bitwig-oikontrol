package com.oikoaudio.fire.melodic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.bitwig.extension.controller.api.PinnableCursorClip;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class MelodicStepClipWriterTest {

    @Test
    void remembersOnlyWritableActiveUntiedSteps() {
        final MelodicStepClipWriter writer = new MelodicStepClipWriter();
        final MelodicPattern.Step active = activeStep(2, 64);
        MelodicPattern pattern =
                MelodicPattern.empty(16)
                        .withStep(active)
                        .withStep(activeStep(3, 65).withTieFromPrevious(true))
                        .withStep(MelodicPattern.Step.rest(4).withActive(true));

        writer.rememberPendingWrite(12, activeStep(12, 72));
        writer.rememberPendingWrites(pattern);

        assertEquals(1, writer.pendingWriteCount());
        assertSame(active, writer.pendingStepAt(2));
        assertNull(writer.pendingStepAt(3));
        assertNull(writer.pendingStepAt(4));
        assertNull(writer.pendingStepAt(12));
    }

    @Test
    void clearsIndividualPendingWrites() {
        final MelodicStepClipWriter writer = new MelodicStepClipWriter();

        writer.rememberPendingWrite(5, activeStep(5, 67));
        writer.clearPendingWrite(5);

        assertNull(writer.pendingStepAt(5));
    }

    @Test
    void clearingOneStepDoesNotRewriteAdjacentStepsOrClearTheClip() {
        final PinnableCursorClip clip = Mockito.mock(PinnableCursorClip.class);
        final MelodicStepClipWriter writer = new MelodicStepClipWriter();
        final MelodicPattern before =
                MelodicPattern.empty(16).withStep(activeStep(3, 60)).withStep(activeStep(4, 62));
        final MelodicPattern after = before.withStep(before.step(3).withActive(false));

        writer.writeChangesToClip(clip, before, after, 0.25);

        verify(clip).clearStep(3, 60);
        verify(clip, never()).clearSteps();
        verify(clip, never()).clearStep(4, 62);
        verify(clip, never()).setStep(4, 62, 96, 0.2);
    }

    @Test
    void changingOneStepRewritesOnlyThatStep() {
        final PinnableCursorClip clip = Mockito.mock(PinnableCursorClip.class);
        final MelodicStepClipWriter writer = new MelodicStepClipWriter();
        final MelodicPattern before =
                MelodicPattern.empty(16).withStep(activeStep(3, 60)).withStep(activeStep(4, 62));
        final MelodicPattern after = before.withStep(before.step(3).withVelocity(112));

        writer.writeChangesToClip(clip, before, after, 0.25);

        verify(clip).setStep(3, 60, 112, 0.2);
        verify(clip, never()).clearSteps();
        verify(clip, never()).setStep(4, 62, 96, 0.2);
    }

    @Test
    void changingPitchClearsOnlyTheOldPitchBeforeWritingTheReplacement() {
        final PinnableCursorClip clip = Mockito.mock(PinnableCursorClip.class);
        final MelodicStepClipWriter writer = new MelodicStepClipWriter();
        final MelodicPattern before =
                MelodicPattern.empty(16).withStep(activeStep(3, 60)).withStep(activeStep(4, 62));
        final MelodicPattern after = before.withStep(before.step(3).withPitch(65));

        writer.writeChangesToClip(clip, before, after, 0.25);

        verify(clip).clearStep(3, 60);
        verify(clip).setStep(3, 65, 96, 0.2);
        verify(clip, never()).clearSteps();
        verify(clip, never()).clearStep(4, 62);
    }

    @Test
    void tyingAdjacentStepRewritesOnlyTheSourceAndClearsTheConsumedNote() {
        final PinnableCursorClip clip = Mockito.mock(PinnableCursorClip.class);
        final MelodicStepClipWriter writer = new MelodicStepClipWriter();
        final MelodicPattern before =
                MelodicPattern.empty(16).withStep(activeStep(3, 60)).withStep(activeStep(4, 62));
        final MelodicPattern after = before.withStep(before.step(4).withTieFromPrevious(true));

        writer.writeChangesToClip(clip, before, after, 0.25);

        verify(clip).setStep(3, 60, 96, 0.2875);
        verify(clip).clearStep(4, 62);
        verify(clip, never()).clearSteps();
    }

    private static MelodicPattern.Step activeStep(final int index, final int pitch) {
        return new MelodicPattern.Step(index, true, false, pitch, 96, 0.8, false, false);
    }
}
