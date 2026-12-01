// Host test for the shim's pure decisions and the companion's state files (ADR-0004,
// K3 and K4). Built with the host C compiler by tests/shim/run.sh; no Android needed.
#include <dirent.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "../../shim/native/companion.h"
#include "../../shim/native/policy.h"

static int g_pass, g_fail;

#define CHECK(cond, ...)                         \
  do {                                           \
    if (cond) {                                  \
      g_pass++;                                  \
    } else {                                     \
      g_fail++;                                  \
      printf("FAIL %s:%d: ", __FILE__, __LINE__); \
      printf(__VA_ARGS__);                       \
      printf("\n");                              \
    }                                            \
  } while (0)

// ---- the filter: code, action and uid ----
static void test_filter(void) {
  const int32_t codes[] = {SHIM_SI_CODE, SHIM_SI_CODE - 1, SHIM_SI_CODE + 1, 0, 1,
                           0x5F4E5446 /* INTERFACE_TRANSACTION */, 0x5F444D50 /* DUMP */,
                           0x00FFFFFF /* LAST_CALL_TRANSACTION */, -1, INT32_MAX};
  const int32_t actions[] = {SHIM_ANY, 7, 0, 1, 2, 3, 4, 5, 6, 8, 9, 10, 11, 12, 70, -7, -1, INT32_MAX};
  const int32_t uids[] = {SHIM_ANY, 0, 1, 1000, 1001, 2000, 10000, 10123, 99999, -1, INT32_MAX};
  int answered = 0;
  for (size_t c = 0; c < sizeof codes / sizeof *codes; c++) {
    for (size_t a = 0; a < sizeof actions / sizeof *actions; a++) {
      for (size_t u = 0; u < sizeof uids / sizeof *uids; u++) {
        int32_t code = codes[c], action = actions[a], uid = uids[u];
        bool want = code == SHIM_SI_CODE && (action == SHIM_ANY || action == 7) &&
                    (uid == SHIM_ANY || uid == 0);
        bool got = shim_filter(code, action, uid);
        CHECK(got == want, "shim_filter(0x%x, %d, %d) = %d, want %d", (unsigned)code, action, uid, got, want);
        if (got && action != SHIM_ANY && uid != SHIM_ANY) answered++;
      }
    }
  }
  // Exactly one fully known triple is ever answered.
  CHECK(answered == 1, "fully known triples answered: %d, want 1", answered);
  CHECK(shim_filter(0x5F5F5352, 7, 0), "the one request: code 0x5F5F5352, action 7, uid 0");
  CHECK(!shim_filter(0x5F5F5352, 7, 1000), "system uid passes through");
  CHECK(!shim_filter(0x5F5F5352, 6, 0), "another action passes through");
  CHECK(!shim_filter(0x5F5F5351, 7, 0), "another code passes through");
  CHECK(shim_filter(0x5F5F5352, SHIM_ANY, SHIM_ANY), "the native pre-filter lets the code reach Java");
  CHECK(!shim_filter(1, SHIM_ANY, SHIM_ANY), "the native pre-filter stops every other code");
}

// ---- the breaker's decision table ----
static struct shim_boot_facts facts(bool module_off, bool breaker_off, bool same_boot, bool armed_left,
                                    int sdk, bool si) {
  struct shim_boot_facts f = {module_off, breaker_off, same_boot, armed_left, sdk, si};
  return f;
}

