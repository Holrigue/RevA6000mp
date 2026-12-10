/*
 * RevA6000mp — tests of the SD-card mod loader's pure core (com.reva6000mp.mods.ModPlan). GPLv3. See LICENSE.
 * Run via pmca-app/tests/run-tests.sh (working directory pmca-app/). Non-zero exit if a test fails.
 */
package com.reva6000mp.test;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collections;

import com.reva6000mp.mods.ModPlan;

public final class ModTests {
    private static int failures, checks;
    private static final String M = "ILCE-6000", F = "3.21";
    private static final String EXPECT = "00f5a8304ff4c07200f5407018f02aba70b50d4600f5aa360fcd943634460fc4";

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL " + what); }
    }

    static File tmp() throws IOException {
        File d = File.createTempFile("mods", "");
        d.delete(); d.mkdirs();
        return d;
    }
    static void put(File f, String s) throws IOException { put(f, s.getBytes("US-ASCII")); }
    static void put(File f, byte[] b) throws IOException {
        f.getParentFile().mkdirs();
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(b); } finally { o.close(); }
    }
    static File mod(File card, String name, String manifest, String patch) throws IOException {
        File d = new File(card, "REVA/MODS/" + name);
        put(new File(d, "MOD.TXT"), manifest);
        if (patch != null) put(new File(d, "PATCH.TXT"), patch);
        return d;
    }
    static String manifest(String id, String kind) { return "id=" + id + "\nmodel=" + M + "\nfirmware=" + F + "\nkind=" + kind + "\n"; }
    static boolean noted(ModPlan.Result r, String part) {
        for (String n : r.notes) if (n.contains(part)) return true;
        return false;
    }

    public static void main(String[] a) throws Exception {
        // a ping mod and a one-write patch mod, in folder order
        File card = tmp();
        mod(card, "a-ping", manifest("ping", "ping"), null);
        mod(card, "b-bxlr", manifest("bxlr", "patch") + "title=demo # comment\n",
            "# region address expect data\nddr +0x626414 " + EXPECT + " hex:7047\n");
        ModPlan.Result r = ModPlan.read(new File(card, "REVA"), M, F);
        check(r.mods.size() == 2, "two mods ready: " + r.notes);
        check(r.mods.get(0).id.equals("ping") && r.mods.get(1).id.equals("bxlr"), "alphabetical order");
        ModPlan.Write w = r.mods.get(1).writes.get(0);
        check(w.region == ModPlan.R_DDR && w.addr == 0x626414L && w.data.length == 2 && w.expect.length == 32, "ddr write parsed");

        // plan.bin layout (revamod.c): header 52, mod header 20, write header 48 + data padded to 4
        byte[] p = ModPlan.encode(M, F, r.mods);
        check(p[0] == 'R' && p[1] == 'V' && p[2] == 'M' && p[3] == 'P' && p[4] == 1, "magic + version");
        check(new String(p, 8, 9, "US-ASCII").equals(M), "model field");
        check(p[48] == 2, "nmods");
        check(p.length == 52 + 20 + 20 + 48 + 4, "plan size " + p.length);
        int w0 = 52 + 20 + 20;
        check(p[w0] == 1 && (p[w0 + 4] & 0xff) == 0x14 && (p[w0 + 5] & 0xff) == 0x64 && p[w0 + 6] == 0x62, "region + offset LE");
        check(p[w0 + 8] == 1 && (p[w0 + 12] & 0xff) == 0x00 && (p[w0 + 13] & 0xff) == 0xf5, "expect flag + bytes");
        check(p[w0 + 44] == 2 && (p[w0 + 48] & 0xff) == 0x70 && (p[w0 + 49] & 0xff) == 0x47, "len + data");

        // ORDER.TXT first, the rest after
        put(new File(card, "REVA/MODS/ORDER.TXT"), "b-bxlr\nnot-there\n");
        r = ModPlan.read(new File(card, "REVA"), M, F);
        check(r.mods.get(0).id.equals("bxlr") && r.mods.get(1).id.equals("ping"), "ORDER.TXT respected");

        // DISABLE: nothing at all
        put(new File(card, "REVA/MODS/DISABLE"), "");
        r = ModPlan.read(new File(card, "REVA"), M, F);
        check(r.disabled && r.mods.isEmpty(), "DISABLE");
        new File(card, "REVA/MODS/DISABLE").delete();

        // another camera or firmware: nothing
        r = ModPlan.read(new File(card, "REVA"), M, "3.20");
        check(r.mods.isEmpty() && noted(r, "not supported"), "unsupported firmware");
        check(ModPlan.read(new File(tmp(), "REVA"), M, F).mods.isEmpty(), "no MODS folder");

        // refusals, each mod alone
        String[][] bad = {
            { "ddr +0x626415 " + EXPECT + " hex:7047", "even offset" },
            { "ddr +0xae5d90 " + EXPECT + " hex:7047", "outside av-cam" },
            { "ddr 0x83b67414 " + EXPECT + " hex:7047", "offset in av-cam" },
            { "ddr +0x626414 - hex:7047", "expected bytes" },
            { "ddr +0x626414 00f5 hex:7047", "expect must be" },
            { "ddr +0x626414 " + EXPECT + " hex:" + EXPECT + "00", "2..32" },
            { "mmio 0xF3215300 " + EXPECT + " hex:00000000", "no expect" },
            { "mmio 0xF3215480 - hex:00000000", "outside the allowed" },
            { "mmio 0xF3215302 - hex:00000000", "whole 32-bit" },
            { "mmio 0xF3000000 - hex:00000000", "outside the allowed" },
            { "nand 0x0 - hex:00", "ddr or mmio" },
            { "ddr +0x626414 " + EXPECT + " file:../x", "bad file name" },
            { "ddr +0x626414 " + EXPECT + " sh:reboot", "hex:... or file:" },
        };
        for (String[] b : bad) {
            File c = tmp();
            mod(c, "m", manifest("m", "patch"), b[0] + "\n");
            r = ModPlan.read(new File(c, "REVA"), M, F);
            check(r.mods.isEmpty() && noted(r, b[1]), "refused (" + b[1] + "): " + r.notes);
        }
        File c = tmp();
        mod(c, "m", "id=Bad Id\nmodel=" + M + "\nfirmware=" + F + "\nkind=ping\n", null);
        check(ModPlan.read(new File(c, "REVA"), M, F).mods.isEmpty(), "bad id refused");
        c = tmp();
        mod(c, "m", manifest("m", "ping") + "exec=/bin/sh\n", null);
        check(ModPlan.read(new File(c, "REVA"), M, F).mods.isEmpty(), "unknown key refused");
        c = tmp();
        mod(c, "m", manifest("m", "shell"), null);
        check(ModPlan.read(new File(c, "REVA"), M, F).mods.isEmpty(), "unknown kind refused");
        c = tmp();
        mod(c, "m", "id=m\nmodel=ILCE-5100\nfirmware=3.10\nkind=ping\n", null);
        r = ModPlan.read(new File(c, "REVA"), M, F);
        check(r.mods.isEmpty() && noted(r, "for ILCE-5100"), "mod for another body skipped");

        // a valid mmio write in the gamma block, from a file
        c = tmp();
        File d = mod(c, "g", manifest("g", "patch"), "mmio 0xF3215300 - file:gamma.bin\n");
        put(new File(d, "gamma.bin"), new byte[384]);
        r = ModPlan.read(new File(c, "REVA"), M, F);
        check(r.mods.size() == 1 && r.mods.get(0).writes.get(0).data.length == 384, "mmio gamma from file");
        put(new File(d, "gamma.bin"), new byte[388]);
        check(ModPlan.read(new File(c, "REVA"), M, F).mods.isEmpty(), "gamma one word too long refused");

        // recipe-lab active: ISP mods refused, others kept
        put(new File(d, "gamma.bin"), new byte[384]);
        mod(c, "p", manifest("p", "ping"), null);
        put(new File(c, "RECIPLAB/ISP/look.txt"), "slog2");
        r = ModPlan.read(new File(c, "REVA"), M, F);
        check(r.mods.size() == 1 && r.mods.get(0).id.equals("p") && noted(r, "recipe-lab active"), "one patcher at a time: " + r.notes);
        c = tmp();
        mod(c, "s", manifest("s", "patch"), "ddr +0x626420 " + EXPECT + " hex:7047\n");
        put(new File(c, "RECIPLAB/ISP/look.txt"), "slog2");
        check(ModPlan.read(new File(c, "REVA"), M, F).mods.isEmpty(), "ddr overlapping recipe-lab's setter refused");

        // more than MAX_MODS
        c = tmp();
        for (int i = 0; i < ModPlan.MAX_MODS + 2; i++) mod(c, String.format("m%02d", i), manifest("m" + i, "ping"), null);
        r = ModPlan.read(new File(c, "REVA"), M, F);
        check(r.mods.size() == ModPlan.MAX_MODS && noted(r, "more than"), "mod cap");
        check(ModPlan.encode(M, F, Collections.<ModPlan.Mod>emptyList()).length == 52, "empty plan");

        // the helper agrees on the limits and the A6000 row
        String c99 = read(new File("jni/revamod/revamod.c"));
        check(define(c99, "SIG", ModPlan.SIG), "SIG in revamod.c");
        check(define(c99, "MAX_MODS", ModPlan.MAX_MODS), "MAX_MODS in revamod.c");
        check(define(c99, "MAX_WRITES", ModPlan.MAX_WRITES), "MAX_WRITES in revamod.c");
        check(define(c99, "MAX_BLOB", ModPlan.MAX_BLOB), "MAX_BLOB in revamod.c");
        check(c99.contains("#define MAX_PLAN (512 * 1024)"), "MAX_PLAN in revamod.c");
        check(c99.contains("0xae5da4UL") && c99.contains("0xF3215300UL, 96 * 4") && c99.contains("0xF321550CUL, 9 * 4"), "A6000 row in revamod.c");

        System.out.println("ModTests: " + (checks - failures) + "/" + checks + " OK");
        if (failures > 0) System.exit(1);
    }

    /** "#define NAME value" followed by a space or a newline */
    static boolean define(String src, String name, int value) {
        return java.util.regex.Pattern.compile("(?m)^#define " + name + " " + value + "[ \\n]").matcher(src).find();
    }

    static String read(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f);
        try { int n = 0, r; while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r; } finally { in.close(); }
        return new String(b, "UTF-8");
    }
}
