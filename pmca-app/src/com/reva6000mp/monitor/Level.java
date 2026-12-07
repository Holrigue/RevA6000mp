/*
 * RevA6000mp — virtual horizon (Phase 2.2). GPLv3. See LICENSE.
 *
 * Computes roll and pitch from the gravity vector measured by the internal
 * accelerometer. Pure computation: reading the sensor is glue (SensorManager /
 * Scalar API), to be wired and validated later.
 *
 * Convention (camera held level, back facing the user):
 *   x = horizontal axis (right +), y = vertical axis (up +), z = optical axis.
 *   roll  = rotation around the optical axis (left/right tilt of the horizon).
 *   pitch = forward/backward tilt (high/low angle).
 */
package com.reva6000mp.monitor;

public final class Level {
    /** Roll in degrees: 0 = level horizon; negative/positive depending on the tilt direction. */
    public final double rollDeg;
    /** Pitch in degrees: 0 = level aim. */
    public final double pitchDeg;

    private Level(double rollDeg, double pitchDeg) {
        this.rollDeg = rollDeg;
        this.pitchDeg = pitchDeg;
    }

    /**
     * From a gravity vector (gx, gy, gz) (any unit, only the direction matters).
     * At rest and level, gravity points down: g ≈ (0, -G, 0) -> roll=0, pitch=0.
     */
    public static Level fromGravity(double gx, double gy, double gz) {
        double roll = Math.toDegrees(Math.atan2(gx, -gy));
        double pitch = Math.toDegrees(Math.atan2(gz, Math.sqrt(gx * gx + gy * gy)));
        return new Level(roll, pitch);
    }

    /** True if the horizon is level within {@code toleranceDeg} (roll). */
    public boolean isLevel(double toleranceDeg) {
        return Math.abs(rollDeg) <= toleranceDeg;
    }

    /** True if the aim is level within {@code toleranceDeg} (pitch). */
    public boolean isHorizontal(double toleranceDeg) {
        return Math.abs(pitchDeg) <= toleranceDeg;
    }
}