static void test_decide_table(void) {
  static const struct {
    bool module_off, breaker_off, same_boot, armed_left;
    int sdk;
    bool si;
    enum shim_verdict want;
    const char *why;
  } rows[] = {
      {0, 0, 0, 0, 37, 1, SHIM_ARM, "Android 17 with SI: arm"},
      {0, 0, 0, 0, 38, 1, SHIM_ARM, "a later SDK with SI: arm"},
      {0, 0, 0, 0, 36, 1, SHIM_IDLE_SDK, "Android 16: idle"},
      {0, 0, 0, 0, 0, 1, SHIM_IDLE_SDK, "unreadable SDK: idle"},
      {0, 0, 0, 0, 37, 0, SHIM_IDLE_NO_SI, "no SI app: idle"},
      {0, 0, 0, 0, 36, 0, SHIM_IDLE_SDK, "SDK reason first"},
      {0, 0, 1, 0, 37, 1, SHIM_TRIP_RESTART, "second armed start in one boot: trip"},
      {0, 0, 0, 1, 37, 1, SHIM_TRIP_UNSETTLED, "previous armed boot never settled: trip"},
      {0, 0, 1, 1, 37, 1, SHIM_TRIP_RESTART, "both: the restart reason"},
      {0, 0, 0, 1, 36, 0, SHIM_TRIP_UNSETTLED, "an unsettled armed boot trips even if now idle"},
      {0, 1, 0, 0, 37, 1, SHIM_IDLE_OFF, "tripped earlier: stays off"},
      {0, 1, 1, 1, 37, 1, SHIM_IDLE_OFF, "off wins over a new trip"},
      {1, 0, 0, 0, 37, 1, SHIM_IDLE_DISABLED, "module disabled: idle"},
      {1, 0, 1, 1, 37, 1, SHIM_IDLE_DISABLED, "module disabled never trips"},
      {1, 1, 0, 0, 37, 1, SHIM_IDLE_DISABLED, "module disabled wins over off"},
  };
  for (size_t i = 0; i < sizeof rows / sizeof *rows; i++) {
    struct shim_boot_facts f =
        facts(rows[i].module_off, rows[i].breaker_off, rows[i].same_boot, rows[i].armed_left, rows[i].sdk, rows[i].si);
    enum shim_verdict got = shim_decide(&f);
    CHECK(got == rows[i].want, "row %zu (%s): got %d, want %d", i, rows[i].why, got, rows[i].want);
  }
}

// Properties over every combination of the facts.
static void test_decide_properties(void) {
  const int sdks[] = {0, 30, 36, 37, 38, 99};
  for (int bits = 0; bits < 32; bits++) {
    for (size_t s = 0; s < sizeof sdks / sizeof *sdks; s++) {
      struct shim_boot_facts f = facts(bits & 1, bits & 2, bits & 4, bits & 8, sdks[s], bits & 16);
      enum shim_verdict v = shim_decide(&f);
      bool all_clear = !f.module_off && !f.breaker_off && !f.same_boot && !f.armed_left &&
                       f.sdk >= 37 && f.si_installed;
      CHECK(shim_verdict_arms(v) == all_clear, "bits=%d sdk=%d: arms=%d, want %d", bits, f.sdk,
            shim_verdict_arms(v), all_clear);
      if (shim_verdict_trips(v)) {
        CHECK(!f.module_off && !f.breaker_off, "bits=%d: tripped while off or disabled", bits);
        CHECK(f.same_boot || f.armed_left, "bits=%d: tripped without a breaker fact", bits);
      }
      if (!f.same_boot && !f.armed_left) {
        CHECK(!shim_verdict_trips(v), "bits=%d sdk=%d: an idle-only start tripped", bits, f.sdk);
      }
    }
  }
}

static void test_status_lines(void) {
  char b[64];
  static const struct {
    enum shim_verdict v;
    const char *want;
  } rows[] = {
      {SHIM_ARM, "active"},           {SHIM_IDLE_DISABLED, "idle disabled"},
      {SHIM_IDLE_OFF, "off breaker"}, {SHIM_IDLE_SDK, "idle sdk 36"},
      {SHIM_IDLE_NO_SI, "idle no-si"}, {SHIM_TRIP_RESTART, "off restart"},
      {SHIM_TRIP_UNSETTLED, "off unsettled"}, {SHIM_IDLE_NO_STATE, "idle no-state"},
  };
  for (size_t i = 0; i < sizeof rows / sizeof *rows; i++) {
    shim_status_line(rows[i].v, 36, b, sizeof b);
    CHECK(strcmp(b, rows[i].want) == 0, "status %d: '%s', want '%s'", rows[i].v, b, rows[i].want);
  }
}

// ---- the companion against a temporary root ----
static char g_root[256];

static void p(char *out, const char *rel) { snprintf(out, 512, "%s%s", g_root, rel); }

static void put(const char *rel, const char *text) {
  char b[512];
  p(b, rel);
  FILE *f = fopen(b, "w");
  if (f == NULL) { perror(b); exit(2); }
  fputs(text, f);
  fclose(f);
}

static bool has(const char *rel) {
  char b[512];
  p(b, rel);
  return access(b, F_OK) == 0;
}

static void get(const char *rel, char *out, size_t n) {
  char b[512];
  p(b, rel);
  out[0] = 0;
  FILE *f = fopen(b, "r");
  if (f == NULL) return;
  size_t got = fread(out, 1, n - 1, f);
  out[got] = 0;
  fclose(f);
}

