// Isola shim: the root companion's state handling (see companion.h). Plain POSIX, so the
// host test runs it against a temporary root.
#include "companion.h"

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
#define SI_DATA "/data/data/moe.shizuku.redirectstorage"
#define BOOT_ID "/proc/sys/kernel/random/boot_id"

static const char *path(const char *root, const char *p, char *buf, size_t n) {
  snprintf(buf, n, "%s%s", root, p);
  return buf;
}

static bool exists(const char *root, const char *p) {
  char b[512];
  return access(path(root, p, b, sizeof b), F_OK) == 0;
}

static void write_file(const char *root, const char *p, const char *text) {
  char b[512];
  int fd = open(path(root, p, b, sizeof b), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
  if (fd < 0) return;
  size_t n = strlen(text);
  if (n > 0 && write(fd, text, n) != (ssize_t)n) {
    // A short write leaves a partial state file; the next start reads it the same way.
  }
  close(fd);
}

static void note(const char *root, const char *msg) {
  char b[512];
  FILE *f = fopen(path(root, STATEDIR "/breaker.log", b, sizeof b), "ae");
  if (f == NULL) return;
  fprintf(f, "%ld %s\n", (long)time(NULL), msg);
  fclose(f);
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
  char b[512];
  mkdir(path(root, DATADIR, b, sizeof b), 0700);
  mkdir(path(root, STATEDIR, b, sizeof b), 0700);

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
  shim_status_line(v, sdk, line, sizeof line);
  snprintf(status, sizeof status, "%s %s\n", boot[0] != 0 ? boot : "-", line);
  switch (v) {
    case SHIM_ARM:
      write_file(root, STATEDIR "/armed", "");
      snprintf(last, sizeof last, "%s\n", boot);
      write_file(root, STATEDIR "/last_boot", last);
      note(root, "armed");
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
