/*
 * COMPILE-TIME STUB ONLY — never shipped in the APK.
 *
 * The real class com.sony.scalar.hardware.CameraEx is provided by the camera firmware
 * (system classpath). This stub only carries the signatures used by RevA6000mp,
 * copied from the jasmin stubs of OpenMemories-Framework
 * (stubs/src/main/jasmin/com/sony/scalar/hardware/CameraEx*.j) :
 *   .method public burstableTakePicture()V
 *   .method public startDirectShutter()V
 *   .method public stopDirectShutter(Lcom/sony/scalar/hardware/CameraEx$DirectShutterStoppedCallback;)V
 *   .method public shiftFocusPosition(I)Z
 *   CameraEx$DirectShutterStoppedCallback.onShutterStopped(Lcom/sony/scalar/hardware/CameraEx;)V
 *   .method public static open(ILcom/sony/scalar/hardware/CameraEx$OpenOptions;)Lcom/sony/scalar/hardware/CameraEx;
 *   .method public release()V
 *   .method public adjustShutterSpeed(I)V
 *   .method public getNormalCamera()Landroid/hardware/Camera;
 *   .method public createParametersModifier(Landroid/hardware/Camera$Parameters;)Lcom/sony/scalar/hardware/CameraEx$ParametersModifier;
 *   CameraEx$ParametersModifier.getShutterSpeed()Landroid/util/Pair;
 * The bodies throw: if this stub ever ended up in the APK by mistake, it would fail
 * loudly instead of acting silently.
 */
package com.sony.scalar.hardware;

public class CameraEx {
    public static class OpenOptions {
        public OpenOptions() { throw new RuntimeException("stub"); }
    }

    public static CameraEx open(int cameraId, OpenOptions options) { throw new RuntimeException("stub"); }

    public void release() { throw new RuntimeException("stub"); }

    public interface DirectShutterStoppedCallback {
        void onShutterStopped(CameraEx camera);
    }

    public void burstableTakePicture() { throw new RuntimeException("stub"); }

    public void startDirectShutter() { throw new RuntimeException("stub"); }

    public void stopDirectShutter(DirectShutterStoppedCallback cb) { throw new RuntimeException("stub"); }

    public boolean shiftFocusPosition(int steps) { throw new RuntimeException("stub"); }

    public void adjustShutterSpeed(int direction) { throw new RuntimeException("stub"); }

    public android.hardware.Camera getNormalCamera() { throw new RuntimeException("stub"); }

    public ParametersModifier createParametersModifier(android.hardware.Camera.Parameters p) {
        throw new RuntimeException("stub");
    }

    public class ParametersModifier {
        public android.util.Pair<Integer, Integer> getShutterSpeed() { throw new RuntimeException("stub"); }
    }
}