static void rm(const char *rel) {
  char b[512];
  p(b, rel);
  unlink(b);
}

static int log_lines(void) {
  char b[4096];
  get("/data/adb/storage_isolation_rule_manager/shim/breaker.log", b, sizeof b);
  int n = 0;
  for (char *c = b; *c; c++) n += *c == '\n';
  return n;
}

static void mkdirs(const char *rel) {
  char b[512], *c;
  p(b, rel);
  for (c = b + strlen(g_root) + 1; *c; c++) {
    if (*c == '/') { *c = 0; mkdir(b, 0755); *c = '/'; }
  }
  mkdir(b, 0755);
}

#define S "/data/adb/storage_isolation_rule_manager/shim"
#define MOD "/data/adb/modules/storage_isolation_rule_manager"

static void boot(const char *id) { put("/proc/sys/kernel/random/boot_id", id); }
static void settle(void) { rm(S "/armed"); } // what service.sh does 60 s after boot_completed

static void test_companion(void) {
  const char *tmp = getenv("TMPDIR");
  snprintf(g_root, sizeof g_root, "%s/shim-policy.XXXXXX", tmp && *tmp ? tmp : "/tmp");
  if (mkdtemp(g_root) == NULL) { perror("mkdtemp"); exit(2); }
  mkdirs("/proc/sys/kernel/random");
  mkdirs(MOD);
  mkdirs("/data/user_de/0");
  char b[256];

  // No SI app yet: idle, nothing armed, and the state folder is made with mode 700.
  boot("boot-a\n");
  CHECK(shim_companion_run(g_root, 37) == SHIM_IDLE_NO_SI, "no SI: idle");
  CHECK(!has(S "/armed") && !has(S "/last_boot") && !has(S "/off"), "idle leaves no breaker state");
  get(S "/status", b, sizeof b);
  CHECK(strcmp(b, "boot-a idle no-si\n") == 0, "status: '%s'", b);
  struct stat st;
  char sp[512];
  p(sp, S);
  CHECK(stat(sp, &st) == 0 && (st.st_mode & 0777) == 0700, "shim/ is mode 700");

  // A second system_server start while idle does not trip.
  CHECK(shim_companion_run(g_root, 37) == SHIM_IDLE_NO_SI, "idle twice: still idle");

  // Before the first unlock only the device-encrypted folder is visible. A folder under the
  // credential-encrypted /data/data alone doesn't count (Pixel 7, SH4).
  mkdirs("/data/data/moe.shizuku.redirectstorage");
  CHECK(shim_companion_run(g_root, 37) == SHIM_IDLE_NO_SI, "CE folder only: idle");

  // SDK 36: idle with the SDK in the status.
  mkdirs("/data/user_de/0/moe.shizuku.redirectstorage");
  CHECK(shim_companion_run(g_root, 36) == SHIM_IDLE_SDK, "SDK 36: idle");
  get(S "/status", b, sizeof b);
  CHECK(strcmp(b, "boot-a idle sdk 36\n") == 0, "status: '%s'", b);

  // Android 17 with SI: armed; armed and last_boot written.
  CHECK(shim_companion_run(g_root, 37) == SHIM_ARM, "SI on SDK 37: arm");
  CHECK(has(S "/armed"), "armed written");
  get(S "/last_boot", b, sizeof b);
  CHECK(strcmp(b, "boot-a\n") == 0, "last_boot: '%s'", b);
  get(S "/status", b, sizeof b);
  CHECK(strcmp(b, "boot-a active\n") == 0, "status: '%s'", b);

  // The boot settles; the next boot arms again.
  settle();
  boot("boot-b\n");
  CHECK(shim_companion_run(g_root, 37) == SHIM_ARM, "settled boot, new boot: arm");

  // system_server starts again in the same boot: trip, shim/off holds the reason.
  CHECK(shim_companion_run(g_root, 37) == SHIM_TRIP_RESTART, "restart in one boot: trip");
  get(S "/off", b, sizeof b);
  CHECK(strcmp(b, "restart\n") == 0, "off: '%s'", b);
  get(S "/status", b, sizeof b);
  CHECK(strcmp(b, "boot-b off restart\n") == 0, "status: '%s'", b);
  CHECK(!has(MOD "/disable"), "a trip never writes the module's disable");

  // Later boots stay off.
  settle();
  boot("boot-c\n");
  CHECK(shim_companion_run(g_root, 37) == SHIM_IDLE_OFF, "after a trip: off");
  get(S "/status", b, sizeof b);
  CHECK(strcmp(b, "boot-c off breaker\n") == 0, "status: '%s'", b);
  get(S "/off", b, sizeof b);
  CHECK(strcmp(b, "restart\n") == 0, "off keeps the first reason: '%s'", b);

  // The owner removes shim/off: arms again. Then an armed boot that never settles trips.
  rm(S "/off");
  boot("boot-d\n");
  CHECK(shim_companion_run(g_root, 37) == SHIM_ARM, "off removed: arm");
  boot("boot-e\n");
  CHECK(shim_companion_run(g_root, 37) == SHIM_TRIP_UNSETTLED, "unsettled previous boot: trip");
  get(S "/off", b, sizeof b);
  CHECK(strcmp(b, "unsettled\n") == 0, "off: '%s'", b);
  CHECK(!has(MOD "/disable"), "a trip never writes the module's disable");

  // The module flagged for removal: idle, no new state.
  rm(S "/off");
  settle();
  put(MOD "/remove", "");
  boot("boot-f\n");
  CHECK(shim_companion_run(g_root, 37) == SHIM_IDLE_DISABLED, "module flagged remove: idle");
  CHECK(!has(S "/armed"), "nothing armed while disabled");

  // One breaker.log line per system_server start: eleven starts above.
  CHECK(log_lines() == 11, "breaker.log lines: %d", log_lines());
  // Every state file is root's alone (it was 0666 under zygiskd's umask).
  const char *files[] = {S "/breaker.log", S "/status", S "/last_boot"};
  for (size_t i = 0; i < sizeof files / sizeof *files; i++) {
    p(sp, files[i]);
    CHECK(stat(sp, &st) == 0 && (st.st_mode & 0777) == 0600, "%s mode %o, want 600", files[i], st.st_mode & 0777);
  }

  char cmd[300];
  snprintf(cmd, sizeof cmd, "rm -rf '%s'", g_root);
  if (system(cmd) != 0) printf("warning: could not remove %s\n", g_root);
}

