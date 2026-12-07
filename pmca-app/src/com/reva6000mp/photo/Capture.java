/*
 * RevA6000mp — photo tools (Phase 1.2). GPLv3. See LICENSE.
 *
 * Shutter release. The core (Sequencer) only knows this interface, which makes it
 * testable with a fake Capture. The real on-camera implementation (CameraExCapture,
 * Android glue) maps each call to the Scalar API com.sony.scalar.hardware.CameraEx.
 */
package com.reva6000mp.photo;

public interface Capture {
    /** Prepares the capture session (opens CameraEx, photo mode). */
    void open() throws Exception;

    /** Takes a standard picture (shutter speed set on the camera). */
    void takePicture() throws Exception;

    /**
     * BULB long exposure of {@code millis}: opens the shutter, waits, closes it.
     * Used for exposures > 30 s without a remote (astro).
     */
    void bulb(long millis) throws Exception;

    /** Moves the focus by a signed relative step (focus stacking). */
    void focusShift(int steps) throws Exception;

    /** Closes the session. */
    void close();
}
