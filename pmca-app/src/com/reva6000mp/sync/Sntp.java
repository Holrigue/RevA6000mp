/*
 * RevA6000mp — sync horloge (Phase 1.3). GPLv3. Voir LICENSE.
 *
 * Client SNTP (RFC 2030) en Java pur : interroge un serveur NTP et calcule
 * l'heure correcte et le décalage de l'horloge locale. Il NE règle PAS l'horloge
 * (régler l'heure du boîtier passe par la glue Android / un appel root ou Scalar) :
 * il fournit la valeur de référence et le décalage à appliquer.
 */
package com.reva6000mp.sync;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;

public final class Sntp {
    /** Secondes entre 1900-01-01 (époque NTP) et 1970-01-01 (époque Unix). */
    private static final long NTP_UNIX_OFFSET_SEC = 2208988800L;
    private static final int NTP_PORT = 123;
    private static final int PACKET_LEN = 48;

    public static final class TimeResult {
        /** Heure NTP du serveur, en millisecondes epoch Unix. */
        public final long ntpTimeMillis;
        /** Décalage à ajouter à l'horloge locale pour la corriger (ms). */
        public final long offsetMillis;
        /** Durée aller-retour mesurée (ms). */
        public final long roundTripMillis;
        /** Strate du serveur (1-15 ; 0 = « kiss-o'-death » / invalide). */
        public final int stratum;

        TimeResult(long ntpTimeMillis, long offsetMillis, long roundTripMillis, int stratum) {
            this.ntpTimeMillis = ntpTimeMillis;
            this.offsetMillis = offsetMillis;
            this.roundTripMillis = roundTripMillis;
            this.stratum = stratum;
        }
    }

    private Sntp() {}

    /** Interroge {@code host} (ex. "pool.ntp.org"). {@code timeoutMs} borne l'attente. */
    public static TimeResult request(String host, int timeoutMs) throws java.io.IOException {
        return request(host, NTP_PORT, timeoutMs);
    }

    public static TimeResult request(String host, int port, int timeoutMs) throws java.io.IOException {
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            socket.setSoTimeout(timeoutMs <= 0 ? 5000 : timeoutMs);
            InetAddress addr = InetAddress.getByName(host);

            byte[] buf = new byte[PACKET_LEN];
            // LI=0, VN=3 (SNTPv3), Mode=3 (client) -> 0x1B
            buf[0] = 0x1B;

            long t1 = System.currentTimeMillis();
            writeTimestamp(buf, 40, t1);                 // Transmit Timestamp (origin côté client)
            socket.send(new DatagramPacket(buf, buf.length, addr, port));

            DatagramPacket resp = new DatagramPacket(new byte[PACKET_LEN], PACKET_LEN);
            socket.receive(resp);
            long t4 = System.currentTimeMillis();

            if (resp.getLength() < PACKET_LEN) throw new java.io.IOException("réponse NTP trop courte");
            byte[] data = resp.getData();
            validate(buf, data, addr, resp.getAddress());
            int stratum = data[1] & 0xff;
            long t2 = readTimestamp(data, 32);           // Receive Timestamp (arrivée serveur)
            long t3 = readTimestamp(data, 40);            // Transmit Timestamp (départ serveur)

            // RFC 2030 : offset = ((t2 - t1) + (t3 - t4)) / 2 ; délai = (t4 - t1) - (t3 - t2)
            long offset = ((t2 - t1) + (t3 - t4)) / 2;
            long delay = (t4 - t1) - (t3 - t2);
            long ntpNow = t4 + offset;
            return new TimeResult(ntpNow, offset, delay, stratum);
        } finally {
            if (socket != null) socket.close();
        }
    }

    /**
     * Rejette les réponses inutilisables plutôt que de renvoyer un décalage absurde :
     * mauvaise source, mode != serveur/broadcast, « kiss-o'-death » (strate 0) ou strate
     * invalide (>= 16), horloge serveur non synchronisée (LI = 3), timestamps nuls, ou
     * originate qui ne reprend pas notre transmit (réponse non liée à notre requête).
     */
    static void validate(byte[] request, byte[] data, InetAddress expected, InetAddress from)
            throws java.io.IOException {
        if (from != null && expected != null && !expected.equals(from))
            throw new java.io.IOException("réponse NTP d'une autre source : " + from);
        int li = (data[0] >> 6) & 0x3;
        int mode = data[0] & 0x7;
        int stratum = data[1] & 0xff;
        if (mode != 4 && mode != 5) throw new java.io.IOException("mode NTP inattendu : " + mode);
        if (stratum == 0) throw new java.io.IOException("NTP kiss-o'-death (strate 0)");
        if (stratum >= 16) throw new java.io.IOException("strate NTP invalide : " + stratum);
        if (li == 3) throw new java.io.IOException("serveur NTP non synchronisé (LI=3)");
        if (isZero(data, 40, 8) || isZero(data, 32, 8))
            throw new java.io.IOException("timestamps NTP nuls");
        for (int i = 0; i < 8; i++) {
            if (data[24 + i] != request[40 + i]) throw new java.io.IOException("originate NTP non apparié");
        }
    }

    private static boolean isZero(byte[] b, int off, int len) {
        for (int i = 0; i < len; i++) if (b[off + i] != 0) return false;
        return true;
    }

    /** Lit un timestamp NTP 64 bits (depuis {@code off}) en millisecondes epoch Unix. */
    public static long readTimestamp(byte[] b, int off) {
        long seconds = readUint32(b, off);
        long fraction = readUint32(b, off + 4);
        if (seconds == 0 && fraction == 0) return 0;
        long unixSec = seconds - NTP_UNIX_OFFSET_SEC;
        long millisFrac = (fraction * 1000L) >>> 32;     // fraction/2^32 * 1000
        return unixSec * 1000L + millisFrac;
    }

    /** Écrit une heure epoch Unix (ms) comme timestamp NTP 64 bits à {@code off}. */
    public static void writeTimestamp(byte[] b, int off, long unixMillis) {
        long unixSec = unixMillis / 1000L;
        long millis = unixMillis % 1000L;
        long ntpSec = unixSec + NTP_UNIX_OFFSET_SEC;
        long fraction = (millis << 32) / 1000L;
        writeUint32(b, off, ntpSec);
        writeUint32(b, off + 4, fraction);
    }

    static long readUint32(byte[] b, int off) {
        return ((long) (b[off] & 0xff) << 24)
                | ((long) (b[off + 1] & 0xff) << 16)
                | ((long) (b[off + 2] & 0xff) << 8)
                | ((long) (b[off + 3] & 0xff));
    }

    static void writeUint32(byte[] b, int off, long v) {
        b[off] = (byte) ((v >>> 24) & 0xff);
        b[off + 1] = (byte) ((v >>> 16) & 0xff);
        b[off + 2] = (byte) ((v >>> 8) & 0xff);
        b[off + 3] = (byte) (v & 0xff);
    }
}
