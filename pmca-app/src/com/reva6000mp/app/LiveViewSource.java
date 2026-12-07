/*
 * RevA6000mp — live-view source (Phase 2.2), Android glue. GPLv3. See LICENSE.
 *
 * Supplies the luma (Y) plane of each live-view frame to the monitoring overlay. The
 * real implementation (CameraExLiveView) depends on how the camera exposes its preview
 * frames — an UNCERTAIN point to establish and validate in a6000-qemu: on these Sony
 * bodies, the live view does not go through the standard Camera API. Leads: CameraEx
 * preview callback, reading a shared buffer, or capturing the display surface.
 */
package com.reva6000mp.app;

import com.reva6000mp.monitor.LumaFrame;

public interface LiveViewSource {
    interface FrameCallback {
        /** Called for each frame; {@code luma} may be reused, copy it if kept. */
        void onFrame(LumaFrame luma);
    }

    /** Starts delivering frames. */
    void start(FrameCallback cb) throws Exception;

    /** Stops delivering (idempotent). */
    void stop();
}
