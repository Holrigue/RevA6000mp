/*
 * RevA6000mp — revamod: the root helper of the SD-card mod loader (docs/mod-loader.md). GPLv3, see LICENSE.
 *
 * RAM only. It applies the declarative writes of plan.bin (built by com.reva6000mp.mods.ModPlan from REVA/MODS on the
 * card) to two kinds of memory, and nothing else:
 *   ddr   bytes inside av-cam's code image (DDR, through /dev/mem), each write guarded by the 32 bytes expected there;
 *   mmio  words inside named ISP blocks (the gamma table and the colour matrix), through an mmap of /dev/mem.
 * It never opens a flash device for writing. Taking the battery out gives the stock camera back (the power switch only
 * suspends to RAM: the writes survive it); `off` undoes the ddr writes before that.
 *
 *   revamod ping   <dir>   "RESULT PONG uid=<n>": is the root shell there?
 *   revamod probe  <dir>   read only: the body row, where av-cam sits, the state of its two anchors
 *   revamod apply  <dir>   apply <dir>/plan.bin; journal the original ddr bytes in /android/revamod (tmpfs)
 *   revamod off    <dir>   restore every journalled ddr write that still holds our bytes
 *   revamod warm   <dir>   read only: Backup.bin property 0x510023 (see warm_setting)
 *
 * The app starts it through the platform's shell_exec_async: it runs as root, outside the Android chroot, so every
 * path it gets carries the /android prefix. <dir>/body holds "model\nfirmware\n". The log (<dir>/log) always ends
 * with one "RESULT ..." line, which is what the app waits for.
 *
 * It trusts nothing from the Java side: body, region bounds, sizes and expected bytes are all checked again here, and a
 * mod that fails any check is skipped whole, before any of its bytes is written.
 *
 * Approach and structure after recipe-lab's rlisp (jni/rlisp/rlisp.c, GPLv3, https://github.com/voxivoid/recipe-lab-sony-pmca):
 * freestanding (no libc), raw syscalls, /proc/iomem System RAM ranges, av-cam located by signature, a log that ends
 * with RESULT. That in turn credits ivica00/bionz-x-research (MIT). The code here is our own.
 *
 * Build (pmca-app/build.sh): the NDK's gcc, -nostdlib -static, shipped as lib/armeabi/librevamod.so so the installer
 * unpacks it executable.
 */
typedef unsigned long ul;
typedef unsigned char u8;

static long sc(long n, long a, long b, long c, long d, long e)
{
    register long r0 asm("r0") = a, r1 asm("r1") = b, r2 asm("r2") = c, r3 asm("r3") = d, r4 asm("r4") = e, r7 asm("r7") = n;
    asm volatile("svc 0" : "+r"(r0) : "r"(r1), "r"(r2), "r"(r3), "r"(r4), "r"(r7) : "memory");
    return r0;
}
static long sc6(long n, long a, long b, long c, long d, long e, long f)
{
    register long r0 asm("r0") = a, r1 asm("r1") = b, r2 asm("r2") = c, r3 asm("r3") = d, r4 asm("r4") = e, r5 asm("r5") = f,
                  r7 asm("r7") = n;
    asm volatile("svc 0" : "+r"(r0) : "r"(r1), "r"(r2), "r"(r3), "r"(r4), "r"(r5), "r"(r7) : "memory");
    return r0;
}
#define SYS_exit 1
#define SYS_read 3
#define SYS_write 4
#define SYS_open 5
#define SYS_close 6
#define SYS_unlink 10
#define SYS_mkdir 39
#define SYS_fchmod 94
#define SYS_llseek 140
#define SYS_mmap2 192
#define SYS_getuid32 199
#define O_WRONLY 1
#define O_RDWR 2
#define O_CREAT 0100
#define O_TRUNC 01000
#define O_APPEND 02000
#define O_SYNC 0x101000

void *memcpy(void *d, const void *s, ul n) { u8 *a = d; const u8 *b = s; while (n--) *a++ = *b++; return d; }
void *memset(void *d, int c, ul n) { u8 *a = d; while (n--) *a++ = (u8)c; return d; }

