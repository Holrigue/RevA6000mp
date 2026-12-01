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
 * Les corps lèvent une exception : si ce stub se retrouvait par erreur dans l'APK, ça
 * échouerait bruyamment au lieu d'agir silencieusement.
 */
package com.sony.scalar.hardware;

public class CameraEx {
    public interface DirectShutterStoppedCallback {
        void onShutterStopped(CameraEx camera);
    }

    public void burstableTakePicture() { throw new RuntimeException("stub"); }

    public void startDirectShutter() { throw new RuntimeException("stub"); }

    public void stopDirectShutter(DirectShutterStoppedCallback cb) { throw new RuntimeException("stub"); }

    public boolean shiftFocusPosition(int steps) { throw new RuntimeException("stub"); }
}
