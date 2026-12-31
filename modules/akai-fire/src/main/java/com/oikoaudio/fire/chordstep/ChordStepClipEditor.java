package com.oikoaudio.fire.chordstep;

import com.bitwig.extension.controller.api.Clip;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntUnaryOperator;

/**
 * Owns low-level chord-step note writes and cache invalidation against the observed Bitwig clip.
 */
final class ChordStepClipEditor<E> {
    private final Clip observedClip;
    private final ChordStepObservedState observedState;
    private final ChordStepFineNudgeSession<E> fineNudgeSession;
    private final IntUnaryOperator localToGlobalStep;
    private final IntUnaryOperator localToGlobalFineStep;
    private final Runnable queueObservationResync;
    private final int fineStepsPerStep;
    private final Map<Integer, Map<Integer, Integer>> pendingWrittenStartsByStep = new HashMap<>();

    public ChordStepClipEditor(
            final Clip observedClip,
            final ChordStepObservedState observedState,
            final ChordStepFineNudgeSession<E> fineNudgeSession,
            final IntUnaryOperator localToGlobalStep,
            final IntUnaryOperator localToGlobalFineStep,
            final Runnable queueObservationResync,
            final int fineStepsPerStep) {
        this.observedClip = observedClip;
        this.observedState = observedState;
        this.fineNudgeSession = fineNudgeSession;
        this.localToGlobalStep = localToGlobalStep;
        this.localToGlobalFineStep = localToGlobalFineStep;
        this.queueObservationResync = queueObservationResync;
        this.fineStepsPerStep = fineStepsPerStep;
    }

    public void writeChordAtStep(
            final int stepIndex, final int[] notes, final int velocity, final double duration) {
        clearChordStep(stepIndex);
        for (final int midiNote : notes) {
            setChordStep(stepIndex, midiNote, velocity, duration);
        }
        invalidateObservedChordStep(stepIndex);
        queueObservationResync.run();
    }

    public void replaceChordPitchesAtFineStart(
            final int stepIndex,
            final int fineStart,
            final int[] notes,
            final int velocity,
            final double duration) {
        clearChordStep(stepIndex);
        for (final int midiNote : notes) {
            observedClip.setStep(fineStart, midiNote, velocity, duration);
            rememberPendingWrite(stepIndex, midiNote, fineStart);
        }
        invalidateObservedChordStep(stepIndex);
        queueObservationResync.run();
    }

    public void clearChordStep(final int stepIndex) {
        final int globalStep = localToGlobalStep.applyAsInt(stepIndex);
        final Map<Integer, Integer> ownedStarts =
                new HashMap<>(observedState.noteStartsForStep(globalStep));
        final Map<Integer, Integer> pendingStarts = pendingWrittenStartsByStep.remove(stepIndex);
        if (pendingStarts != null) {
            ownedStarts.putAll(pendingStarts);
        }
        if (!ownedStarts.isEmpty()) {
            ownedStarts.forEach(
                    (midiNote, fineStart) -> observedClip.clearStep(fineStart, midiNote));
            return;
        }
        if (observedState.hasAnyObservedNotes()) {
            return;
        }
        final int fineStart = localToGlobalFineStep.applyAsInt(stepIndex);
        for (int offset = 0; offset < fineStepsPerStep; offset++) {
            observedClip.clearStepsAtX(0, fineStart + offset);
        }
    }

    public void setChordStep(
            final int stepIndex, final int midiNote, final int velocity, final double duration) {
        final int fineStart = localToGlobalFineStep.applyAsInt(stepIndex);
        observedClip.setStep(fineStart, midiNote, velocity, duration);
        rememberPendingWrite(stepIndex, midiNote, fineStart);
    }

    public void clearChordNote(final int stepIndex, final int midiNote) {
        final Map<Integer, Integer> observedStarts =
                observedState.noteStartsForStep(localToGlobalStep.applyAsInt(stepIndex));
        final Map<Integer, Integer> pendingStarts = pendingWrittenStartsByStep.get(stepIndex);
        final int fineStart =
                pendingStarts != null && pendingStarts.containsKey(midiNote)
                        ? pendingStarts.get(midiNote)
                        : observedStarts.getOrDefault(
                                midiNote, localToGlobalFineStep.applyAsInt(stepIndex));
        observedClip.clearStep(fineStart, midiNote);
        if (pendingStarts != null) {
            pendingStarts.remove(midiNote);
            if (pendingStarts.isEmpty()) {
                pendingWrittenStartsByStep.remove(stepIndex);
            }
        }
        invalidateObservedChordStep(stepIndex);
        queueObservationResync.run();
    }

    public void invalidateObservedChordStep(final int stepIndex) {
        final int globalStep = localToGlobalStep.applyAsInt(stepIndex);
        observedState.invalidateStep(globalStep);
        fineNudgeSession.invalidateStep(stepIndex);
    }

    private void rememberPendingWrite(
            final int stepIndex, final int midiNote, final int fineStart) {
        pendingWrittenStartsByStep
                .computeIfAbsent(stepIndex, ignored -> new HashMap<>())
                .put(midiNote, fineStart);
    }
}