/* ---- limits, shared with ModPlan.java (ModPlanTest checks the two agree) ---- */
#define SIG 32
#define MAX_MODS 16
#define MAX_WRITES 64          /* per mod */
#define MAX_BLOB 65536         /* bytes per write */
#define MAX_PLAN (512 * 1024)
#define PAGE 0x1000UL

/* ---- the bodies the helper knows. One row per model and firmware, checked on a camera before it is added ---- */
struct mmio_block { const char *name; ul pa, len; };
struct body {
    const char *model, *fw;
    ul anchor_off[2];          /* two av-cam offsets whose 32 bytes locate the image (recipe-lab's two ISP setters) */
    u8 anchor[2][SIG];
    ul base_guess;             /* av-cam load PA seen on this body, tried first */
    ul image_len;              /* ddr writes must fall inside [base, base + image_len) */
    struct mmio_block mmio[2];
};
static const struct body BODIES[] = {
    /* ILCE-6000 3.21: anchors and base from recipe-lab's bodies.h (hardware-validated there); image length = av-cam.bin
     * of Sony's 3.21 updater (0xae5da4 bytes), both anchors checked in it 2026-12-10. */
    { "ILCE-6000", "3.21", { 0x626414, 0x6265e0 },
      { { 0x00, 0xf5, 0xa8, 0x30, 0x4f, 0xf4, 0xc0, 0x72, 0x00, 0xf5, 0x40, 0x70, 0x18, 0xf0, 0x2a, 0xba,
          0x70, 0xb5, 0x0d, 0x46, 0x00, 0xf5, 0xaa, 0x36, 0x0f, 0xcd, 0x94, 0x36, 0x34, 0x46, 0x0f, 0xc4 },
        { 0x70, 0xb5, 0x0c, 0x46, 0x05, 0x46, 0x67, 0xf7, 0x3c, 0xfc, 0x21, 0x78, 0xff, 0xf7, 0x61, 0xff,
          0x28, 0x46, 0x67, 0xf7, 0x36, 0xfc, 0x61, 0x78, 0xff, 0xf7, 0x69, 0xff, 0x28, 0x46, 0x67, 0xf7 } },
      0x83541000UL, 0xae5da4UL,
      { { "gamma", 0xF3215300UL, 96 * 4 }, { "matrix", 0xF321550CUL, 9 * 4 } } },
};
#define NBODIES (sizeof BODIES / sizeof BODIES[0])

/* ---- small helpers ---- */
static ul slen(const char *s) { ul n = 0; while (s[n]) n++; return n; }
static int streq(const char *a, const char *b) { while (*a && *a == *b) a++, b++; return *a == *b; }
static int bytes_eq(const u8 *a, const u8 *b, ul n) { while (n--) if (*a++ != *b++) return 0; return 1; }

static long g_log = 1;
static void out(const char *s) { sc(SYS_write, g_log, (long)s, slen(s), 0, 0); }
static void outd(long v)
{
    char t[12], b[14]; int n = 0, k = 0; ul u = v < 0 ? (ul)-v : (ul)v;
    if (!u) t[n++] = '0';
    while (u) { t[n++] = '0' + u % 10; u /= 10; }
    if (v < 0) b[k++] = '-';
    while (n) b[k++] = t[--n];
    b[k] = 0; out(b);
}
static void outx(ul v, int digits)
{
    char b[9]; int i;
    for (i = digits - 1; i >= 0; i--) { b[i] = "0123456789abcdef"[v & 15]; v >>= 4; }
    b[digits] = 0; out(b);
}
static void outhex(const u8 *p, ul n) { while (n--) outx(*p++, 2); }

