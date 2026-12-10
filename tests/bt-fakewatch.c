// SPDX-License-Identifier: GPL-3.0-or-later
/* Test helper for tests/vdbtkeys-test.sh (Linux with /dev/uinput, root).
 *   bt-fakewatch watch            : a Bluetooth (BUS_BLUETOOTH) full keyboard + wheel named like a Samsung watch, sends a
 *                                   PowerPoint-style sequence, then stays until killed
 *   bt-fakewatch read NAME SECS   : open the input device called NAME, print "code" for every key press for SECS seconds
 */
#include <dirent.h>
#include <fcntl.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

static void ev(int fd, int t, int c, int v) {
    struct input_event e; memset(&e, 0, sizeof e); e.type = t; e.code = c; e.value = v;
    if (write(fd, &e, sizeof e) < 0) perror("write");
}
static void key(int fd, int c) {
    ev(fd, EV_MSC, MSC_SCAN, 0x70000); ev(fd, EV_KEY, c, 1); ev(fd, EV_SYN, SYN_REPORT, 0); usleep(50000);
    ev(fd, EV_KEY, c, 0); ev(fd, EV_SYN, SYN_REPORT, 0); usleep(250000);
}

static int watch(void) {
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (fd < 0) { perror("uinput"); return 1; }
    ioctl(fd, UI_SET_EVBIT, EV_KEY); ioctl(fd, UI_SET_EVBIT, EV_SYN); ioctl(fd, UI_SET_EVBIT, EV_REL); ioctl(fd, UI_SET_EVBIT, EV_MSC);
    ioctl(fd, UI_SET_MSCBIT, MSC_SCAN);
    ioctl(fd, UI_SET_RELBIT, REL_X); ioctl(fd, UI_SET_RELBIT, REL_Y); ioctl(fd, UI_SET_RELBIT, REL_WHEEL);
    for (int k = 1; k < 128; k++) if (k != KEY_PAGEUP) ioctl(fd, UI_SET_KEYBIT, k);   /* Page Up not declared: MSC_SCAN only */
    ioctl(fd, UI_SET_KEYBIT, BTN_LEFT); ioctl(fd, UI_SET_KEYBIT, KEY_F5);
    struct uinput_user_dev u; memset(&u, 0, sizeof u);
    snprintf(u.name, sizeof u.name, "Galaxy Watch6 (A1B2)");
    u.id.bustype = BUS_BLUETOOTH; u.id.vendor = 0x04e8; u.id.product = 0x7021; u.id.version = 1;
    if (write(fd, &u, sizeof u) != sizeof u || ioctl(fd, UI_DEV_CREATE) < 0) { perror("create"); return 1; }
    printf("created\n"); fflush(stdout);
    sleep(2);
    key(fd, KEY_RIGHT);                         /* next */
    key(fd, KEY_ESC);                           /* end slideshow: must NOT reach Android (would be Back) */
    key(fd, KEY_F5);                            /* start slideshow: dropped */
    key(fd, KEY_B);                             /* black screen: dropped */
    key(fd, KEY_N);                             /* PowerPoint next */
    key(fd, KEY_P);                             /* PowerPoint previous */
    ev(fd, EV_KEY, BTN_LEFT, 1); ev(fd, EV_SYN, SYN_REPORT, 0); ev(fd, EV_KEY, BTN_LEFT, 0); ev(fd, EV_SYN, SYN_REPORT, 0); usleep(250000); /* touchpad tap: dropped */
    ev(fd, EV_REL, REL_WHEEL, -1); ev(fd, EV_SYN, SYN_REPORT, 0); usleep(250000);                     /* bezel / wheel down: next */
    ev(fd, EV_MSC, MSC_SCAN, 0x7004b); ev(fd, EV_SYN, SYN_REPORT, 0); usleep(250000);                 /* Page Up as MSC_SCAN only: previous */
    printf("sent\n"); fflush(stdout);
    pause();
    return 0;
}

static int rd(const char *name, int secs) {
    char path[300] = "";
    for (int tries = 0; tries < 50 && !path[0]; tries++) {
        DIR *d = opendir("/sys/class/input"); struct dirent *e;
        while (d && (e = readdir(d))) {
            if (strncmp(e->d_name, "event", 5)) continue;
            char p[300], nm[160] = ""; snprintf(p, sizeof p, "/sys/class/input/%s/device/name", e->d_name);
            FILE *f = fopen(p, "r"); if (!f) continue;
            if (fgets(nm, sizeof nm, f)) nm[strcspn(nm, "\n")] = 0;
            fclose(f);
            if (!strcmp(nm, name)) snprintf(path, sizeof path, "/dev/input/%s", e->d_name);
        }
        if (d) closedir(d);
        if (!path[0]) usleep(100000);
    }
    if (!path[0]) { fprintf(stderr, "no device %s\n", name); return 1; }
    int fd = open(path, O_RDONLY | O_NONBLOCK);
    if (fd < 0) { perror(path); return 1; }
    printf("ready\n"); fflush(stdout);
    time_t end = time(NULL) + secs;
    while (time(NULL) < end) {
        struct pollfd p = { fd, POLLIN, 0 };
        if (poll(&p, 1, 200) <= 0) continue;
        struct input_event e[16]; ssize_t r = read(fd, e, sizeof e);
        for (int i = 0; r > 0 && i < (int)(r / sizeof e[0]); i++)
            if (e[i].type == EV_KEY && e[i].value == 1) { printf("%d\n", e[i].code); fflush(stdout); }
    }
    return 0;
}

int main(int argc, char **argv) {
    if (argc >= 2 && !strcmp(argv[1], "watch")) return watch();
    if (argc >= 4 && !strcmp(argv[1], "read")) return rd(argv[2], atoi(argv[3]));
    fprintf(stderr, "usage: bt-fakewatch watch | read NAME SECS\n");
    return 2;
}
