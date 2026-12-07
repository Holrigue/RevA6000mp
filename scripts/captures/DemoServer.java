import com.reva6000mp.photo.Capture;
import com.reva6000mp.photo.ExposureControl;
import com.reva6000mp.photo.RemoteJobs;
import com.reva6000mp.web.AccessControl;
import com.reva6000mp.web.StorageRoot;
import com.reva6000mp.web.WebServer;

import java.io.File;

/**
 * Serveur de DÉMONSTRATION pour les captures d'écran du dépôt (scripts/captures/run.sh).
 * Le vrai code de l'app (WebServer, HtmlUi, RemoteJobs) sert une carte factice ; le boîtier est
 * simulé (aucun déclenchement réel). PIN fixe 123456, propre à la démo.
 * Usage : java DemoServer <dossier-carte> <port>
 */
public final class DemoServer {
    public static void main(String[] a) throws Exception {
        StorageRoot root = new StorageRoot(new File(a[0]));
        WebServer srv = new WebServer(root, "ILCE-6000 (démo)", WebServer.SILENT,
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
            public String currentStep() { return "déclenchement"; }
        }));
        int port = srv.start(Integer.parseInt(a[1]));
        System.out.println("démo sur http://127.0.0.1:" + port);
        Thread.currentThread().join();
    }
}