static const char *g_dir;
static char g_path[256];
static const char *path(const char *name)
{
    ul i = 0; const char *d = g_dir;
    while (*d && i < 200) g_path[i++] = *d++;
    g_path[i++] = '/';
    while (*name && i < 255) g_path[i++] = *name++;
    g_path[i] = 0; return g_path;
}
static long read_file(const char *p, void *buf, ul max)
{
    long fd = sc(SYS_open, (long)p, 0, 0, 0, 0), n = 0, r;
    if (fd < 0) return -1;
    while ((ul)n < max && (r = sc(SYS_read, fd, (long)((u8 *)buf + n), max - n, 0, 0)) > 0) n += r;
    sc(SYS_close, fd, 0, 0, 0, 0); return n;
}
static int write_file(const char *p, const void *buf, ul n)
{
    long fd = sc(SYS_open, (long)p, O_WRONLY | O_CREAT | O_TRUNC, 0666, 0, 0);
    if (fd < 0) return -1;
    long w = n ? sc(SYS_write, fd, (long)buf, n, 0, 0) : 0;
    sc(SYS_fchmod, fd, 0666, 0, 0, 0);
    sc(SYS_close, fd, 0, 0, 0, 0);
    return w == (long)n ? 0 : -1;
}

static void finish(const char *result, int code)
{
    out("RESULT "); out(result); out("\n");
    if (g_log != 1) sc(SYS_close, g_log, 0, 0, 0, 0);
    sc(SYS_exit, code, 0, 0, 0, 0);
}
static void fail(const char *why) { out("ERR "); out(why); out("\n"); finish("ERR", 1); }

/* ---- which camera ---- */
static char g_model[24], g_fw[16];
static void read_body(void)
{
    char b[64]; long n = read_file(path("body"), b, sizeof b - 1);
    ul i = 0, k = 0;
    g_model[0] = g_fw[0] = 0;
    if (n <= 0) return;
    b[n] = 0;
    while (b[i] && b[i] != '\n' && k < sizeof g_model - 1) g_model[k++] = b[i++];
    g_model[k] = 0; k = 0;
    while (b[i] && b[i] != '\n') i++;
    if (b[i]) i++;
    while (b[i] && b[i] != '\n' && k < sizeof g_fw - 1) g_fw[k++] = b[i++];
    g_fw[k] = 0;
}
static const struct body *g_row;
static const struct body *find_row(void)
{
    for (ul i = 0; i < NBODIES; i++) if (streq(BODIES[i].model, g_model) && streq(BODIES[i].fw, g_fw)) return &BODIES[i];
    return 0;
}

/* ---- System RAM from /proc/iomem: /dev/mem is only read or written inside it ---- */
#define MAXRAM 32
static ul g_ram[MAXRAM][2]; static int g_nram;
static ul parse_hex(const char **s) { ul v = 0; for (;;) { char c = **s; int d = c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : -1; if (d < 0) return v; v = v * 16 + d; (*s)++; } }
static void read_ram(void)
{
    static char b[16384];
    long n = read_file("/proc/iomem", b, sizeof b - 1);
    if (n <= 0) fail("read /proc/iomem");
    b[n] = 0;
    for (const char *s = b; *s;) {
        const char *line = s;
        while (*s && *s != '\n') s++;
        if (*s) s++;
        if (*line == ' ') continue;
        const char *p = line; ul lo = parse_hex(&p);
        if (*p != '-') continue;
        p++; ul hi = parse_hex(&p);
        const char *q = p; while (q < s && *q != ':') q++;
        if (!(q + 12 <= s && bytes_eq((const u8 *)q, (const u8 *)": System RAM", 12))) continue;
        if (g_nram && g_ram[g_nram - 1][1] + 1 == lo) { g_ram[g_nram - 1][1] = hi; continue; }
        if (g_nram < MAXRAM) { g_ram[g_nram][0] = lo; g_ram[g_nram][1] = hi; g_nram++; }
    }
    if (!g_nram) fail("no System RAM in /proc/iomem");
}
static int in_ram(ul pa, ul n)
{
    for (int i = 0; i < g_nram; i++) if (pa >= g_ram[i][0] && pa + n - 1 <= g_ram[i][1]) return 1;
    return 0;
}

