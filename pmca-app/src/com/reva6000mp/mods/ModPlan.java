/*
 * RevA6000mp — SD-card mod loader, pure core (docs/mod-loader.md). GPLv3, see LICENSE.
 *
 * Reads REVA/MODS on the card (MOD.TXT + PATCH.TXT per mod), keeps the mods meant for this camera, checks them against
 * the same limits as the root helper (jni/revamod/revamod.c) and encodes plan.bin for it. No Android dependency.
 *
 * The helper checks everything again on its own: this side exists to give the owner a readable reason in
 * REVA/MODS/LOADER.LOG, not to be trusted.
 */
package com.reva6000mp.mods;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class ModPlan {
    private ModPlan() {}

    /** Shared with revamod.c (ModTests checks the #defines). */
    public static final int SIG = 32, MAX_MODS = 16, MAX_WRITES = 64, MAX_BLOB = 65536, MAX_PLAN = 512 * 1024;
    public static final int R_DDR = 1, R_MMIO = 2;
    public static final String DIR = "MODS", DISABLE = "DISABLE", ORDER = "ORDER.TXT", LOG = "LOADER.LOG";

    /** What the helper allows per body; mirrors BODIES in revamod.c. */
    static final class Body {
        final String model, fw; final long imageLen; final long[][] mmio;   // {pa, len}
        Body(String model, String fw, long imageLen, long[][] mmio) { this.model = model; this.fw = fw; this.imageLen = imageLen; this.mmio = mmio; }
    }
    static final Body[] BODIES = {
        new Body("ILCE-6000", "3.21", 0xae5da4L, new long[][] { { 0xF3215300L, 96 * 4 }, { 0xF321550CL, 9 * 4 } }),
    };
    static Body body(String model, String fw) {
        for (Body b : BODIES) if (b.model.equals(model) && b.fw.equals(fw)) return b;
        return null;
    }
    public static boolean knownBody(String model, String fw) { return body(model, fw) != null; }

    public static final class Write {
        public final int region; public final long addr; public final byte[] expect, data;
        Write(int region, long addr, byte[] expect, byte[] data) { this.region = region; this.addr = addr; this.expect = expect; this.data = data; }
    }
    public static final class Mod {
        public String id, model, firmware, kind, title = "";
        public int version = 1;
        public final List<Write> writes = new ArrayList<Write>();
    }
    /** The outcome of reading the card: the mods to send, and one line per thing worth telling the owner. */
    public static final class Result {
        public boolean disabled;
        public final List<Mod> mods = new ArrayList<Mod>();
        public final List<String> notes = new ArrayList<String>();
    }

    /** Thrown with a message meant for LOADER.LOG. */
    public static final class BadMod extends Exception {
        BadMod(String m) { super(m); }
    }

    /** Reads {@code reva}/MODS for the camera {@code model}/{@code fw}. Never throws for a bad mod: it is noted and skipped. */
    public static Result read(File reva, String model, String fw) {
        Result r = new Result();
        File dir = new File(reva, DIR);
        if (!dir.isDirectory()) { r.notes.add("no " + DIR + " folder"); return r; }
        if (new File(dir, DISABLE).exists()) { r.disabled = true; r.notes.add(DISABLE + " present: nothing loaded"); return r; }
        Body body = body(model, fw);
        if (body == null) { r.notes.add("camera " + model + " " + fw + " not supported: nothing loaded"); return r; }
        for (String name : order(dir)) {
            File m = new File(dir, name);
            if (!new File(m, "MOD.TXT").isFile()) continue;
            if (r.mods.size() == MAX_MODS) { r.notes.add(name + ": skipped, more than " + MAX_MODS + " mods"); continue; }
            try {
                Mod mod = parse(m, body);
                if (!mod.model.equals(model) || !mod.firmware.equals(fw)) {
                    r.notes.add(name + ": for " + mod.model + " " + mod.firmware + ", skipped");
                    continue;
                }
                if (recipeLabActive(reva) && touchesIsp(mod)) {
                    r.notes.add(name + ": REFUSED recipe-lab active (RECIPLAB/ISP/look.txt): one patcher at a time");
                    continue;
                }
                r.mods.add(mod);
                r.notes.add(name + ": ready (" + mod.kind + ", " + mod.writes.size() + " writes)");
            } catch (BadMod e) {
                r.notes.add(name + ": REFUSED " + e.getMessage());
            } catch (IOException e) {
                r.notes.add(name + ": unreadable " + e.getMessage());
            }
        }
        return r;
    }

    /** recipe-lab's ISP setters in av-cam (its bodies.h, A6000 3.21): the code it patches to hold a picture profile. */
    static final long[] RECIPE_LAB_SETTERS = { 0x626414L, 0x6265e0L };

    /** recipe-lab keeps its active picture profile as RECIPLAB/ISP/look.txt next to REVA on the card. */
    static boolean recipeLabActive(File reva) {
        File card = reva.getParentFile();
        return card != null && new File(card, "RECIPLAB/ISP/look.txt").isFile();
    }
    /** Writes to the ISP blocks, or ddr writes overlapping recipe-lab's setters. */
    static boolean touchesIsp(Mod m) {
        for (Write w : m.writes) {
            if (w.region == R_MMIO) return true;
            for (long s : RECIPE_LAB_SETTERS) if (w.addr < s + SIG && s < w.addr + SIG) return true;
        }
        return false;
    }

    /** ORDER.TXT when present (names that exist), then the remaining folders alphabetically. */
    static List<String> order(File dir) {
        List<String> out = new ArrayList<String>();
        File o = new File(dir, ORDER);
        if (o.isFile()) {
            try {
                for (String line : lines(readSmall(o, 4096))) {
                    String n = line.trim();
                    if (n.length() > 0 && !n.startsWith("#") && new File(dir, n).isDirectory() && !out.contains(n)) out.add(n);
                }
            } catch (IOException ignored) {}
        }
        String[] all = dir.list();
        if (all != null) {
            Arrays.sort(all);
            for (String n : all) if (!out.contains(n) && new File(dir, n).isDirectory()) out.add(n);
        }
        return out;
    }

    /** One mod folder. */
    static Mod parse(File m, Body body) throws IOException, BadMod {
        Mod mod = new Mod();
        for (String raw : lines(readSmall(new File(m, "MOD.TXT"), 4096))) {
            String line = stripComment(raw);
            if (line.length() == 0) continue;
            int eq = line.indexOf('=');
            if (eq <= 0) throw new BadMod("MOD.TXT: not key=value: " + line);
            String k = line.substring(0, eq).trim(), v = line.substring(eq + 1).trim();
            if (k.equals("id")) mod.id = v;
            else if (k.equals("model")) mod.model = v;
            else if (k.equals("firmware")) mod.firmware = v;
            else if (k.equals("kind")) mod.kind = v;
            else if (k.equals("title")) mod.title = v;
            else if (k.equals("version")) mod.version = parseInt(v, "version");
            else if (k.equals("reapply")) { if (parseInt(v, "reapply") != 0) throw new BadMod("reapply not supported yet"); }
            else throw new BadMod("MOD.TXT: unknown key " + k);
        }
        if (mod.id == null || !mod.id.matches("[a-z0-9_-]{1,15}")) throw new BadMod("id missing or not [a-z0-9_-]{1,15}");
        if (mod.model == null || mod.firmware == null) throw new BadMod("model or firmware missing");
        if ("ping".equals(mod.kind)) return mod;
        if (!"patch".equals(mod.kind)) throw new BadMod("kind must be ping or patch");
        File patch = new File(m, "PATCH.TXT");
        if (!patch.isFile()) throw new BadMod("PATCH.TXT missing");
        int n = 0;
        for (String raw : lines(readSmall(patch, 64 * 1024))) {
            n++;
            String line = stripComment(raw);
            if (line.length() == 0) continue;
            mod.writes.add(parseWrite(line, m, body, n));
            if (mod.writes.size() > MAX_WRITES) throw new BadMod("more than " + MAX_WRITES + " writes");
        }
        if (mod.writes.isEmpty()) throw new BadMod("PATCH.TXT has no write");
        return mod;
    }

    static Write parseWrite(String line, File modDir, Body body, int n) throws IOException, BadMod {
        String[] f = line.trim().split("\\s+");
        String at = "PATCH.TXT line " + n + ": ";
        if (f.length != 4) throw new BadMod(at + "want: region address expect data");
        byte[] data;
        if (f[3].startsWith("hex:")) data = hex(f[3].substring(4), at);
        else if (f[3].startsWith("file:")) {
            String name = f[3].substring(5);
            if (!name.matches("[A-Za-z0-9._-]{1,40}") || name.startsWith(".")) throw new BadMod(at + "bad file name");
            File blob = new File(modDir, name);
            if (!blob.isFile() || blob.length() > MAX_BLOB) throw new BadMod(at + "file missing or over " + MAX_BLOB + " bytes");
            data = readSmall(blob, MAX_BLOB);
        } else throw new BadMod(at + "data must be hex:... or file:...");
        if (f[0].equals("ddr")) {
            if (!f[1].startsWith("+0x")) throw new BadMod(at + "ddr address must be an offset in av-cam, +0x...");
            long off = parseHex(f[1].substring(3), at);
            if (f[2].equals("-")) throw new BadMod(at + "ddr needs the 32 expected bytes");
            byte[] expect = hex(f[2], at);
            if (expect.length != SIG) throw new BadMod(at + "expect must be " + SIG + " bytes");
            if (data.length < 2 || data.length > SIG || (off & 1) != 0) throw new BadMod(at + "ddr write must be 2..32 bytes at an even offset");
            if (off + SIG > body.imageLen) throw new BadMod(at + "ddr outside av-cam");
            return new Write(R_DDR, off, expect, data);
        }
        if (f[0].equals("mmio")) {
            if (!f[1].startsWith("0x")) throw new BadMod(at + "mmio address must be 0x...");
            long pa = parseHex(f[1].substring(2), at);
            if (!f[2].equals("-")) throw new BadMod(at + "mmio takes no expect (use -)");
            if ((pa & 3) != 0 || (data.length & 3) != 0 || data.length == 0) throw new BadMod(at + "mmio must be whole 32-bit words");
            boolean inside = false;
            for (long[] b : body.mmio) if (pa >= b[0] && pa + data.length <= b[0] + b[1]) inside = true;
            if (!inside) throw new BadMod(at + "mmio outside the allowed ISP blocks");
            return new Write(R_MMIO, pa, null, data);
        }
        throw new BadMod(at + "region must be ddr or mmio");
    }

    /** plan.bin for the helper; layout in revamod.c. */
    public static byte[] encode(String model, String fw, List<Mod> mods) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write('R'); o.write('V'); o.write('M'); o.write('P');
        u32(o, 1);
        cstr(o, model, 24); cstr(o, fw, 16);
        u32(o, mods.size());
        for (Mod m : mods) {
            cstr(o, m.id, 16);
            u32(o, m.writes.size());
            for (Write w : m.writes) {
                u32(o, w.region); u32(o, w.addr); u32(o, w.expect != null ? 1 : 0);
                byte[] e = w.expect != null ? w.expect : new byte[SIG];
                o.write(e, 0, SIG);
                u32(o, w.data.length);
                o.write(w.data, 0, w.data.length);
                for (int p = w.data.length; (p & 3) != 0; p++) o.write(0);
            }
        }
        return o.toByteArray();
    }

    // ---- small helpers ----
    static String stripComment(String s) { int h = s.indexOf('#'); return (h >= 0 ? s.substring(0, h) : s).trim(); }
    static List<String> lines(byte[] b) {
        List<String> out = new ArrayList<String>();
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            char c = (char) (x & 0xff);
            if (c == '\n') { out.add(sb.toString()); sb.setLength(0); }
            else if (c != '\r') sb.append(c);
        }
        if (sb.length() > 0) out.add(sb.toString());
        return out;
    }
    static int parseInt(String v, String what) throws BadMod {
        try { return Integer.parseInt(v); } catch (NumberFormatException e) { throw new BadMod(what + " not a number"); }
    }
    static long parseHex(String v, String at) throws BadMod {
        if (v.length() == 0 || v.length() > 8) throw new BadMod(at + "bad hex address");
        try { return Long.parseLong(v, 16); } catch (NumberFormatException e) { throw new BadMod(at + "bad hex address"); }
    }
    static byte[] hex(String s, String at) throws BadMod {
        if ((s.length() & 1) != 0 || s.length() == 0) throw new BadMod(at + "odd or empty hex");
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            int hi = Character.digit(s.charAt(2 * i), 16), lo = Character.digit(s.charAt(2 * i + 1), 16);
            if (hi < 0 || lo < 0) throw new BadMod(at + "not hex");
            b[i] = (byte) (hi << 4 | lo);
        }
        return b;
    }
    static byte[] readSmall(File f, int max) throws IOException {
        if (f.length() > max) throw new IOException(f.getName() + " over " + max + " bytes");
        byte[] b = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f);
        try {
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            return n == b.length ? b : Arrays.copyOf(b, n);
        } finally { in.close(); }
    }
    private static void u32(ByteArrayOutputStream o, long v) { for (int i = 0; i < 4; i++) o.write((int) (v >>> (8 * i)) & 0xff); }
    private static void cstr(ByteArrayOutputStream o, String s, int n) {
        byte[] b = s.getBytes();
        for (int i = 0; i < n; i++) o.write(i < b.length && i < n - 1 ? b[i] : 0);
    }

    /** One LOADER.LOG line. */
    public static String logLine(String stamp, String msg) { return String.format(Locale.US, "%s %s\n", stamp, msg); }
}