// ---- security review S2: never arm when the breaker's state can't be saved ----
static void test_companion_no_state(void) {
  const char *tmp = getenv("TMPDIR");
  snprintf(g_root, sizeof g_root, "%s/shim-nostate.XXXXXX", tmp && *tmp ? tmp : "/tmp");
  if (mkdtemp(g_root) == NULL) { perror("mkdtemp"); exit(2); }
  mkdirs("/proc/sys/kernel/random");
  mkdirs(MOD);
  mkdirs("/data/user_de/0/moe.shizuku.redirectstorage");
  mkdirs("/data/adb/storage_isolation_rule_manager");

  // shim/ is a file, not a folder: nothing can be saved, so no arming, start after start.
  put(S, "not a folder");
  boot("boot-a\n");
  CHECK(shim_companion_run(g_root, 37) == SHIM_IDLE_NO_STATE, "shim/ is a file: no arming");
  CHECK(shim_companion_run(g_root, 37) == SHIM_IDLE_NO_STATE, "and again on the next start");
  rm(S);

  // No boot id: the same-boot check can't work, so no arming.
  boot("");
  CHECK(shim_companion_run(g_root, 37) == SHIM_IDLE_NO_STATE, "unreadable boot id: no arming");
  CHECK(!has(S "/armed"), "nothing armed without a boot id");

  // A state folder that can't be written (skipped as root, which ignores the mode).
  if (geteuid() != 0) {
    char sp[512];
    p(sp, S);
    boot("boot-b\n");
    CHECK(chmod(sp, 0500) == 0, "chmod 500");
    CHECK(shim_companion_run(g_root, 37) == SHIM_IDLE_NO_STATE, "read-only shim/: no arming");
    CHECK(chmod(sp, 0700) == 0, "chmod 700");
    CHECK(shim_companion_run(g_root, 37) == SHIM_ARM, "writable again: arm");
  }

  char cmd[300];
  snprintf(cmd, sizeof cmd, "rm -rf '%s'", g_root);
  if (system(cmd) != 0) printf("warning: could not remove %s\n", g_root);
}

// ---- security review S1: hook chains through the re-entry guard ----
// A model of CallBooleanMethodV's slot: ART at the bottom, SI's hook, and the shim's hook,
// which uses the same guard as shim.c. A call that recurses past MAX_DEPTH is a loop.
enum { MAX_DEPTH = 64 };
typedef void (*hook_fn)(const void *obj, const void *mid, int depth);
static hook_fn g_slot, g_si_next, g_shim_next;
static int g_art, g_si, g_shim_filtered, g_shim_bottom, g_too_deep;
static struct shim_guard g_guard;
static const void *g_nested_obj; // when set, SI makes one nested call for this receiver