static long g_mem = -1;
static int mem_seek(ul pa)
{
    long long off;
    if (g_mem < 0 && (g_mem = sc(SYS_open, (long)"/dev/mem", O_RDWR, 0, 0, 0)) < 0) fail("open /dev/mem");
    return sc(SYS_llseek, g_mem, 0, (long)pa, (long)&off, 0) >= 0;
}
static int mem_try(ul pa, void *b, ul n)
{
    if (!in_ram(pa, n) || !mem_seek(pa)) return 0;
    return sc(SYS_read, g_mem, (long)b, n, 0, 0) == (long)n;
}
static void mem_read(ul pa, void *b, ul n) { if (!mem_try(pa, b, n)) fail("read /dev/mem"); }
static void mem_write(ul pa, const void *b, ul n)
{
    if (!in_ram(pa, n)) fail("write outside System RAM");
    if (!mem_seek(pa) || sc(SYS_write, g_mem, (long)b, n, 0, 0) != (long)n) fail("write /dev/mem");
}

/* ---- where av-cam sits: the row's guess, else the one page-aligned base where both anchors match ---- */
/* The anchors are recipe-lab's two setters: when recipe-lab has patched them (first 2 bytes "bx lr"), they still
 * locate the image. */
static int anchor_state(ul base, int i)
{
    u8 b[SIG];
    if (!mem_try(base + g_row->anchor_off[i], b, SIG)) return -1;
    if (bytes_eq(b, g_row->anchor[i], SIG)) return 0;
    if (b[0] == 0x70 && b[1] == 0x47 && bytes_eq(b + 2, g_row->anchor[i] + 2, SIG - 2)) return 1;
    return -1;
}
static int base_fits(ul base) { return anchor_state(base, 0) >= 0 && anchor_state(base, 1) >= 0; }
static const char *g_base_how;
static ul find_base(void)
{
    ul found = 0; int n = 0;
    if (base_fits(g_row->base_guess)) { g_base_how = "row"; return g_row->base_guess; }
    for (int k = 0; k < g_nram; k++) {
        for (ul base = (g_ram[k][0] + PAGE - 1) & ~(PAGE - 1); base + g_row->anchor_off[1] + SIG - 1 <= g_ram[k][1]; base += PAGE) {
            if (!base_fits(base)) continue;
            found = base; if (++n > 1) break;
        }
    }
    g_base_how = n == 1 ? "scan" : n ? "ambiguous" : "none";
    return n == 1 ? found : 0;
}
static ul g_base;
static void need_body(void)
{
    read_body();
    if (!g_model[0]) fail("no body file");
    g_row = find_row();
    if (!g_row) finish("REFUSE body", 2);
    read_ram();
    g_base = find_base();
    if (!g_base) finish("REFUSE sig", 2);
}

/* ---- warm-shutdown guard: Backup.bin property 0x510023 ----
 * After nathan-real/sony-a6000-open-gate (SAFETY.md rule 4, MIT): static analysis there says the value 1 selects a
 * "warm" shutdown that writes a RAM image to flash, which could make a RAM mod outlive a battery pull. Their tools read
 * the property before every write and refuse on 1; here `apply` refuses on 1 and when the file cannot be read cleanly.
 * Read only (O_RDONLY). Format after Sony-PMCA-RE pmca/backup (header 0x100 bytes, byte-sum checksum at 0x20 over
 * dataOffset + dataSize bytes, skipping the checksum itself; revisions BK2 and BK4). */
