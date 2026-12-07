import com.reva6000mp.photo.Capture;
import com.reva6000mp.photo.ExposureControl;
import com.reva6000mp.photo.RemoteJobs;
import com.reva6000mp.web.AccessControl;
import com.reva6000mp.web.StorageRoot;
import com.reva6000mp.web.WebServer;

import java.io.File;

/**
 * DEMO server for the repository's screenshots (scripts/captures/run.sh).
 * The app's real code (WebServer, HtmlUi, RemoteJobs) serves a fake card; the camera is
 * simulated (no real shutter release). Fixed PIN 123456, demo only.
 * Usage: java DemoServer <card-dir> <port>
 */
public final class DemoServer {
    public static void main(String[] a) throws Exception {
        StorageRoot root = new StorageRoot(new File(a[0]));
        WebServer srv = new WebServer(root, "ILCE-6000 (demo)", WebServer.SILENT,
                AccessControl.withPin("123456", null));
        srv.setRemote(new RemoteJobs(new RemoteJobs.Camera() {
            public Capture capture() {
                return new Capture() {
                    public void open() {}
                    public void takePicture() throws Exception { Thread.sleep(1500); }
                    public void bulb(long ms) throws Exception { Thread.sleep(ms); }
                    public void focusShift(int n) {}
                    public void close() {}
                };
            }
            public ExposureControl exposure() { return null; }
            public String unavailableReason() { return null; }
            public String currentStep() { return "shutter release"; }
        }));
        int port = srv.start(Integer.parseInt(a[1]));
        System.out.println("demo on http://127.0.0.1:" + port);
        Thread.currentThread().join();
    }
}
