/*
 * STUB DE COMPILATION UNIQUEMENT — jamais embarqué dans l'APK.
 *
 * La vraie classe com.sony.scalar.hardware.CameraEx est fournie par le firmware du
 * boîtier (classpath système). Ce stub ne reprend QUE les signatures utilisées par
 * RevA6000mp, recopiées des stubs jasmin d'OpenMemories-Framework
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
 * Les corps lèvent une exception : si ce stub se retrouvait par erreur dans l'APK, ça
 * échouerait bruyamment au lieu d'agir silencieusement.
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
