/*
 * RevA6000mp — extended bracketing (backlog #6). GPLv3. See LICENSE.
 *
 * Shutter speed control. The A6000 Scalar API has no direct setter: only
 * CameraEx.adjustShutterSpeed(±1) (one click = 1/3 EV) and the reading
 * ParametersModifier.getShutterSpeed() (fraction). Behaviour verified on a real A6000 in
 * M mode by a6000-fw-decomp (test log T025, RemoteShutter tool); the DIRECTION of one click
 * is not documented there and is discovered at run time ({@link ShutterStepper}).
 */
package com.reva6000mp.photo;

public interface ExposureControl {
    /** Current speed {numerator, denominator} in seconds. */
    int[] getShutterSpeed() throws Exception;

    /** Moves the speed by one click (sign +1/−1, direction to be discovered). */
    void adjustShutterSpeed(int direction) throws Exception;
}
