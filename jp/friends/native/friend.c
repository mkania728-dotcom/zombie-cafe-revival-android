typedef struct FILE FILE;
extern FILE *fopen(const char*, const char*);
extern unsigned fread(void*, unsigned, unsigned, FILE*);
extern int fclose(FILE*);
extern void *malloc(unsigned);
extern void free(void*);
/* functions already inside the game */
extern void *op_new(unsigned);
extern void op_delete_array(void*);
extern void baos_ctor(void*);
extern unsigned char *baos_bytes(void*);
extern int baos_size(void*);
extern void serialize_player(void*, void*);
extern void serialize_cafe(void*, void*);
extern void write_file(const char*, void*, unsigned);
extern void game_save(void*);
extern void begin_attack(void*);
typedef void (*ok_t)(void*, const char*, const unsigned char*, unsigned);
typedef void (*fail_t)(void*, int);
#define MAX 262144u
#define DIR "/data/data/com.capcom.zombiecafeandroidJP/files/"

/* Stand-in for the online "random cafe" request: hands the game the friend's cafe that the
   Friends menu downloaded, or your own shared copy if no friend is chosen. */
__attribute__((section(".text.entry"), used))
void entry(void *server, ok_t ok, fail_t fail, void *ctx, int level) {
    FILE *f = fopen(DIR "visit.dat", "rb");
    if (!f) f = fopen(DIR "share.dat", "rb");
    if (!f) { fail(ctx, 0); return; }
    unsigned char *buf = malloc(MAX);
    unsigned n = buf ? fread(buf, 1, MAX, f) : 0;
    fclose(f);
    if (n > 0 && n < MAX) ok(ctx, "Friend", buf, n); else fail(ctx, 0);
    if (buf) free(buf);
}

/* Runs on every cafe save: also write the copy that gets shared with friends. */
__attribute__((used)) void save_hook(void *zc) {
    game_save(zc);
    void *cafe = *(void**)((char*)zc + 0x7e8);
    if (!cafe) return;
    void *out = op_new(0x10);
    baos_ctor(out);
    serialize_player(zc, out);
    serialize_cafe(cafe, out);
    unsigned char *p = baos_bytes(out);
    write_file("share.dat", p, baos_size(out));
    op_delete_array(p);
    (*(void (***)(void*))out)[1](out);
}

/* Attack pressed: hide "Next Random" for the length of the raid, then start it. */
__attribute__((used)) void attack_hook(void *visit) {
    char *hud = *(char**)((char*)visit + 0x19c);
    void *next = *(void**)(hud + 0x6c);
    (*(void (***)(void*, int))next)[8](next, 0);
    begin_attack(visit);
}
