/*
 * RevA6000mp — clock sync (Phase 1.3). GPLv3. See LICENSE.
 *
 * SNTP client (RFC 2030) in plain Java: queries an NTP server and computes the correct
 * time and the offset of the local clock. It does NOT set the clock (setting the camera
 * time goes through the Android glue / a root or Scalar call): it provides the reference
 * value and the offset to apply.
 */
package com.reva6000mp.sync;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;

public final class Sntp {
    /** Seconds between 1900-01-01 (NTP epoch) and 1970-01-01 (Unix epoch). */
    private static final long NTP_UNIX_OFFSET_SEC = 2208988800L;
    private static final int NTP_PORT = 123;
    private static final int PACKET_LEN = 48;

    public static final class TimeResult {
        /** Server NTP time, in Unix epoch milliseconds. */
        public final long ntpTimeMillis;
        /** Offset to add to the local clock to correct it (ms). */
        public final long offsetMillis;
        /** Measured round-trip time (ms). */
        public final long roundTripMillis;
        /** Server stratum (1-15; 0 = "kiss-o'-death" / invalid). */
        public final int stratum;

        TimeResult(long ntpTimeMillis, long offsetMillis, long roundTripMillis, int stratum) {
            this.ntpTimeMillis = ntpTimeMillis;
            this.offsetMillis = offsetMillis;
            this.roundTripMillis = roundTripMillis;
            this.stratum = stratum;
        }
    }

    private Sntp() {}

    /** Queries {@code host} (e.g. "pool.ntp.org"). {@code timeoutMs} bounds the wait. */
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
            writeTimestamp(buf, 40, t1);                 // Transmit Timestamp (client-side origin)
            socket.send(new DatagramPacket(buf, buf.length, addr, port));

            DatagramPacket resp = new DatagramPacket(new byte[PACKET_LEN], PACKET_LEN);
            socket.receive(resp);
            long t4 = System.currentTimeMillis();

            if (resp.getLength() < PACKET_LEN) throw new java.io.IOException("NTP response too short");
            byte[] data = resp.getData();
            validate(buf, data, addr, resp.getAddress());
            int stratum = data[1] & 0xff;
            long t2 = readTimestamp(data, 32);           // Receive Timestamp (server arrival)
            long t3 = readTimestamp(data, 40);            // Transmit Timestamp (server departure)

            // RFC 2030: offset = ((t2 - t1) + (t3 - t4)) / 2; delay = (t4 - t1) - (t3 - t2)
            long offset = ((t2 - t1) + (t3 - t4)) / 2;
            long delay = (t4 - t1) - (t3 - t2);
            long ntpNow = t4 + offset;
            return new TimeResult(ntpNow, offset, delay, stratum);
        } finally {
            if (socket != null) socket.close();
        }
    }

    /**
     * Rejects unusable responses rather than returning an absurd offset: wrong source,
     * mode != server/broadcast, "kiss-o'-death" (stratum 0) or invalid stratum (>= 16),
     * unsynchronised server clock (LI = 3), zero timestamps, or an originate that does not
     * echo our transmit (response unrelated to our request).
     */
    static void validate(byte[] request, byte[] data, InetAddress expected, InetAddress from)
            throws java.io.IOException {
        if (from != null && expected != null && !expected.equals(from))
            throw new java.io.IOException("NTP response from another source: " + from);
        int li = (data[0] >> 6) & 0x3;
        int mode = data[0] & 0x7;
        int stratum = data[1] & 0xff;
        if (mode != 4 && mode != 5) throw new java.io.IOException("unexpected NTP mode: " + mode);
        if (stratum == 0) throw new java.io.IOException("NTP kiss-o'-death (stratum 0)");
        if (stratum >= 16) throw new java.io.IOException("invalid NTP stratum: " + stratum);
        if (li == 3) throw new java.io.IOException("NTP server not synchronised (LI=3)");
        if (isZero(data, 40, 8) || isZero(data, 32, 8))
            throw new java.io.IOException("zero NTP timestamps");
        for (int i = 0; i < 8; i++) {
            if (data[24 + i] != request[40 + i]) throw new java.io.IOException("NTP originate does not match");
        }
    }

    private static boolean isZero(byte[] b, int off, int len) {
        for (int i = 0; i < len; i++) if (b[off + i] != 0) return false;
        return true;
    }

    /** Reads a 64-bit NTP timestamp (from {@code off}) as Unix epoch milliseconds. */
    public static long readTimestamp(byte[] b, int off) {
        long seconds = readUint32(b, off);
        long fraction = readUint32(b, off + 4);
        if (seconds == 0 && fraction == 0) return 0;
        long unixSec = seconds - NTP_UNIX_OFFSET_SEC;
        long millisFrac = (fraction * 1000L) >>> 32;     // fraction/2^32 * 1000
        return unixSec * 1000L + millisFrac;
    }

    /** Writes a Unix epoch time (ms) as a 64-bit NTP timestamp at {@code off}. */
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