#define BACKUP_PATH "/setting/Backup.bin"
#define PROP_WARM 0x510023UL
#define BK_MAX (16UL << 20)
static ul rd32(const u8 *p);
static long g_bk = -1;
static ul rd16(const u8 *p) { return p[0] | (ul)p[1] << 8; }
static int bk_at(ul off, void *b, ul n)
{
    long long o;
    if (sc(SYS_llseek, g_bk, 0, (long)off, (long)&o, 0) < 0) return 0;
    return sc(SYS_read, g_bk, (long)b, n, 0, 0) == (long)n;
}
static const char *g_warm_why;
/* value of the property's first byte (0..255), or -1 with g_warm_why set */
static int warm_read(void)
{
    u8 h[0x100], e[6], v[4];
    if ((g_bk = sc(SYS_open, (long)BACKUP_PATH, 0 /*O_RDONLY*/, 0, 0, 0)) < 0) { g_warm_why = "no Backup.bin"; return -1; }
    if (!bk_at(0, h, sizeof h)) { g_warm_why = "Backup.bin short"; return -1; }
    if (h[0xc] != 'B' || h[0xd] != 'K' || h[0xf] != 0) { g_warm_why = "Backup.bin not BK"; return -1; }
    int rev = h[0xe] - '0';
    if (rev != 2 && rev != 4) { g_warm_why = "Backup.bin revision"; return -1; }
    ul nsub = rd32(h + 0x10), nprop = rd32(h + 0x14), doff = rd32(h + 0x18), dsize = rd32(h + 0x1c), want = rd32(h + 0x20);
    ul total = doff + dsize;
    if (doff < sizeof h || dsize > BK_MAX || total > BK_MAX) { g_warm_why = "Backup.bin sizes"; return -1; }
    /* checksum: byte sum of [0, total) without bytes 0x20..0x23 */
    static u8 buf[4096]; ul sum = 0, at = 0;
    while (at < total) {
        ul n = total - at < sizeof buf ? total - at : sizeof buf;
        if (!bk_at(at, buf, n)) { g_warm_why = "Backup.bin read"; return -1; }
        for (ul i = 0; i < n; i++) if (at + i < 0x20 || at + i > 0x23) sum += buf[i];
        at += n;
    }
    if (sum != want) { g_warm_why = "Backup.bin checksum"; return -1; }
    ul esz = rev >= 4 ? 6 : 5, ptab = sizeof h + nsub * 6, sub = PROP_WARM >> 16, idx = PROP_WARM & 0xffff;
    if (ptab + nprop * esz > doff || sub >= nsub) { g_warm_why = "Backup.bin tables"; return -1; }
    if (!bk_at(sizeof h + sub * 6, e, 6)) { g_warm_why = "Backup.bin read"; return -1; }
    ul np = rd16(e), first = rd32(e + 2);
    if (first + np > nprop || idx >= np) { g_warm_why = "Backup.bin no such property"; return -1; }
    if (!bk_at(ptab + (first + idx) * esz, e, esz)) { g_warm_why = "Backup.bin read"; return -1; }
    ul ptr = rd32(e + esz - 4);
    if (ptr == 0xffffffffUL) { g_warm_why = "Backup.bin property unset"; return -1; }
    ul size = ptr >> 24, max, off = ptr & 0xffffff;
    if (off < doff) { g_warm_why = "Backup.bin offset"; return -1; }
    if (size == 0xff) { if (!bk_at(off, v, 2)) { g_warm_why = "Backup.bin read"; return -1; } size = max = rd16(v); off += 2; }
    else if (size == 0) { if (!bk_at(off, v, 4)) { g_warm_why = "Backup.bin read"; return -1; } size = rd16(v); max = rd16(v + 2); off += 4; }
    else max = size;
    if (!size || size > max || off + max > total) { g_warm_why = "Backup.bin property size"; return -1; }
    if (!bk_at(off, v, 1)) { g_warm_why = "Backup.bin read"; return -1; }
    return v[0];
}
static int warm_setting(void)
{
    int v = warm_read();
    if (g_bk >= 0) { sc(SYS_close, g_bk, 0, 0, 0, 0); g_bk = -1; }
    out("WARM ");
    if (v < 0) { out("? "); out(g_warm_why); } else outd(v);
    out("\n");
    return v;
}
static void need_cold_shutdown(void)
{
    int v = warm_setting();
    if (v < 0) finish("REFUSE backup unreadable", 2);
    if (v == 1) finish("REFUSE warm shutdown set", 2);
}

/* ---- ISP blocks: mmap of the page that holds them ---- */
static volatile ul *mmio_word(ul pa)
{
    static ul page; static volatile ul *map;
    ul pg = pa & ~(PAGE - 1);
    if (!map || pg != page) {
        long fd = sc(SYS_open, (long)"/dev/mem", O_RDWR | O_SYNC, 0, 0, 0);
        if (fd < 0) fail("open /dev/mem (mmio)");
        long m = sc6(SYS_mmap2, 0, PAGE, 3, 1 /*MAP_SHARED*/, fd, (long)(pg >> 12));
        sc(SYS_close, fd, 0, 0, 0, 0);
        if ((ul)m > (ul)-4096) fail("mmap mmio");
        map = (volatile ul *)m; page = pg;
    }
    return map + ((pa - pg) >> 2);
}
static const struct mmio_block *mmio_block_for(ul pa, ul len)
{
    for (int i = 0; i < 2; i++) {
        const struct mmio_block *b = &g_row->mmio[i];
        if (pa >= b->pa && pa + len <= b->pa + b->len && len) return b;
    }
    return 0;
}

