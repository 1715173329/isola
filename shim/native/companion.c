// Isola shim: the root companion's state handling (see companion.h). Plain POSIX, so the
// host test runs it against a temporary root.
#include "companion.h"

#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#include "policy.h"

#define MODDIR "/data/adb/modules/storage_isolation_rule_manager"
#define DATADIR "/data/adb/storage_isolation_rule_manager"
#define STATEDIR DATADIR "/shim"
// SI's device-encrypted folder. system_server starts before the first unlock, when the
// credential-encrypted /data/data is still locked and SI's folder there can't be seen.
#define SI_DATA "/data/user_de/0/moe.shizuku.redirectstorage"
#define BOOT_ID "/proc/sys/kernel/random/boot_id"

static const char *path(const char *root, const char *p, char *buf, size_t n) {
  snprintf(buf, n, "%s%s", root, p);
  return buf;
}

static bool exists(const char *root, const char *p) {
  char b[512];
  return access(path(root, p, b, sizeof b), F_OK) == 0;
}

// Writes a state file, 0600, never through a symlink, and syncs it (security review S2, S8).
// False when any step fails.
static bool write_file(const char *root, const char *p, const char *text) {
  char b[512];
  int fd = open(path(root, p, b, sizeof b), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC | O_NOFOLLOW, 0600);
  if (fd < 0) return false;
  size_t n = strlen(text);
  bool ok = (n == 0 || write(fd, text, n) == (ssize_t)n) && fsync(fd) == 0;
  return close(fd) == 0 && ok;
}

// The state folder: a real directory owned by us, 0700, created if missing.
static bool state_dir_ok(const char *root) {
  char b[512];
  mkdir(path(root, DATADIR, b, sizeof b), 0700);
  if (mkdir(path(root, STATEDIR, b, sizeof b), 0700) != 0 && errno != EEXIST) return false;
  struct stat st;
  return lstat(b, &st) == 0 && S_ISDIR(st.st_mode) && st.st_uid == geteuid();
}

static bool sync_dir(const char *root) {
  char b[512];
  int fd = open(path(root, STATEDIR, b, sizeof b), O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW);
  if (fd < 0) return false;
  bool ok = fsync(fd) == 0;
  close(fd);
  return ok;
}

// One line in breaker.log, created 0600 (it was 0666 under zygiskd's umask).
static void note(const char *root, const char *msg) {
  char b[512];
  int fd = open(path(root, STATEDIR "/breaker.log", b, sizeof b),
                O_WRONLY | O_CREAT | O_APPEND | O_CLOEXEC | O_NOFOLLOW, 0600);
  if (fd < 0) return;
  dprintf(fd, "%ld %s\n", (long)time(NULL), msg);
  close(fd);
}

static void read_line(const char *root, const char *p, char *out, size_t n) {
  char b[512];
  out[0] = 0;
  FILE *f = fopen(path(root, p, b, sizeof b), "re");
  if (f == NULL) return;
  if (fgets(out, (int)n, f) == NULL) out[0] = 0;
  fclose(f);
  out[strcspn(out, "\n")] = 0;
}

enum shim_verdict shim_companion_run(const char *root, int sdk) {
  bool dir_ok = state_dir_ok(root);

  char boot[64], last[80];
  read_line(root, BOOT_ID, boot, sizeof boot);
  read_line(root, STATEDIR "/last_boot", last, sizeof last);

  struct shim_boot_facts f = {
      .module_off = exists(root, MODDIR "/disable") || exists(root, MODDIR "/remove"),
      .breaker_off = exists(root, STATEDIR "/off"),
      .same_boot = boot[0] != 0 && strcmp(boot, last) == 0,
      .armed_left = exists(root, STATEDIR "/armed"),
      .sdk = sdk,
      .si_installed = exists(root, SI_DATA),
  };
  enum shim_verdict v = shim_decide(&f);

  char line[64], status[160];
  if (v == SHIM_ARM) {
    // Arm only when the breaker's state is on disk: without it, a crashing shim would
    // re-arm on every start and the breaker could never trip (security review S2).
    snprintf(last, sizeof last, "%s\n", boot);
    bool saved = dir_ok && boot[0] != 0 && write_file(root, STATEDIR "/armed", "") &&
                 write_file(root, STATEDIR "/last_boot", last) && sync_dir(root);
    if (!saved) {
      // A stray `armed` would trip the breaker for nothing on the next start.
      char b[512];
      unlink(path(root, STATEDIR "/armed", b, sizeof b));
      v = SHIM_IDLE_NO_STATE;
    }
  }
  shim_status_line(v, sdk, line, sizeof line);
  snprintf(status, sizeof status, "%s %s\n", boot[0] != 0 ? boot : "-", line);
  switch (v) {
    case SHIM_ARM:
      note(root, "armed");
      break;
    case SHIM_IDLE_NO_STATE:
      note(root, "the breaker's state could not be saved; not arming");
      break;
    case SHIM_TRIP_RESTART:
      write_file(root, STATEDIR "/off", "restart\n");
      note(root, "BREAKER: system_server started again in the same boot; shim off");
      break;
    case SHIM_TRIP_UNSETTLED:
      write_file(root, STATEDIR "/off", "unsettled\n");
      note(root, "BREAKER: the previous armed boot never settled; shim off");
      break;
    default:
      note(root, line);
      break;
  }
  write_file(root, STATEDIR "/status", status);
  return v;
}
