package com.oikoaudio.fire.nestedrhythm;

import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.bitwig.extension.controller.api.PinnableCursorClip;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class NestedRhythmClipWriterTest {

    @Test
    void disablingOneEditablePulseDoesNotRewriteThePattern() {
        final PinnableCursorClip clip =
                Mockito.mock(PinnableCursorClip.class, Mockito.RETURNS_DEEP_STUBS);
        final NestedRhythmClipWriter writer = new NestedRhythmClipWriter(clip, 0.125);
        final NestedRhythmEditablePulse edited = pulse(0, 8, 60);
        final NestedRhythmEditablePulse adjacent = pulse(1, 10, 62);
        final List<NestedRhythmEditablePulse> pulses = List.of(edited, adjacent);
        writer.write(pulses, settings(), 4.0);
        clearInvocations(clip);

        edited.enabled = false;
        writer.writeEdits(pulses, settings());

        verify(clip).clearStep(8, 60);
        verify(clip, never()).clearSteps();
        verify(clip, never()).getLoopLength();
        verify(clip, never()).setStep(10, 62, 96, 0.25);
    }

    @Test
    void changingOneEditablePulseRewritesOnlyThatPulse() {
        final PinnableCursorClip clip =
                Mockito.mock(PinnableCursorClip.class, Mockito.RETURNS_DEEP_STUBS);
        final NestedRhythmClipWriter writer = new NestedRhythmClipWriter(clip, 0.125);
        final NestedRhythmEditablePulse edited = pulse(0, 8, 60);
        final NestedRhythmEditablePulse adjacent = pulse(1, 10, 62);
        final List<NestedRhythmEditablePulse> pulses = List.of(edited, adjacent);
        writer.write(pulses, settings(), 4.0);
        clearInvocations(clip);

        edited.velocityOffset = 12;
        writer.writeEdits(pulses, settings());

        verify(clip).setStep(8, 60, 108, 0.25);
        verify(clip, never()).clearSteps();
        verify(clip, never()).setStep(10, 62, 96, 0.25);
    }

    @Test
    void generatedWriteStillReplacesTheWholePattern() {
        final PinnableCursorClip clip =
                Mockito.mock(PinnableCursorClip.class, Mockito.RETURNS_DEEP_STUBS);
        final NestedRhythmClipWriter writer = new NestedRhythmClipWriter(clip, 0.125);

        writer.write(List.of(pulse(0, 8, 60)), settings(), 4.0);

        verify(clip).clearSteps();
        verify(clip).setStep(8, 60, 96, 0.25);
    }

    private static NestedRhythmEditablePulse pulse(
            final int order, final int fineStart, final int midiNote) {
        return new NestedRhythmEditablePulse(
                new NestedRhythmPattern.PulseEvent(
                        order,
                        fineStart,
                        2,
                        midiNote,
                        96,
                        NestedRhythmPattern.Role.PRIMARY_ANCHOR,
                        1.0));
    }

    private static NestedRhythmExpressionSettings settings() {
        return new NestedRhythmExpressionSettings(0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 0, 0, 0.125);
    }
}