/* ---- plan.bin (ModPlan.encode): little-endian, everything 4-byte aligned ----
 *   "RVMP" u32 version=1  char model[24] char fw[16]  u32 nmods
 *   per mod:   char id[16]  u32 nwrites
 *   per write: u32 region (1 ddr, 2 mmio)  u32 addr (ddr: offset in av-cam; mmio: PA)  u32 has_expect  u8 expect[32]
 *              u32 len  u8 data[len] padded to 4
 */
#define R_DDR 1
#define R_MMIO 2
static u8 g_plan[MAX_PLAN];
static long g_plan_len;
static ul rd32(const u8 *p) { return p[0] | (ul)p[1] << 8 | (ul)p[2] << 16 | (ul)p[3] << 24; }
static int cstr_eq(const u8 *field, ul n, const char *s)
{
    ul i = 0;
    for (; i < n && field[i]; i++) if (field[i] != (u8)s[i]) return 0;
    return i < n && s[i] == 0;
}
static void copy_cstr(char *d, const u8 *s, ul n) { ul i = 0; for (; i < n - 1 && s[i]; i++) d[i] = s[i]; d[i] = 0; }

struct wr { ul region, addr, has_expect, len; const u8 *expect, *data; };
static int next_write(ul *at, struct wr *w)
{
    if (*at + 48 > (ul)g_plan_len) return 0;
    const u8 *p = g_plan + *at;
    w->region = rd32(p); w->addr = rd32(p + 4); w->has_expect = rd32(p + 8); w->expect = p + 12;
    w->len = rd32(p + 44); w->data = p + 48;
    if (w->len > MAX_BLOB || *at + 48 + w->len > (ul)g_plan_len) return 0;
    *at += 48 + ((w->len + 3) & ~3UL);
    return 1;
}

/* the journal: one entry per ddr write applied, so off can put the stock bytes back without a reboot */
struct undo { ul pa, len; u8 orig[SIG], ours[SIG]; };
#define MAX_UNDO (MAX_MODS * MAX_WRITES)
static struct undo g_undo[MAX_UNDO];
static int g_nundo;
/* The journal lives on the Android chroot's root, a tmpfs: it goes away at power-off exactly when our RAM writes do.
 * Not in <dir> (the SD card) nor in the app's data dir or /tmp, which are vfat on flash (nflasha17, nflasha10). */
#define UNDO_DIR "/android/revamod"
#define UNDO_FILE UNDO_DIR "/undo.bin"
static void load_undo(void)
{
    long n = read_file(UNDO_FILE, g_undo, sizeof g_undo);
    g_nundo = n > 0 ? (int)(n / (long)sizeof g_undo[0]) : 0;
}
static void save_undo(void)
{
    sc(SYS_mkdir, (long)UNDO_DIR, 0700, 0, 0, 0);
    if (write_file(UNDO_FILE, g_undo, g_nundo * sizeof g_undo[0])) fail("write " UNDO_FILE);
}
static int undo_has(ul pa) { for (int i = 0; i < g_nundo; i++) if (g_undo[i].pa == pa) return 1; return 0; }
/* pa holds bytes one of our journalled writes put there (a stale journal entry whose bytes are gone does not count) */
static int ours_at(ul pa)
{
    u8 now[SIG];
    for (int i = 0; i < g_nundo; i++)
        if (g_undo[i].pa == pa && mem_try(pa, now, SIG) && bytes_eq(now, g_undo[i].ours, SIG)) return 1;
    return 0;
}
/* an anchor patched by someone else: recipe-lab holding a picture profile */
static int anchor_other(int i) { return anchor_state(g_base, i) == 1 && !ours_at(g_base + g_row->anchor_off[i]); }

