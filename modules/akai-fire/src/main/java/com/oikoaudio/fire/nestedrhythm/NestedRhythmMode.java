package com.oikoaudio.fire.nestedrhythm;

import com.bitwig.extension.controller.api.ClipLauncherSlotBank;
import com.bitwig.extension.controller.api.ControllerHost;
import com.bitwig.extension.controller.api.CursorDeviceFollowMode;
import com.bitwig.extension.controller.api.CursorRemoteControlsPage;
import com.bitwig.extension.controller.api.CursorTrack;
import com.bitwig.extension.controller.api.MultiStateHardwareLight;
import com.bitwig.extension.controller.api.NoteStep;
import com.bitwig.extension.controller.api.Parameter;
import com.bitwig.extension.controller.api.PinnableCursorClip;
import com.bitwig.extension.controller.api.PinnableCursorDevice;
import com.bitwig.extensions.framework.Layer;
import com.bitwig.extensions.framework.values.BooleanValueObject;
import com.oikoaudio.fire.AkaiFireOikontrolExtension;
import com.oikoaudio.fire.control.EncoderStepAccumulator;
import com.oikoaudio.fire.control.EncoderValueProfile;
import com.oikoaudio.fire.control.MixerEncoderProfile;
import com.oikoaudio.fire.control.ModeButtonLights;
import com.oikoaudio.fire.control.PadBankRowControlBindings;
import com.oikoaudio.fire.control.ParameterEncoderBinding;
import com.oikoaudio.fire.control.TouchEncoder;
import com.oikoaudio.fire.control.TrackSelectIndicatorLights;
import com.oikoaudio.fire.display.EncoderFooterLegend;
import com.oikoaudio.fire.display.OledDisplay;
import com.oikoaudio.fire.lights.BiColorLightState;
import com.oikoaudio.fire.lights.RgbLightState;
import com.oikoaudio.fire.note.NoteGridLayout;
import com.oikoaudio.fire.sequence.ClipRowHandler;
import com.oikoaudio.fire.sequence.EncoderBank;
import com.oikoaudio.fire.sequence.EncoderBankLayout;
import com.oikoaudio.fire.sequence.EncoderMode;
import com.oikoaudio.fire.sequence.EncoderSlotBinding;
import com.oikoaudio.fire.sequence.NoteClipAvailability;
import com.oikoaudio.fire.sequence.NoteVariationAmounts;
import com.oikoaudio.fire.sequence.NoteVariationGesture;
import com.oikoaudio.fire.sequence.NoteVariationParameter;
import com.oikoaudio.fire.sequence.ObservedNoteVariationAdapter;
import com.oikoaudio.fire.sequence.SelectedClipSlotState;
import com.oikoaudio.fire.sequence.SelectedNoteClipCoordinator;
import com.oikoaudio.fire.sequence.SeqClipRowHost;
import com.oikoaudio.fire.sequence.StepPadLightHelper;
import com.oikoaudio.fire.sequence.StepSequencerEncoderLayer;
import com.oikoaudio.fire.sequence.StepSequencerHost;
import com.oikoaudio.fire.utils.PatternButtons;
import com.oikoaudio.fire.values.ClipLoopWindow;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public final class NestedRhythmMode extends Layer implements StepSequencerHost, SeqClipRowHost {
    private static final int CLIP_ROW_PAD_COUNT = NestedRhythmPadSurface.CLIP_ROW_PAD_COUNT;
    private static final int MAX_BAR_COUNT = 4;
    private static final int CLIP_FINE_STEP_COUNT =
            NestedRhythmGenerator.maxFineStepsFor(MAX_BAR_COUNT, 16, 2);
    private static final double CLIP_STEP_SIZE = 1.0 / NestedRhythmGenerator.FINE_STEPS_PER_QUARTER;
    private static final int STEPPED_ENCODER_THRESHOLD = 5;
    private static final int STEPPED_ENCODER_FINE_THRESHOLD = 9;
    private static final int CLIP_CREATE_GENERATE_DELAY_MS = 150;
    private static final RgbLightState BASE_COLOR = new RgbLightState(0, 90, 34, true);
    private static final int[] RATCHET_DIVISION_VALUES = {
        2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16
    };
    private static final int[] CLIP_BAR_COUNT_VALUES = {1, 2, 4};
    private static final double[] RATE_VALUES = NestedRhythmGenerator.supportedRates();
    private static final double DENSITY_DISPLAY_MIN = 0.20;
    private static final double DENSITY_DISPLAY_STEP = 0.01;

    private final AkaiFireOikontrolExtension driver;
    private final OledDisplay oled;
    private final PatternButtons patternButtons;
    private final CursorTrack cursorTrack;
    private final PinnableCursorClip cursorClip;
    private final ClipLauncherSlotBank clipSlotBank;
    private final SelectedNoteClipCoordinator selectedClipCoordinator;
    private final CursorRemoteControlsPage remoteControlsPage;
    private final ClipRowHandler clipHandler;
    private final NestedRhythmPadSurface padSurface;
    private final EncoderBankLayout encoderBankLayout;
    private final StepSequencerEncoderLayer encoderLayer;
    private final NoteVariationAmounts noteVariationAmounts;
    private final ObservedNoteVariationAdapter noteVariationAdapter =
            new ObservedNoteVariationAdapter(CLIP_FINE_STEP_COUNT);
    private final Set<NoteVariationParameter> activeVariationTouches =
            EnumSet.noneOf(NoteVariationParameter.class);
    private final NestedRhythmGenerator generator = new NestedRhythmGenerator();
    private final NestedRhythmClipWriter clipWriter;
    private final BooleanValueObject selectHeld = new BooleanValueObject();
    private final BooleanValueObject fixedLengthHeld = new BooleanValueObject();
    private final BooleanValueObject copyHeld = new BooleanValueObject();
    private final BooleanValueObject deleteHeld = new BooleanValueObject();
    private final BooleanValueObject lengthDisplay = new BooleanValueObject();
    private final NestedRhythmEditablePattern editablePattern = new NestedRhythmEditablePattern();
    private final List<NestedRhythmEditablePulse> editablePulses = editablePattern.pulses();
    private final Map<Integer, Map<Integer, NoteStep>> observedNoteSteps = new HashMap<>();
    private boolean mainEncoderPressConsumed = false;
    private int selectedClipSlotIndex = -1;
    private int lastSelectedClipSlotIndex = -1;
    private boolean selectedClipHasContent = false;
    private boolean nestedRhythmOwnsSelectedClip = false;
    private boolean clipLengthSyncSuppressed = false;
    private boolean bankLeftHeld = false;
    private boolean bankRightHeld = false;
    private boolean shiftBankSnapConsumed = false;
    private RgbLightState selectedClipColor = BASE_COLOR;
    private final NestedRhythmParameterState parameters = new NestedRhythmParameterState();
    private int lastStepIndex = NestedRhythmLoopLength.STEP_COUNT - 1;

    public NestedRhythmMode(final AkaiFireOikontrolExtension driver) {
        super(driver.getLayers(), "NESTED_RYTM_MODE");
        this.driver = driver;
        this.oled = driver.getOled();
        this.patternButtons = driver.getPatternButtons();
        this.noteVariationAmounts = driver.getNoteVariationAmounts();

        final ControllerHost host = driver.getHost();
        this.cursorTrack =
                host.createCursorTrack(
                        "NESTED_RHYTHM", "Nested Rhythm", 8, CLIP_ROW_PAD_COUNT, true);
        this.cursorTrack.name().markInterested();
        this.cursorTrack.canHoldNoteData().markInterested();
        this.clipSlotBank = cursorTrack.clipLauncherSlotBank();
        this.cursorClip =
                cursorTrack.createLauncherCursorClip(
                        "NESTED_RHYTHM_CLIP", "NESTED_RHYTHM_CLIP", CLIP_FINE_STEP_COUNT, 128);
        this.cursorClip.setStepSize(CLIP_STEP_SIZE);
        this.cursorClip.scrollToKey(0);
        this.cursorClip
                .getLoopStart()
                .addValueObserver(
                        loopStart ->
                                cursorClip.scrollToStep(
                                        ClipLoopWindow.startStep(loopStart, CLIP_STEP_SIZE)));
        this.clipWriter = new NestedRhythmClipWriter(cursorClip, CLIP_STEP_SIZE);
        this.cursorClip.getLoopLength().markInterested();
        this.cursorClip.getPlayStart().markInterested();
        this.cursorClip.getLoopLength().addValueObserver(this::syncClipLengthFromBeats);
        this.cursorClip.addNoteStepObserver(
                noteStep -> {
                    noteVariationAdapter.handleObservedNote(noteStep);
                    handleNoteStepObject(noteStep);
                });
        this.cursorClip.playingStep().addValueObserver(this::handlePlayingStep);
        final PinnableCursorDevice cursorDevice =
                cursorTrack.createCursorDevice(
                        "NESTED_RHYTHM_DEVICE",
                        "Nested Rhythm Device",
                        8,
                        CursorDeviceFollowMode.FOLLOW_SELECTION);
        this.remoteControlsPage = cursorDevice.createCursorRemoteControlsPage(8);
        for (int i = 0; i < remoteControlsPage.getParameterCount(); i++) {
            ParameterEncoderBinding.markInterested(remoteControlsPage.getParameter(i));
        }
        this.selectedClipCoordinator =
                new SelectedNoteClipCoordinator(
                        clipSlotBank,
                        BASE_COLOR,
                        () -> cursorTrack.canHoldNoteData().get(),
                        () -> driver.getViewControl().getSelectedClipSlotIndex(),
                        this::showClipAvailabilityFailure,
                        this::applySelectedClipState,
                        () -> cursorClip.scrollToKey(0),
                        this::scrollToLoopStart,
                        () -> cursorClip.setStepSize(CLIP_STEP_SIZE));
        this.selectedClipCoordinator.observe(true, true);
        this.clipHandler = new ClipRowHandler(this);
        this.padSurface =
                new NestedRhythmPadSurface(
                        editablePulses,
                        clipHandler,
                        oled,
                        fixedLengthHeld::get,
                        driver::isGlobalShiftHeld,
                        this::totalFineStepCount,
                        this::shiftedClipStartColumn,
                        this::setLastStep,
                        this::lastStepPadLight,
                        this::clipBaseColor,
                        this::applyEditablePattern);
        new PadBankRowControlBindings(driver, this, nestedRhythmControlBindingsHost()).bind();
        bindEditStatusLights();
        this.encoderBankLayout = createEncoderBankLayout();
        this.encoderLayer = new StepSequencerEncoderLayer(this, driver, encoderBankLayout);
        bindMainEncoder();
    }

    public void notifyBlink(final int blinkTicks) {
        clipHandler.notifyBlink(blinkTicks);
    }

    public void handleStepButton(final boolean pressed) {
        if (!pressed) {
            oled.clearScreenDelayed();
            return;
        }
        if (driver.isGlobalAltHeld()) {
            driver.toggleFillMode();
            oled.valueInfo("Fill", driver.isFillModeActive() ? "On" : "Off");
        }
    }

    public BiColorLightState getModeButtonLightState() {
        return driver.isGlobalAltHeld() ? driver.getStepFillLightState() : ModeButtonLights.MODE_2;
    }

    @Override
    protected void onActivate() {
        refreshClipCursor();
        refreshSelectedClipState();
        syncClipLengthFromDaw();
        patternButtons.setUpCallback(
                pressed -> {
                    if (pressed) {
                        clearPulseEdits();
                    }
                },
                () -> BiColorLightState.AMBER_HALF);
        patternButtons.setDownCallback(
                pressed -> {
                    if (pressed) {
                        generatePatternForced("Generate", summaryLabel());
                    }
                },
                () -> BiColorLightState.GREEN_HALF);
        encoderLayer.activate();
        showNoClipIfNeeded();
    }

    @Override
    protected void onDeactivate() {
        patternButtons.setUpCallback(pressed -> {}, () -> BiColorLightState.OFF);
        patternButtons.setDownCallback(pressed -> {}, () -> BiColorLightState.OFF);
        selectHeld.set(false);
        fixedLengthHeld.set(false);
        copyHeld.set(false);
        deleteHeld.set(false);
        clearBankChordState();
        encoderLayer.deactivate();
    }

    private PadBankRowControlBindings.Host nestedRhythmControlBindingsHost() {
        return new PadBankRowControlBindings.Host() {
            @Override
            public void handlePadPress(final int padIndex, final boolean pressed) {
                NestedRhythmMode.this.handlePadPress(padIndex, pressed);
            }

            @Override
            public RgbLightState padLight(final int padIndex) {
                return NestedRhythmMode.this.getPadLight(padIndex);
            }

            @Override
            public void handleBankButton(final boolean pressed, final int amount) {
                NestedRhythmMode.this.handleBankButton(pressed, amount);
            }

            @Override
            public BiColorLightState bankLightState() {
                return BiColorLightState.HALF;
            }

            @Override
            public void handleRowButton(final int index, final boolean pressed) {
                NestedRhythmMode.this.handleMuteButton(index, pressed);
            }

            @Override
            public BiColorLightState rowLightState(final int index) {
                return NestedRhythmMode.this.muteLightState(index);
            }
        };
    }

    private void handleMuteButton(final int index, final boolean pressed) {
        switch (index) {
            case 0 -> handleSelectButton(pressed);
            case 1 -> handleFixedLengthButton(pressed);
            case 2 -> handleCopyButton(pressed);
            case 3 -> handleDeleteButton(pressed);
            default ->
                    throw new IllegalArgumentException("Unsupported mute button index: " + index);
        }
    }

    private BiColorLightState muteLightState(final int index) {
        return switch (index) {
            case 0 ->
                    selectHeld.get() ? BiColorLightState.GREEN_FULL : BiColorLightState.GREEN_HALF;
            case 1 ->
                    fixedLengthHeld.get()
                            ? BiColorLightState.GREEN_FULL
                            : BiColorLightState.GREEN_HALF;
            case 2 -> copyHeld.get() ? BiColorLightState.GREEN_FULL : BiColorLightState.GREEN_HALF;
            case 3 ->
                    deleteHeld.get() ? BiColorLightState.GREEN_FULL : BiColorLightState.GREEN_HALF;
            default ->
                    throw new IllegalArgumentException("Unsupported mute button index: " + index);
        };
    }

    private void bindEditStatusLights() {
        final MultiStateHardwareLight[] stateLights = driver.getStateLights();
        for (int index = 0; index < stateLights.length; index++) {
            final int lightIndex = index;
            bindLightState(() -> editStatusLightState(lightIndex), stateLights[lightIndex]);
        }
    }

    private BiColorLightState editStatusLightState(final int index) {
        return switch (index) {
            case 0 -> TrackSelectIndicatorLights.green(selectHeld.get());
            case 1 -> TrackSelectIndicatorLights.green(fixedLengthHeld.get());
            case 2 -> TrackSelectIndicatorLights.green(copyHeld.get());
            case 3 -> TrackSelectIndicatorLights.red(deleteHeld.get());
            default ->
                    throw new IllegalArgumentException(
                            "Unsupported edit status light index: " + index);
        };
    }

    private void handleSelectButton(final boolean pressed) {
        selectHeld.set(pressed);
        if (pressed) {
            oled.valueInfo("Select", "Clip row");
        } else {
            oled.clearScreenDelayed();
        }
    }

    private void handleFixedLengthButton(final boolean pressed) {
        fixedLengthHeld.set(pressed);
        if (pressed) {
            oled.valueInfo("Last Step", "Structure pad");
        } else {
            oled.clearScreenDelayed();
        }
    }

    private void handleCopyButton(final boolean pressed) {
        copyHeld.set(pressed);
        if (pressed) {
            oled.valueInfo("Copy", "Clip row");
        } else {
            oled.clearScreenDelayed();
        }
    }

    private void handleDeleteButton(final boolean pressed) {
        if (pressed && driver.isGlobalAltHeld()) {
            clearPulseEdits();
            return;
        }
        deleteHeld.set(pressed);
        if (pressed) {
            oled.valueInfo("Delete", "Clip / hit");
        } else {
            oled.clearScreenDelayed();
        }
    }

    private void bindMainEncoder() {
        final TouchEncoder mainEncoder = driver.getMainEncoder();
        mainEncoder.bindEncoder(this, this::handleMainEncoder);
        mainEncoder.bindTouched(this, this::handleMainEncoderPress);
    }

    private void handleBankButton(final boolean pressed, final int direction) {
        if (driver.isGlobalShiftHeld() && !driver.isGlobalAltHeld()) {
            handleShiftBankButton(pressed, direction);
            return;
        }
        if (!pressed) {
            return;
        }
        if (driver.isGlobalAltHeld()) {
            adjustRelativeClipLength(direction);
            return;
        }
        adjustPlayStart(direction, driver.isGlobalShiftHeld());
    }

    private void handleShiftBankButton(final boolean pressed, final int direction) {
        if (pressed) {
            setBankHeld(direction, true);
            if (bankLeftHeld && bankRightHeld) {
                snapPlayStartToGrid();
                shiftBankSnapConsumed = true;
            }
            return;
        }
        setBankHeld(direction, false);
        if (!shiftBankSnapConsumed) {
            adjustPlayStart(direction, true);
        }
        if (!bankLeftHeld && !bankRightHeld) {
            shiftBankSnapConsumed = false;
        }
    }

    private void setBankHeld(final int direction, final boolean held) {
        if (direction < 0) {
            bankLeftHeld = held;
        } else {
            bankRightHeld = held;
        }
    }

    private void clearBankChordState() {
        bankLeftHeld = false;
        bankRightHeld = false;
        shiftBankSnapConsumed = false;
    }

    private void handlePadPress(final int padIndex, final boolean pressed) {
        padSurface.handlePadPress(padIndex, pressed);
    }

    private RgbLightState getPadLight(final int padIndex) {
        return padSurface.getPadLight(padIndex);
    }

    private RgbLightState lastStepPadLight(final int stepIndex) {
        if (stepIndex > lastStepIndex) {
            return RgbLightState.OFF;
        }
        final RgbLightState base = clipBaseColor();
        return stepIndex == lastStepIndex ? base.getBrightest() : base.getVeryDimmed();
    }

    private void handlePlayingStep(final int fineStep) {
        padSurface.handlePlayingStep(
                ClipLoopWindow.relativeStep(
                        fineStep, cursorClip.getLoopStart().get(), CLIP_STEP_SIZE));
    }

    private int shiftedClipStartColumn() {
        return StepPadLightHelper.nearestColumnForShiftedClipStart(
                cursorClip.getPlayStart().get(),
                cursorClip.getLoopStart().get(),
                loopLengthBeats(),
                NestedRhythmPadSurface.CLIP_ROW_PAD_COUNT);
    }

    private void scrollToLoopStart() {
        cursorClip.scrollToStep(
                ClipLoopWindow.startStep(cursorClip.getLoopStart().get(), CLIP_STEP_SIZE));
    }

    private void handleMainEncoder(final int inc) {
        if (inc == 0 || driver.isPopupBrowserActive()) {
            if (driver.isPopupBrowserActive()) {
                driver.routeBrowserMainEncoder(inc);
            }
            return;
        }
        driver.markMainEncoderTurned();
        if (driver.handleMainEncoderGlobalChord(inc)) {
            return;
        }
        final boolean fine = driver.isGlobalShiftHeld();
        final String mainEncoderRole = driver.getMainEncoderRolePreference();
        if (driver.routeGlobalMainEncoderRole(inc, fine)) {
            return;
        } else if (AkaiFireOikontrolExtension.MAIN_ENCODER_NOTE_REPEAT_ROLE.equals(
                mainEncoderRole)) {
            oled.valueInfo("Note Repeat", "Nested only");
        } else if (AkaiFireOikontrolExtension.MAIN_ENCODER_DRUM_GRID_ROLE.equals(mainEncoderRole)) {
            oled.valueInfo("Drum Grid", "Drum only");
        } else {
            driver.adjustMainCursorParameter(inc, fine);
        }
    }

    private void handleMainEncoderPress(final boolean pressed) {
        if (driver.isPopupBrowserActive()) {
            driver.routeBrowserMainEncoderPress(pressed);
            return;
        }
        if (driver.handleGlobalDeviceDeletionPress(pressed)) {
            return;
        }
        driver.setMainEncoderPressed(pressed);
        if (pressed && driver.isGlobalAltHeld()) {
            mainEncoderPressConsumed = true;
            driver.toggleCurrentDeviceWindow();
            return;
        }
        if (pressed && driver.isGlobalShiftHeld()) {
            mainEncoderPressConsumed = true;
            driver.cycleMainEncoderRolePreference();
            return;
        }
        if (!pressed && mainEncoderPressConsumed) {
            mainEncoderPressConsumed = false;
            return;
        }
        final String mainEncoderRole = driver.getMainEncoderRolePreference();
        if (!pressed && !driver.wasMainEncoderTurnedWhilePressed()) {
            driver.toggleMainEncoderRolePreference();
            return;
        }
        if (AkaiFireOikontrolExtension.MAIN_ENCODER_TEMPO_ROLE.equals(mainEncoderRole)) {
            if (pressed) {
                driver.showTempoInfo();
            } else {
                oled.clearScreenDelayed();
            }
        } else if (AkaiFireOikontrolExtension.MAIN_ENCODER_SHUFFLE_ROLE.equals(mainEncoderRole)) {
            if (pressed) {
                driver.showGrooveShuffleInfo();
            } else {
                oled.clearScreenDelayed();
            }
        } else if (AkaiFireOikontrolExtension.MAIN_ENCODER_TRACK_SELECT_ROLE.equals(
                mainEncoderRole)) {
            if (pressed) {
                driver.showSelectedTrackInfo(false);
            } else {
                oled.clearScreenDelayed();
            }
        } else if (AkaiFireOikontrolExtension.MAIN_ENCODER_PLAYBACK_START_ROLE.equals(
                mainEncoderRole)) {
            if (pressed) {
                oled.valueInfo("Play Start", "Grid step");
            } else {
                oled.clearScreenDelayed();
            }
        } else if (AkaiFireOikontrolExtension.MAIN_ENCODER_NOTE_REPEAT_ROLE.equals(
                mainEncoderRole)) {
            if (pressed) {
                oled.valueInfo("Note Repeat", "Nested only");
            } else {
                oled.clearScreenDelayed();
            }
        } else if (AkaiFireOikontrolExtension.MAIN_ENCODER_DRUM_GRID_ROLE.equals(mainEncoderRole)) {
            if (pressed) {
                oled.valueInfo("Drum Grid", "Drum only");
            } else {
                oled.clearScreenDelayed();
            }
        } else if (pressed) {
            driver.showMainCursorParameterInfo();
        }
    }

    private void generatePattern(final String label, final String value) {
        if (!ensureClipAvailable()) {
            return;
        }
        if (!canWriteSelectedClipFromContinuousControl()) {
            return;
        }
        generatePatternInCurrentState(label, value);
    }

    private void generatePatternForced(final String label, final String value) {
        if (!ensureClipAvailable()) {
            return;
        }
        generatePatternInCurrentState(label, value);
    }

    private void generatePatternInCurrentState(final String label, final String value) {
        final int previousSelectionFineStart = padSurface.heldPulseFineStart();
        final NestedRhythmPattern pattern = generator.generate(currentSettings());
        editablePattern.applyGeneratedPattern(pattern, expressionSettings(), totalFineStepCount());
        padSurface.afterPatternRegenerated(previousSelectionFineStart, editablePattern);
        writeEditablePulses();
        nestedRhythmOwnsSelectedClip = true;
        oled.valueInfo(label, value);
        driver.notifyPopup(label, value);
    }

    private void applyEditablePattern(final String label, final String value) {
        if (!ensureClipAvailable()) {
            return;
        }
        if (!canWriteSelectedClipFromContinuousControl()) {
            return;
        }
        writeEditablePulseChanges();
        nestedRhythmOwnsSelectedClip = true;
        oled.valueInfo(label, value);
        driver.notifyPopup(label, value);
    }

    private void writeEditablePulses() {
        refreshClipCursor();
        clipWriter.write(editablePulses, expressionSettings(), loopLengthBeats());
    }

    private void writeEditablePulseChanges() {
        refreshClipCursor();
        clipWriter.writeEdits(editablePulses, expressionSettings());
    }

    private void handleNoteStepObject(final NoteStep noteStep) {
        updateObservedNoteStep(noteStep);
        clipWriter.handleNoteStepObject(noteStep);
    }

    private void updateObservedNoteStep(final NoteStep noteStep) {
        final int x = noteStep.x();
        final int y = noteStep.y();
        final Map<Integer, NoteStep> notesAtStep =
                observedNoteSteps.computeIfAbsent(x, ignored -> new HashMap<>());
        if (noteStep.state() == NoteStep.State.Empty) {
            notesAtStep.remove(y);
            if (notesAtStep.isEmpty()) {
                observedNoteSteps.remove(x);
            }
        } else {
            notesAtStep.put(y, noteStep);
        }
    }

    private boolean hasObservedNotes() {
        return observedNoteSteps.values().stream()
                .flatMap(notes -> notes.values().stream())
                .anyMatch(note -> note.state() == NoteStep.State.NoteOn);
    }

    private void clearPulseEdits() {
        editablePattern.resetEdits();
        applyEditablePattern("Hits", "Reset");
    }

    private void refreshGeneratedRecurrenceDefaults() {
        editablePattern.refreshGeneratedRecurrenceDefaults(expressionSettings());
    }

    private int activePulseIndex() {
        return padSurface.activePulseIndex();
    }

    private NestedRhythmGenerator.Settings currentSettings() {
        return parameters.generatorSettings(
                driver.getSharedBaseMidiNote(), meterNumerator(), meterDenominator());
    }

    private NestedRhythmExpressionSettings expressionSettings() {
        return parameters.expressionSettings(CLIP_STEP_SIZE);
    }

    private RgbLightState clipBaseColor() {
        return selectedClipColor != null ? selectedClipColor : BASE_COLOR;
    }

    private String summaryLabel() {
        return summaryLabel(
                parameters.tupletTargets(),
                parameters.tupletDivisions(),
                parameters.ratchetTargets(),
                parameters.ratchetDivisions(),
                parameters.cluster(),
                meterLabel(),
                parameters.clipBarCount());
    }

    static String summaryLabel(
            final int tupletTargets,
            final int tupletDivisions,
            final int ratchetTargets,
            final int ratchetDivisions,
            final double cluster,
            final String meterLabel,
            final int clipBarCount) {
        final List<String> parts = new ArrayList<>();
        if (tupletTargets > 0) {
            parts.add("T%dx%d".formatted(tupletTargets, tupletDivisions));
        }
        if (ratchetTargets > 0) {
            parts.add("R%dx%d".formatted(ratchetTargets, ratchetDivisions));
        }
        if (cluster > 0.0001) {
            parts.add("C%d%%".formatted((int) Math.round(cluster * 100.0)));
        }
        if (parts.isEmpty()) {
            parts.add("Base");
        }
        parts.add(clipBarCount == 1 ? meterLabel : "%sx%d".formatted(meterLabel, clipBarCount));
        return String.join("/", parts);
    }

    private EncoderBankLayout createEncoderBankLayout() {
        final Map<EncoderMode, EncoderBank> banks = new EnumMap<>(EncoderMode.class);
        banks.put(
                EncoderMode.CHANNEL,
                new EncoderBank(
                        "1: Density / Alt Dens Dir / Shift Rec\n2: Tuplet / Alt Tup.Div / Shift Target Phase\n3: Ratchet / Alt Rat.Div / Shift Target Phase\n4: Cluster / Alt Play Start / Shift Rate",
                        EncoderFooterLegend.of("Dens", "Tupl", "Ratc", "Clus"),
                        new EncoderSlotBinding[] {
                            modifierContinuousWithSteppedAltSlot(
                                    view(
                                            "Density",
                                            this::densityLabel,
                                            this::adjustDensity,
                                            this::resetDensity),
                                    view(
                                            "Dens Dir",
                                            this::densityDirectionLabel,
                                            this::adjustDensityDirection,
                                            this::resetDensityDirection),
                                    view(
                                            "Recurrence",
                                            this::recurrenceDepthLabel,
                                            this::adjustRecurrenceDepth,
                                            this::resetRecurrenceDepth)),
                            modifierChoiceSlot(
                                    view(
                                            "Tuplet",
                                            this::tupletTargetLabel,
                                            this::adjustTupletTargets,
                                            this::resetTupletTargets),
                                    view(
                                            "Tup.Div",
                                            this::tupletDivisionLabel,
                                            this::adjustTupletDivisions,
                                            this::resetTupletDivisions),
                                    view(
                                            "Target Phase",
                                            this::tupletTargetPhaseLabel,
                                            this::adjustTupletTargetPhase,
                                            this::resetTupletTargetPhase)),
                            modifierChoiceSlot(
                                    view(
                                            "Ratchet",
                                            this::ratchetTargetLabel,
                                            this::adjustRatchetTargets,
                                            this::resetRatchetTargets),
                                    view(
                                            "Rat.Div",
                                            this::ratchetDivisionLabel,
                                            this::adjustRatchetDivisions,
                                            this::resetRatchetDivisions),
                                    view(
                                            "Target Phase",
                                            this::ratchetTargetPhaseLabel,
                                            this::adjustRatchetTargetPhase,
                                            this::resetRatchetTargetPhase)),
                            modifierContinuousWithSteppedModifiersSlot(
                                    view(
                                            "Cluster",
                                            this::clusterLabel,
                                            this::adjustCluster,
                                            this::resetCluster),
                                    view(
                                            "Play Start",
                                            this::playStartLabel,
                                            this::adjustPlayStart,
                                            this::resetPlayStart),
                                    view(
                                            "Rate",
                                            this::rateLabel,
                                            this::adjustRate,
                                            this::resetRate))
                        }));
        banks.put(
                EncoderMode.MIXER,
                new EncoderBank(
                        "1: Volume\n2: Pan\n3: Send 1\n4: Send 2",
                        new EncoderSlotBinding[] {
                            mixerSlot(0, "Volume"),
                            mixerSlot(1, "Pan"),
                            mixerSlot(2, "Send 1"),
                            mixerSlot(3, "Send 2")
                        }));
        banks.put(
                EncoderMode.USER_1,
                new EncoderBank(
                        "1: Velocity\n2: Pressure\n3: Timbre\n4: Chance / Alt Base / Shift Rot",
                        EncoderFooterLegend.of("Velo", "Pres", "Timb", "Chnc"),
                        new EncoderSlotBinding[] {
                            modifierChoiceSlot(
                                    NoteVariationParameter.VELOCITY,
                                    view(
                                            "Velocity",
                                            this::velocityPrimaryLabel,
                                            this::adjustVelocityPrimary,
                                            this::resetVelocityPrimary),
                                    view(
                                            "Vel Center",
                                            this::velocityCenterLabel,
                                            this::adjustVelocityCenter,
                                            this::resetVelocityCenter),
                                    view(
                                            "Vel Rotate",
                                            () -> Integer.toString(parameters.velocityRotation()),
                                            this::adjustVelocityRotation,
                                            this::resetVelocityRotation)),
                            modifierChoiceSlot(
                                    NoteVariationParameter.PRESSURE,
                                    view(
                                            "Pressure",
                                            this::pressurePrimaryLabel,
                                            this::adjustPressurePrimary,
                                            this::resetPressurePrimary),
                                    view(
                                            "Prs Center",
                                            this::pressureCenterLabel,
                                            this::adjustPressureCenter,
                                            this::resetPressureCenter),
                                    view(
                                            "Prs Rotate",
                                            this::pressureRotationLabel,
                                            this::adjustPressureRotation,
                                            this::resetPressureRotation)),
                            modifierChoiceSlot(
                                    NoteVariationParameter.TIMBRE,
                                    view(
                                            "Timbre",
                                            this::timbrePrimaryLabel,
                                            this::adjustTimbrePrimary,
                                            this::resetTimbrePrimary),
                                    view(
                                            "Tmb Center",
                                            this::timbreCenterLabel,
                                            this::adjustTimbreCenter,
                                            this::resetTimbreCenter),
                                    view(
                                            "Tmb Rotate",
                                            this::timbreRotationLabel,
                                            this::adjustTimbreRotation,
                                            this::resetTimbreRotation)),
                            modifierChoiceSlot(
                                    NoteVariationParameter.CHANCE,
                                    view(
                                            "Chance",
                                            this::chancePrimaryLabel,
                                            this::adjustChancePrimary,
                                            this::resetChancePrimary),
                                    view(
                                            "Chance Base",
                                            this::chanceBaselineLabel,
                                            this::adjustChanceBaseline,
                                            this::resetChanceBaseline),
                                    view(
                                            "Chance Rot",
                                            this::chanceRotationLabel,
                                            this::adjustChanceRotation,
                                            this::resetChanceRotation))
                        }));
        banks.put(
                EncoderMode.USER_2,
                new EncoderBank(
                        "1: Pitch\n2: Pitch Expr\n3: Length / Alt Play Start / Shift Rate\n4: Reset Hits / Alt Rat Mode",
                        EncoderFooterLegend.of("Ptch", "PExp", "Len", "Rset"),
                        new EncoderSlotBinding[] {
                            choiceSlot("Pitch", this::pitchLabel, this::adjustPitch),
                            modifierChoiceSlot(
                                    NoteVariationParameter.PITCH,
                                    view(
                                            "Pitch Expr",
                                            this::pitchExpressionPrimaryLabel,
                                            this::adjustPitchExpressionPrimary,
                                            this::resetPitchExpressionPrimary),
                                    view(
                                            "Ptc Center",
                                            this::pitchExpressionCenterLabel,
                                            this::adjustPitchExpressionCenter,
                                            this::resetPitchExpressionCenter),
                                    view(
                                            "Ptc Rotate",
                                            this::pitchExpressionRotationLabel,
                                            this::adjustPitchExpressionRotation,
                                            this::resetPitchExpressionRotation)),
                            modifierChoiceSlot(
                                    view(
                                            "Length",
                                            this::clipLengthLabel,
                                            this::adjustClipBarCount,
                                            this::resetClipLength),
                                    view(
                                            "Play Start",
                                            this::playStartLabel,
                                            this::adjustPlayStart,
                                            this::resetPlayStart),
                                    view(
                                            "Rate",
                                            this::rateLabel,
                                            this::adjustRate,
                                            this::resetRate)),
                            modifierChoiceSlot(
                                    view(
                                            "Reset",
                                            () -> editablePulses.isEmpty() ? "No Hits" : "Ready",
                                            this::resetHitsFromEncoder,
                                            this::clearPulseEdits),
                                    view(
                                            "Rat Mode",
                                            this::ratchetTargetModeLabel,
                                            this::adjustRatchetTargetMode,
                                            this::resetRatchetTargetMode),
                                    null)
                        }));
        return new EncoderBankLayout(banks);
    }

    private ModifierEncoderView view(
            final String label,
            final java.util.function.Supplier<String> valueSupplier,
            final java.util.function.IntConsumer adjuster) {
        return view(label, valueSupplier, adjuster, null);
    }

    private ModifierEncoderView view(
            final String label,
            final java.util.function.Supplier<String> valueSupplier,
            final java.util.function.IntConsumer adjuster,
            final Runnable resetAction) {
        return new ModifierEncoderView(label, valueSupplier, adjuster, resetAction);
    }

    private EncoderSlotBinding modifierChoiceSlot(
            final ModifierEncoderView primary,
            final ModifierEncoderView alt,
            final ModifierEncoderView shift) {
        return modifierChoiceSlot(null, primary, alt, shift);
    }

    private EncoderSlotBinding modifierChoiceSlot(
            final NoteVariationParameter variationParameter,
            final ModifierEncoderView primary,
            final ModifierEncoderView alt,
            final ModifierEncoderView shift) {
        return new EncoderSlotBinding() {
            @Override
            public double stepSize() {
                return MixerEncoderProfile.STEP_SIZE;
            }

            @Override
            public void bind(
                    final StepSequencerEncoderLayer handler,
                    final Layer layer,
                    final TouchEncoder encoder,
                    final int slotIndex) {
                final EncoderStepAccumulator normal =
                        new EncoderStepAccumulator(STEPPED_ENCODER_THRESHOLD);
                final EncoderStepAccumulator altAccumulator =
                        new EncoderStepAccumulator(STEPPED_ENCODER_THRESHOLD);
                final EncoderStepAccumulator shiftAccumulator =
                        new EncoderStepAccumulator(STEPPED_ENCODER_THRESHOLD);
                encoder.bindEncoder(
                        layer,
                        inc -> {
                            final ModifierEncoderView currentView = activeView(primary, alt, shift);
                            final EncoderStepAccumulator accumulator =
                                    driver.isGlobalShiftHeld() && shift != null
                                            ? shiftAccumulator
                                            : driver.isGlobalAltHeld() && alt != null
                                                    ? altAccumulator
                                                    : normal;
                            final int steps = accumulator.consume(inc);
                            if (steps != 0) {
                                if (variationParameter != null
                                        && handleNoteVariationTurn(variationParameter, steps)) {
                                    return;
                                }
                                if (hasHeldPulse()) {
                                    padSurface.markHeldPulseConsumed();
                                }
                                currentView.adjuster().accept(steps);
                            }
                        });
                encoder.bindTouched(
                        layer,
                        touched -> {
                            if (variationParameter != null
                                    && handleNoteVariationTouch(variationParameter, touched)) {
                                if (!touched) {
                                    normal.reset();
                                    altAccumulator.reset();
                                    shiftAccumulator.reset();
                                }
                                return;
                            }
                            if (touched) {
                                final ModifierEncoderView currentView =
                                        activeView(primary, alt, shift);
                                if (handleModifierViewReset(currentView)) {
                                    return;
                                }
                                oled.valueInfo(
                                        currentView.label(), currentView.valueSupplier().get());
                            } else {
                                normal.reset();
                                altAccumulator.reset();
                                shiftAccumulator.reset();
                                oled.clearScreenDelayed();
                            }
                        });
            }
        };
    }

    private EncoderSlotBinding modifierContinuousSlot(
            final ModifierEncoderView primary,
            final ModifierEncoderView alt,
            final ModifierEncoderView shift) {
        return new EncoderSlotBinding() {
            @Override
            public double stepSize() {
                return MixerEncoderProfile.STEP_SIZE;
            }

            @Override
            public void bind(
                    final StepSequencerEncoderLayer handler,
                    final Layer layer,
                    final TouchEncoder encoder,
                    final int slotIndex) {
                encoder.bindEncoder(
                        layer,
                        inc -> {
                            if (inc != 0 && hasHeldPulse()) {
                                padSurface.markHeldPulseConsumed();
                            }
                            activeView(primary, alt, shift).adjuster().accept(inc);
                        });
                encoder.bindTouched(
                        layer,
                        touched -> {
                            if (touched) {
                                final ModifierEncoderView currentView =
                                        activeView(primary, alt, shift);
                                if (handleModifierViewReset(currentView)) {
                                    return;
                                }
                                oled.valueInfo(
                                        currentView.label(), currentView.valueSupplier().get());
                            } else {
                                oled.clearScreenDelayed();
                            }
                        });
            }
        };
    }

    private EncoderSlotBinding modifierContinuousWithSteppedAltSlot(
            final ModifierEncoderView primary,
            final ModifierEncoderView alt,
            final ModifierEncoderView shift) {
        return new EncoderSlotBinding() {
            @Override
            public double stepSize() {
                return MixerEncoderProfile.STEP_SIZE;
            }

            @Override
            public void bind(
                    final StepSequencerEncoderLayer handler,
                    final Layer layer,
                    final TouchEncoder encoder,
                    final int slotIndex) {
                final EncoderStepAccumulator altAccumulator =
                        new EncoderStepAccumulator(STEPPED_ENCODER_THRESHOLD);
                encoder.bindEncoder(
                        layer,
                        inc -> {
                            if (inc != 0 && hasHeldPulse()) {
                                padSurface.markHeldPulseConsumed();
                            }
                            if (driver.isGlobalAltHeld() && alt != null) {
                                final int steps = altAccumulator.consume(inc);
                                if (steps != 0) {
                                    alt.adjuster().accept(steps);
                                }
                                return;
                            }
                            activeView(primary, null, shift).adjuster().accept(inc);
                        });
                encoder.bindTouched(
                        layer,
                        touched -> {
                            if (touched) {
                                final ModifierEncoderView currentView =
                                        activeView(primary, alt, shift);
                                if (handleModifierViewReset(currentView)) {
                                    return;
                                }
                                oled.valueInfo(
                                        currentView.label(), currentView.valueSupplier().get());
                            } else {
                                altAccumulator.reset();
                                oled.clearScreenDelayed();
                            }
                        });
            }
        };
    }

    private EncoderSlotBinding modifierContinuousWithSteppedModifiersSlot(
            final ModifierEncoderView primary,
            final ModifierEncoderView alt,
            final ModifierEncoderView shift) {
        return new EncoderSlotBinding() {
            @Override
            public double stepSize() {
                return MixerEncoderProfile.STEP_SIZE;
            }

            @Override
            public void bind(
                    final StepSequencerEncoderLayer handler,
                    final Layer layer,
                    final TouchEncoder encoder,
                    final int slotIndex) {
                final EncoderStepAccumulator altAccumulator =
                        new EncoderStepAccumulator(STEPPED_ENCODER_THRESHOLD);
                final EncoderStepAccumulator shiftAccumulator =
                        new EncoderStepAccumulator(STEPPED_ENCODER_THRESHOLD);
                encoder.bindEncoder(
                        layer,
                        inc -> {
                            if (inc != 0 && hasHeldPulse()) {
                                padSurface.markHeldPulseConsumed();
                            }
                            if (driver.isGlobalShiftHeld() && shift != null) {
                                final int steps = shiftAccumulator.consume(inc);
                                if (steps != 0) {
                                    shift.adjuster().accept(steps);
                                }
                                return;
                            }
                            if (driver.isGlobalAltHeld() && alt != null) {
                                final int steps = altAccumulator.consume(inc);
                                if (steps != 0) {
                                    alt.adjuster().accept(steps);
                                }
                                return;
                            }
                            primary.adjuster().accept(inc);
                        });
                encoder.bindTouched(
                        layer,
                        touched -> {
                            if (touched) {
                                final ModifierEncoderView currentView =
                                        activeView(primary, alt, shift);
                                if (handleModifierViewReset(currentView)) {
                                    return;
                                }
                                oled.valueInfo(
                                        currentView.label(), currentView.valueSupplier().get());
                            } else {
                                altAccumulator.reset();
                                shiftAccumulator.reset();
                                oled.clearScreenDelayed();
                            }
                        });
            }
        };
    }

    private ModifierEncoderView activeView(
            final ModifierEncoderView primary,
            final ModifierEncoderView alt,
            final ModifierEncoderView shift) {
        if (driver.isGlobalShiftHeld() && shift != null) {
            return shift;
        }
        if (driver.isGlobalAltHeld() && alt != null) {
            return alt;
        }
        return primary;
    }

    private boolean handleModifierViewReset(final ModifierEncoderView view) {
        return driver.handleKnobModeEncoderReset(
                true,
                view.resetAction() != null,
                view.label(),
                "No reset",
                () -> view.resetAction().run(),
                () -> oled.valueInfo(view.label(), view.valueSupplier().get()));
    }

    private EncoderSlotBinding continuousSlot(
            final String label,
            final java.util.function.Supplier<String> valueSupplier,
            final java.util.function.IntConsumer adjuster) {
        return new EncoderSlotBinding() {
            @Override
            public double stepSize() {
                return MixerEncoderProfile.STEP_SIZE;
            }

            @Override
            public void bind(
                    final StepSequencerEncoderLayer handler,
                    final Layer layer,
                    final TouchEncoder encoder,
                    final int slotIndex) {
                encoder.bindEncoder(
                        layer,
                        inc -> {
                            if (inc != 0 && hasHeldPulse()) {
                                padSurface.markHeldPulseConsumed();
                            }
                            adjuster.accept(inc);
                        });
                encoder.bindTouched(
                        layer,
                        touched -> {
                            if (touched) {
                                oled.valueInfo(label, valueSupplier.get());
                            } else {
                                oled.clearScreenDelayed();
                            }
                        });
            }
        };
    }

    private EncoderSlotBinding countSlot(
            final String label,
            final java.util.function.Supplier<String> valueSupplier,
            final java.util.function.IntConsumer adjuster) {
        return choiceSlot(label, valueSupplier, adjuster);
    }

    private EncoderSlotBinding choiceSlot(
            final String label,
            final java.util.function.Supplier<String> valueSupplier,
            final java.util.function.IntConsumer adjuster) {
        return new EncoderSlotBinding() {
            @Override
            public double stepSize() {
                return MixerEncoderProfile.STEP_SIZE;
            }

            @Override
            public void bind(
                    final StepSequencerEncoderLayer handler,
                    final Layer layer,
                    final TouchEncoder encoder,
                    final int slotIndex) {
                encoder.bindThresholdedEncoder(
                        layer,
                        STEPPED_ENCODER_THRESHOLD,
                        STEPPED_ENCODER_FINE_THRESHOLD,
                        driver::isGlobalShiftHeld,
                        steps -> {
                            if (steps != 0 && hasHeldPulse()) {
                                padSurface.markHeldPulseConsumed();
                            }
                            adjuster.accept(steps);
                        });
                encoder.bindTouched(
                        layer,
                        touched -> {
                            if (touched) {
                                oled.valueInfo(label, valueSupplier.get());
                            } else {
                                oled.clearScreenDelayed();
                            }
                        });
            }
        };
    }

    private void adjustDensity(final int amount) {
        if (amount == 0) {
            return;
        }
        final double displayedDensity = clampUnit(displayDensity() + amount * DENSITY_DISPLAY_STEP);
        parameters.setDensity(internalDensityForDisplay(displayedDensity));
        generatePattern("Density", densityLabel());
    }

    private void adjustDensityDirection(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setDensityDirection(
                parameters.densityDirection() == NestedRhythmGenerator.DensityDirection.KEEP_STRONG
                        ? NestedRhythmGenerator.DensityDirection.KEEP_WEAK
                        : NestedRhythmGenerator.DensityDirection.KEEP_STRONG);
        generatePattern("Dens Dir", densityDirectionLabel());
    }

    private void adjustCluster(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setCluster(clampUnit(parameters.cluster() + amount * 0.05));
        generatePattern("Cluster", clusterLabel());
    }

    private void adjustRecurrenceDepth(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setRecurrenceDepth(clampUnit(parameters.recurrenceDepth() + amount * 0.05));
        refreshGeneratedRecurrenceDefaults();
        applyEditablePattern("Recurrence", recurrenceDepthLabel());
    }

    private void adjustTupletTargets(final int amount) {
        parameters.setTupletTargets(
                Math.max(0, Math.min(totalTupletHalfBars(), parameters.tupletTargets() + amount)));
        generatePattern("Tuplet", tupletTargetLabel());
    }

    private void adjustTupletDivisions(final int amount) {
        parameters.setTupletDivisions(
                stepCount(
                        normalizeTupletDivisions(parameters.tupletDivisions()),
                        amount,
                        availableTupletDivisions()));
        generatePattern("Tup.Div", tupletDivisionLabel());
    }

    private void adjustTupletTargetPhase(final int amount) {
        parameters.setTupletTargetPhase(
                Math.floorMod(parameters.tupletTargetPhase() + amount, totalTupletHalfBars()));
        generatePattern("Target Phase", tupletTargetPhaseLabel());
    }

    private void adjustRatchetTargets(final int amount) {
        parameters.setRatchetTargets(
                Math.max(0, Math.min(totalRatchetRegions(), parameters.ratchetTargets() + amount)));
        generatePattern("Ratchet", ratchetTargetLabel());
    }

    private void adjustRatchetDivisions(final int amount) {
        parameters.setRatchetDivisions(
                stepCount(parameters.ratchetDivisions(), amount, RATCHET_DIVISION_VALUES));
        generatePattern("Rat.Div", ratchetDivisionLabel());
    }

    private void adjustRatchetTargetPhase(final int amount) {
        final int totalRegions = totalRatchetRegions();
        if (totalRegions <= 0) {
            parameters.setRatchetTargets(0);
            parameters.setRatchetTargetPhase(0);
            generatePattern("Target Phase", ratchetTargetPhaseLabel());
            return;
        }
        parameters.setRatchetTargetPhase(
                Math.floorMod(parameters.ratchetTargetPhase() + amount, totalRegions));
        generatePattern("Target Phase", ratchetTargetPhaseLabel());
    }

    private void adjustRatchetTargetMode(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setRatchetTargetMode(
                parameters.ratchetTargetMode() == NestedRhythmGenerator.RatchetTargetMode.DEFAULT
                        ? NestedRhythmGenerator.RatchetTargetMode.BARLOW
                        : NestedRhythmGenerator.RatchetTargetMode.DEFAULT);
        generatePattern("Rat Mode", ratchetTargetModeLabel());
    }

    private void adjustVelocityDepth(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setVelocityDepth(
                Math.max(
                        NestedRhythmGenerator.MIN_VELOCITY_DEPTH,
                        Math.min(
                                NestedRhythmGenerator.MAX_VELOCITY_DEPTH,
                                parameters.velocityDepth() + amount * 0.05)));
        generatePattern("Vel Depth", velocityDepthLabel());
    }

    private void adjustVelocityPrimary(final int amount) {
        if (hasHeldPulse()) {
            adjustSelectedHitVelocity(amount);
            return;
        }
        adjustVelocityDepth(amount);
    }

    private void adjustVelocityCenter(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setVelocityCenter(
                Math.max(1, Math.min(127, parameters.velocityCenter() + amount)));
        generatePattern("Vel Center", velocityCenterLabel());
    }

    private void adjustVelocityRotation(final int amount) {
        parameters.setVelocityRotation(
                Math.floorMod(
                        parameters.velocityRotation() + amount,
                        NestedRhythmGenerator.contourLength()));
        generatePattern("Vel Rotate", Integer.toString(parameters.velocityRotation()));
    }

    private void adjustPressureCenter(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setPressureCenter(clampUnit(parameters.pressureCenter() + amount * 0.05));
        applyEditablePattern("Pressure", pressureCenterLabel());
    }

    private void adjustPressurePrimary(final int amount) {
        if (hasHeldPulse()) {
            adjustSelectedHitPressure(amount);
            return;
        }
        adjustPressureSpread(amount);
    }

    private void adjustPressureSpread(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setPressureSpread(clampUnit(parameters.pressureSpread() + amount * 0.05));
        applyEditablePattern("Prs Spread", pressureSpreadLabel());
    }

    private void adjustPressureRotation(final int amount) {
        parameters.setPressureRotation(
                Math.floorMod(
                        parameters.pressureRotation() + amount,
                        NestedRhythmGenerator.contourLength()));
        applyEditablePattern("Prs Rotate", pressureRotationLabel());
    }

    private void adjustTimbreCenter(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setTimbreCenter(clampSignedUnit(parameters.timbreCenter() + amount * 0.05));
        applyEditablePattern("Timbre", timbreCenterLabel());
    }

    private void adjustTimbrePrimary(final int amount) {
        if (hasHeldPulse()) {
            adjustSelectedHitTimbre(amount);
            return;
        }
        adjustTimbreSpread(amount);
    }

    private void adjustTimbreSpread(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setTimbreSpread(clampUnit(parameters.timbreSpread() + amount * 0.05));
        applyEditablePattern("Tmb Spread", timbreSpreadLabel());
    }

    private void adjustTimbreRotation(final int amount) {
        parameters.setTimbreRotation(
                Math.floorMod(
                        parameters.timbreRotation() + amount,
                        NestedRhythmGenerator.contourLength()));
        applyEditablePattern("Tmb Rotate", timbreRotationLabel());
    }

    private void adjustPitchExpressionCenter(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setPitchExpressionCenter(
                clampPitchExpression(parameters.pitchExpressionCenter() + amount));
        applyEditablePattern("Pitch Expr", pitchExpressionCenterLabel());
    }

    private void adjustPitchExpressionPrimary(final int amount) {
        if (hasHeldPulse()) {
            adjustSelectedHitPitchExpression(amount);
            return;
        }
        adjustPitchExpressionSpread(amount);
    }

    private void adjustPitchExpressionSpread(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setPitchExpressionSpread(
                clampPitchExpressionSpread(parameters.pitchExpressionSpread() + amount));
        applyEditablePattern("Ptc Spread", pitchExpressionSpreadLabel());
    }

    private void adjustPitchExpressionRotation(final int amount) {
        parameters.setPitchExpressionRotation(
                Math.floorMod(
                        parameters.pitchExpressionRotation() + amount,
                        NestedRhythmGenerator.contourLength()));
        applyEditablePattern("Ptc Rotate", pitchExpressionRotationLabel());
    }

    private void adjustClipBarCount(final int amount) {
        if (amount == 0 || !ensureClipAvailable()) {
            return;
        }
        final double currentLength = observedLoopLengthBeats();
        final double nextLength =
                NestedRhythmLoopLength.steppedBarLengthBeats(
                        currentLength,
                        NestedRhythmGenerator.beatsPerBar(meterNumerator(), meterDenominator()),
                        CLIP_BAR_COUNT_VALUES,
                        amount);
        if (Math.abs(nextLength - currentLength) <= 0.0001) {
            oled.valueInfo("Length", amount < 0 ? "Min" : "Max");
            driver.notifyPopup("Length", amount < 0 ? "Min" : "Max");
            return;
        }
        writeControllerLoopLength(nextLength, "Length");
    }

    private void adjustRate(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setRate(stepRate(parameters.rate(), amount));
        normalizeTupletControls();
        normalizeRatchetControls();
        generatePattern("Rate", rateLabel());
    }

    private void adjustRelativeClipLength(final int direction) {
        if (direction == 0 || !ensureClipAvailable()) {
            return;
        }
        final double currentLength = observedLoopLengthBeats();
        final double nextLength =
                NestedRhythmLoopLength.relativeLengthBeats(
                        currentLength, direction, 0.25, maxLoopLengthBeats());
        if (Math.abs(nextLength - currentLength) <= 0.0001) {
            oled.valueInfo("Clip Length", direction < 0 ? "Min" : "Max");
            driver.notifyPopup("Clip Length", direction < 0 ? "Min" : "Max");
            return;
        }
        writeControllerLoopLength(nextLength, "Clip Length");
    }

    private void writeControllerLoopLength(final double targetBeats, final String label) {
        clipLengthSyncSuppressed = true;
        try {
            applyClipLengthFromBeats(targetBeats);
            final double normalizedLength = loopLengthBeats();
            cursorClip.getLoopLength().set(normalizedLength);
            clampPlayStartToLoop();
            generatePatternInCurrentState(label, clipLengthLabel());
        } finally {
            clipLengthSyncSuppressed = false;
        }
    }

    private void adjustPlayStart(final int amount) {
        adjustPlayStart(amount, false);
    }

    private void adjustPlayStart(final int amount, final boolean fine) {
        if (amount == 0 || !ensureClipAvailable()) {
            return;
        }
        refreshClipCursor();
        final double loopStart = cursorClip.getLoopStart().get();
        final double current =
                ClipLoopWindow.relativeBeat(
                        cursorClip.getPlayStart().get(), loopStart, loopLengthBeats());
        final double next =
                fine
                        ? NestedRhythmPlayStart.incrementByStep(
                                current, loopLengthBeats(), CLIP_STEP_SIZE, amount)
                        : NestedRhythmPlayStart.increment(
                                current, loopLengthBeats(), meterDenominator(), amount);
        cursorClip
                .getPlayStart()
                .set(ClipLoopWindow.absoluteBeat(next, loopStart, loopLengthBeats()));
        final String label = fine ? "Play Start Fine" : "Play Start";
        final String value = playStartLabel(next);
        oled.valueInfo(label, value);
        driver.notifyPopup(label, value);
    }

    private void snapPlayStartToGrid() {
        if (!ensureClipAvailable()) {
            return;
        }
        refreshClipCursor();
        final double loopStart = cursorClip.getLoopStart().get();
        final double next =
                NestedRhythmPlayStart.snapToGrid(
                        ClipLoopWindow.relativeBeat(
                                cursorClip.getPlayStart().get(), loopStart, loopLengthBeats()),
                        loopLengthBeats(),
                        NestedRhythmPlayStart.beatStep(meterDenominator()));
        cursorClip
                .getPlayStart()
                .set(ClipLoopWindow.absoluteBeat(next, loopStart, loopLengthBeats()));
        final String value = playStartLabel(next);
        oled.valueInfo("Play Start Snap", value);
        driver.notifyPopup("Play Start Snap", value);
    }

    private void adjustChancePrimary(final int amount) {
        if (hasHeldPulse()) {
            adjustSelectedHitChance(amount);
            return;
        }
        adjustChancePlayProbability(amount);
    }

    private void adjustChancePlayProbability(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setChancePlayProbability(
                clampUnit(parameters.chancePlayProbability() + amount * 0.05));
        applyEditablePattern("Chance", chancePrimaryLabel());
    }

    private void adjustChanceBaseline(final int amount) {
        if (amount == 0) {
            return;
        }
        parameters.setChanceBaseline(clampUnit(parameters.chanceBaseline() + amount * 0.05));
        applyEditablePattern("Chance Base", chanceBaselineLabel());
    }

    private void adjustChanceRotation(final int amount) {
        parameters.setChanceRotation(
                Math.floorMod(
                        parameters.chanceRotation() + amount,
                        NestedRhythmGenerator.contourLength()));
        applyEditablePattern("Chance Rot", chanceRotationLabel());
    }

    private void adjustSelectedHitVelocity(final int amount) {
        if (!hasHeldPulse() || amount == 0) {
            return;
        }
        final NestedRhythmEditablePulse pulse = editablePulses.get(activePulseIndex());
        pulse.velocityOffset = Math.max(-48, Math.min(48, pulse.velocityOffset + amount * 2));
        applyEditablePattern("Hit Vel", Integer.toString(pulse.effectiveVelocity()));
    }

    private void adjustSelectedHitPressure(final int amount) {
        if (!hasHeldPulse() || amount == 0) {
            return;
        }
        final NestedRhythmEditablePulse pulse = editablePulses.get(activePulseIndex());
        pulse.pressureOffset = clampSignedUnit(pulse.pressureOffset + amount * 0.05);
        applyEditablePattern("Pressure", pressurePrimaryLabel());
    }

    private void adjustSelectedHitTimbre(final int amount) {
        if (!hasHeldPulse() || amount == 0) {
            return;
        }
        final NestedRhythmEditablePulse pulse = editablePulses.get(activePulseIndex());
        pulse.timbreOffset = clampSignedUnit(pulse.timbreOffset + amount * 0.05);
        applyEditablePattern("Timbre", timbrePrimaryLabel());
    }

    private void adjustSelectedHitPitchExpression(final int amount) {
        if (!hasHeldPulse() || amount == 0) {
            return;
        }
        final NestedRhythmEditablePulse pulse = editablePulses.get(activePulseIndex());
        pulse.pitchExpressionOffset = clampPitchExpression(pulse.pitchExpressionOffset + amount);
        applyEditablePattern("Pitch Expr", pitchExpressionPrimaryLabel());
    }

    private void adjustSelectedHitChance(final int amount) {
        if (!hasHeldPulse() || amount == 0) {
            return;
        }
        final NestedRhythmEditablePulse pulse = editablePulses.get(activePulseIndex());
        pulse.chanceOffset = clampSignedUnit(pulse.chanceOffset + amount * 0.05);
        applyEditablePattern("Chance", chancePrimaryLabel());
    }

    private void adjustSelectedHitGate(final int amount) {
        if (editablePulses.isEmpty() || amount == 0) {
            return;
        }
        if (hasHeldPulse()) {
            final NestedRhythmEditablePulse pulse = editablePulses.get(activePulseIndex());
            pulse.gateScale = clampGateScale(pulse.gateScale + amount * 0.05);
            applyEditablePattern("Hit Gate", "%.2f".formatted(pulse.gateScale));
            return;
        }
        final double nextGateScale = clampGateScale(globalGateScale() + amount * 0.05);
        for (final NestedRhythmEditablePulse pulse : editablePulses) {
            pulse.gateScale = nextGateScale;
        }
        applyEditablePattern("Gate All", "%.2f".formatted(nextGateScale));
    }

    private void adjustPitch(final int amount) {
        if (amount == 0) {
            return;
        }
        final int previousBaseNote = driver.getSharedBaseMidiNote();
        final int nextBaseNote = Math.max(0, Math.min(95, previousBaseNote + amount));
        driver.setSharedRootNote(Math.floorMod(nextBaseNote, 12));
        driver.setSharedOctave(Math.floorDiv(nextBaseNote, 12));
        if (!editablePulses.isEmpty()) {
            final int delta = nextBaseNote - previousBaseNote;
            for (final NestedRhythmEditablePulse pulse : editablePulses) {
                pulse.midiNote = Math.max(0, Math.min(127, pulse.midiNote + delta));
            }
            applyEditablePattern("Pitch", pitchLabel());
            return;
        }
        generatePattern("Pitch", pitchLabel());
    }

    private void resetHitsFromEncoder(final int amount) {
        if (amount != 0) {
            clearPulseEdits();
        }
    }

    private void resetDensity() {
        parameters.setDensity(1.0);
        generatePattern("Density", densityLabel());
    }

    private void resetDensityDirection() {
        parameters.setDensityDirection(NestedRhythmGenerator.DensityDirection.KEEP_STRONG);
        generatePattern("Dens Dir", densityDirectionLabel());
    }

    private void resetRecurrenceDepth() {
        parameters.setRecurrenceDepth(0.0);
        refreshGeneratedRecurrenceDefaults();
        applyEditablePattern("Recurrence", recurrenceDepthLabel());
    }

    private void resetTupletTargets() {
        parameters.setTupletTargets(0);
        generatePattern("Tuplet", tupletTargetLabel());
    }

    private void resetTupletDivisions() {
        parameters.setTupletDivisions(3);
        generatePattern("Tup.Div", tupletDivisionLabel());
    }

    private void resetTupletTargetPhase() {
        parameters.setTupletTargetPhase(0);
        generatePattern("Target Phase", tupletTargetPhaseLabel());
    }

    private void resetRatchetTargets() {
        parameters.setRatchetTargets(0);
        generatePattern("Ratchet", ratchetTargetLabel());
    }

    private void resetRatchetDivisions() {
        parameters.setRatchetDivisions(2);
        generatePattern("Rat.Div", ratchetDivisionLabel());
    }

    private void resetRatchetTargetPhase() {
        parameters.setRatchetTargetPhase(0);
        generatePattern("Target Phase", ratchetTargetPhaseLabel());
    }

    private void resetRatchetTargetMode() {
        parameters.setRatchetTargetMode(NestedRhythmGenerator.RatchetTargetMode.DEFAULT);
        generatePattern("Rat Mode", ratchetTargetModeLabel());
    }

    private void resetCluster() {
        parameters.setCluster(0.0);
        generatePattern("Cluster", clusterLabel());
    }

    private void resetRate() {
        parameters.setRate(1.0);
        normalizeTupletControls();
        normalizeRatchetControls();
        generatePattern("Rate", rateLabel());
    }

    private void resetPlayStart() {
        if (!ensureClipAvailable()) {
            return;
        }
        cursorClip.getPlayStart().set(cursorClip.getLoopStart().get());
    }

    private void resetClipLength() {
        writeControllerLoopLength(
                NestedRhythmGenerator.beatsPerBar(meterNumerator(), meterDenominator()), "Length");
    }

    private void resetVelocityPrimary() {
        if (hasHeldPulse()) {
            editablePulses.get(activePulseIndex()).velocityOffset = 0;
            applyEditablePattern("Hit Vel", velocityPrimaryLabel());
            return;
        }
        parameters.setVelocityDepth(NestedRhythmGenerator.DEFAULT_VELOCITY_DEPTH);
        generatePattern("Vel Depth", velocityDepthLabel());
    }

    private void resetVelocityCenter() {
        parameters.setVelocityCenter(100);
        generatePattern("Vel Center", velocityCenterLabel());
    }

    private void resetVelocityRotation() {
        parameters.setVelocityRotation(0);
        generatePattern("Vel Rotate", velocityRotationLabel());
    }

    private void resetPressurePrimary() {
        if (hasHeldPulse()) {
            editablePulses.get(activePulseIndex()).pressureOffset = 0.0;
            applyEditablePattern("Pressure", pressurePrimaryLabel());
            return;
        }
        parameters.setPressureSpread(0.0);
        applyEditablePattern("Prs Spread", pressureSpreadLabel());
    }

    private void resetPressureCenter() {
        parameters.setPressureCenter(0.0);
        applyEditablePattern("Pressure", pressureCenterLabel());
    }

    private void resetPressureRotation() {
        parameters.setPressureRotation(0);
        applyEditablePattern("Prs Rotate", pressureRotationLabel());
    }

    private void resetTimbrePrimary() {
        if (hasHeldPulse()) {
            editablePulses.get(activePulseIndex()).timbreOffset = 0.0;
            applyEditablePattern("Timbre", timbrePrimaryLabel());
            return;
        }
        parameters.setTimbreSpread(0.0);
        applyEditablePattern("Tmb Spread", timbreSpreadLabel());
    }

    private void resetTimbreCenter() {
        parameters.setTimbreCenter(0.0);
        applyEditablePattern("Timbre", timbreCenterLabel());
    }

    private void resetTimbreRotation() {
        parameters.setTimbreRotation(0);
        applyEditablePattern("Tmb Rotate", timbreRotationLabel());
    }

    private void resetChancePrimary() {
        if (hasHeldPulse()) {
            editablePulses.get(activePulseIndex()).chanceOffset = 0.0;
            applyEditablePattern("Chance", chancePrimaryLabel());
            return;
        }
        parameters.setChancePlayProbability(1.0);
        applyEditablePattern("Chance", chancePrimaryLabel());
    }

    private void resetChanceBaseline() {
        parameters.setChanceBaseline(1.0);
        applyEditablePattern("Chance Base", chanceBaselineLabel());
    }

    private void resetChanceRotation() {
        parameters.setChanceRotation(0);
        applyEditablePattern("Chance Rot", chanceRotationLabel());
    }

    private void resetPitchExpressionPrimary() {
        if (hasHeldPulse()) {
            editablePulses.get(activePulseIndex()).pitchExpressionOffset = 0.0;
            applyEditablePattern("Pitch Expr", pitchExpressionPrimaryLabel());
            return;
        }
        parameters.setPitchExpressionSpread(0.0);
        applyEditablePattern("Ptc Spread", pitchExpressionSpreadLabel());
    }

    private void resetPitchExpressionCenter() {
        parameters.setPitchExpressionCenter(0.0);
        applyEditablePattern("Pitch Expr", pitchExpressionCenterLabel());
    }

    private void resetPitchExpressionRotation() {
        parameters.setPitchExpressionRotation(0);
        applyEditablePattern("Ptc Rotate", pitchExpressionRotationLabel());
    }

    private void setLastStep(final int stepIndex) {
        if (!ensureClipAvailable()) {
            return;
        }
        lastStepIndex = NestedRhythmLoopLength.normalizeLastStepIndex(stepIndex);
        refreshClipCursor();
        cursorClip.getLoopLength().set(loopLengthBeats());
        clampPlayStartToLoop();
        final String label = Integer.toString(lastStepIndex + 1);
        oled.valueInfo("Last Step", label);
        driver.notifyPopup("Last Step", label);
    }

    private EncoderSlotBinding mixerSlot(final int index, final String label) {
        return new EncoderSlotBinding() {
            @Override
            public double stepSize() {
                return MixerEncoderProfile.STEP_SIZE;
            }

            @Override
            public void bind(
                    final StepSequencerEncoderLayer handler,
                    final Layer layer,
                    final TouchEncoder encoder,
                    final int slotIndex) {
                final Parameter parameter =
                        switch (index) {
                            case 0 -> cursorTrack.volume();
                            case 1 -> cursorTrack.pan();
                            case 2 -> cursorTrack.sendBank().getItemAt(0);
                            default -> cursorTrack.sendBank().getItemAt(1);
                        };
                final EncoderValueProfile profile =
                        index == 1 ? EncoderValueProfile.PAN : EncoderValueProfile.LARGE_RANGE;
                ParameterEncoderBinding.bind(
                        encoder,
                        layer,
                        slotIndex,
                        parameter,
                        label,
                        driver::isGlobalShiftHeld,
                        mixerResetPolicy(index),
                        driver.knobModeEncoderResetControl(),
                        profile,
                        index == 1,
                        oled::valueInfoWithBar,
                        oled::clearScreenDelayed);
            }
        };
    }

    private ParameterEncoderBinding.ResetPolicy mixerResetPolicy(final int index) {
        return ParameterEncoderBinding.ResetPolicy.PARAMETER_DEFAULT;
    }

    private void ignoreEncoder(final int amount) {}

    private String selectedVelocityLabel() {
        return hasHeldPulse()
                ? Integer.toString(editablePulses.get(activePulseIndex()).effectiveVelocity())
                : "None";
    }

    private String velocityDepthLabel() {
        return "%.2fx".formatted(parameters.velocityDepth());
    }

    private String velocityCenterLabel() {
        return Integer.toString(parameters.velocityCenter());
    }

    private String velocityRotationLabel() {
        return Integer.toString(parameters.velocityRotation());
    }

    private String velocityPrimaryLabel() {
        return hasHeldPulse()
                ? Integer.toString(editablePulses.get(activePulseIndex()).effectiveVelocity())
                : velocityDepthLabel();
    }

    private String densityLabel() {
        return percentLabel(displayDensity());
    }

    private String densityDirectionLabel() {
        return parameters.densityDirection() == NestedRhythmGenerator.DensityDirection.KEEP_WEAK
                ? "Weak"
                : "Strong";
    }

    private double displayDensity() {
        return DENSITY_DISPLAY_MIN + parameters.density() * (1.0 - DENSITY_DISPLAY_MIN);
    }

    private double internalDensityForDisplay(final double displayedDensity) {
        return clampUnit((displayedDensity - DENSITY_DISPLAY_MIN) / (1.0 - DENSITY_DISPLAY_MIN));
    }

    private String pressureCenterLabel() {
        return percentLabel(parameters.pressureCenter());
    }

    private String pressurePrimaryLabel() {
        return hasHeldPulse()
                ? percentLabel(
                        editablePulses
                                .get(activePulseIndex())
                                .effectivePressure(expressionSettings()))
                : pressureSpreadLabel();
    }

    private String pressureSpreadLabel() {
        return percentLabel(parameters.pressureSpread());
    }

    private String pressureRotationLabel() {
        return Integer.toString(parameters.pressureRotation());
    }

    private String timbreCenterLabel() {
        return signedPercentLabel(parameters.timbreCenter());
    }

    private String timbrePrimaryLabel() {
        return hasHeldPulse()
                ? signedPercentLabel(
                        editablePulses
                                .get(activePulseIndex())
                                .effectiveTimbre(expressionSettings()))
                : timbreSpreadLabel();
    }

    private String timbreSpreadLabel() {
        return percentLabel(parameters.timbreSpread());
    }

    private String timbreRotationLabel() {
        return Integer.toString(parameters.timbreRotation());
    }

    private String pitchExpressionCenterLabel() {
        return "%.0f st".formatted(parameters.pitchExpressionCenter());
    }

    private String pitchExpressionPrimaryLabel() {
        return hasHeldPulse()
                ? "%.0f st"
                        .formatted(
                                editablePulses
                                        .get(activePulseIndex())
                                        .effectivePitchExpression(expressionSettings()))
                : pitchExpressionSpreadLabel();
    }

    private String pitchExpressionSpreadLabel() {
        return "%.0f st".formatted(parameters.pitchExpressionSpread());
    }

    private String pitchExpressionRotationLabel() {
        return Integer.toString(parameters.pitchExpressionRotation());
    }

    private String chanceBaselineLabel() {
        return percentLabel(parameters.chanceBaseline());
    }

    private String chancePrimaryLabel() {
        return hasHeldPulse()
                ? percentLabel(
                        editablePulses
                                .get(activePulseIndex())
                                .effectiveChance(expressionSettings()))
                : generatedChanceMinimumLabel();
    }

    private String chancePlayProbabilityLabel() {
        return percentLabel(parameters.chancePlayProbability());
    }

    private String generatedChanceMinimumLabel() {
        if (editablePulses.isEmpty()) {
            return chancePlayProbabilityLabel();
        }
        double minimum = 1.0;
        final NestedRhythmExpressionSettings settings = expressionSettings();
        for (final NestedRhythmEditablePulse pulse : editablePulses) {
            minimum = Math.min(minimum, pulse.effectiveChance(settings));
        }
        return percentLabel(minimum);
    }

    private String chanceRotationLabel() {
        return Integer.toString(parameters.chanceRotation());
    }

    private String recurrenceDepthLabel() {
        return percentLabel(parameters.recurrenceDepth());
    }

    private String ratchetTargetLabel() {
        return parameters.ratchetTargets() == 0 ? "Off" : parameters.ratchetTargets() + " cells";
    }

    private String ratchetDivisionLabel() {
        return "x" + parameters.ratchetDivisions();
    }

    private String ratchetTargetModeLabel() {
        return parameters.ratchetTargetMode() == NestedRhythmGenerator.RatchetTargetMode.BARLOW
                ? "B"
                : "Default";
    }

    private String clusterLabel() {
        return percentLabel(parameters.cluster());
    }

    private String pitchLabel() {
        return NoteGridLayout.noteName(driver.getSharedRootNote()) + driver.getSharedOctave();
    }

    private String clipLengthLabel() {
        final double bars =
                loopLengthBeats()
                        / NestedRhythmGenerator.beatsPerBar(meterNumerator(), meterDenominator());
        final int roundedBars = (int) Math.round(bars);
        if (Math.abs(bars - roundedBars) <= 0.0001) {
            return "%d Bar%s".formatted(roundedBars, roundedBars == 1 ? "" : "s");
        }
        return "%.2f Bars".formatted(bars);
    }

    private String rateLabel() {
        if (Math.abs(parameters.rate() - 0.25) <= 0.0001) {
            return "1/4x";
        }
        if (Math.abs(parameters.rate() - 0.5) <= 0.0001) {
            return "1/2x";
        }
        return "%.0fx".formatted(parameters.rate());
    }

    private String playStartLabel() {
        final double step = NestedRhythmPlayStart.beatStep(meterDenominator());
        final double playStart =
                ClipLoopWindow.relativeBeat(
                        cursorClip.getPlayStart().get(),
                        cursorClip.getLoopStart().get(),
                        loopLengthBeats());
        return playStartLabel(playStart, step);
    }

    private String playStartLabel(final double beatTime) {
        return playStartLabel(
                NestedRhythmPlayStart.wrap(beatTime, loopLengthBeats()),
                NestedRhythmPlayStart.beatStep(meterDenominator()));
    }

    private String playStartLabel(final double playStart, final double step) {
        final double beatIndexDouble = playStart / step;
        final int beatIndex = (int) Math.round(beatIndexDouble);
        if (Math.abs(beatIndexDouble - beatIndex) > 0.0001) {
            return "%.3f".formatted(playStart);
        }
        final int barIndex = beatIndex / meterNumerator();
        final int beatInBar = beatIndex % meterNumerator();
        return "%d.%d".formatted(barIndex + 1, beatInBar + 1);
    }

    private String meterLabel() {
        return "%d/%d".formatted(meterNumerator(), meterDenominator());
    }

    private String tupletTargetLabel() {
        return parameters.tupletTargets() == 0 ? "Off" : parameters.tupletTargets() + " spans";
    }

    private String tupletDivisionLabel() {
        return "x" + parameters.tupletDivisions();
    }

    private String tupletTargetPhaseLabel() {
        if (parameters.tupletTargets() == 0) {
            return "Off";
        }
        if (parameters.tupletTargets() >= totalTupletHalfBars()) {
            return "Whole";
        }
        final List<Integer> priorityOrder =
                NestedRhythmGenerator.tupletTargetPriorityOrder(totalTupletHalfBars());
        final List<Integer> targets = new ArrayList<>(parameters.tupletTargets());
        for (int index = 0; index < parameters.tupletTargets(); index++) {
            targets.add(
                    priorityOrder.get(
                            Math.floorMod(
                                    index + parameters.tupletTargetPhase(), priorityOrder.size())));
        }
        targets.sort(Comparator.naturalOrder());
        final List<String> labels = new ArrayList<>(targets.size());
        for (final int target : targets) {
            labels.add(Integer.toString(target + 1));
        }
        return String.join("+", labels);
    }

    private String ratchetTargetPhaseLabel() {
        final int totalRegions = totalRatchetRegions();
        if (parameters.ratchetTargets() == 0 || totalRegions <= 0) {
            return "Off";
        }
        final StringBuilder label = new StringBuilder();
        for (int index = 0; index < parameters.ratchetTargets(); index++) {
            if (index > 0) {
                label.append('+');
            }
            label.append("T")
                    .append(
                            Math.floorMod(index + parameters.ratchetTargetPhase(), totalRegions)
                                    + 1);
        }
        return label.toString();
    }

    private String selectedGateLabel() {
        if (editablePulses.isEmpty()) {
            return "None";
        }
        if (hasHeldPulse()) {
            return "%.2f".formatted(editablePulses.get(activePulseIndex()).gateScale);
        }
        final double globalGateScale = globalGateScale();
        return allGateScalesEqual(globalGateScale)
                ? "All %.2f".formatted(globalGateScale)
                : "All Mixed";
    }

    private String selectedHitLabel() {
        return hasHeldPulse() ? Integer.toString(activePulseIndex() + 1) : "None";
    }

    private String percentLabel(final double value) {
        return "%d%%".formatted((int) Math.round(value * 100.0));
    }

    private String signedPercentLabel(final double value) {
        return "%+d%%".formatted((int) Math.round(value * 100.0));
    }

    private boolean hasHeldPulse() {
        return padSurface.hasHeldPulse();
    }

    private String countLabel(final int count) {
        return count == 0 ? "Off" : Integer.toString(count);
    }

    private int stepCount(final int current, final int amount, final int[] values) {
        int index = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == current) {
                index = i;
                break;
            }
        }
        return values[Math.max(0, Math.min(values.length - 1, index + amount))];
    }

    private double stepRate(final double current, final int amount) {
        int index = 0;
        for (int i = 0; i < RATE_VALUES.length; i++) {
            if (Math.abs(RATE_VALUES[i] - current) <= 0.0001) {
                index = i;
                break;
            }
        }
        return RATE_VALUES[Math.max(0, Math.min(RATE_VALUES.length - 1, index + amount))];
    }

    private double clampUnit(final double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private double clampGateScale(final double value) {
        return Math.max(0.2, Math.min(1.5, value));
    }

    private double clampSignedUnit(final double value) {
        return Math.max(-1.0, Math.min(1.0, value));
    }

    private double clampPitchExpression(final double value) {
        return Math.max(-24.0, Math.min(24.0, value));
    }

    private double clampPitchExpressionSpread(final double value) {
        return Math.max(0.0, Math.min(24.0, value));
    }

    private double globalGateScale() {
        if (editablePulses.isEmpty()) {
            return 1.0;
        }
        double sum = 0.0;
        for (final NestedRhythmEditablePulse pulse : editablePulses) {
            sum += pulse.gateScale;
        }
        return sum / editablePulses.size();
    }

    private boolean allGateScalesEqual(final double reference) {
        for (final NestedRhythmEditablePulse pulse : editablePulses) {
            if (Math.abs(pulse.gateScale - reference) > 0.0001) {
                return false;
            }
        }
        return true;
    }

    private void clampPlayStartToLoop() {
        refreshClipCursor();
        cursorClip
                .getPlayStart()
                .set(
                        ClipLoopWindow.absoluteBeat(
                                ClipLoopWindow.relativeBeat(
                                        cursorClip.getPlayStart().get(),
                                        cursorClip.getLoopStart().get(),
                                        loopLengthBeats()),
                                cursorClip.getLoopStart().get(),
                                loopLengthBeats()));
    }

    private void refreshSelectedClipState() {
        selectedClipCoordinator.refreshState();
    }

    private void applySelectedClipState(final SelectedClipSlotState state) {
        selectedClipSlotIndex = state.slotIndex();
        if (selectedClipSlotIndex != lastSelectedClipSlotIndex) {
            observedNoteSteps.clear();
            noteVariationAdapter.clear();
            clipWriter.reset();
            nestedRhythmOwnsSelectedClip = false;
            lastSelectedClipSlotIndex = selectedClipSlotIndex;
        }
        selectedClipHasContent = state.hasContent();
        selectedClipColor = state.color();
        syncClipLengthFromDaw();
        normalizeTupletControls();
        normalizeRatchetControls();
    }

    private void syncClipLengthFromDaw() {
        syncClipLengthFromBeats(cursorClip.getLoopLength().get());
    }

    private void syncClipLengthFromBeats(final double loopLength) {
        if (clipLengthSyncSuppressed) {
            return;
        }
        applyClipLengthFromBeats(loopLength);
    }

    private void applyClipLengthFromBeats(final double loopLength) {
        if (loopLength <= 0.0001) {
            return;
        }
        final NestedRhythmLoopLength.Settings settings =
                NestedRhythmLoopLength.settingsFromBeats(
                        loopLength,
                        NestedRhythmGenerator.beatsPerBar(meterNumerator(), meterDenominator()),
                        CLIP_BAR_COUNT_VALUES);
        parameters.setClipBarCount(settings.barCount());
        lastStepIndex = settings.lastStepIndex();
        normalizeTupletControls();
        normalizeRatchetControls();
    }

    private void showNoClipIfNeeded() {
        final NoteClipAvailability.Failure failure = selectedClipCoordinator.availabilityFailure();
        if (failure != null) {
            oled.valueInfo(failure.title(), failure.oledDetail());
            driver.notifyPopup(failure.title(), failure.popupDetail());
        }
    }

    private void showClipAvailabilityFailure(final NoteClipAvailability.Failure failure) {
        oled.valueInfo(failure.title(), failure.oledDetail());
        driver.notifyPopup(failure.title(), failure.popupDetail());
    }

    private boolean canWriteSelectedClipFromContinuousControl() {
        if (nestedRhythmOwnsSelectedClip || !selectedClipHasContent && !hasObservedNotes()) {
            return true;
        }
        oled.valueInfo("Clip Exists", "PTRN DOWN");
        driver.notifyPopup("Clip Exists", "Press PATTERN DOWN to overwrite");
        return false;
    }

    @Override
    public void onClipCreated(final int index) {
        nestedRhythmOwnsSelectedClip = true;
        observedNoteSteps.clear();
        selectedClipCoordinator.scheduleRefresh(
                driver.getHost()::scheduleTask,
                CLIP_CREATE_GENERATE_DELAY_MS,
                () -> generatePatternForced("Generate", summaryLabel()));
    }

    private boolean ensureClipAvailable() {
        return selectedClipCoordinator.ensureAvailable();
    }

    private void refreshClipCursor() {
        selectedClipCoordinator.refreshCursor();
    }

    @Override
    public boolean isSelectHeld() {
        return selectHeld.get();
    }

    @Override
    public CursorRemoteControlsPage getActiveRemoteControlsPage() {
        return remoteControlsPage;
    }

    @Override
    public boolean isPadBeingHeld() {
        return hasHeldPulse();
    }

    @Override
    public List<NoteStep> getOnNotes() {
        return List.of();
    }

    @Override
    public List<NoteStep> getHeldNotes() {
        return List.of();
    }

    @Override
    public String getDetails(final List<NoteStep> heldNotes) {
        return selectedHitLabel();
    }

    @Override
    public double getGridResolution() {
        return CLIP_STEP_SIZE;
    }

    @Override
    public BooleanValueObject getLengthDisplay() {
        return lengthDisplay;
    }

    @Override
    public BooleanValueObject getDeleteHeld() {
        return deleteHeld;
    }

    @Override
    public String getPadInfo() {
        return "Nested";
    }

    @Override
    public void exitRecurrenceEdit() {}

    @Override
    public void enterRecurrenceEdit(final List<NoteStep> notes) {}

    @Override
    public void updateRecurrenceLength(final int length) {}

    @Override
    public void registerModifiedSteps(final List<NoteStep> notes) {}

    @Override
    public EncoderBankLayout getEncoderBankLayout() {
        return encoderBankLayout;
    }

    private boolean handleNoteVariationTurn(
            final NoteVariationParameter parameter, final int amount) {
        if (driver.isKnobModeHeld()
                || NoteVariationGesture.turn(driver.isGlobalShiftHeld(), driver.isGlobalAltHeld())
                        != NoteVariationGesture.Action.ADJUST_AMOUNT) {
            return false;
        }
        final double variationAmount = noteVariationAmounts.adjust(parameter, amount * 0.05);
        oled.valueInfo(
                parameter.displayName() + " Rand",
                "%d%%".formatted(Math.round(variationAmount * 100.0)));
        return true;
    }

    private boolean handleNoteVariationTouch(
            final NoteVariationParameter parameter, final boolean touched) {
        if (!touched && activeVariationTouches.remove(parameter)) {
            oled.clearScreenDelayed();
            return true;
        }
        if (!touched
                || NoteVariationGesture.touch(
                                driver.isGlobalShiftHeld(),
                                driver.isGlobalAltHeld(),
                                driver.isKnobModeHeld())
                        != NoteVariationGesture.Action.APPLY) {
            return false;
        }
        activeVariationTouches.add(parameter);
        applyNoteVariation(parameter);
        return true;
    }

    private void applyNoteVariation(final NoteVariationParameter parameter) {
        if (!ensureClipAvailable()) {
            return;
        }
        final ObservedNoteVariationAdapter.Result result =
                noteVariationAdapter.apply(
                        parameter,
                        noteVariationDefault(parameter),
                        noteVariationAmounts.amount(parameter),
                        ThreadLocalRandom.current().nextLong(),
                        observedLoopFineSteps());
        switch (result.status()) {
            case APPLIED -> oled.valueInfo("Randomized", result.noteCount() + " notes");
            case RESET ->
                    oled.valueInfo(
                            "Reset " + parameter.displayName(), result.noteCount() + " notes");
            case EMPTY -> oled.valueInfo("No notes", "Active loop");
            case TOO_LARGE -> oled.valueInfo("Clip too large", "No changes");
        }
    }

    private double noteVariationDefault(final NoteVariationParameter parameter) {
        return switch (parameter) {
            case VELOCITY -> parameters.velocityCenter() / 127.0;
            case PRESSURE -> parameters.pressureCenter();
            case TIMBRE -> parameters.timbreCenter();
            case PITCH -> parameters.pitchExpressionCenter();
            case CHANCE -> parameters.chanceBaseline();
            default ->
                    throw new IllegalArgumentException(
                            "Unsupported Nested Rhythm variation parameter");
        };
    }

    private int observedLoopFineSteps() {
        return Math.max(0, (int) Math.ceil(observedLoopLengthBeats() / CLIP_STEP_SIZE - 1.0e-9));
    }

    @Override
    public boolean isCopyHeld() {
        return copyHeld.get();
    }

    @Override
    public boolean isDeleteHeld() {
        return deleteHeld.get();
    }

    @Override
    public boolean isShiftHeld() {
        return driver.isGlobalShiftHeld();
    }

    @Override
    public AkaiFireOikontrolExtension getDriver() {
        return driver;
    }

    @Override
    public OledDisplay getOled() {
        return oled;
    }

    @Override
    public ClipLauncherSlotBank getClipSlotBank() {
        return clipSlotBank;
    }

    @Override
    public PinnableCursorClip getClipCursor() {
        return cursorClip;
    }

    @Override
    public void notifyPopup(final String title, final String value) {
        driver.notifyPopup(title, value);
    }

    @Override
    public int getClipCreateLengthBeats() {
        return Math.max(1, (int) Math.ceil(loopLengthBeats()));
    }

    private int meterNumerator() {
        return Math.max(1, driver.getTransportTimeSignatureNumerator());
    }

    private int meterDenominator() {
        return Math.max(1, driver.getTransportTimeSignatureDenominator());
    }

    private int totalFineStepCount() {
        return NestedRhythmGenerator.fineStepsPerBar(meterNumerator(), meterDenominator())
                * parameters.clipBarCount();
    }

    private double loopLengthBeats() {
        return NestedRhythmLoopLength.loopLengthBeats(
                NestedRhythmGenerator.beatsPerBar(meterNumerator(), meterDenominator())
                        * parameters.clipBarCount(),
                lastStepIndex);
    }

    private double observedLoopLengthBeats() {
        final double observed = cursorClip.getLoopLength().get();
        return observed > 0.0001 ? observed : loopLengthBeats();
    }

    private double maxLoopLengthBeats() {
        return NestedRhythmGenerator.beatsPerBar(meterNumerator(), meterDenominator())
                * MAX_BAR_COUNT;
    }

    private int totalRatchetRegions() {
        return NestedRhythmGenerator.ratchetParentRegionCount(
                meterNumerator(),
                meterDenominator(),
                parameters.clipBarCount(),
                parameters.tupletDivisions(),
                parameters.tupletTargets(),
                parameters.tupletTargetPhase(),
                parameters.cluster(),
                parameters.rate(),
                parameters.ratchetDivisions());
    }

    private void normalizeRatchetControls() {
        final int totalRegions = totalRatchetRegions();
        parameters.setRatchetTargets(
                Math.max(0, Math.min(totalRegions, parameters.ratchetTargets())));
        parameters.setRatchetTargetPhase(
                totalRegions <= 0
                        ? 0
                        : Math.floorMod(parameters.ratchetTargetPhase(), totalRegions));
    }

    private int totalTupletHalfBars() {
        return NestedRhythmGenerator.tupletTargetSpanCount(
                meterNumerator(), meterDenominator(), parameters.clipBarCount(), parameters.rate());
    }

    private int[] availableTupletDivisions() {
        return NestedRhythmGenerator.supportedTupletDivisions(
                meterNumerator(), meterDenominator(), parameters.rate());
    }

    private int normalizeTupletDivisions(final int count) {
        final int[] supported = availableTupletDivisions();
        int best = supported[0];
        int bestDistance = Integer.MAX_VALUE;
        for (final int supportedCount : supported) {
            final int distance = Math.abs(supportedCount - count);
            if (distance < bestDistance || (distance == bestDistance && supportedCount < best)) {
                bestDistance = distance;
                best = supportedCount;
            }
        }
        return best;
    }

    private void normalizeTupletControls() {
        parameters.setTupletTargets(
                Math.max(0, Math.min(totalTupletHalfBars(), parameters.tupletTargets())));
        parameters.setTupletTargetPhase(
                Math.floorMod(parameters.tupletTargetPhase(), totalTupletHalfBars()));
        parameters.setTupletDivisions(normalizeTupletDivisions(parameters.tupletDivisions()));
    }

    private record ModifierEncoderView(
            String label,
            java.util.function.Supplier<String> valueSupplier,
            java.util.function.IntConsumer adjuster,
            Runnable resetAction) {}
}
