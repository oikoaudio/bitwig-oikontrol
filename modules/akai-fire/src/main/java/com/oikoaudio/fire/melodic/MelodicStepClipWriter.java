package com.oikoaudio.fire.melodic;

import com.bitwig.extension.controller.api.PinnableCursorClip;
import java.util.HashMap;
import java.util.Map;

final class MelodicStepClipWriter {
    private final Map<Integer, MelodicPattern.Step> pendingWrittenSteps = new HashMap<>();

    void writeToClip(
            final PinnableCursorClip clip, final MelodicPattern pattern, final double stepLength) {
        rememberPendingWrites(pattern);
        MelodicClipAdapter.writeToClip(clip, pattern, stepLength);
    }

    void writeChangesToClip(
            final PinnableCursorClip clip,
            final MelodicPattern before,
            final MelodicPattern after,
            final double stepLength) {
        if (before.loopSteps() != after.loopSteps()) {
            clip.getLoopLength().set(after.loopSteps() * stepLength);
        }
        for (int stepIndex = 0; stepIndex < MelodicPattern.MAX_STEPS; stepIndex++) {
            final WrittenStep previous = writtenStepAt(before, stepIndex, stepLength);
            final WrittenStep next = writtenStepAt(after, stepIndex, stepLength);
            if (java.util.Objects.equals(previous, next)) {
                continue;
            }
            if (previous != null && (next == null || previous.pitch() != next.pitch())) {
                clip.clearStep(stepIndex, previous.pitch());
                pendingWrittenSteps.remove(stepIndex);
            }
            if (next != null) {
                rememberPendingWrite(stepIndex, next.source());
                clip.setStep(stepIndex, next.pitch(), next.velocity(), next.duration());
            }
        }
    }

    void rememberPendingWrite(final int stepIndex, final MelodicPattern.Step step) {
        pendingWrittenSteps.put(stepIndex, step);
    }

    MelodicPattern.Step pendingStepAt(final int stepIndex) {
        return pendingWrittenSteps.get(stepIndex);
    }

    void clearPendingWrite(final int stepIndex) {
        pendingWrittenSteps.remove(stepIndex);
    }

    int pendingWriteCount() {
        return pendingWrittenSteps.size();
    }

    void rememberPendingWrites(final MelodicPattern pattern) {
        pendingWrittenSteps.clear();
        for (int i = 0; i < pattern.loopSteps(); i++) {
            final MelodicPattern.Step step = pattern.step(i);
            if (step.active() && !step.tieFromPrevious() && step.pitch() != null) {
                pendingWrittenSteps.put(i, step);
            }
        }
    }

    private WrittenStep writtenStepAt(
            final MelodicPattern pattern, final int stepIndex, final double stepLength) {
        final MelodicPattern.Step step = pattern.step(stepIndex);
        if (!step.active() || step.tieFromPrevious() || step.pitch() == null) {
            return null;
        }
        int tieCount = 0;
        int index = stepIndex + 1;
        while (index < MelodicPattern.MAX_STEPS && pattern.step(index).tieFromPrevious()) {
            tieCount++;
            index++;
        }
        return new WrittenStep(
                step.pitch(),
                step.velocity(),
                stepLength * Math.max(step.gate(), 0.15 + tieCount),
                step);
    }

    private record WrittenStep(
            int pitch, int velocity, double duration, MelodicPattern.Step source) {}
}