/* What a write may touch, and its state now: 0 stock, 1 already ours, -1 refused (why set). Writes nothing. */
static const char *g_why;
static int check_write(const struct wr *w)
{
    if (w->region == R_DDR) {
        if (w->len < 2 || w->len > SIG || (w->addr & 1)) { g_why = "ddr size"; return -1; }
        if (!w->has_expect) { g_why = "ddr without expect"; return -1; }
        if (w->addr + SIG > g_row->image_len) { g_why = "ddr outside av-cam"; return -1; }
        u8 now[SIG];
        if (!mem_try(g_base + w->addr, now, SIG)) { g_why = "ddr unreadable"; return -1; }
        if (bytes_eq(now, w->expect, SIG)) return 0;
        if (bytes_eq(now, w->data, w->len) && bytes_eq(now + w->len, w->expect + w->len, SIG - w->len)) return 1;
        g_why = "ddr bytes differ"; return -1;
    }
    if (w->region == R_MMIO) {
        if ((w->addr & 3) || (w->len & 3) || !mmio_block_for(w->addr, w->len)) { g_why = "mmio outside allowed blocks"; return -1; }
        /* recipe-lab holds the ISP tables by patching these setters: one patcher at a time */
        if (anchor_other(0) || anchor_other(1)) { g_why = "recipe-lab active"; return -1; }
        return 0;
    }
    g_why = "unknown region"; return -1;
}

static void cmd_apply(void)
{
    g_plan_len = read_file(path("plan.bin"), g_plan, sizeof g_plan);
    if (g_plan_len < 52 || !bytes_eq(g_plan, (const u8 *)"RVMP", 4) || rd32(g_plan + 4) != 1) fail("plan.bin missing or not version 1");
    if (!cstr_eq(g_plan + 8, 24, g_model) || !cstr_eq(g_plan + 32, 16, g_fw)) finish("REFUSE plan for another body", 2);
    ul nmods = rd32(g_plan + 48), at = 52;
    if (nmods > MAX_MODS) fail("too many mods");
    need_cold_shutdown();                               /* before any write */
    load_undo();
    int applied = 0, refused = 0, already = 0;
    for (ul m = 0; m < nmods; m++) {
        if (at + 20 > (ul)g_plan_len) fail("plan.bin cut");
        char id[17]; copy_cstr(id, g_plan + at, 17);
        ul nw = rd32(g_plan + at + 16); at += 20;
        if (nw > MAX_WRITES) fail("too many writes");
        /* pass 1: check every write of the mod; nothing is written unless all pass */
        ul first = at; int ok = 1, ours = 0; struct wr w;
        g_why = "";
        for (ul k = 0; k < nw; k++) {
            if (!next_write(&at, &w)) fail("plan.bin cut");
            int st = check_write(&w);
            if (st < 0) { ok = 0; break; }
            if (st == 1) ours++;
        }
        if (!ok) {
            /* skip the rest of this mod's writes */
            at = first;
            for (ul k = 0; k < nw; k++) if (!next_write(&at, &w)) fail("plan.bin cut");
            out("MOD "); out(id); out(" REFUSE "); out(g_why); out("\n"); refused++; continue;
        }
        /* pass 2: write, journal, read back */
        at = first;
        for (ul k = 0; k < nw; k++) {
            next_write(&at, &w);
            if (w.region == R_DDR) {
                ul pa = g_base + w.addr;
                u8 now[SIG]; mem_read(pa, now, SIG);
                if (bytes_eq(now, w.data, w.len)) continue;            /* already ours */
                if (!undo_has(pa) && g_nundo < MAX_UNDO) {
                    struct undo *u = &g_undo[g_nundo++];
                    u->pa = pa; u->len = w.len; memcpy(u->orig, now, SIG);
                    memcpy(u->ours, now, SIG); memcpy(u->ours, w.data, w.len);
                    save_undo();                                         /* journal before the write */
                }
                mem_write(pa, w.data, w.len);
                mem_read(pa, now, SIG);
                if (!bytes_eq(now, w.data, w.len)) { out("MOD "); out(id); out(" readback ddr "); outx(pa, 8); out("\n"); finish("MISMATCH", 3); }
            } else {
                for (ul i = 0; i < w.len; i += 4) {
                    ul v = rd32(w.data + i);
                    volatile ul *r = mmio_word(w.addr + i);
                    *r = v;
                    if (*r != v) { out("MOD "); out(id); out(" readback mmio "); outx(w.addr + i, 8); out("\n"); finish("MISMATCH", 3); }
                }
            }
        }
        if (ours == (int)nw && nw) { out("MOD "); out(id); out(" ALREADY\n"); already++; }
        else { out("MOD "); out(id); out(" OK\n"); applied++; }
    }
    out("SUMMARY applied="); outd(applied); out(" already="); outd(already); out(" refused="); outd(refused); out("\n");
    finish(refused && !applied && !already ? "REFUSE all" : "OK", 0);
}

