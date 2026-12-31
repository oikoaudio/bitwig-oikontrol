package com.oikoaudio.fire.nestedrhythm;

import com.bitwig.extension.controller.api.NoteStep;
import com.bitwig.extension.controller.api.PinnableCursorClip;
import com.oikoaudio.fire.sequence.RecurrencePattern;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class NestedRhythmClipWriter {
    private final PinnableCursorClip cursorClip;
    private final double clipStepSize;
    private final Map<PulseKey, PendingPulseWrite> pendingPulseWrites = new HashMap<>();
    private Map<PulseKey, PulseWrite> lastWrittenPulses = Map.of();

    NestedRhythmClipWriter(final PinnableCursorClip cursorClip, final double clipStepSize) {
        this.cursorClip = cursorClip;
        this.clipStepSize = clipStepSize;
    }

    void write(
            final List<NestedRhythmEditablePulse> pulses,
            final NestedRhythmExpressionSettings settings,
            final double loopLengthBeats) {
        cursorClip.setStepSize(clipStepSize);
        pendingPulseWrites.clear();
        cursorClip.clearSteps();
        cursorClip.getLoopLength().set(loopLengthBeats);
        lastWrittenPulses = captureActivePulses(pulses, settings);
        for (final PulseWrite pulse : sorted(lastWrittenPulses)) {
            writePulse(pulse);
        }
    }

    void writeEdits(
            final List<NestedRhythmEditablePulse> pulses,
            final NestedRhythmExpressionSettings settings) {
        cursorClip.setStepSize(clipStepSize);
        final Map<PulseKey, PulseWrite> next = captureActivePulses(pulses, settings);
        for (final Map.Entry<PulseKey, PulseWrite> previous : lastWrittenPulses.entrySet()) {
            if (!next.containsKey(previous.getKey())) {
                cursorClip.clearStep(previous.getKey().fineStart(), previous.getKey().midiNote());
                pendingPulseWrites.remove(previous.getKey());
            }
        }
        for (final Map.Entry<PulseKey, PulseWrite> current : next.entrySet()) {
            if (!current.getValue().equals(lastWrittenPulses.get(current.getKey()))) {
                writePulse(current.getValue());
            }
        }
        lastWrittenPulses = next;
    }

    void reset() {
        pendingPulseWrites.clear();
        lastWrittenPulses = Map.of();
    }

    void handleNoteStepObject(final NoteStep noteStep) {
        if (noteStep.state() == NoteStep.State.Empty) {
            return;
        }
        final PulseKey key = new PulseKey(noteStep.x(), noteStep.y());
        final PendingPulseWrite pending = pendingPulseWrites.get(key);
        if (pending == null) {
            return;
        }
        applyExpressionValues(noteStep, pending);
        pendingPulseWrites.remove(key);
    }

    private Map<PulseKey, PulseWrite> captureActivePulses(
            final List<NestedRhythmEditablePulse> pulses,
            final NestedRhythmExpressionSettings settings) {
        final Map<PulseKey, PulseWrite> captured = new HashMap<>();
        for (final NestedRhythmEditablePulse pulse : pulses) {
            if (!pulse.enabled) {
                continue;
            }
            final PulseWrite write = PulseWrite.fromPulse(pulse, settings);
            captured.put(write.key(), write);
        }
        return Map.copyOf(captured);
    }

    private List<PulseWrite> sorted(final Map<PulseKey, PulseWrite> pulses) {
        return pulses.values().stream()
                .sorted(Comparator.comparingInt(PulseWrite::fineStart))
                .toList();
    }

    private void writePulse(final PulseWrite pulse) {
        pendingPulseWrites.put(pulse.key(), pulse.pending());
        cursorClip.setStep(pulse.fineStart(), pulse.midiNote(), pulse.velocity(), pulse.duration());
    }

    private void applyExpressionValues(final NoteStep step, final PendingPulseWrite pulse) {
        step.setPressure(pulse.pressure());
        step.setTimbre(pulse.timbre());
        step.setTranspose(pulse.pitchExpression());
        final double chance = Math.min(0.999, pulse.chance());
        step.setChance(chance);
        step.setIsChanceEnabled(chance < 0.999);
        final RecurrencePattern recurrence = pulse.recurrence();
        step.setRecurrence(recurrence.bitwigLength(), recurrence.bitwigMask());
    }

    private record PendingPulseWrite(
            int midiNote,
            double pressure,
            double timbre,
            double pitchExpression,
            double chance,
            RecurrencePattern recurrence) {
        private static PendingPulseWrite fromPulse(
                final NestedRhythmEditablePulse pulse,
                final NestedRhythmExpressionSettings settings) {
            return new PendingPulseWrite(
                    pulse.midiNote,
                    pulse.effectivePressure(settings),
                    pulse.effectiveTimbre(settings),
                    pulse.effectivePitchExpression(settings),
                    pulse.effectiveChance(settings),
                    pulse.effectiveRecurrence());
        }
    }

    private record PulseKey(int fineStart, int midiNote) {}

    private record PulseWrite(
            PulseKey key,
            int fineStart,
            int midiNote,
            int velocity,
            double duration,
            PendingPulseWrite pending) {
        private static PulseWrite fromPulse(
                final NestedRhythmEditablePulse pulse,
                final NestedRhythmExpressionSettings settings) {
            return new PulseWrite(
                    new PulseKey(pulse.fineStart, pulse.midiNote),
                    pulse.fineStart,
                    pulse.midiNote,
                    pulse.effectiveVelocity(),
                    pulse.effectiveBeatDuration(settings),
                    PendingPulseWrite.fromPulse(pulse, settings));
        }
    }
}
