// Search files, disks and swap for many byte strings at once.
//   search <needles> < list of paths, each ends with a zero byte
// Needles: one per line, "<name> <bytes as hex>", at least 8 bytes. Prints per needle that was found:
//   <name> <number> <offset of the first> <path of the first>
// and last: "# <files> <bytes> <files that could not be read>". It never prints content.
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

#define CHUNK (32L << 20)
#define NEEDLES 8192
#define LONGEST 512
#define BITS 22

struct needle { char name[256]; unsigned char data[LONGEST]; int size, next; long count, offset; char *path; };
static struct needle needles[NEEDLES];
static int amount, first_of[1 << 16];
static uint64_t filter[1 << (BITS - 6)];
static pthread_mutex_t input = PTHREAD_MUTEX_INITIALIZER, result = PTHREAD_MUTEX_INITIALIZER;
static long files, bytes, unread;
static char *path;
static int file = -1;
static long size, position;

static uint32_t hash(const unsigned char *p) { uint32_t v; memcpy(&v, p, 4); return v * 0x9E3779B1u; }

static void look(const unsigned char *data, long length, long starts, long offset, const char *name) {
  for (long i = 0; i < starts && i + 4 <= length; i++) {
    uint32_t h = hash(data + i), bit = h >> (32 - BITS);
    if (!(filter[bit >> 6] >> (bit & 63) & 1)) continue;
    for (int n = first_of[h >> 16]; n; n = needles[n].next) {
      if (i + needles[n].size > length || memcmp(data + i, needles[n].data, needles[n].size)) continue;
      pthread_mutex_lock(&result);
      if (!needles[n].count++) { needles[n].offset = offset + i; needles[n].path = strdup(name); }
      pthread_mutex_unlock(&result);
    }
  }
}

// Gives the next part of the open file, or opens the next file of the list. A hole in a file is left out.
static int next_part(int *part_file, long *offset, char **name) {
  for (;;) {
    if (file >= 0 && position < size) {
      long data = lseek(file, position, SEEK_DATA);
      if (data < 0 && errno == ENXIO) { position = size; continue; }
      if (data >= position + CHUNK) { position = data / CHUNK * CHUNK; continue; }
      *offset = position; position += CHUNK;
      *part_file = dup(file); *name = strdup(path);
      return 1;
    }
    if (file >= 0) { close(file); file = -1; }
    size_t room = 0;
    free(path); path = NULL;
    if (getdelim(&path, &room, 0, stdin) <= 0) return 0;
    file = open(path, O_RDONLY | O_NOFOLLOW | O_NONBLOCK);
    if (file < 0) {
      if (errno != ENOENT) { unread++; fprintf(stderr, "not read: %s: %s\n", path, strerror(errno)); }
      continue;
    }
    files++; position = 0; size = lseek(file, 0, SEEK_END);
  }
}

static void *work(void *unused) {
  unsigned char *buffer = malloc(CHUNK + LONGEST);
  int part_file; long offset; char *name;
  for (;;) {
    pthread_mutex_lock(&input);
    int more = next_part(&part_file, &offset, &name);
    pthread_mutex_unlock(&input);
    if (!more) break;
    long length = 0, got;
    while (length < CHUNK + LONGEST && (got = pread(part_file, buffer + length, CHUNK + LONGEST - length, offset + length)) > 0) length += got;
    if (got < 0) { __sync_fetch_and_add(&unread, 1); fprintf(stderr, "not read: %s: %s\n", name, strerror(errno)); }
    __sync_fetch_and_add(&bytes, length < CHUNK ? length : CHUNK);
    look(buffer, length, length < CHUNK ? length : CHUNK, offset, name);
    close(part_file); free(name);
  }
  free(buffer);
  return unused;
}

int main(int count, char **values) {
  // Our own memory holds the needles. It must not go to the swap that we search.
  if (count != 2 || mlockall(MCL_CURRENT | MCL_FUTURE)) { perror("search"); return 2; }
  FILE *list = fopen(values[1], "r");
  char hex[2 * LONGEST + 2];
  if (!list) { perror("needles"); return 2; }
  for (amount = 1; amount < NEEDLES && fscanf(list, "%255s %1025s", needles[amount].name, hex) == 2; amount++) {
    struct needle *n = &needles[amount];
    n->size = strlen(hex) / 2;
    if (n->size < 8 || n->size > LONGEST) { fprintf(stderr, "wrong needle %s\n", n->name); return 2; }
    for (int i = 0; i < n->size; i++) sscanf(hex + 2 * i, "%2hhx", &n->data[i]);
    uint32_t h = hash(n->data), bit = h >> (32 - BITS);
    filter[bit >> 6] |= 1UL << (bit & 63);
    n->next = first_of[h >> 16]; first_of[h >> 16] = amount;
  }
  if (amount < 2 || amount == NEEDLES) { fprintf(stderr, "wrong number of needles\n"); return 2; }
  pthread_t threads[4];
  for (int i = 0; i < 4; i++) pthread_create(&threads[i], NULL, work, NULL);
  for (int i = 0; i < 4; i++) pthread_join(threads[i], NULL);
  for (int n = 1; n < amount; n++)
    if (needles[n].count) printf("%s %ld %ld %s\n", needles[n].name, needles[n].count, needles[n].offset, needles[n].path);
  printf("# %ld %ld %ld\n", files, bytes, unread);
  return 0;
}