static void cmd_off(void)
{
    read_ram();
    load_undo();
    int restored = 0, skipped = 0;
    for (int i = 0; i < g_nundo; i++) {
        struct undo *u = &g_undo[i];
        u8 now[SIG];
        if (u->len > SIG || !mem_try(u->pa, now, SIG)) { skipped++; continue; }
        if (!bytes_eq(now, u->ours, SIG)) { skipped++; continue; }   /* not ours any more: leave it */
        mem_write(u->pa, u->orig, u->len);
        mem_read(u->pa, now, SIG);
        if (!bytes_eq(now, u->orig, SIG)) fail("off readback");
        restored++;
    }
    sc(SYS_unlink, (long)UNDO_FILE, 0, 0, 0, 0);
    out("RESTORED "); outd(restored); out(" skipped "); outd(skipped); out("\n");
    finish("OFF", 0);
}

static void cmd_probe(void)
{
    out("BODY "); out(g_model[0] ? g_model : "?"); out(" "); out(g_fw[0] ? g_fw : "?"); out("\n");
    out("RAM"); for (int i = 0; i < g_nram; i++) { out(" "); outx(g_ram[i][0], 8); out("-"); outx(g_ram[i][1], 8); } out("\n");
    out("BASE "); outx(g_base, 8); out(" "); out(g_base_how); out("\n");
    load_undo();
    for (int i = 0; i < 2; i++) {
        u8 b[SIG]; mem_read(g_base + g_row->anchor_off[i], b, SIG);
        int st = anchor_state(g_base, i);
        out("ANCHOR "); outd(i);
        out(st == 0 ? " stock " : st == 1 ? (anchor_other(i) ? " patched-by-other " : " patched-by-us ") : " ? ");
        outhex(b, 8); out("\n");
    }
    out("JOURNAL "); outd(g_nundo); out("\n");
    warm_setting();
    finish("PROBE ok", 0);
}

void cmain(int argc, char **argv)
{
    if (argc < 3) { out("usage: revamod ping|probe|apply|off|warm <dir>\n"); sc(SYS_exit, 64, 0, 0, 0, 0); }
    const char *op = argv[1];
    g_dir = argv[2];
    long fd = sc(SYS_open, (long)path("log"), O_WRONLY | O_CREAT | O_TRUNC, 0666, 0, 0);
    if (fd >= 0) { g_log = fd; sc(SYS_fchmod, fd, 0666, 0, 0, 0); }
    out("REVAMOD 1 "); out(op); out(" uid="); outd(sc(SYS_getuid32, 0, 0, 0, 0, 0)); out("\n");
    if (streq(op, "ping")) { out("RESULT PONG uid="); outd(sc(SYS_getuid32, 0, 0, 0, 0, 0)); out("\n"); sc(SYS_exit, 0, 0, 0, 0, 0); }
    if (streq(op, "off")) cmd_off();                 /* the journal holds absolute PAs: no body lookup needed */
    if (streq(op, "warm")) { int v = warm_setting(); finish(v < 0 ? "WARM unreadable" : "WARM ok", 0); }
    need_body();
    if (streq(op, "probe")) cmd_probe();
    if (streq(op, "apply")) cmd_apply();
    fail("unknown command");
}

__attribute__((naked, section(".text.start"))) void _start(void)
{
    asm volatile("ldr r0, [sp]\n add r1, sp, #4\n bl cmain\n b .");
}