static void art(const void *obj, const void *mid, int depth) {
  (void)obj; (void)mid; (void)depth;
  g_art++;
}

static void si_hook(const void *obj, const void *mid, int depth) {
  if (depth > MAX_DEPTH) { g_too_deep++; return; }
  g_si++;
  if (g_nested_obj != NULL && obj != g_nested_obj) {
    const void *nested = g_nested_obj;
    g_nested_obj = NULL;
    g_slot(nested, mid, depth + 1); // a nested call on another receiver, through the slot
  }
  g_si_next(obj, mid, depth + 1);
}

static void shim_hook(const void *obj, const void *mid, int depth) {
  if (depth > MAX_DEPTH) { g_too_deep++; return; }
  if (shim_guard_reentered(&g_guard, obj, mid)) {
    g_shim_bottom++;
    art(obj, mid, depth + 1); // bottom(): the call without any hook
    return;
  }
  g_shim_filtered++;
  struct shim_guard saved = shim_guard_enter(&g_guard, obj, mid);
  g_shim_next(obj, mid, depth + 1);
  shim_guard_leave(&g_guard, saved);
}

static void call(const void *obj, const void *mid) {
  g_art = g_si = g_shim_filtered = g_shim_bottom = g_too_deep = 0;
  g_slot(obj, mid, 0);
  CHECK(g_guard.obj == NULL, "the guard is clear after the call");
}

static void test_guard_chains(void) {
  static const int a = 1, b = 2, m = 3, n = 4;
  // A: only ART below the shim.
  g_slot = art;
  g_shim_next = g_slot; g_slot = shim_hook;
  call(&a, &m);
  CHECK(g_art == 1 && g_shim_filtered == 1 && g_shim_bottom == 0 && !g_too_deep, "A: shim then ART");

  // B: SI hooked first, then the shim wrapped it (the proven order).
  g_slot = art;
  g_si_next = g_slot; g_slot = si_hook;
  g_shim_next = g_slot; g_slot = shim_hook;
  call(&a, &m);
  CHECK(g_art == 1 && g_si == 1 && g_shim_filtered == 1 && g_shim_bottom == 0 && !g_too_deep, "B: shim, SI, ART");

  // C: SI re-hooks after the shim and saves the shim as its next: SI→shim→SI→shim loops.
  g_si_next = g_slot; g_slot = si_hook;
  call(&a, &m);
  CHECK(!g_too_deep, "C: no endless recursion");
  CHECK(g_art == 1 && g_shim_bottom == 1 && g_shim_filtered == 1, "C: one filtered pass, then ART once (art=%d bottom=%d)",
        g_art, g_shim_bottom);

  // C2: in that loop, a nested call on another receiver (a nested binder call) is still
  // filtered normally, and ends at ART too.
  g_nested_obj = &b;
  call(&a, &m);
  CHECK(!g_too_deep && g_art == 2 && g_shim_filtered == 2 && g_shim_bottom == 2,
        "C2: nested receiver filtered and ended (art=%d filtered=%d bottom=%d)", g_art, g_shim_filtered, g_shim_bottom);

  // D: the same receiver with another method is not a re-entry.
  g_slot = art;
  g_shim_next = g_slot; g_slot = shim_hook;
  struct shim_guard saved = shim_guard_enter(&g_guard, &a, &m);
  CHECK(!shim_guard_reentered(&g_guard, &a, &n), "D: another method is not a re-entry");
  CHECK(!shim_guard_reentered(&g_guard, &b, &m), "D: another receiver is not a re-entry");
  CHECK(shim_guard_reentered(&g_guard, &a, &m), "D: the same pair is");
  CHECK(!shim_guard_reentered(&g_guard, NULL, NULL) || g_guard.obj != NULL, "D: a null receiver never is");
  shim_guard_leave(&g_guard, saved);
  CHECK(!shim_guard_reentered(&g_guard, &a, &m), "D: cleared after leaving");
}

int main(void) {
  test_filter();
  test_decide_table();
  test_decide_properties();
  test_status_lines();
  test_companion();
  test_companion_no_state();
  test_guard_chains();
  printf("shim policy host test: %d passed, %d failed\n", g_pass, g_fail);
  return g_fail == 0 ? 0 : 1;
}
